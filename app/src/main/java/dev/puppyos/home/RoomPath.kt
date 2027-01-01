package dev.puppyos.home

import kotlin.math.*
import kotlin.random.Random

// Find a clear approach to any destination in the room. Most paths are straight.
// Around furniture we route through a small navigation grid, then skip visible waypoints,
// and enforce a hard solid-body collider so the puppy never passes through solid objects.
internal class RoomPath(private val room: Bounds, furniture: List<Bounds>) {
    companion object {
        // Puppy's minimum horizontal solid body radius (fits narrow fetch alleys without clipping).
        const val FETCH_BODY_RADIUS = .46
        // Generous horizontal solid body radius used during free-roam and tap-to-walk.
        const val ROAM_BODY_RADIUS = .58
        private const val PLAN_MARGIN = .48
        private const val WALL_MARGIN = .48
        // Extra clearance for free-roam destinations so her head & tail never poke into furniture.
        private const val ROAM_SPOT_CLEARANCE = .88
        private const val ROAM_WALL_CLEARANCE = .95
    }

    private val cell = .25
    private val half = (min(room.high.x - WALL_MARGIN, room.high.d - WALL_MARGIN) / cell).toInt()
    private val width = half * 2 + 1

    // Raw solid floor obstacles (unpadded) used for exact circle-vs-AABB solid push-out.
    private val solids: List<Bounds> = furniture
        .filter { it.low.h < 1.65 && it.label != "Sill" }
        .distinctBy { listOf(it.low.x, it.low.d, it.high.x, it.high.d) }

    // Padded obstacle boxes used for fetch grid navigation and stance checks.
    private val obstacles: List<Bounds> = solids.map {
        // She can brace against a flat cabinet front to reach a high rebound during fetch.
        val margin = if (it.label == "Sideboard" || it.label == "Media console") .15 else PLAN_MARGIN
        val pad = Point(margin, margin, .0)
        Bounds(it.label, it.low - pad, it.high + pad)
    }

    private fun point(i: Int) = Point(((i % width) - half) * cell, ((i / width) - half) * cell, .0)
    private val open = BooleanArray(width * width) { clear(point(it), point(it)) }
    // Flood-fill from the rug so free-roam picks only reachable spots with comfortable body clearance.
    private val roamSpots: List<Point> = buildList {
        val center = half * width + half
        val seen = BooleanArray(open.size)
        val queue = IntArray(open.size)
        if (center !in open.indices || !open[center]) return@buildList
        seen[center] = true
        queue[0] = center
        var head = 0
        var tail = 1
        val steps = intArrayOf(-width, width, -1, 1)
        while (head < tail) {
            val i = queue[head++]
            for (step in steps) {
                val j = i + step
                if (j !in open.indices || !open[j] || seen[j] || abs(i % width - j % width) > 1) continue
                seen[j] = true
                queue[tail++] = j
            }
        }
        for (i in open.indices) {
            if (!seen[i]) continue
            val p = point(i)
            if (isComfortablyClear(p, ROAM_SPOT_CLEARANCE, ROAM_WALL_CLEARANCE)) add(p)
        }
    }

    private fun isComfortablyClear(p: Point, margin: Double, wallMargin: Double): Boolean {
        if (p.x < room.low.x + wallMargin || p.x > room.high.x - wallMargin ||
            p.d < room.low.d + wallMargin || p.d > room.high.d - wallMargin) return false
        for ((_, lo, hi) in solids) {
            val cx = p.x.coerceIn(lo.x, hi.x)
            val cd = p.d.coerceIn(lo.d, hi.d)
            val dx = p.x - cx
            val dd = p.d - cd
            if (dx * dx + dd * dd < margin * margin) return false
        }
        return true
    }

    private fun hitsBox(a: Point, b: Point, lo: Point, hi: Point): Boolean {
        val dx = b.x - a.x
        val dd = b.d - a.d
        var tMin = .0
        var tMax = 1.0
        if (abs(dx) < 1e-9) {
            if (a.x < lo.x || a.x > hi.x) return false
        } else {
            var t1 = (lo.x - a.x) / dx
            var t2 = (hi.x - a.x) / dx
            if (t1 > t2) { val tmp = t1; t1 = t2; t2 = tmp }
            tMin = max(tMin, t1)
            tMax = min(tMax, t2)
            if (tMin > tMax) return false
        }
        if (abs(dd) < 1e-9) {
            if (a.d < lo.d || a.d > hi.d) return false
        } else {
            var t1 = (lo.d - a.d) / dd
            var t2 = (hi.d - a.d) / dd
            if (t1 > t2) { val tmp = t1; t1 = t2; t2 = tmp }
            tMin = max(tMin, t1)
            tMax = min(tMax, t2)
            if (tMin > tMax) return false
        }
        return true
    }

    private fun insideBounds(p: Point) =
        p.x in (room.low.x + WALL_MARGIN)..(room.high.x - WALL_MARGIN) &&
            p.d in (room.low.d + WALL_MARGIN)..(room.high.d - WALL_MARGIN)

    private fun clear(a: Point, b: Point): Boolean {
        if (!insideBounds(b)) return false
        for ((_, lo, hi) in obstacles) {
            if (hitsBox(a, b, lo, hi)) return false
        }
        return true
    }

    /**
     * Hard solid-body collision resolution: keeps the puppy's solid circle strictly
     * outside every solid furniture AABB, room wall, and (optionally) the resting ball.
     */
    fun resolve(
        position: Point,
        roamingOnly: Boolean = false,
        avoidBall: Point? = null,
        ballRadius: Double = .0
    ): Point {
        val baseRadius = if (roamingOnly) ROAM_BODY_RADIUS else FETCH_BODY_RADIUS
        val wallPad = max(WALL_MARGIN, baseRadius)
        var x = position.x.coerceIn(room.low.x + wallPad, room.high.x - wallPad)
        var d = position.d.coerceIn(room.low.d + wallPad, room.high.d - wallPad)
        repeat(3) {
            for ((label, lo, hi) in solids) {
                val radius = if (!roamingOnly && (label == "Sideboard" || label == "Media console")) .15 else baseRadius
                val cx = x.coerceIn(lo.x, hi.x)
                val cd = d.coerceIn(lo.d, hi.d)
                val dx = x - cx
                val dd = d - cd
                val distSq = dx * dx + dd * dd
                if (distSq >= radius * radius) continue
                if (distSq > 1e-12) {
                    val dist = sqrt(distSq)
                    val push = radius - dist
                    x += dx / dist * push
                    d += dd / dist * push
                } else {
                    // Center somehow inside AABB: push out across the closest face.
                    val left = x - lo.x
                    val right = hi.x - x
                    val front = d - lo.d
                    val back = hi.d - d
                    val best = minOf(left, right, front, back)
                    when (best) {
                        left -> x = lo.x - radius
                        right -> x = hi.x + radius
                        front -> d = lo.d - radius
                        else -> d = hi.d + radius
                    }
                }
            }
            if (avoidBall != null && ballRadius > .0) {
                val minDist = baseRadius + ballRadius
                val dx = x - avoidBall.x
                val dd = d - avoidBall.d
                val distSq = dx * dx + dd * dd
                if (distSq < minDist * minDist) {
                    if (distSq > 1e-12) {
                        val dist = sqrt(distSq)
                        val push = minDist - dist
                        x += dx / dist * push
                        d += dd / dist * push
                    } else {
                        x += minDist
                    }
                }
            }
            x = x.coerceIn(room.low.x + wallPad, room.high.x - wallPad)
            d = d.coerceIn(room.low.d + wallPad, room.high.d - wallPad)
        }
        return Point(x, d, position.h)
    }

    fun randomSpot(from: Point, avoid: Point, random: Random = Random.Default): Point {
        if (roamSpots.isEmpty()) return Point(.0, .0, .0)
        // Prefer spots at least ~2.2 units away from current position and clear of the resting ball.
        var best = roamSpots[random.nextInt(roamSpots.size)]
        for (attempt in 0 until 24) {
            val candidate = roamSpots[random.nextInt(roamSpots.size)]
            val distFrom = hypot(candidate.x - from.x, candidate.d - from.d)
            val distBall = hypot(candidate.x - avoid.x, candidate.d - avoid.d)
            if (distFrom >= 2.2 && distBall >= 1.15) return candidate
            if (distBall >= .95 && distFrom > hypot(best.x - from.x, best.d - from.d)) best = candidate
        }
        return best
    }

    fun nearestWalkable(target: Point, maxDistance: Double = 2.4): Point? {
        if (isComfortablyClear(target, ROAM_BODY_RADIUS + .06, ROAM_WALL_CLEARANCE)) {
            return target.copy(h = .0)
        }
        var best: Point? = null
        var bestSq = maxDistance * maxDistance
        for (p in roamSpots) {
            val dx = p.x - target.x
            val dd = p.d - target.d
            val sq = dx * dx + dd * dd
            if (sq < bestSq) {
                bestSq = sq
                best = p
            }
        }
        return best
    }

    private var previousBall: Point? = null
    private var approach = Point(.0, .0, .0)

    fun stance(ball: Point, dog: Point, reach: Double): Point {
        val moved = previousBall?.minus(ball)
        if (moved != null && moved.dot(moved) < .18 && clear(ball + approach, ball + approach))
            return (ball + approach).copy(h = .0)
        val aim = atan2(ball.x - dog.x, dog.d - ball.d)
        for (i in 0..48) {
            val a = aim + (if (i % 2 == 0) 1 else -1) * ((i + 1) / 2) * PI / 24
            val p = Point(ball.x - reach * sin(a), ball.d + reach * cos(a), .0)
            if (clear(p, p)) {
                previousBall = ball
                approach = (p - ball).copy(h = .0)
                return p
            }
        }
        return resolve(dog)
    }

    private var waypoint: Point? = null
    private var goal: Point? = null
    fun toward(
        from: Point,
        destination: Point,
        roamingOnly: Boolean = false,
        avoidBall: Point? = null,
        ballRadius: Double = .0
    ): Point {
        val ballPad = if (avoidBall != null && ballRadius > .0) {
            (if (roamingOnly) ROAM_BODY_RADIUS else FETCH_BODY_RADIUS) + ballRadius - .02
        } else .0

        fun clearMove(a: Point, b: Point): Boolean {
            if (!roamingOnly) {
                if (!clear(a, b)) return false
            } else {
                val wall = max(WALL_MARGIN, ROAM_BODY_RADIUS - .02)
                if (b.x < room.low.x + wall || b.x > room.high.x - wall ||
                    b.d < room.low.d + wall || b.d > room.high.d - wall) return false
                val pad = Point(ROAM_BODY_RADIUS - .02, ROAM_BODY_RADIUS - .02, .0)
                for ((_, lo, hi) in solids) {
                    if (hitsBox(a, b, lo - pad, hi + pad)) return false
                }
            }
            if (avoidBall != null && ballPad > .0) {
                val pad = Point(ballPad, ballPad, .0)
                if (hitsBox(a, b, avoidBall - pad, avoidBall + pad)) return false
            }
            return true
        }

        if (clearMove(from, destination)) {
            waypoint = null
            return destination
        }
        val remaining = waypoint?.minus(from)
        val moved = goal?.minus(destination)
        if (remaining != null && remaining.dot(remaining) > .025 &&
            moved != null && moved.dot(moved) < .16 && clearMove(from, waypoint!!))
            return waypoint!!
        goal = destination

        fun passable(idx: Int): Boolean {
            if (!open[idx]) return false
            val p = point(idx)
            if (roamingOnly && !isComfortablyClear(p, ROAM_BODY_RADIUS + .04, max(WALL_MARGIN, ROAM_BODY_RADIUS))) {
                return false
            }
            if (avoidBall != null && ballPad > .0) {
                val gridBallPad = ballPad + .06
                if (abs(p.x - avoidBall.x) < gridBallPad && abs(p.d - avoidBall.d) < gridBallPad) return false
            }
            return true
        }

        val start = nearest(from, ::passable, ::clearMove)
        val end = nearest(destination, ::passable, ::clearMove)
        val parent = IntArray(open.size) { -1 }
        val queue = IntArray(open.size)
        var tail = 1
        var head = 0
        queue[0] = start
        parent[start] = start
        val steps = intArrayOf(-width, width, -1, 1)
        while (head < tail && parent[end] < 0) {
            val i = queue[head++]
            for (step in steps) {
                val j = i + step
                if (j !in open.indices || parent[j] >= 0 ||
                    abs(i % width - j % width) > 1 || !passable(j)) continue
                parent[j] = i
                queue[tail++] = j
            }
        }
        var i = end
        if (parent[i] < 0) return point(start)
        while (i != start && parent[i] != start && !clearMove(from, point(i))) i = parent[i]
        waypoint = point(i)
        return waypoint!!
    }

    private fun nearest(
        p: Point,
        passable: (Int) -> Boolean,
        clearMove: (Point, Point) -> Boolean
    ): Int {
        var bestClear = Double.MAX_VALUE
        var clearIdx = -1
        var bestAny = Double.MAX_VALUE
        var anyIdx = half * width + half
        for (i in open.indices) {
            if (!passable(i)) continue
            val c = point(i)
            val v = c - p
            val score = v.dot(v)
            if (score < bestAny) {
                bestAny = score
                anyIdx = i
            }
            if (score < bestClear && clearMove(p, c)) {
                bestClear = score
                clearIdx = i
            }
        }
        return if (clearIdx >= 0) clearIdx else anyIdx
    }
}
