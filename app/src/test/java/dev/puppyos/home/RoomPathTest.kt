package dev.puppyos.home

import java.io.File
import kotlin.math.PI
import kotlin.random.Random
import org.junit.Assert.*
import org.junit.Test

class RoomPathTest {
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
}
