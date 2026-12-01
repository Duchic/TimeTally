package com.timetally.app

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.drawable.Icon
import android.os.Build
import android.net.Uri
import android.util.Log

private const val CHANNEL_ID = "running_timer"
private const val NOTIFICATION_ID = 1
private const val ACTION_STOP = "com.timetally.app.STOP_TIMER"
const val ACTION_TIMER_CHANGED = "com.timetally.app.TIMER_CHANGED"
private const val EXTRA_START = "start_millis"

object TimerNotification {
    fun sync(context: Context, snapshot: WorkSnapshot) {
        val manager = context.getSystemService(NotificationManager::class.java)
        val running = snapshot.running
        if (running == null) {
            manager.cancel(NOTIFICATION_ID)
            return
        }
        if (Build.VERSION.SDK_INT >= 33 &&
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return

        manager.createNotificationChannel(NotificationChannel(
            CHANNEL_ID, "Running timer", NotificationManager.IMPORTANCE_LOW,
        ).apply { description = "Shows the current task and lets you stop tracking" })

        val task = snapshot.tasks.firstOrNull { it.id == running.taskId }
        val project = snapshot.projects.firstOrNull { it.id == task?.projectId }
        val title = task?.name ?: "Running timer"
        val detail = project?.name ?: "TimeTally"
        val open = PendingIntent.getActivity(context, 0,
            Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            }, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val stop = PendingIntent.getBroadcast(context, 0,
            Intent(context, TimerStopReceiver::class.java).apply {
                action = ACTION_STOP
                data = Uri.parse("timetally://timer/${running.startMillis}")
                putExtra(EXTRA_START, running.startMillis)
            }, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val builder = Notification.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_timer_notification)
            .setContentTitle(title)
            .setContentText(detail)
            .setContentIntent(open)
            .setWhen(running.startMillis)
            .setShowWhen(true)
            .setUsesChronometer(true)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(Notification.CATEGORY_STOPWATCH)
            .setVisibility(Notification.VISIBILITY_PRIVATE)
            .addAction(Notification.Action.Builder(
                Icon.createWithResource(context, R.drawable.ic_timer_notification), "Stop", stop,
            ).build())
        task?.let { builder.setColor(it.color) }
        // Samsung Now Bar uses Android Live Updates when the device allows promotion.
        if (Build.VERSION.SDK_INT >= 36) {
            builder.addExtras(android.os.Bundle().apply {
                val key = if (Build.VERSION.SDK_INT >= 37) {
                    Notification.EXTRA_REQUEST_PROMOTED_ONGOING
                } else {
                    // This constant was added in API 36.1, after the base API 36 SDK.
                    "android.requestPromotedOngoing"
                }
                putBoolean(key, true)
            })
        }
        manager.notify(NOTIFICATION_ID, builder.build())
    }
}

class TimerStopReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION_STOP) return
        val pending = goAsync()
        Thread {
            try {
                TimeStore(context.applicationContext).use { store ->
                    val running = store.snapshot().running
                    // A delayed Stop action must not stop a newer timer.
                    if (running != null && running.startMillis == intent.getLongExtra(EXTRA_START, -1)) {
                        store.stop(System.currentTimeMillis())
                    }
                    TimerNotification.sync(context, store.snapshot())
                }
                context.sendBroadcast(Intent(ACTION_TIMER_CHANGED).setPackage(context.packageName))
            } catch (error: Exception) {
                Log.e("TimeTally", "Could not stop timer from notification", error)
            } finally { pending.finish() }
        }.start()
    }
}
