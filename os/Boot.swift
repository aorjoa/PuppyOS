// Render the PettyOS mark at boot-animation resolution using macOS Core Graphics.
// Run with 'swift os/Boot.swift OUTPUT_DIRECTORY'.
import AppKit
import Foundation

let folder = URL(fileURLWithPath: CommandLine.arguments[1], isDirectory: true)
let size = 600
let pi = Double.pi
func color(_ rgb: Int) -> NSColor {
    NSColor(srgbRed: CGFloat(rgb >> 16)/255, green: CGFloat((rgb >> 8) & 255)/255,
            blue: CGFloat(rgb & 255)/255, alpha: 1)
}

func frame(_ intro: Bool, _ i: Int) throws {
    let rep = NSBitmapImageRep(bitmapDataPlanes: nil, pixelsWide: size, pixelsHigh: size,
                               bitsPerSample: 8, samplesPerPixel: 4, hasAlpha: true, isPlanar: false,
                               colorSpaceName: .deviceRGB, bytesPerRow: 0, bitsPerPixel: 0)!
    NSGraphicsContext.saveGraphicsState()
    defer { NSGraphicsContext.restoreGraphicsState() }
    let graphic = NSGraphicsContext(bitmapImageRep: rep)!
    NSGraphicsContext.current = graphic
    let c = graphic.cgContext
    c.translateBy(x: 0, y: CGFloat(size))
    c.scaleBy(x: 1, y: -1)
    let cream = 0xFFF4DF, ink = 0x37221D, tan = 0xDBAF7F, ear = 0x9B643E
    func oval(_ x: Double, _ y: Double, _ rx: Double, _ ry: Double, _ rgb: Int) {
        c.setFillColor(color(rgb).cgColor)
        c.fillEllipse(in: CGRect(x:x-rx, y:y-ry, width:2*rx, height:2*ry))
    }
    func curve(_ x: Double, _ y: Double, _ cx: Double, _ cy: Double, _ ex: Double, _ ey: Double,
               _ w: Double, _ rgb: Int) {
        c.setStrokeColor(color(rgb).cgColor)
        c.setLineCap(.round)
        c.setLineWidth(w)
        c.move(to: CGPoint(x:x, y:y))
        c.addQuadCurve(to:CGPoint(x:ex,y:ey), control:CGPoint(x:cx,y:cy))
        c.strokePath()
    }
    func smooth(_ x: Double) -> Double {
        let t = min(1, max(0, x))
        return t*t*(3-2*t)
    }
    let t = Double(i)/24
    let wake = intro ? smooth((t - 0.44)/0.65) : 1.0
    let wave = intro ? 0.0 : sin(t*pi)
    let blink = intro ? 0.0 : max(0, 1 - abs(t-1.25)*10)
    let bounce = intro ? sin(pi*wake)*14 : wave*3
    let eye = wake * (1-blink)
    c.saveGState()
    c.translateBy(x:300,y:212 - bounce + (1-wake)*23)
    c.rotate(by: -0.13 + (1-wake)*0.24 + wave*0.025)
    for side in [-1.0,1.0] {
        c.saveGState()
        c.translateBy(x:88*side,y:-17)
        c.rotate(by:side*(0.36+0.25*sin(pi*wake)))
        oval(0,8,32,60,ear)
        c.restoreGState()
    }
    oval(0,0,95,82,tan)
    oval(0,-40,16,42,cream)
    oval(0,37,72,48,cream)
    for side in [-1.0,1.0] {
        let x = side*44
        if eye < 0.25 {
            curve(x-13, -9, x, 3, x+13, -9, 6, ink)
        } else {
            oval(x,-9,13.5,15*eye,ink)
            oval(x-4,-9-5*eye,3.7,3.7*eye,0xffffff)
        }
    }
    if wake > 0.05 {
        oval(0, 48, 17, 9+24*wake+wave, ink)
        oval(0, 56+6*wake, 12, 20*wake+wave, 0xEE8190)
    }
    for side in [-1.0,1.0] {
        oval(21*side,28,26,21,cream)
        curve(0,36,13*side,51,30*side,41,5,ink)
    }
    oval(0,18,18,12,ink)
    oval(0,23,13,11,ink)
    c.restoreGState()
    c.saveGState()
    c.translateBy(x: 0, y: 430)
    c.scaleBy(x: 1, y: -1)
    let attrs: [NSAttributedString.Key:Any] = [
        .font: NSFont.systemFont(ofSize:76,weight:.bold), .foregroundColor: color(cream), .kern: -2.3 ]
    let name = "PettyOS" as NSString
    name.draw(at: CGPoint(x:(600-name.size(withAttributes:attrs).width)/2,y:0),withAttributes:attrs)
    c.restoreGState()
    for dot in 0..<3 {
        let v = max(0,sin((t*1.5-Double(dot)*0.14)*2*pi))
        oval(268+Double(dot)*32,491-8*v,6,6,v > 0.4 ? 0xFFBC73 : 0x86BCC0)
    }
    let dir = folder.appendingPathComponent(intro ? "wake" : "idle")
    try FileManager.default.createDirectory(at:dir, withIntermediateDirectories:true)
    try rep.representation(using:.png,properties:[:])!.write(to:dir.appendingPathComponent(String(format:"%03d.png",i)))
}
for i in 0..<32 { try frame(true,i) }
for i in 0..<48 { try frame(false,i) }
try "600 600 24\nc 1 0 wake #163E46\np 0 0 idle #163E46\n".write(
    to:folder.appendingPathComponent("desc.txt"), atomically:true, encoding:.utf8)
