package com.timetally.app

import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import android.os.Build
import android.os.Bundle

/** Probes the real timer notification without creating a saved session. */
internal fun probeLiveUpdate(context: Context, result: Bundle) {
    val manager = context.getSystemService(NotificationManager::class.java)
    val previous = TimeStore(context).use { it.snapshot() }
    val fake = WorkSnapshot(
        tasks = listOf(WorkTask(19027, null, "Timer test", 0xFF5CDDD9.toInt(), 0)),
        running = RunningTimer(19027, System.currentTimeMillis() - 60_000),
    )
    try {
        TimerNotification.sync(context, fake)
        Thread.sleep(1_000)
        val posted = manager.activeNotifications.firstOrNull { it.id == 1 }?.notification
        result.putBoolean("posted", posted != null)
        if (Build.VERSION.SDK_INT >= 37) {
            result.putBoolean("canPostPromoted", manager.canPostPromotedNotifications())
            result.putBoolean("hasPromotableCharacteristics",
                posted?.hasPromotableCharacteristics() == true)
            result.putBoolean("promoted", posted != null &&
                posted.flags and Notification.FLAG_PROMOTED_ONGOING != 0)
        }
    } finally {
        TimerNotification.sync(context, previous)
    }
}
