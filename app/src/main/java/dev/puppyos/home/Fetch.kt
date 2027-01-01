package dev.puppyos.home

import kotlin.math.*
import kotlin.random.Random

// Blender room coordinates in scene units. The portrait camera faces +d.
internal data class Point(val x: Double, val d: Double, val h: Double) {
    operator fun plus(b: Point) = Point(x + b.x, d + b.d, h + b.h)
    operator fun minus(b: Point) = Point(x - b.x, d - b.d, h - b.h)
    operator fun times(k: Double) = Point(x * k, d * k, h * k)
    fun dot(b: Point) = x*b.x + d*b.d + h*b.h
    fun rotated(a: Double) = Point(x*cos(a) - d*sin(a), x*sin(a) + d*cos(a), h)
}

// Use the same camera for drawing the rug and picking up the ball while
// the view rises over the curl or settles back to its standing height.
internal class RugCamera(ratio: Double, curl: Double) {
    private val half = max(2.53, 1.81 / ratio)
    // The sleeping portrait looks down along the front of the rug.
    val eye = 2.75 + 2.4*curl
    val focus = .97 + .31*(half-1.1) - .365*curl
    val halfHeight = half * (1-.28*curl)
    val distance = 5.85
}

internal data class Bounds(val label: String, val low: Point, val high: Point) {
    companion object {
        fun parse(line: String): Bounds {
            val fields = line.split(',')
            fun at(i: Int) = Point(fields[i].toDouble(), fields[i+1].toDouble(), fields[i+2].toDouble())
            return Bounds(fields.first(), at(1), at(4))
        }
    }
}

private val origin = Point(.0,.0,.0)
private val up = Point(.0,.0,1.0)
private val Point.length get() = hypot(x,d)
private val Point.angle get() = atan2(x,-d)
private fun forward(a: Double) = Point(sin(a),-cos(a),.0)
private fun wrap(a: Double) = atan2(sin(a),cos(a))
private fun smooth(t: Double) = t.coerceIn(.0,1.0).let { it*it*(3-2*it) }

// Match the three dips of the muzzle in art/build_scene.py's Feed clip.
internal fun kibbleRemaining(seconds: Double): Float {
    var bites = 3.0
    for (i in 0..2) bites -= smooth((seconds - .85 - .5*i) / .24)
    return (bites / 3.0).toFloat()
}

internal enum class Stage { Ready, Chase, Grasp, Lift, Carry, Offer, Drop }

internal class Fetch(boxes: List<Bounds>) {
    companion object {
        const val R = .202
        const val FRONT = -1.03
        // Lowest point of the reading pendant in art/room.py, in world space.
        val pendant = Point(-1.57, 6.22, 5.04).rotated(FRONT)
        private const val REACH = 1.22
    }

    private val room = boxes.first().also { require(it.label == "Room") }
    // The sofa plinth and books fill the narrow gaps beneath the upholstered seats and shelves.
    private val furniture = boxes.drop(1).map {
        if (it.label in setOf("Sofa base", "Shelf", "Sideboard")) {
            it.copy(low = it.low.copy(h = room.low.h))
        } else it
    }
    private val bowl = furniture.singleOrNull { it.label == "Food bowl" }
    // Feed's lowest jaw position is 1.36 units forward, facing the left wall.
    private val bowlStand = bowl?.let { ((it.low + it.high)*.5).copy(h = .0) + Point(1.36,.0,.0) }
    private var bowlFacing = -PI/2
    val atBowl get() = dog == bowlStand && heading == -PI/2
    private var mealZoom = .0
    private val groundPath = RoomPath(room,furniture)
    private val sofaPath = RoomPath(room,furniture.filterNot { it.label in
        setOf("Seat","Sofa base","Armrest","Pillow","Cushion","Sofa back") })
    private var path = groundPath
    private val seats = furniture.filter { it.label=="Seat" }
    private fun couchHeight(at: Point): Double {
        if (path !== sofaPath) return .0
        return seats.maxOfOrNull { seat ->
            val dx = maxOf(seat.low.x-at.x,at.x-seat.high.x,.0)
            val dd = maxOf(seat.low.d-at.d,at.d-seat.high.d,.0)
            (seat.high.h-room.low.h)*smooth(1-hypot(dx,dd)/.92)
        } ?: .0
    }
    private val initial = Point(.91, -1.68, room.low.h + R)
    private var angle = .0
    private var start = initial
    private var age = .0
    private var timer = .0
    private var launchHeight = .0
    private var startHeight = .0
    private var speed = origin
    private var release = .0
    private var pickupHeight = .0
    private var pace = .0
    private var hasPlayed = false
    var stage = Stage.Ready
        private set
    var dog = origin
        private set
    var heading = -FRONT
        private set
    var stride = .0
        private set
    var running = .0
        private set
    var dip = .0
        private set
    var position = initial
        private set
    var spin = .0
        private set
    var held = false
        private set
    val flying get() = stage != Stage.Ready
    val launching get() = flying && age < .0
    val throwVelocity get() = speed
    val carrying get() = stage == Stage.Lift || stage == Stage.Carry || stage == Stage.Offer
    val gripping get() = stage == Stage.Grasp || carrying || (stage == Stage.Drop && dip > 0)
    val track get() = if (stage == Stage.Drop) 1-smooth(timer/.76) else if (flying) smooth(age/.98) else .0
    val dogFloor get() = surface(dog, .32) + couchHeight(dog) + perch
    private var perch = .0
    val mouthPitch get() = -.09 - .98*dip
    val mouthReach get() = 1.356 - .136*dip
    val mouthHeight get() = (1.322 + running*.047*cos(stride*4*PI))*(1-dip) + dip*pickupHeight
    val mouth get() = dog + forward(heading)*mouthReach + up*(dogFloor+mouthHeight)

    private val destinations = ArrayDeque<Point>()
    private var roamSpeed = 3.2
    private var roamPause = .0
    private var recalling = false
    var roaming = false
        private set
    val roamPaused get() = roaming && roamPause > .0
    /** World-space floor point of the puppy's current walk/run target, or null when not roaming. */
    val currentTargetWorld: Point?
        get() = if (!roaming) null else destinations.firstOrNull()?.takeUnless { it == dog }?.let { spot ->
            spot.copy(h = surface(spot, .10) + .012).rotated(FRONT)
        }

    /** Wander freely to 2–3 random reachable spots anywhere in the room (no fixed circuit). */
    fun roam(random: Random = Random.Default) {
        if (flying || held || roaming) return
        destinations.clear()
        var from = dog
        val stops = random.nextInt(2, 4)
        repeat(stops) {
            val next = groundPath.randomSpot(from, position, random)
            destinations.addLast(next)
            from = next
        }
        roamSpeed = random.nextDouble(2.5, 3.85)
        roamPause = .0
        recalling = false
        roaming = destinations.isNotEmpty()
    }

    fun approachBowl() {
        if (!atBowl) positionAtBowl(-PI/2)
    }

    fun finishMeal() {
        if (atBowl) positionAtBowl(-FRONT)
    }

    private fun positionAtBowl(facing: Double) {
        if (flying || held) return
        bowlFacing = facing
        stopRoaming()
        destinations.addLast(requireNotNull(bowlStand))
        roamSpeed = 3.4
        roaming = true
    }

    fun hitBowl(x: Float, y: Float, width: Int, height: Int, curl: Double): Boolean {
        val dish = bowl ?: return false
        if (width <= 0 || height <= 0 || held || flying) return false
        val center = (dish.low + dish.high)*.5
        val cam = camera(width.toDouble()/height, curl)
        // Test the full dish height so a tap on the food also works at shallow angles.
        val top = cam.floorPoint(x, y, width, height, dish.high.h + .10) ?: return false
        val base = cam.floorPoint(x, y, width, height, dish.low.h) ?: return false
        val offset = (top.rotated(-FRONT) - center).copy(h = .0)
        val span = (base-top).rotated(-FRONT).copy(h = .0)
        val t = (-offset.dot(span) / max(1e-6, span.dot(span))).coerceIn(.0, 1.0)
        return (offset + span*t).length <= .75
    }

    /** Walk directly to any reachable floor destination in the room. */
    fun walkTo(target: Point, speed: Double = 3.2): Boolean {
        if (flying || held) return false
        val raw = groundPath.nearestWalkable(target) ?: return false
        val spot = groundPath.resolve(raw, roamingOnly = true, avoidBall = position, ballRadius = R)
        if ((spot - dog).length < .25) return false
        destinations.clear()
        destinations.addLast(spot)
        roamSpeed = speed.coerceIn(1.8, 4.1)
        roamPause = .0
        recalling = false
        roaming = true
        return true
    }

    /** Raycast a screen tap onto the room floor and send the puppy over there. */
    fun walkToScreen(x: Float, y: Float, width: Int, height: Int, curl: Double = .0): Boolean {
        if (flying || held || width <= 0 || height <= 0) return false
        val cam = camera(width.toDouble() / height, curl)
        val floor = cam.floorPoint(x, y, width, height, room.low.h) ?: return false
        val local = floor.rotated(-FRONT)
        if (local.x !in room.low.x..room.high.x || local.d !in room.low.d..room.high.d) return false
        return walkTo(local)
    }

    /** Stop right where she is (e.g. when the user reaches out to pet her mid-wander). */
    fun stopRoaming() {
        destinations.clear()
        roamPause = .0
        recalling = false
        roaming = false
        pace = .0
        running = .0
    }

    /** Place the puppy cleanly back on the rug while the screen is off/locked. */
    fun resetToRug() {
        if (flying || held) return
        // Match the resting ball and stripe in the lock portrait after a game.
        mealZoom = .0
        hasPlayed = false
        position = initial
        spin = .0
        destinations.clear()
        roamPause = .0
        recalling = false
        roaming = false
        dog = origin
        heading = -FRONT
        pace = .0
        running = .0
        perch = .0
        path = groundPath
    }

    /** Trots back to her rug (e.g. before curling up to sleep or resetting Home). */
    fun recall() {
        destinations.clear()
        roamPause = .0
        if (dog.length < .02 && abs(wrap(heading + FRONT)) < .03) {
            heading = -FRONT
            dog = origin
            pace = .0
            running = .0
            roaming = false
            recalling = false
            return
        }
        recalling = true
        roaming = true
    }

    private fun lap(dt: Double) {
        val before = dog
        val previous = heading
        if (roamPause > .0) {
            roamPause = max(.0, roamPause - dt)
            pace = max(.0, pace - 18 * dt)
            advanceGait(before, previous, dt)
            if (roamPause == .0 && destinations.isEmpty() && !recalling) {
                roaming = false
                pace = .0
                running = .0
            }
            return
        }
        if (destinations.isNotEmpty()) {
            val target = destinations.first()
            val delta = target - dog
            if (target == bowlStand) {
                runTo(target, bowlFacing, dt, topSpeed = roamSpeed)
                if ((target-dog).length < .015 && abs(wrap(heading-bowlFacing)) < .02) {
                    dog = target
                    heading = bowlFacing
                    stopRoaming()
                }
            } else if (delta.length < .22) {
                destinations.removeFirst()
                roamSpeed = Random.nextDouble(2.4, 3.85)
                roamPause = if (destinations.isNotEmpty()) Random.nextDouble(1.1, 2.4) else .0
                if (destinations.isEmpty() && !recalling) {
                    roaming = false
                    pace = .0
                }
            } else {
                runTo(target, delta.angle, dt, topSpeed = roamSpeed)
            }
        } else if (recalling) {
            val home = origin - dog
            runTo(origin, if (home.length > .12) home.angle else -FRONT, dt)
            if (home.length < .015 && abs(wrap(heading + FRONT)) < .02) {
                heading = -FRONT
                dog = origin
                pace = .0
                running = .0
                recalling = false
                roaming = false
            }
        } else {
            roaming = false
        }
        advanceGait(before, previous, dt)
    }

    fun view(a: Double) {
        angle = a
        if (!hasPlayed && !held) position = initial.rotated(a)
    }

    fun cancel() {
        if (held) position = start
        held = false
    }

    fun frameBowl(active: Boolean, dt: Double) {
        val close = if (active && bowlStand != null) smooth(1-(dog-bowlStand).length/3.6) else .0
        val rate = if (active) 5.0 else 3.2
        mealZoom += (close-mealZoom)*(1-exp(-dt*rate))
        if (mealZoom < .001) mealZoom = .0
    }

    // Both rendering and hit testing use this pose, including mid-lap throws.
    fun camera(ratio: Double, curl: Double): RoomCamera {
        val lens = RugCamera(ratio, curl)
        val follow = track
        val subject = (position*.23 + dog*.77).rotated(-angle)
        val near = (-subject.d/3.6).coerceIn(.0,1.0)
        val target = Point(subject.x,subject.d.coerceAtLeast(-4.4),.0)*follow
        val eye = Point(subject.x*.48*follow, -lens.distance+max(.0,subject.d)*.56*follow,.0)

        // Follow the puppy smoothly wherever she wanders or pauses in the room.
        val runner = dog.rotated(-angle)
        val lap = if (roaming || stage == Stage.Chase || dog.length > .02) 1-follow else .0
        val wide = smooth(runner.length/3.6)*lap
        val pan = Point(runner.x*.94,runner.d*.86,.0)*lap
        val offset = Point(pan.x, max(.0,pan.d)*.84,.0)
        val worldEye = (eye+offset).rotated(angle+FRONT)
        val height = lens.eye + (1.24+2.33*near)*follow +
            (1.64+2.42*smooth(-runner.d/4.5))*wide
        val focus = lens.focus + follow*(1.37-lens.focus+dogFloor) + wide*(1.80-lens.focus)
        val x = worldEye.x.coerceIn(-6.1,6.1)
        val d = worldEye.d.coerceIn(-6.1,6.1)
        // Ease the raised camera under the lamp before it enters the shade
        // (radius .902 plus the .08 near plane). Keep the normal orbit elsewhere.
        val distance = hypot(x - pendant.x, d - pendant.d)
        val dip = max(.0, height - (pendant.h - .16)) * smooth(2.0 - distance)
        val normal = RoomCamera(
            Point(x, d, height - dip),
            (target+pan).rotated(angle+FRONT).copy(h=focus),
            lens.halfHeight*(1+.04*follow+.13*wide)/lens.distance
        )
        if (mealZoom == .0) return normal
        // A low side view keeps both the dish and the muzzle in the portrait frame.
        val center = (dog + Point(-.39,.0,.92)).rotated(FRONT)
        val side = center + Point(3.02,-5.13,1.56).rotated(FRONT)
        return RoomCamera(normal.eye + (side-normal.eye)*mealZoom,
            normal.target + (center-normal.target)*mealZoom,
            lens.halfHeight*(1+.04*follow+.13*wide*(1-mealZoom))/lens.distance)
    }

    fun hit(x: Float, y: Float, width: Int, height: Int, minimum: Float, curl: Double = .0): Boolean {
        if (flying || held || width <= 0 || height <= 0) return false
        val lens = camera(width.toDouble()/height, curl)
        val p = lens.relative(position)
        val depth = p.d
        if (depth <= .0) return false
        val scale = height / (2 * lens.tanHalfFov * depth)
        val cx = width/2.0 + scale*p.x
        val cy = height/2.0 - scale*p.h
        return hypot(x-cx, y-cy) <= max(scale*R*1.5, minimum.toDouble())
    }

    fun hold(dx: Double, lift: Double) {
        if (flying) return
        if (!held) start = position
        held = true
        val p = start.rotated(-angle)
        position = Point((p.x + dx*2.7).coerceIn(-1.5,1.5), p.d,
            p.h + (lift*2.95).coerceIn(.0,1.72)).rotated(angle)
    }

    fun toss(dx: Double = .0, lift: Double = .0, seconds: Double = .25) {
        if (flying) return
        val length = hypot(dx, lift)
        val tap = length < .035
        val power = if (tap) .74 else (.85*length + .24*length/max(.12, seconds)).coerceIn(.0,1.0)
        val side = if (tap) -.105 else (.37 * dx / length).coerceIn(-.37,.37)
        startHeight = position.h
        launchHeight = if (tap) 1.47 else max(position.h, .66+power*.84)
        val forwardSpeed = 3.1 + 4.55*power
        speed = Point(side*forwardSpeed, forwardSpeed, 3.4 + 2.61*power).rotated(angle)
        age = -.145 * (launchHeight - startHeight)
        held = false
        roaming = false
        hasPlayed = true
        change(Stage.Chase)
    }

    private fun surface(at: Point, margin: Double = .0): Double {
        val p = at.rotated(FRONT)
        val edge = hypot(p.x/1.57,p.d/1.32)
        return if (margin > 0) room.low.h*smooth((edge-1+margin)/(2*margin))
            else if (edge < 1) .0 else room.low.h
    }

    fun ground() = surface(position)

    private fun change(next: Stage) {
        timer = .0
        stage = next
    }

    private fun turn(target: Double, dt: Double): Double {
        val delta = wrap(target-heading)
        val amount = delta.coerceIn(-5.6*dt,5.6*dt)
        heading = wrap(heading+amount)
        return delta-amount
    }

    // Plant alternating diagonal paws. Advance the animation by actual travel,
    // including the steps taken while turning in place.
    private fun runTo(target: Point, facing: Double, dt: Double, topSpeed: Double = 4.18) {
        val isRoaming = !flying && !held
        val avoidBall = if (isRoaming && !(recalling && position.length < .85)) position else null
        val next = path.toward(dog, target, roamingOnly = isRoaming, avoidBall = avoidBall, ballRadius = R)
        val delta = (next - dog).copy(h = .0)
        val error = turn(if (next != target || delta.length > 1.54) delta.angle else facing, dt)
        val desired = min(topSpeed, delta.length * 6.8) * max(.0, cos(error))
        pace += (desired - pace).coerceIn(-18 * dt, 12 * dt)
        if (delta.length > .0001) {
            val candidate = dog + delta * (min(delta.length, pace * dt) / delta.length)
            // Keep the puppy strictly outside solid furniture, walls, and the resting ball when roaming.
            dog = path.resolve(candidate, roamingOnly = isRoaming, avoidBall = avoidBall, ballRadius = R)
        }
    }

    private fun chase(dt: Double) {
        perch = max(.0,perch-dt*3)
        if (age < .32) return
        if (position.h>1.1 && position.d>5.33 && position.x in .77..7.13 && speed.length<1.3 && age>1.12) path=sofaPath
        if (position.h<.65 || (position.d<4.8 && dog.d<4.48)) path=groundPath
        val aim = (position + speed*.17).copy(h=.0)
        val direction = (aim-dog).angle
        val gap = (position-dog).length
        // Track the rebound, leaving room for the muzzle as the ball slows.
        val target = path.stance(aim,dog,REACH)
        if (age < .67) turn(direction,dt) else runTo(target,direction,dt)
        if (age > .85 && speed.length < 1.45 && abs(speed.h)<1.35 &&
            position.h < 3.24 && abs(gap-REACH)<.19 && abs(wrap(direction-heading))<.19) {
            change(Stage.Grasp)
        }
    }

    private fun retrieve(dt: Double) {
        val old = dog
        val oldHeading = heading
        when (stage) {
            Stage.Chase -> chase(dt)
            Stage.Grasp -> {
                // A small hop for a toy that settled up on the furniture.
                perch = max(.0, position.h-couchHeight(dog)-1.25)*smooth(timer/.31)
                val angleToBall = (position-dog).angle
                runTo(path.stance(position,dog,REACH),angleToBall,dt)
                pickupHeight = (position.h-dogFloor).coerceIn(R-.09,1.46)
                dip = smooth(timer/.34)
                val delta = position-mouth
                if (dip == 1.0 && delta.dot(delta)<.0036 && speed.length<.78) {
                    speed = origin
                    release = angle + .4 + .16*sin(heading-angle)
                    change(Stage.Lift)
                } else if (timer > .88) {
                    dip = .0
                    change(Stage.Chase)
                }
            }
            Stage.Lift -> {
                dip = 1-smooth(timer/.28)
                if (timer >= .28) change(Stage.Carry)
            }
            Stage.Carry -> {
                perch *= 1-smooth(timer/.48)
                val home = origin-dog
                runTo(origin,if (home.length>.12) home.angle else release,dt)
                if (dog.length<.014 && abs(wrap(release-heading))<.02) {
                    pickupHeight = .35
                    change(Stage.Offer)
                }
            }
            Stage.Offer -> {
                dip = smooth(timer/.32)
                if (dip == 1.0) {
                    position = mouth
                    speed = forward(heading)*.81
                    change(Stage.Drop)
                }
            }
            Stage.Drop -> {
                dip = 1-smooth(timer/.37)
                if (timer>.21) turn(-FRONT,dt)
                if (timer>.85 && speed.length<.045 && position.h<=ground()+R+.00001 && abs(speed.h)<.08 && abs(wrap(heading+FRONT))<.001) {
                    speed = origin
                    dog = origin
                    heading = -FRONT
                    pace = .0
                    path = groundPath
                    change(Stage.Ready)
                }
            }
            Stage.Ready -> return
        }
        advanceGait(old,oldHeading,dt)
        if (carrying) position = mouth
    }

    private fun advanceGait(old: Point, oldHeading: Double, dt: Double) {
        val distance = (dog-old).length + abs(wrap(heading-oldHeading))*.34
        stride = (stride + distance/1.47)%1
        running += (min(1.0,distance/(dt*1.6))-running)*(1-exp(-21*dt))
    }

    fun step(dt: Double) {
        if ((!flying && !roaming) || dt <= 0) return
        val count = ceil(dt * 180).toInt().coerceAtLeast(1)
        val tick = dt/count
        repeat(count) {
            if (roaming) {
                lap(tick)
                return@repeat
            }
            if (!flying) return
            age += tick
            timer += tick
            if (age < 0) {
                val t = 1 + age / (.145 * (launchHeight-startHeight))
                position = position.copy(h = startHeight + t*t*(launchHeight-startHeight))
                return@repeat
            }
            if (age < tick) position = position.copy(h = launchHeight)
            if (!carrying) {
                spin += speed.length*tick/R
                integrate(tick)
            }
            retrieve(tick)
        }
    }

    private fun bounce(normal: Point, overlap: Double, restitution: Double) {
        if (overlap <= 0) return
        position += normal*overlap
        val incoming = speed.dot(normal)
        if (incoming < 0) speed -= normal*(incoming*(1+restitution))
    }

    private fun contact(delta: Point, radius: Double, restitution: Double) {
        val squared = delta.dot(delta)
        if (squared >= radius*radius || squared < 1e-12) return
        val distance = sqrt(squared)
        bounce(delta*(1/distance), radius-distance, restitution)
        if (delta.h/distance > .75) {
            val drag = if (abs(speed.h)<.34) .988 else .66
            speed = Point(speed.x*drag,speed.d*drag,if (abs(speed.h)<.19) .0 else speed.h)
        }
    }

    private fun integrate(tick: Double) {
        speed -= up*(9.81*tick)
        speed *= exp(-.052*tick)
        position += speed*tick
        bounce(Point(1.0,.0,.0),room.low.x+R-position.x,.68)
        bounce(Point(-1.0,.0,.0),position.x+R-room.high.x,.68)
        bounce(Point(.0,1.0,.0),room.low.d+R-position.d,.68)
        bounce(Point(.0,-1.0,.0),position.d+R-room.high.d,.68)
        bounce(up*(-1.0),position.h+R-room.high.h,.7)
        if (stage == Stage.Chase) {
            val local = (position-dog).rotated(-heading)
            contact((local-Point(.0,-.71,1.60)).rotated(heading),.49+R,.38)
            contact((local-Point(.0,local.d.coerceIn(-.28,.46),.84)).rotated(heading),.53+R,.38)
        }
        for ((label, lo, hi) in furniture) {
            val p = position
            if (p.x < lo.x-R || p.x > hi.x+R || p.d < lo.d-R || p.d > hi.d+R ||
                p.h < lo.h-R || p.h > hi.h+R) continue
            val nearest = Point(p.x.coerceIn(lo.x,hi.x),p.d.coerceIn(lo.d,hi.d),p.h.coerceIn(lo.h,hi.h))
            contact(p-nearest, R, .49)
            // The sloping cushions and corner foliage shed balls into the room.
            if (p.h > hi.h && (p-nearest).dot(p-nearest) < R*R) {
                when (label) {
                    "Sofa back", "Cushion", "Pillow" -> speed -= Point(.0,3.2*tick,.0)
                    "Corner tree" -> speed += Point(.0,3.2*tick,.0)
                }
            }
        }
        val floor = ground()
        val overlap = floor+R-position.h
        if (overlap > 0) {
            val rolling = abs(speed.h) < .52
            bounce(up,overlap,if (rolling) .0 else if (floor == .0) .48 else .69)
            val drag = if (rolling) exp(-2.12*tick) else .66
            speed = Point(speed.x*drag,speed.d*drag,speed.h)
        }
    }
}

internal data class PhoneProjection(val x: Float, val y: Float, val width: Float, val height: Float)

// Camera vectors use the same horizontal plane and vertical axis as room.csv.
internal data class RoomCamera(val eye: Point, val target: Point, val tanHalfFov: Double) {
    // The touch target and ringing artwork follow the same orbit and chase camera.
    fun projectPhone(phone: Bounds, width: Int, height: Int): PhoneProjection? {
        if (width <= 0 || height <= 0 || eye.rotated(-Fetch.FRONT).x <= phone.high.x) return null
        val center = (phone.low + phone.high) * .5
        val p = relative(center)
        if (p.d <= .08) return null
        val scale = height / (2 * tanHalfFov * p.d)
        return PhoneProjection((width * .5 + p.x * scale).toFloat(), (height * .5 - p.h * scale).toFloat(),
            ((phone.high.d - phone.low.d) * scale).toFloat(), ((phone.high.h - phone.low.h) * scale).toFloat())
    }

    fun hitsPhone(phone: Bounds, x: Float, y: Float, width: Int, height: Int, padding: Float): Boolean {
        val p = projectPhone(phone, width, height) ?: return false
        return abs(x - p.x) <= max(padding, p.width * .55f) &&
            abs(y - p.y) <= max(padding, p.height * .58f)
    }

    fun relative(point: Point) = relativeWorld(point.rotated(Fetch.FRONT))

    fun relativeWorld(world: Point): Point {
        val sight = target-eye
        val yaw = atan2(-sight.x,sight.d)
        val tilt = atan2(-sight.h,sight.length)
        val p = (world-eye).rotated(-yaw)
        return Point(p.x, p.d*cos(tilt)-p.h*sin(tilt), p.h*cos(tilt)+p.d*sin(tilt))
    }

    fun toWorld(cam: Point): Point {
        val sight = target-eye
        val yaw = atan2(-sight.x,sight.d)
        val tilt = atan2(-sight.h,sight.length)
        val d = cam.d*cos(tilt) + cam.h*sin(tilt)
        val h = cam.h*cos(tilt) - cam.d*sin(tilt)
        return Point(cam.x, d, h).rotated(yaw) + eye
    }

    /** Intersect a screen tap ray with a horizontal floor plane in world coordinates. */
    fun floorPoint(x: Float, y: Float, width: Int, height: Int, floorHeight: Double): Point? {
        if (width <= 0 || height <= 0) return null
        val focal = height / (2.0 * tanHalfFov)
        val rayEnd = toWorld(Point((x - width * .5) / focal, 1.0, -(y - height * .5) / focal))
        val dir = rayEnd - eye
        if (dir.h >= -1e-4) return null
        val t = (floorHeight - eye.h) / dir.h
        if (t <= .0 || t > 30.0) return null
        return eye + dir * t
    }
}
