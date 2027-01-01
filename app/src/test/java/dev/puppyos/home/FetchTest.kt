package dev.puppyos.home

import java.io.File
import kotlin.math.PI
import kotlin.math.hypot
import org.junit.Assert.*
import org.junit.Test

class FetchTest {
    private val shapes = File("src/main/assets/room.csv").readLines().map(Bounds::parse)
    private val bounds = shapes.first()
    private val ball = Fetch(shapes)

    @Test fun thirdBiteEmptiesTheBowlUntilTheNextMeal() {
        assertEquals(1f, kibbleRemaining(.8), 0f)
        assertEquals(2f/3, kibbleRemaining(1.1), .001f)
        assertEquals(1f/3, kibbleRemaining(1.6), .001f)
        assertTrue(kibbleRemaining(2.0) > 0f)
        assertEquals(0f, kibbleRemaining(2.1), 0f)
        assertEquals(0f, kibbleRemaining(3.0), 0f)
        assertEquals(1f, kibbleRemaining(.0), 0f)
    }

    @Test fun feedingStopsWithTheMuzzleOverTheDishFromDifferentPartsOfTheRoom() {
        val bowl = shapes.single { it.label == "Food bowl" }
        val center = (bowl.low + bowl.high)*.5
        for (start in listOf(null, Point(-6.5,6.6,.0), Point(4.0,-3.0,.0), Point(-4.0,-5.0,.0))) {
            if (start != null) {
                assertTrue(ball.walkTo(start))
                repeat(300) { ball.step(.04) }
                assertFalse(ball.roaming)
            }
            ball.approachBowl()
            repeat(250) {
                ball.step(.04)
                ball.frameBowl(true, .04)
            }
            assertFalse("Stuck at ${ball.dog} approaching from $start", ball.roaming)
            assertTrue(ball.atBowl)
            val jaw = ball.dog + Point(.0, -1.36, .0).rotated(ball.heading)
            assertEquals(center.x, jaw.x, 1e-5)
            assertEquals(center.d, jaw.d, 1e-5)
            val camera = ball.camera(.45, .0)
            val dish = camera.relative(center)
            val scale = 1000 / (camera.tanHalfFov * dish.d)
            val x = (450 + dish.x*scale).toFloat()
            val y = (1000 - dish.h*scale).toFloat()
            assertTrue(x in 0f..900f && y in 0f..2000f)
            assertTrue(ball.hitBowl(x, y, 900, 2000, .0))
            assertFalse(ball.hitBowl(450f, 220f, 900, 2000, .0))
            ball.approachBowl()
            assertFalse(ball.roaming)
            ball.finishMeal()
            repeat(30) { ball.step(.04) }
            assertFalse(ball.roaming)
            assertEquals(-Fetch.FRONT, ball.heading, .001)
            ball.recall()
            repeat(250) { ball.step(.04) }
            assertFalse(ball.roaming)
            assertEquals(Point(.0,.0,.0), ball.dog)
        }
    }

    @Test fun orbitStaysBelowTheReadingLampAsThePuppyCurlsUp() {
        // Fixture dimensions in art/room.py, before the room's FRONT rotation.
        for (degrees in -180 until 180) {
            ball.view(Math.toRadians(degrees.toDouble()))
            for (curl in listOf(.0, .5, .95, 1.0)) {
                val eye = ball.camera(.45, curl).eye.rotated(-Fetch.FRONT)
                val distance = hypot(eye.x + 1.57, eye.d - 6.22)
                if (distance <= .902 + .08) {
                    assertTrue("Camera intersects pendant at $degrees°, curl=$curl", eye.h < 5.04 - .08)
                }
                if (distance >= 2.0 || curl == .0) {
                    assertEquals(RugCamera(.45, curl).eye, eye.h, 1e-6)
                }
            }
        }
    }

    @Test fun pickupIsScreenRelativeAcrossOrbits() {
        for (angle in listOf(.0, PI/2, -PI, 1.54)) {
            ball.view(angle)
            assertTrue(ball.hit(742f, 1638f, 900, 2000, 60f))
            assertFalse(ball.hit(450f, 1350f, 900, 2000, 60f))
            assertEquals(.91, ball.position.rotated(-angle).x, 1e-6)
        }
    }

    @Test fun pickupFollowsTheCameraAsThePuppyCurlsUp() {
        for (angle in listOf(.0, PI/2, -PI)) {
            ball.view(angle)
            assertTrue(ball.hit(742f, 1658f, 900, 2000, 60f, .5))
            assertTrue(ball.hit(746f, 1660f, 900, 2000, 60f, 1.0))
            assertTrue(ball.hit(746f, 1745f, 900, 2000, 60f, 1.0))
            assertFalse(ball.hit(746f, 1745f, 900, 2000, 60f, .0))
        }
    }

    @Test fun floorAndBackWallReverseTravel() {
        val empty = Fetch(listOf(bounds))
        empty.hold(.0, .8)
        empty.toss(.0, .8, .23)
        var peak = .0
        var far = .0
        var low = 5.0
        repeat(120) {
            empty.step(1.0/60)
            val p = empty.position
            peak = maxOf(peak, p.h)
            far = maxOf(far, p.d)
            low = minOf(low, p.h)
        }
        assertTrue(peak > 3.4)
        assertEquals(bounds.high.d-Fetch.R, far, .06)
        assertEquals(bounds.low.h+Fetch.R, low, .05)
        assertTrue(empty.position.d < far-1)
        assertTrue(empty.position.h > low+.35)
    }

    @Test fun screenDeflectsTheBallBackIntoTheRoom() {
        val tv = shapes.single { it.label == "TV" }
        ball.view(-2.74)
        ball.hold(.0, .8)
        ball.toss(.0, .8, .22)
        var closest = ball.position
        repeat(120) {
            ball.step(1.0/60)
            if (ball.position.d < closest.d) closest = ball.position
        }
        assertTrue(closest.x in tv.low.x..tv.high.x && closest.h in tv.low.h..tv.high.h)
        assertEquals(tv.high.d + Fetch.R, closest.d, .045)
        assertTrue(ball.position.d > closest.d + .4)
    }

    @Test fun sofaInterceptsBeforeTheWall() {
        val sofa = shapes.first { it.label == "Cushion" }
        ball.hold(.085,.8)
        ball.toss(.085,.8,.22)
        var far = .0
        var closest = Double.MAX_VALUE
        repeat(115) {
            ball.step(1.0/60)
            val p = ball.position
            val delta = p - Point(p.x.coerceIn(sofa.low.x,sofa.high.x),
                p.d.coerceIn(sofa.low.d,sofa.high.d),p.h.coerceIn(sofa.low.h,sofa.high.h))
            closest = minOf(closest,kotlin.math.sqrt(delta.dot(delta)))
            far = maxOf(far, p.d)
        }
        assertTrue(far > 5.0)
        assertEquals(Fetch.R,closest,.012)
        assertTrue(far < sofa.low.d)
        assertTrue(ball.position.d < far-.5)
    }

    @Test fun tongueIsFreeAgainAfterEachFetch() {
        repeat(3) {
            ball.toss()
            assertFalse(ball.gripping)
            var carried = false
            var released = false
            repeat(600) {
                ball.step(1.0/60)
                if (ball.carrying) {
                    carried = true
                    assertTrue(ball.gripping)
                }
                if (ball.stage == Stage.Drop && ball.dip == 0.0) {
                    released = true
                    assertFalse(ball.gripping)
                }
            }
            assertTrue(carried && released)
            assertEquals(Stage.Ready, ball.stage)
            assertFalse(ball.gripping)
        }
    }

    @Test fun onlyMouthContactStartsReturn() {
        val start = ball.position
        ball.toss()
        assertFalse(ball.hit(742f,1638f,900,2000,60f))
        var contact = false
        var ran = false
        var offered = false
        repeat(600) {
            val previous = ball.position
            ball.step(1.0/60)
            if (ball.dog.d>1.5) ran = true
            if (ball.carrying) {
                if (!contact) {
                    val gap = previous-ball.mouth
                    assertTrue(gap.dot(gap)<.012)
                }
                assertEquals(ball.mouth,ball.position)
                contact = true
            }
            if (ball.stage==Stage.Drop) offered = true
        }
        assertTrue(ran && contact && offered)
        assertFalse(ball.held || ball.flying)
        assertNotEquals(start,ball.position)
        val end = ball.position
        ball.view(PI/2)
        assertEquals(end,ball.position)
        assertEquals(Fetch.R+ball.ground(),end.h,.001)
    }

    @Test fun throwsFromSixteenCameraDirections() {
        val problems = mutableListOf<String>()
        for (i in 0..15) for (dx in listOf(-.58,-.18,.0,.1)) for (lift in listOf(.18,.5,.87)) {
            val b=Fetch(shapes)
            b.view(i*PI/8)
            b.hold(dx,lift)
            b.toss(dx,lift,.4)
            var carried=false

            repeat(300) {
                b.step(.04)
                if(b.carrying) carried=true
                // The room is square, so test the corner coordinates independently.
                assertTrue(b.dog.x in bounds.low.x+.5..bounds.high.x-.5)
                assertTrue(b.dog.d in bounds.low.d+.5..bounds.high.d-.5)
                assertTrue(b.position.h >= b.ground()+Fetch.R-.001)
            }
            if(b.flying || !carried) problems.add("angle=$i dx=$dx lift=$lift ${b.stage} ${b.position} ${b.dog}")
        }
        assertTrue(problems.joinToString("\n"), problems.isEmpty())
    }

    @Test fun repeatedThrowsFromTheDroppedBall() {
        repeat(5) {
            val from = ball.position
            ball.hold(.0,.0)
            assertEquals(from,ball.position)
            ball.hold(-.28,.48)
            ball.cancel()
            assertEquals(from,ball.position)
            ball.toss()
            var offered = false
            repeat(300) {
                ball.step(.04)
                if (ball.stage==Stage.Offer) offered = true
            }
            assertTrue(offered)
            assertEquals(Stage.Ready,ball.stage)
        }
    }

    @Test fun swipeDirectionAndSpeedChangeThePath() {
        fun path(dx: Double, duration: Double): Point {
            val ball = Fetch(shapes)
            ball.hold(dx,.53)
            ball.toss(dx,.53,duration)
            repeat(11) { ball.step(.05) }
            return ball.position
        }
        val left = path(-.2,.24)
        val right = path(.2,.24)
        assertTrue(left.x < right.x)
        assertTrue(left.d > path(-.2,1.5).d)
    }
}
