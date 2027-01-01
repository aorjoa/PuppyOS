package dev.puppyos.home

/** The panel faces +d in room.csv. The glass is inset inside the TV's collision box
 * (art/room.py). Look straight at it so a native video surface fits all four edges. */
internal class Television(private val bounds: Bounds) {
    companion object {
        const val ASPECT = 16.0 / 9
        private const val GLASS_WIDTH = 5.44
        fun widthFraction(ratio: Double) = minOf(.944, .70 * ASPECT / ratio)
    }

    fun hit(camera: RoomCamera, x: Float, y: Float, width: Int, height: Int): Boolean {
        if (width <= 0 || height <= 0) return false
        val eye = camera.eye.rotated(-Fetch.FRONT)
        val focal = height / (2 * camera.tanHalfFov)
        val ray = camera.toWorld(Point((x - width*.5) / focal, 1.0, (height*.5 - y) / focal))
            .rotated(-Fetch.FRONT) - eye
        if (eye.d <= bounds.high.d || ray.d >= 0) return false
        val p = eye + ray * ((bounds.high.d - eye.d) / ray.d)
        return p.x in bounds.low.x..bounds.high.x && p.h in bounds.low.h..bounds.high.h
    }

    fun camera(room: RoomCamera, ratio: Double, progress: Double): RoomCamera {
        if (progress <= 0) return room
        val center = Point((bounds.low.x + bounds.high.x) / 2, bounds.high.d, 3.18)
        val distance = 6.2
        val eye = center.copy(d = center.d + distance).rotated(Fetch.FRONT)
        val target = center.rotated(Fetch.FRONT)
        val lens = GLASS_WIDTH / (2 * distance * ratio * widthFraction(ratio))
        val t = progress * progress * (3 - 2 * progress)
        return RoomCamera(room.eye * (1-t) + eye * t, room.target * (1-t) + target * t,
            room.tanHalfFov * (1-t) + lens * t)
    }
}
