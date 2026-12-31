package dev.puppyos.home

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import kotlinx.coroutines.*

class ControlsTile : TileService() {
    override fun onStartListening() {
        super.onStartListening()
        qsTile?.apply {
            state = Tile.STATE_INACTIVE
            updateTile()
        }
    }

    override fun onClick() {
        super.onClick()
        val controls = Intent(this, PuppySettings::class.java).setAction(CONTROLS)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        if (Build.VERSION.SDK_INT >= 34) {
            startActivityAndCollapse(PendingIntent.getActivity(this, 0, controls,
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
        } else {
            startActivity(controls)
        }
    }
}

private const val CARE_JOB = 71
private const val CHANNEL = "puppy_care"

internal fun Context.remindersOn() =
    getSystemService(JobScheduler::class.java).getPendingJob(CARE_JOB) != null

internal fun Context.setReminders(enabled: Boolean): Boolean {
    val scheduler = getSystemService(JobScheduler::class.java)
    val manager = getSystemService(NotificationManager::class.java)
    if (!enabled) {
        scheduler.cancel(CARE_JOB)
        manager.cancel(CARE_JOB)
        return false
    }
    manager.createNotificationChannel(
        NotificationChannel(CHANNEL, "Puppy care", NotificationManager.IMPORTANCE_LOW))
    if (!manager.areNotificationsEnabled() ||
        manager.getNotificationChannel(CHANNEL).importance == NotificationManager.IMPORTANCE_NONE) return false
    val job = JobInfo.Builder(CARE_JOB, ComponentName(this, CareReminders::class.java))
        .setPeriodic(6 * 60 * 60 * 1000L)
        .setPersisted(true)
        .build()
    if (scheduler.schedule(job) != JobScheduler.RESULT_SUCCESS) return false
    notifyCare("Care reminders are on", "Your puppy will let you know when it needs a little care.")
    return true
}

private fun Context.notifyCare(title: String, body: String) {
    if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
        != PackageManager.PERMISSION_GRANTED) return
    val home = Intent(this, HomeActivity::class.java).setAction(Intent.ACTION_MAIN)
        .addCategory(Intent.CATEGORY_HOME).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    val notification = Notification.Builder(this, CHANNEL)
        .setSmallIcon(R.drawable.ic_paw)
        .setContentTitle(title)
        .setContentText(body)
        .setColor(0xff205868.toInt())
        .setAutoCancel(true)
        .setContentIntent(PendingIntent.getActivity(this, 1, home, PendingIntent.FLAG_IMMUTABLE))
        .build()
    getSystemService(NotificationManager::class.java).notify(CARE_JOB, notification)
}

/** A single local, inexact reminder. No access to notifications from other apps. */
class CareReminders : JobService() {
    private var check: Job? = null

    override fun onStartJob(params: JobParameters): Boolean {
        check = CoroutineScope(Dispatchers.Main).launch {
            try {
                val puppy = PuppyStore(applicationContext).refresh()
                val prompt = when {
                    puppy.asleep -> null
                    puppy.fullness < .35f -> "Time for a snack"
                    puppy.energy < .35f -> "Your puppy could use a nap"
                    puppy.joy < .35f -> "Ready for a game of fetch?"
                    else -> null
                }
                if (prompt != null && remindersOn()) notifyCare(prompt, "Hold your puppy on Home to open puppy care.")
            } catch (_: java.io.IOException) {
                // Use the next regular check if care data isn't available.
            } finally {
                if (isActive) jobFinished(params, false)
            }
        }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean {
        check?.cancel()
        return false
    }
}
