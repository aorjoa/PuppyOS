package dev.puppyos.home

import kotlin.random.Random

/** All timers count visible, interactive Home time. Only explicit naps are persisted. */
internal class Routine(private val random: Random = Random.Default) {
    private val actions = mutableListOf("Bow", "Bark", "Sniff", "Shake")
    private var wait = random.nextDouble(4.5,6.5)
    private var runIn = random.nextDouble(7.0, 10.0)
    private var napIn = random.nextDouble(92.0,148.0)
    private var barkIn = .0
    private var firstLoop = true
    var nap = .0
        private set
    val resting get() = nap > 0

    fun deferRun() {
        runIn = maxOf(7.0,runIn)
    }

    fun interrupt() {
        nap = .0
        napIn = random.nextDouble(92.0,148.0)
        wait = random.nextDouble(5.0,9.0)
        runIn = random.nextDouble(8.0,13.0)
    }

    fun next(dt: Double, idle: Boolean): String? {
        barkIn -= dt
        if (resting) {
            nap = (nap-dt).coerceAtLeast(.0)
            return if (resting) null else "Stretch"
        }
        napIn -= dt
        if (!idle) return null
        wait -= dt
        if (napIn <= 0) {
            nap = random.nextDouble(25.0,47.0)
            napIn = random.nextDouble(110.0,185.0)
            return "Sleep"
        }
        runIn -= dt
        if (runIn <= 0) {
            runIn = random.nextDouble(20.0, 34.0)
            wait = random.nextDouble(4.0, 7.0)
            return "Run"
        }
        if (wait > 0) return null
        if (actions.isEmpty()) {
            firstLoop = false
            actions.addAll(listOf("Stretch","Sniff","Shake","Bow","Bark"))
            actions.shuffle(random)
        }
        val action = actions.removeAt(0)
        wait = if (firstLoop) random.nextDouble(3.1,5.3) else random.nextDouble(7.0,16.0)
        if (action == "Bark") {
            if (barkIn > 0) return "Sniff"
            barkIn = 85.0
        }
        return action
    }
}
