package dev.puppyos.home

import java.io.File
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random
import org.junit.Assert.*
import org.junit.Test

class RoomPathTest {
    @Test fun pawPointsAlongTheWalkEvenWhenTheCameraTurns() {
        val dog = Point(1.2, -.7, 0.0)
        for (target in listOf(Point(-2.0, .5, .0), Point(2.0, -1.0, -.085), Point(1.2, 2.0, .0))) {
            val direction = (target - dog).rotated(Fetch.FRONT)
            for (yaw in listOf(Fetch.FRONT, .0, PI / 2, -PI)) {
                for (stretch in listOf(1.0, 1.85)) {
                    val turn = Math.toRadians(pawTurnDegrees(direction, yaw, stretch).toDouble())
                    // Apply the same rotation, depth scale and camera yaw as the floor quad.
                    val toes = Point(-sin(turn), cos(turn) * stretch, .0).rotated(yaw)
                    assertEquals(.0, toes.x * direction.d - toes.d * direction.x, 1e-5)
                    assertTrue(toes.dot(direction) > .0)
                }
            }
        }
    }

    @Test fun phoneEffectTracksTheReceiverAsTheCameraTurnsAndRises() {
        val shapes = File("src/main/assets/room.csv").readLines().map(Bounds::parse)
        val phone = shapes.single { it.label == "Phone" }
        val game = Fetch(shapes)
        game.view(PI / 2)
        for ((w, h) in listOf(900 to 2000, 2000 to 900)) {
            val ratio = w.toDouble() / h
            val camera = game.camera(ratio, .0)
            val standing = requireNotNull(camera.projectPhone(phone, w, h))
            assertTrue(standing.width in 120f..260f)
            assertTrue(standing.x > w / 2 && standing.x + standing.width < w)
            assertTrue(standing.y - standing.height > 0)
            val raised = requireNotNull(game.camera(ratio, 1.0).projectPhone(phone, w, h))
            assertNotEquals(standing.y, raised.y)
            assertEquals(standing.width * 2, camera.projectPhone(phone, w*2, h*2)!!.width, .01f)
            assertNull(camera.projectPhone(phone, 0, 0))
            assertNull(camera.copy(target = camera.eye * 2.0).projectPhone(phone, w, h))
        }
    }

    @Test fun phoneIsOnTheRightOfTheVasesAndHitTestingFollowsTheCamera() {
        val shapes = File("src/main/assets/room.csv").readLines().map(Bounds::parse)
        val phone = shapes.single { it.label == "Phone" }
        val table = shapes.single { it.label == "Sideboard" && it.high.x < 0 }
        assertTrue(phone.low.d > 0 && phone.high.d < table.high.d)
        assertTrue(phone.low.x >= table.low.x && phone.high.x <= table.high.x + .04)
        val game = Fetch(shapes)
        for ((width,height) in listOf(900 to 2000, 2000 to 900)) {
            val ratio=width.toDouble()/height
            game.view(PI/2)
            val camera=game.camera(ratio,.0)
            val p=camera.relative((phone.low+phone.high)*.5)
            val scale=height/(2*camera.tanHalfFov*p.d)
            val x=(width/2+p.x*scale).toFloat()
            val y=(height/2-p.h*scale).toFloat()
            assertTrue(x > width/2 && x < width && y > 0 && y < height/2)
            assertTrue(camera.hitsPhone(phone,x,y,width,height,60f))
            assertFalse(camera.hitsPhone(phone,width-x,y,width,height,60f))
            game.view(.0)
            assertFalse(game.camera(ratio,.0).hitsPhone(phone,x,y,width,height,60f))
        }
    }

    @Test fun televisionFacesSofaWithBooksOnViewersRight() {
        val shapes = File("src/main/assets/room.csv").readLines().map(Bounds::parse)
        fun Bounds.centerX() = (low.x + high.x) / 2
        val sofa = shapes.single { it.label == "Sofa base" }
        val tv = shapes.single { it.label == "TV" }
        val cabinet = shapes.single { it.label == "Media console" }
        assertEquals(sofa.centerX(), tv.centerX(), .01)
        assertEquals(cabinet.centerX(), tv.centerX(), .01)
        assertTrue(tv.high.d < 0 && sofa.low.d > 0)
        assertTrue(tv.low.h > cabinet.high.h)
        val shelving = shapes.filter { it.label == "Shelf" || it.label == "Upright" }
        assertTrue(shelving.maxOf { it.high.x } < cabinet.low.x)
        assertTrue(shelving.minOf { it.low.x } > shapes.first().low.x)
    }

    @Test fun canFetchRepeatedlyAroundTheFurniture() {
        val shapes = File("src/main/assets/room.csv").readLines().map(Bounds::parse)
        val random = Random(124)
        val game = Fetch(shapes)
        val obstacles = shapes.filter { it.label in setOf("Planter","Corner tree","Sideboard","Stool","Shelf","Media console") }
        repeat(800) { trial ->
            game.view(random.nextDouble(-PI,PI))
            val dx = random.nextDouble(-.7,.24)
            val lift = random.nextDouble(.03,1.0)
            game.hold(dx,lift)
            game.toss(dx,lift,random.nextDouble(.1,.6))
            var carried = false
            for (frame in 1..550) {
                game.step(.04)
                if (game.carrying) carried = true
                if (!game.flying) break
                assertFalse(obstacles.any {
                    game.dog.x in it.low.x..it.high.x && game.dog.d in it.low.d..it.high.d
                })
            }
            assertTrue("Trial $trial, ${game.stage} at ${game.position}", carried && !game.flying)
        }
    }

    @Test fun freeRoamExploresAllQuadrantsWithoutHittingFurniture() {
        val shapes = File("src/main/assets/room.csv").readLines().map(Bounds::parse)
        val obstacles = shapes.filter { it.label in setOf("Planter","Corner tree","Sideboard","Stool","Shelf","Media console","Sofa base") }
        val game = Fetch(shapes)
        val random = Random(77)
        val quadrants = mutableSetOf<Pair<Boolean, Boolean>>()
        repeat(40) { trial ->
            game.roam(random)
            assertTrue("Trial $trial failed to start roaming", game.roaming)
            var steps = 0
            while (game.roaming && steps < 900) {
                game.step(.04)
                steps++
                quadrants.add((game.dog.x >= 0) to (game.dog.d >= 0))
                assertFalse("Trial $trial entered furniture at ${game.dog}", obstacles.any {
                    game.dog.x in it.low.x..it.high.x && game.dog.d in it.low.d..it.high.d
                })
            }
            assertFalse("Trial $trial did not finish roaming", game.roaming)
        }
        // Free wandering should reach all four quadrants of the room, not a fixed loop.
        assertEquals(4, quadrants.size)

        // Floor tap-to-walk moves the puppy toward a tapped floor spot, and recall brings her back to the rug.
        assertTrue(game.walkTo(Point(-2.5, 2.2, .0)))
        repeat(400) { if (game.roaming) game.step(.04) }
        assertFalse(game.roaming)
        assertTrue(kotlin.math.hypot(game.dog.x - (-2.5), game.dog.d - 2.2) < .5)

        game.recall()
        repeat(400) { if (game.roaming) game.step(.04) }
        assertFalse(game.roaming)
        assertTrue(kotlin.math.hypot(game.dog.x, game.dog.d) < .05)
    }

    @Test fun tappingFloorRaycastsIntoWalkableRoomAndMovesPuppy() {
        val shapes = File("src/main/assets/room.csv").readLines().map(Bounds::parse)
        val game = Fetch(shapes)
        // Upper sky/ceiling tap should not trigger a floor walk.
        assertFalse(game.walkToScreen(450f, 150f, 900, 2000))
        // Tapping open wood floor to the left of the rug sends the puppy walking there.
        assertTrue(game.walkToScreen(180f, 1280f, 900, 2000))
        assertTrue(game.roaming)
        val start = game.dog
        repeat(150) { if (game.roaming) game.step(.04) }
        assertTrue(kotlin.math.hypot(game.dog.x - start.x, game.dog.d - start.d) > 1.0)
    }

    @Test fun solidBodyNeverPassesThroughFurnitureWallsOrRestingBall() {
        val shapes = File("src/main/assets/room.csv").readLines().map(Bounds::parse)
        val room = shapes.first()
        val solids = shapes.drop(1).filter { it.low.h < 1.65 && it.label != "Sill" }
        fun distToBox(p: Point, b: Bounds): Double {
            val cx = p.x.coerceIn(b.low.x, b.high.x)
            val cd = p.d.coerceIn(b.low.d, b.high.d)
            return kotlin.math.hypot(p.x - cx, p.d - cd)
        }
        fun assertSolidClearance(game: Fetch, context: String) {
            val p = game.dog
            val wallMin = minOf(p.x - room.low.x, room.high.x - p.x, p.d - room.low.d, room.high.d - p.d)
            assertTrue("$context too close to wall ($wallMin) at $p", wallMin >= RoomPath.ROAM_BODY_RADIUS - .01)
            for (b in solids) {
                val d = distToBox(p, b)
                assertTrue("$context clipped ${b.label} (dist=$d) at $p", d >= RoomPath.ROAM_BODY_RADIUS - .01)
            }
            val ballDist = kotlin.math.hypot(p.x - game.position.x, p.d - game.position.d)
            assertTrue(
                "$context passed through resting ball (dist=$ballDist) at $p vs ${game.position}",
                ballDist >= RoomPath.ROAM_BODY_RADIUS + Fetch.R - .01
            )
        }

        val game = Fetch(shapes)
        val random = Random(99)
        // 1. Free-roam stress check across 60 multi-stop wanders.
        repeat(60) { trial ->
            game.roam(random)
            var steps = 0
            while (game.roaming && steps < 900) {
                game.step(.04)
                steps++
                assertSolidClearance(game, "Roam trial $trial step $steps")
            }
            assertFalse("Roam trial $trial stalled", game.roaming)
        }

        // 2. Directly commanding walkTo() into the center of every solid object & the ball.
        val targets = solids.map { Point((it.low.x + it.high.x) / 2, (it.low.d + it.high.d) / 2, .0) } +
            listOf(game.position, Point(-7.9, 7.9, .0), Point(7.9, -7.9, .0))
        for ((idx, t) in targets.withIndex()) {
            if (!game.walkTo(t)) continue
            var steps = 0
            while (game.roaming && steps < 500) {
                game.step(.04)
                steps++
                assertSolidClearance(game, "walkTo target#$idx ($t) step $steps")
            }
            assertFalse("walkTo target#$idx stalled", game.roaming)
        }
    }
}
