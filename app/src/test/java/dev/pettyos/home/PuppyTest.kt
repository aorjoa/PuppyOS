package dev.pettyos.home

import org.junit.Assert.*
import org.junit.Test

class PuppyTest {
    private val hour = 3_600_000L
    private val start = 100 * hour
    private val dog = Puppy(start)

    @Test fun careActionsAreBounded() {
        assertEquals(1f, dog.care(Care.Feed, start).fullness)
        assertEquals(1f, dog.care(Care.Play, start).joy)
        assertEquals(.59f, dog.care(Care.Play, start).energy, .001f)
        assertTrue(dog.care(Care.Pet, start).joy > dog.joy)
        val later = dog.advance(start + hour*1000)
        assertEquals(Puppy(later.at,0f,0f,0f), later)
        assertTrue(later.care(Care.Feed,later.at).fullness > 0)
    }

    @Test fun rebootDuringNapOnlyCreditsSleepingTimeOnce() {
        val sleeping = dog.copy(energy = .1f).care(Care.Sleep, start)
        val middle = sleeping.advance(start + hour)
        assertTrue(middle.asleep)
        assertEquals(.52f, middle.energy, .001f)
        val after = middle.advance(start + 3*hour)
        assertFalse(after.asleep)
        assertEquals(.895f, after.energy, .001f)
        assertEquals(after.energy, sleeping.advance(after.at).energy, .001f)
        assertEquals(.69f, after.joy, .001f)
        assertEquals(.70f, after.fullness, .001f)
    }

    @Test fun wakingAndPettingEndTheNap() {
        val nap = dog.care(Care.Sleep, start)
        for (action in listOf(Care.Wake,Care.Feed,Care.Play,Care.Pet)) {
            assertFalse(nap.care(action,start+hour).asleep)
        }
    }

    @Test fun clockRollbackDoesNotLengthenTheNap() {
        val nap = dog.care(Care.Sleep,start).advance(start+hour)
        val corrected = nap.advance(start-hour*8)
        assertEquals(nap.energy,corrected.energy)
        assertEquals(hour,corrected.sleepUntil-corrected.at)
        assertFalse(corrected.advance(corrected.at+hour).asleep)
    }
}
