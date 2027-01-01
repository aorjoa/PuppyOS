package dev.puppyos.home

import java.io.File
import kotlin.math.PI
import kotlin.random.Random
import org.junit.Assert.*
import org.junit.Test

class RoutineTest {
    private val shapes = File("src/main/assets/room.csv").readLines().map(Bounds::parse)

    @Test fun lockPortraitMatchesTheRestingSceneAfterFetch() {
        val game = Fetch(shapes)
        val portrait = game.camera(.45, 1.0)
        val restingBall = game.position
        game.view(.45)
        game.toss()
        repeat(380) { game.step(.04) }
        assertFalse(game.flying)
        game.resetToRug()
        game.view(.0)
        assertEquals(portrait, game.camera(.45, 1.0))
        assertEquals(restingBall, game.position)
        assertEquals(.0, game.spin, .0)

        // Keep the entire ball in the portrait as the lens pulls back.
        for (step in 0..50) {
            val lens = game.camera(.45, step / 50.0)
            val p = lens.relative(game.position)
            val halfHeight = p.d * lens.tanHalfFov
            assertTrue(kotlin.math.abs(p.x) + Fetch.R < halfHeight * .45)
            assertTrue(kotlin.math.abs(p.h) + Fetch.R < halfHeight)
        }
    }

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

    @Test fun freeRoamingAvoidsFurnitureKeepsDogFramedAndLeavesBallAlone() {
        val game = Fetch(shapes)
        val solids = shapes.drop(1).filter { it.low.h < 1.65 && it.label != "Sill" }
        val rng = Random(42)
        val visited = mutableListOf<Point>()
        for (i in 0..15) {
            game.view(PI*i/8)
            val ball = game.position
            game.roam(rng)
            var steps = 0
            while (game.roaming && steps < 900) {
                game.step(.04)
                steps++
                val p = game.dog
                visited += p
                assertFalse("hit furniture at $p", solids.any {
                    p.x in it.low.x..it.high.x && p.d in it.low.d..it.high.d
                })
                val camera = game.camera(.45,.0)
                val centre = camera.relative(p.copy(h=1.0))
                val half = centre.d * camera.tanHalfFov
                assertTrue(centre.x in -half*.4..half*.4 && centre.h in -half*.6..half*.6)
            }
            assertFalse(game.roaming)
            assertEquals(ball,game.position)
        }
        assertTrue(visited.minOf { it.x } < -3.0 && visited.maxOf { it.x } > 3.0)
        assertTrue(visited.minOf { it.d } < -3.0 && visited.maxOf { it.d } > 3.0)
    }

    @Test fun recallBringsTheDogBackEarlyFromAnySide() {
        val rng = Random(19)
        for (frame in 10..180 step 10) {
            val game = Fetch(shapes)
            game.roam(rng)
            repeat(frame) { game.step(.04) }
            game.recall()
            repeat(220) { game.step(.04) }
            assertFalse(game.roaming)
            assertEquals(Point(.0,.0,.0), game.dog)
        }
    }

    @Test fun throwInterruptsRoamingAndFetchCompletes() {
        val rng = Random(99)
        for (frame in listOf(28,64,105,142,170)) {
            val game = Fetch(shapes)
            game.roam(rng)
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
