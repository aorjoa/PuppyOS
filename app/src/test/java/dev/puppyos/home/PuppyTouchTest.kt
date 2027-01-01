package dev.puppyos.home

import kotlin.math.abs
import org.junit.Assert.*
import org.junit.Test

class PuppyTouchTest {
    @Test fun furFollowsTheCameraAndRejectsBackground() {
        val patch = coat.first()
        for (focal in listOf(600.0, 1500.0)) {
            val x = (focal / 5).toFloat()
            val y = -.5f * x
            val head = Point(1.0, 5.0, .5)
            val hit = CoatHit(x, y, focal, 8f)
            hit.consider(patch, head)
            assertEquals(Part.Head, hit.contact?.part)
            val miss = CoatHit(-x, y, focal, 8f)
            miss.consider(patch, head)
            miss.consider(patch, head.copy(d = -1.0))
            assertNull(miss.contact)
        }
    }

    @Test fun theNearEarWinsOverTheFarEarAndBody() {
        val ear = coat.single { it.bone == "Ear.R" }
        val hit = CoatHit(0f, 0f, 900.0, 12f)
        hit.consider(coat.first { it.part == Part.Body }, Point(.0, 5.6, .0))
        hit.consider(ear, Point(.0, 4.9, .0))
        hit.consider(coat.single { it.bone == "Ear.L" }, Point(.0, 5.5, .0))
        assertEquals(Contact(Part.Ear, -1f), hit.contact)
    }

    @Test fun aPatNodsThenLiftsTheHeadAndSettles() {
        val p = PetResponse()
        p.press(Contact(Part.Head, 0f))
        p.pat()
        p.release()
        repeat(3) { p.step(1f/30) }
        assertTrue(p.nod > 0)
        repeat(12) { p.step(1f/30) }
        assertTrue(p.nod < 0 && p.squint > .75f)
        repeat(70) { p.step(1f/30) }
        assertFalse(p.step(1f/30))
    }

    @Test fun continuousStrokesChangeDirectionAndStopOffTheCoat() {
        val p = PetResponse()
        p.press(Contact(Part.Body, 0f))
        for (side in listOf(1f, -1f)) {
            p.stroke(Contact(Part.Ear, side))
            repeat(90) { assertTrue(p.step(1f/30)) }
            assertTrue(p.ear * side > .9f && p.lean * side > 10f)
            assertTrue(abs(p.wag) <= 27f)
        }
        p.stroke(Contact(Part.FrontPaw, 1f))
        repeat(20) { p.step(1f/30) }
        assertTrue(p.nod > 0 && p.squint < .5f && p.pawLift > .9f)
        p.stroke(Contact(Part.RearPaw, -1f))
        repeat(20) { p.step(1f/30) }
        assertTrue(abs(p.pawLift) < .01f)
        p.stroke(null)
        repeat(80) { p.step(1f/30) }
        assertFalse(p.touching)
        assertFalse(p.step(1f/30))
    }

    @Test fun cameraToWorldInvertsRelativeWorldAndRecordsSurfaceHit() {
        val cam = RoomCamera(Point(-5.0, -3.0, 2.75), Point(.0, .0, 1.4), .55)
        val sample = Point(.25, -.58, 1.65)
        val roundTrip = cam.toWorld(cam.relativeWorld(sample))
        assertEquals(sample.x, roundTrip.x, 1e-6)
        assertEquals(sample.d, roundTrip.d, 1e-6)
        assertEquals(sample.h, roundTrip.h, 1e-6)

        val head = coat.first()
        val hit = CoatHit(0f, 0f, 1000.0, 8f)
        hit.consider(head, Point(.0, 5.0, .0), 0)
        assertEquals(0, hit.patchIndex)
        val camHit = requireNotNull(hit.cameraHit)
        assertTrue(camHit.d < 5.0 && camHit.d > 4.4)
    }
}
