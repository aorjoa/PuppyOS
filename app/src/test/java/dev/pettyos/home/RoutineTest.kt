package dev.pettyos.home

import java.io.File
import kotlin.math.PI
import kotlin.random.Random
import org.junit.Assert.*
import org.junit.Test

class RoutineTest {
    private val shapes = File("src/main/assets/room.csv").readLines().map(Bounds::parse)

    @Test fun idlePuppyVariesActionsAndWakesFromShortNaps() {
        val routine = Routine(Random(31))
        val seen = mutableSetOf<String>()
        var barks = 0
        var napStart = 0
        var woke = false
        repeat(4000) { tenth ->
            val resting = routine.resting
            val action = routine.next(.1, !resting)
            if (action != null) seen += action
            if (action == "Bark") barks++
            if (action == "Sleep") napStart = tenth
            if (resting && !routine.resting) {
                assertEquals("Stretch", action)
                assertTrue(tenth-napStart in 250..471)
                woke = true
            }
        }
        assertTrue(woke)
        assertTrue(barks in 1..5)
        assertTrue(seen.containsAll(listOf("Bark","Shake","Sniff","Run","Bow","Stretch","Sleep")))
    }

    @Test fun playAndCareTakePriority() {
        val routine = Routine(Random(8))
        repeat(300) { assertNull(routine.next(.1,false)) }
        assertEquals("Bow",routine.next(7.0,true))
        assertEquals("Sleep",routine.next(200.0,true))
        routine.interrupt()
        assertFalse(routine.resting)
        assertNull(routine.next(2.0,true))
    }

    @Test fun runsStartOnlyAfterQuietTimeAndHaveBreaks() {
        repeat(32) { seed ->
            val routine = Routine(Random(seed))
            repeat(80) { assertNull(routine.next(.1, false)) }
            fun ticksUntilRun() = (1..350).first { routine.next(.1, true) == "Run" }
            assertTrue(ticksUntilRun() in 70..101)
            assertTrue(ticksUntilRun() in 200..341)
            routine.interrupt()
            assertTrue(ticksUntilRun() in 80..131)
        }
    }

    @Test fun lapsAvoidFurnitureAndLeaveBallAlone() {
        val game = Fetch(shapes)
        val solids = shapes.drop(1).filter { it.low.h < 1.65 }
        for (i in 0..15) for (direction in listOf(-1.0,1.0)) {
            game.view(PI*i/8)
            val ball = game.position
            game.roam(direction,if (i%2 == 0) 1.0 else .89)
            val positions = List(350) {
                game.step(.04)
                val p = game.dog
                val gap = (ball-p).copy(h=.0)
                assertTrue("ran over ball at $p",gap.dot(gap) > .7*.7)
                assertFalse(solids.any {
                    p.x in it.low.x-1.4..it.high.x+1.4 && p.d in it.low.d-1.4..it.high.d+1.4
                })
                val camera = game.camera(.45,.0)
                val centre = camera.relative(p.copy(h=1.0))
                val half = centre.d * camera.tanHalfFov
                assertTrue(centre.x in -half*.3..half*.3 && centre.h in -half*.6..half*.6)
                p
            }
            assertTrue(positions.minOf { it.x } < -3.7 && positions.maxOf { it.x } > 3.7)
            assertTrue(positions.minOf { it.d } < -3.8 && positions.maxOf { it.d } > 3.1)
            assertFalse(game.roaming)
            assertEquals(Point(.0,.0,.0),game.dog)
            assertEquals(ball,game.position)
        }
    }

    @Test fun recallBringsTheDogBackEarlyFromAnySide() {
        for (frame in 10..180 step 10) {
            val game = Fetch(shapes)
            game.roam(-1.0,1.0)
            repeat(frame) { game.step(.04) }
            game.recall()
            repeat(80) { game.step(.04) }
            assertFalse(game.roaming)
            assertEquals(Point(.0,.0,.0), game.dog)
        }
    }

    @Test fun throwInterruptsRoamingAndFetchCompletes() {
        for (frame in listOf(28,64,105,142,170)) {
            val game = Fetch(shapes)
            game.roam(1.0,.96)
            repeat(frame) { game.step(.04) }
            val before = game.dog
            val camera = game.camera(.45,.0)
            game.toss()
            assertFalse(game.roaming)
            assertTrue(game.flying)
            assertEquals(before,game.dog)
            assertEquals(camera,game.camera(.45,.0))
            repeat(380) { game.step(.04) }
            assertEquals(Stage.Ready,game.stage)
        }
    }
}
