// Render transparent PNGs for Android's bootanimation service.
// Run with 'swift os/Boot.swift OUTPUT_DIRECTORY'.
import AppKit
import ImageIO
import MetalKit

let folder = URL(fileURLWithPath: CommandLine.arguments[1], isDirectory: true)
let size = 512
let fps = 24
let wakeFrames = 30
let loopFrames = 60
let background = "#0C2433"
let cream = 0xFFF6E5
let honey = 0xFFBD68
let space = CGColorSpace(name: CGColorSpace.sRGB)!

// Share the original transparent cutout with the Settings header.
let root = URL(fileURLWithPath: #filePath).deletingLastPathComponent().deletingLastPathComponent()
let portraitURL = root.appendingPathComponent("app/src/main/res/drawable-nodpi/settings_puppy.png")
guard let source = CGImageSourceCreateWithURL(portraitURL as CFURL, nil),
      let portrait = CGImageSourceCreateImageAtIndex(source, 0, nil) else {
    throw CocoaError(.fileReadCorruptFile, userInfo: [NSFilePathErrorKey: portraitURL.path])
}

func color(_ rgb: Int) -> CGColor {
    CGColor(srgbRed: CGFloat(rgb >> 16) / 255, green: CGFloat((rgb >> 8) & 255) / 255,
            blue: CGFloat(rgb & 255) / 255, alpha: 1)
}

func smooth(_ value: CGFloat) -> CGFloat {
    let t = min(1, max(0, value))
    return t * t * (3 - 2 * t)
}

// Render offscreen at build time only. Android plays the same PNG format
// as before and needs neither the shader nor a 3D runtime.
struct PuppyRenderer {
    let queue: MTLCommandQueue
    let pipeline: MTLRenderPipelineState
    let coat: MTLTexture
    let target: MTLTexture
    let bitmap: CGContext

    init(_ portrait: CGImage) throws {
        guard let device = MTLCreateSystemDefaultDevice(), let commands = device.makeCommandQueue() else {
            throw NSError(domain: "Boot", code: 1, userInfo: [NSLocalizedDescriptionKey: "Metal device unavailable"])
        }
        queue = commands
        let shader = root.appendingPathComponent("os/BootPuppy.metal")
        let library = try device.makeLibrary(source: String(contentsOf: shader, encoding: .utf8), options: nil)
        let descriptor = MTLRenderPipelineDescriptor()
        descriptor.vertexFunction = library.makeFunction(name: "pose")
        descriptor.fragmentFunction = library.makeFunction(name: "fur")
        descriptor.colorAttachments[0].pixelFormat = .rgba8Unorm
        pipeline = try device.makeRenderPipelineState(descriptor: descriptor)
        coat = try MTKTextureLoader(device: device).newTexture(cgImage: portrait, options: [
            .generateMipmaps: true, .SRGB: false
        ])

        // Double resolution keeps the individual hairs sharp during movement.
        let output = MTLTextureDescriptor.texture2DDescriptor(pixelFormat: .rgba8Unorm,
                                                               width: 1024, height: 512, mipmapped: false)
        output.usage = .renderTarget
        output.storageMode = .shared
        target = device.makeTexture(descriptor: output)!
        bitmap = CGContext(data: nil, width: output.width, height: output.height, bitsPerComponent: 8,
                           bytesPerRow: 0, space: space, bitmapInfo: CGImageAlphaInfo.premultipliedLast.rawValue)!
    }

    func frame(wake: CGFloat, phase: CGFloat) throws -> CGImage {
        let pass = MTLRenderPassDescriptor()
        pass.colorAttachments[0].texture = target
        pass.colorAttachments[0].loadAction = .clear
        pass.colorAttachments[0].clearColor = MTLClearColorMake(0, 0, 0, 0)
        pass.colorAttachments[0].storeAction = .store
        let command = queue.makeCommandBuffer()!
        let encoder = command.makeRenderCommandEncoder(descriptor: pass)!
        let blink = 1 - smooth((abs(phase - 2.05) - 0.066) / 0.185)
        var motion = SIMD4<Float>(Float(phase), Float(wake), Float(blink), 0)
        encoder.setRenderPipelineState(pipeline)
        encoder.setVertexBytes(&motion, length: MemoryLayout.size(ofValue: motion), index: 0)
        encoder.setFragmentBytes(&motion, length: MemoryLayout.size(ofValue: motion), index: 0)
        encoder.setFragmentTexture(coat, index: 0)
        encoder.drawPrimitives(type: .triangle, vertexStart: 0, vertexCount: 128 * 64 * 6)
        encoder.endEncoding()
        command.commit()
        command.waitUntilCompleted()
        if let error = command.error { throw error }
        target.getBytes(bitmap.data!, bytesPerRow: bitmap.bytesPerRow,
                        from: MTLRegionMake2D(0, 0, target.width, target.height), mipmapLevel: 0)
        return bitmap.makeImage()!
    }
}

extension CGContext {
    func layer(_ draw: () -> Void) {
        saveGState()
        draw()
        restoreGState()
    }

    func puppy(_ portrait: CGImage, wake: CGFloat, phase: CGFloat) {
        let width: CGFloat = 446
        let height: CGFloat = 182
        let bottom: CGFloat = 257
        layer {
            // Reveal the photograph from the ledge without stretching the fur or paws.
            clip(to: CGRect(x: -256, y: bottom - 256, width: 512, height: 256))
            translateBy(x: -256, y: bottom + (1 - wake) * height)
            scaleBy(x: 1, y: -1)
            interpolationQuality = .high
            draw(portrait, in: CGRect(x: 0, y: 0, width: 512, height: 256))
        }

        // Match the three hand-drawn strokes in SettingsTheme.PuppyHeader.
        setStrokeColor(color(honey))
        setLineCap(.round)
        setLineWidth(height * 0.043)
        for i in 0..<3 {
            let index = CGFloat(i)
            let show = smooth((wake - 0.55 - index * 0.09) / 0.25)
            guard show > 0 else { continue }
            let pulse = 1 + 0.12 * sin(phase * 2 - index * 0.8)
            let x = width * (0.32 + 0.049 * index)
            let y = bottom - height * (0.88 - 0.12 * index)
            let dx = width * (0.026 + 0.019 * index)
            let dy = height * (-0.13 + 0.066 * index)
            move(to: CGPoint(x: x, y: y))
            addLine(to: CGPoint(x: x + dx * show * pulse, y: y + dy * show * pulse))
            strokePath()
        }
    }

    func wordmark() {
        let system = NSFont.systemFont(ofSize: 86, weight: .heavy)
        let rounded = system.fontDescriptor.withDesign(.rounded).flatMap { NSFont(descriptor: $0, size: system.pointSize) }
        let name = NSAttributedString(string: "PuppyOS", attributes: [
            .font: rounded ?? system, .foregroundColor: NSColor(cgColor: color(cream))!, .kern: -0.6
        ])
        let line = CTLineCreateWithAttributedString(name)
        let bounds = CTLineGetBoundsWithOptions(line, .useGlyphPathBounds)
        layer {
            translateBy(x: -bounds.midX, y: 321 + bounds.midY)
            scaleBy(x: 1, y: -1)
            textPosition = .zero
            CTLineDraw(line, self)
        }
    }

    func printMark(_ rgb: Int) {
        setFillColor(color(rgb))
        move(to: CGPoint(x: 0, y: -2))
        addCurve(to: CGPoint(x: 8, y: 4), control1: CGPoint(x: 4, y: -2), control2: CGPoint(x: 5, y: 1))
        addCurve(to: CGPoint(x: 0, y: 11), control1: CGPoint(x: 13, y: 11), control2: CGPoint(x: 7, y: 14))
        addCurve(to: CGPoint(x: -8, y: 4), control1: CGPoint(x: -7, y: 14), control2: CGPoint(x: -13, y: 11))
        addCurve(to: CGPoint(x: 0, y: -2), control1: CGPoint(x: -5, y: 1), control2: CGPoint(x: -4, y: -2))
        fillPath()
        for side: CGFloat in [-1, 1] {
            layer {
                scaleBy(x: side, y: 1)
                rotate(by: 0.23)
                fillEllipse(in: CGRect(x: -1.2, y: -13.7, width: 6.6, height: 9.4))
                rotate(by: 0.24)
                fillEllipse(in: CGRect(x: 5.5, y: -11.2, width: 6, height: 8.4))
            }
        }
    }

    func trail(_ phase: CGFloat) {
        for i in 0..<4 {
            let pulse = pow((1 + cos(phase - CGFloat(i) * .pi / 2)) / 2, 5)
            let side: CGFloat = i.isMultiple(of: 2) ? -1 : 1
            layer {
                translateBy(x: (CGFloat(i) - 1.5) * 44, y: 429 + side * 4 - pulse * 4)
                rotate(by: 0.25 + side * 0.15)
                scaleBy(x: 0.84 + 0.16 * pulse, y: 0.84 + 0.16 * pulse)
                printMark(0x537582)
                setAlpha(pulse)
                printMark(honey)
            }
        }
    }
}

func render(_ part: String, renderer: PuppyRenderer, frames: Range<Int>) throws {
    let dir = folder.appendingPathComponent(part)
    try FileManager.default.createDirectory(at: dir, withIntermediateDirectories: true)
    for (i, frame) in frames.enumerated() {
        try autoreleasepool {
            let c = CGContext(data: nil, width: size, height: size, bitsPerComponent: 8, bytesPerRow: 0,
                              space: space, bitmapInfo: CGImageAlphaInfo.premultipliedLast.rawValue)!
            c.translateBy(x: CGFloat(size) / 2, y: CGFloat(size))
            c.scaleBy(x: 1, y: -1)
            // Count backwards in the intro so every motion continues through both seams.
            let phase = 2 * CGFloat.pi * CGFloat(frame) / CGFloat(loopFrames)
            let wake = smooth((CGFloat(frame + wakeFrames) + 4) / 22)
            c.puppy(try renderer.frame(wake: wake, phase: phase), wake: wake, phase: phase)
            c.wordmark()
            c.trail(phase)

            let url = dir.appendingPathComponent(String(format: "%03d.png", i))
            let png = CGImageDestinationCreateWithURL(url as CFURL, "public.png" as CFString, 1, nil)!
            CGImageDestinationAddImage(png, c.makeImage()!, nil)
            guard CGImageDestinationFinalize(png) else { throw CocoaError(.fileWriteUnknown) }
        }
    }
}

let renderer = try PuppyRenderer(portrait)
try render("wake", renderer: renderer, frames: -wakeFrames..<0)
try render("idle", renderer: renderer, frames: 0..<loopFrames)
try "\(size) \(size) \(fps)\nc 1 0 wake \(background)\np 0 0 idle \(background)\n".write(
    to: folder.appendingPathComponent("desc.txt"), atomically: true, encoding: .utf8)
