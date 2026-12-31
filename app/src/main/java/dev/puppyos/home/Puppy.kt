package dev.puppyos.home

enum class Care { Feed, Play, Sleep, Wake, Pet }

private const val HOUR = 3_600_000L
private const val NAP = 2 * HOUR

/** Fractions in [0,1]. The timestamp represents when these values were measured. */
data class Puppy(
    val at: Long,
    val fullness: Float = .82f,
    val joy: Float = .72f,
    val energy: Float = .68f,
    val sleepUntil: Long = 0
) {
    val asleep get() = sleepUntil > at

    fun advance(now: Long): Puppy {
        if (now < at) {
            // Re-anchor after a wall clock correction, preserving the remaining nap.
            return copy(at = now, sleepUntil = if (asleep) now + (sleepUntil - at) else 0)
        }
        val rest = (minOf(now, sleepUntil) - at).coerceIn(0L, NAP)
        val awakeHours = (now - at - rest).toFloat() / HOUR
        val sleepingHours = rest.toFloat() / HOUR
        return Puppy(
            now,
            (fullness - .04f * (awakeHours + sleepingHours)).coerceIn(0f, 1f),
            (joy - .03f * awakeHours).coerceIn(0f, 1f),
            (energy + .42f * sleepingHours - .045f * awakeHours).coerceIn(0f, 1f),
            if (now < sleepUntil) sleepUntil else 0
        )
    }

    fun care(action: Care, now: Long): Puppy = with(advance(now)) {
        when (action) {
            Care.Feed -> copy(fullness = (fullness + .35f).coerceAtMost(1f), sleepUntil = 0)
            Care.Play -> copy(joy = (joy + .35f).coerceAtMost(1f),
                energy = (energy - .09f).coerceAtLeast(0f), sleepUntil = 0)
            Care.Sleep -> copy(sleepUntil = now + NAP)
            Care.Wake -> copy(sleepUntil = 0)
            Care.Pet -> copy(joy = (joy + .04f).coerceAtMost(1f), sleepUntil = 0)
        }
    }
}
