package dev.pettyos.home

import kotlin.math.*

// Find a clear approach to the toy. Most paths are straight. At a blocked
// corner we route through a small navigation grid, then skip visible waypoints.
internal class RoomPath(room: Bounds, furniture: List<Bounds>) {
    private val cell = .25
    private val half = (min(room.high.x,room.high.d)/cell).toInt()-2
    private val width = half*2+1
    private val obstacles = furniture.filter { it.low.h < 1.65 && it.label != "Sill" }
        .map {
            // She can brace against a flat cabinet front to reach a high rebound.
            val margin = if (it.label == "Sideboard" || it.label == "Media console") .15 else .34
            val pad = Point(margin, margin, .0)
            Bounds(it.label, it.low-pad, it.high+pad)
        }
        .distinctBy { listOf(it.low.x,it.low.d,it.high.x,it.high.d) }
    private fun point(i: Int) = Point(((i%width)-half)*cell,((i/width)-half)*cell,.0)
    private val open = BooleanArray(width*width) { clear(point(it),point(it)) }
    private fun clear(a: Point,b: Point): Boolean {
        if (max(abs(b.x),abs(b.d)) > half*cell) return false
        val dx=b.x-a.x
        val dd=b.d-a.d
        for ((_,lo,hi) in obstacles) {
            if (max(a.x,b.x)<lo.x || min(a.x,b.x)>hi.x ||
                max(a.d,b.d)<lo.d || min(a.d,b.d)>hi.d) continue
            if (dx==.0 || dd==.0) return false
            val x0=(lo.x-a.x)/dx
            val x1=(hi.x-a.x)/dx
            val d0=(lo.d-a.d)/dd
            val d1=(hi.d-a.d)/dd
            if (max(min(x0,x1),min(d0,d1)) <= min(max(x0,x1),max(d0,d1))) return false
        }
        return true
    }

    private var previousBall: Point? = null
    private var approach = Point(.0,.0,.0)

    fun stance(ball: Point, dog: Point, reach: Double): Point {
        val moved = previousBall?.minus(ball)
        if (moved!=null && moved.dot(moved)<.18 && clear(ball+approach,ball+approach))
            return (ball+approach).copy(h=.0)
        val aim = atan2(ball.x-dog.x,dog.d-ball.d)
        for (i in 0..48) {
            val a=aim + (if (i%2==0) 1 else -1)*((i+1)/2)*PI/24
            val p=Point(ball.x-reach*sin(a),ball.d+reach*cos(a),.0)
            if (clear(p,p)) {
                previousBall=ball
                approach=(p-ball).copy(h=.0)
                return p
            }
        }
        return dog
    }

    private var waypoint: Point? = null
    private var goal: Point? = null
    fun toward(from: Point, destination: Point): Point {
        if (clear(from,destination)) {
            waypoint=null
            return destination
        }
        val remaining=waypoint?.minus(from)
        val moved=goal?.minus(destination)
        if (remaining!=null && remaining.dot(remaining)>.025 && moved!=null && moved.dot(moved)<.16)
            return waypoint!!
        goal=destination
        val start=nearest(from)
        val end=nearest(destination)
        val parent=IntArray(open.size) { -1 }
        val queue=IntArray(open.size)
        var tail=1
        var head=0
        queue[0]=start
        parent[start]=start
        val steps=intArrayOf(-width,width,-1,1)
        while (head<tail && parent[end]<0) {
            val i=queue[head++]
            for (step in steps) {
                val j=i+step
                if (j !in open.indices || !open[j] || parent[j]>=0 ||
                    abs(i%width-j%width)>1) continue
                parent[j]=i
                queue[tail++]=j
            }
        }
        var i=end
        if (parent[i]<0) return from
        while (i!=start && !clear(from,point(i))) i=parent[i]
        waypoint=point(i)
        return waypoint!!
    }

    private fun nearest(p: Point): Int {
        var best=Double.MAX_VALUE
        var result=0
        for (i in open.indices) {
            if (!open[i]) continue
            val v=point(i)-p
            val score=v.dot(v)
            if (score<best && clear(p,point(i))) {
                best=score
                result=i
            }
        }
        return result
    }
}

// Control points in room.csv coordinates. Leave space for the entire
// dog beside the sofa, the sideboards, the planters and the low shelves.
internal fun roomLap(direction: Double, size: Double): List<Point> {
    val scale = size.coerceIn(.88, 1.0)
    val side = if (direction < 0) -1.0 else 1.0
    fun at(x: Double, d: Double) = Point(x * side * scale, d * scale, .0)
    val rug = at(.0,.0)
    val points = listOf(
        rug, rug, at(3.5,.25), at(4.83,1.8), at(3.62,3.78), at(.1,3.86),
        at(-3.72,3.73), at(-4.9,1.6), at(-4.92,-1.8), at(-3.45,-4.52),
        at(.0,-4.88), at(3.4,-4.46), at(4.86,-2.75), at(4.4,-.55),
        at(2.68,.35), rug, rug
    )
    // Consecutive quadratic Bézier arcs share a tangent at the midpoint.
    return buildList {
        for (i in 1 until points.lastIndex) {
            val a = (points[i-1]+points[i])*.5
            val b = points[i]
            val c = (points[i]+points[i+1])*.5
            for (step in 1..12) {
                val t = step/12.0
                add(a*((1-t)*(1-t)) + b*(2*t*(1-t)) + c*(t*t))
            }
        }
    }
}
