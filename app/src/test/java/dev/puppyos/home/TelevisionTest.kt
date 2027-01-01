package dev.puppyos.home

import java.io.File
import kotlin.math.PI
import org.junit.Assert.*
import org.junit.Test

class TelevisionTest {
    private val room = File("src/main/assets/room.csv").readLines().map(Bounds::parse)
    private val tv = Television(room.single { it.label == "TV" })

    @Test fun picksGlassFromEitherSideButNotWallOrBackOfScreen() {
        val ball = Fetch(room)
        assertFalse(tv.hit(ball.camera(.45, .0), 450f, 1000f, 900, 2000))
        for (angle in listOf(-2.45, -2.8, PI)) {
            ball.view(angle)
            val camera = ball.camera(1.6, .0)
            fun hits(point: Point): Boolean {
                val p = camera.relative(point)
                val scale = 500 / (camera.tanHalfFov * p.d)
                return tv.hit(camera, (800 + p.x*scale).toFloat(), (500 - p.h*scale).toFloat(), 1600, 1000)
            }
            assertTrue(hits(Point(3.91, -7.26, 3.18)))
            assertTrue(hits(Point(6.6, -7.26, 4.7)))
            assertFalse(hits(Point(2.0, -7.26, 1.3)))
            assertFalse(hits(Point(.94, -7.26, 3.18)))
        }
    }

    @Test fun playerMatchesProjectedGlassInPortraitAndLandscape() {
        for (ratio in listOf(.45, .75, 1.0, 2.22)) {
            val camera = Fetch(room).camera(ratio, .0)
            assertEquals(camera, tv.camera(camera, ratio, .0))
            val lens = tv.camera(camera, ratio, 1.0)
            val fraction = Television.widthFraction(ratio)
            for (i in listOf(-1, 1)) for (j in listOf(-1, 1)) {
                val p = lens.relative(Point(3.91 - i*2.72, -7.26, 3.18 + j*1.53))
                assertEquals(i*fraction, p.x/(p.d*lens.tanHalfFov*ratio), 1e-6)
                assertEquals(j*fraction*ratio/Television.ASPECT, p.h/(p.d*lens.tanHalfFov), 1e-6)
            }
        }
    }

    @Test fun detectsLoginAndAuthActivitiesForAutoFullscreen() {
        assertTrue(TvLoginDetector.isLoginComponent(
            "com.google.android.gms",
            "com.google.android.gms.auth.uiflows.minutemaid.MinuteMaidActivity"
        ))
        assertTrue(TvLoginDetector.isLoginComponent(
            "com.google.android.gms",
            "com.google.android.gms.auth.uiflows.addaccount.AccountIntroActivity"
        ))
        assertTrue(TvLoginDetector.isLoginComponent(
            "com.google.android.gms",
            "com.google.android.gms.common.account.AccountPickerActivity"
        ))
        assertTrue(TvLoginDetector.isLoginComponent(
            "com.android.vending",
            "com.google.android.finsky.activities.MainActivity"
        ))
        assertTrue(TvLoginDetector.isLoginComponent(
            "com.google.android.youtube",
            "com.google.android.apps.youtube.app.application.upgrade.NewVersionAvailableActivity"
        ))
        assertTrue(TvLoginDetector.isLoginComponent(
            "com.google.android.youtube",
            "com.google.android.libraries.accountlinking.activity.AccountLinkingActivity"
        ))
        assertFalse(TvLoginDetector.isLoginComponent(
            "com.google.android.youtube",
            "com.google.android.apps.youtube.app.watchwhile.MainActivity"
        ))
        assertFalse(TvLoginDetector.isLoginComponent(
            "com.android.deskclock",
            "com.android.deskclock.DeskClock"
        ))
        assertTrue(TvLoginDetector.isLoginUrl("https://accounts.google.com/v3/signin"))
        assertFalse(TvLoginDetector.isLoginUrl("https://m.youtube.com/watch?v=jNQXAC9IVRw"))
    }

    @Test fun wallSwitchHitsPlateOnCreamWallAndTogglesAllLights() {
        val sw = WallSwitch(room.single { it.label == "Switch" })
        val ball = Fetch(room)
        // Looking at the opposite +x wall should never hit the switch behind the camera.
        ball.view(-1.95)
        assertFalse(sw.hit(ball.camera(.45, .0), 450f, 1000f, 900, 2000))
        // Looking toward the -x wall between bookcase and sideboard hits the switch plate.
        ball.view(2.05)
        val camera = ball.camera(.45, .0)
        fun hits(point: Point): Boolean {
            val p = camera.relative(point)
            val scale = 1000 / (camera.tanHalfFov * p.d)
            return sw.hit(camera, (450 + p.x * scale).toFloat(), (1000 - p.h * scale).toFloat(), 900, 2000)
        }
        assertTrue(hits(Point(-7.84, -4.65, 3.62)))
        assertFalse(hits(Point(-7.84, -1.43, 4.84)))

        val initial = RoomAtmosphere()
        assertTrue(initial.allLightsOn)
        val off = initial.toggleAllLights()
        assertFalse(off.anyLightOn)
        val onAgain = off.toggleAllLights()
        assertTrue(onAgain.allLightsOn)
    }

    @Test fun wallDisplayHitsAboveTvAndCategoriesWork() {
        val wd = WallDisplayHit(room.single { it.label == "WallDisplay" })
        val ball = Fetch(room)
        assertFalse(wd.hit(ball.camera(.45, .0), 450f, 1000f, 900, 2000))
        ball.view(-2.8)
        val camera = ball.camera(1.6, .0)
        fun hits(point: Point): Boolean {
            val p = camera.relative(point)
            val scale = 500 / (camera.tanHalfFov * p.d)
            return wd.hit(camera, (800 + p.x * scale).toFloat(), (500 - p.h * scale).toFloat(), 1600, 1000)
        }
        assertTrue(hits(Point(3.91, -7.84, 6.18))) // Clock center
        assertTrue(hits(Point(5.65, -7.84, 6.18))) // AQI left
        assertTrue(hits(Point(2.17, -7.84, 6.18))) // Weather right
        assertFalse(hits(Point(3.91, -7.26, 3.18))) // TV below

        assertEquals("GOOD", WallGadgetDefaults.aqiCategory(32).first)
        assertEquals("MODERATE", WallGadgetDefaults.aqiCategory(75).first)
        assertEquals("UNHEALTHY", WallGadgetDefaults.aqiCategory(170).first)
        assertEquals("Partly Cloudy", WallGadgetDefaults.weatherCondition(2))
        assertEquals(WeatherIconKind.Rain, WallGadgetDefaults.weatherIconKind(63))
    }

    @Test fun walkToExposesCurrentTargetWorldOnFloor() {
        val ball = Fetch(room)
        assertNull(ball.currentTargetWorld)
        assertTrue(ball.walkTo(Point(1.8, -1.2, .0)))
        val target = ball.currentTargetWorld
        assertNotNull(target)
        assertTrue(target!!.h in -.10..0.05)
        ball.stopRoaming()
        assertNull(ball.currentTargetWorld)
    }
}
