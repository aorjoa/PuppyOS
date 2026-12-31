package dev.pettyos.home

import android.content.Context
import androidx.datastore.preferences.core.*
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.first

private val Context.store by preferencesDataStore("puppy")

class PuppyStore(context: Context) {
    private val store = context.applicationContext.store
    private val at = longPreferencesKey("at")
    private val food = floatPreferencesKey("fullness")
    private val joy = floatPreferencesKey("joy")
    private val energy = floatPreferencesKey("energy")
    private val nap = longPreferencesKey("sleepUntil")

    private fun Preferences.read(now: Long) = Puppy(
        this[at] ?: now, this[food] ?: .82f, this[joy] ?: .72f,
        this[energy] ?: .68f, this[nap] ?: 0L
    )

    suspend fun refresh(action: Care? = null): Puppy {
        val now = System.currentTimeMillis()
        val prefs = store.data.first()
        if (action == null && prefs[at]?.let { it <= now } == true) {
            return prefs.read(now).advance(now)
        }
        return store.edit { p ->
            val previous = p.read(now)
            val next = if (action == null) previous.advance(now) else previous.care(action, now)
            p[at] = next.at
            p[food] = next.fullness
            p[joy] = next.joy
            p[energy] = next.energy
            p[nap] = next.sleepUntil
        }.read(now)
    }
}
