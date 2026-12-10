package hu.tukor.aacast.background

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import hu.tukor.aacast.MainActivity
import hu.tukor.aacast.R

object Notifications {

    enum class Channel(val id: String, val title: Int, val importance: Int) {
        SERVER_PROBLEM("server", R.string.channel_server, NotificationManager.IMPORTANCE_HIGH),
        KEEP_ALIVE("keepalive", R.string.channel_keepalive, NotificationManager.IMPORTANCE_LOW),
        PAIRING("pairing", R.string.channel_pairing, NotificationManager.IMPORTANCE_HIGH),
    }

    const val SERVER_PROBLEM_ID = 1
    const val KEEP_ALIVE_ID = 2
    const val PAIRING_ID = 3

    fun builder(context: Context, channel: Channel): NotificationCompat.Builder {
        manager(context).createNotificationChannel(NotificationChannel(channel.id, context.getString(channel.title), channel.importance))
        return NotificationCompat.Builder(context, channel.id)
    }

    fun show(context: Context, id: Int, notification: Notification) = manager(context).notify(id, notification)

    fun cancel(context: Context, id: Int) = manager(context).cancel(id)

    fun canPost(context: Context) = ContextCompat.checkSelfPermission(
        context, Manifest.permission.POST_NOTIFICATIONS,
    ) == PackageManager.PERMISSION_GRANTED

    fun openApp(context: Context): PendingIntent = PendingIntent.getActivity(
        context,
        0,
        Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        PendingIntent.FLAG_IMMUTABLE,
    )

    fun showServerProblem(context: Context, reason: String) {
        if (!canPost(context)) return
        val notification = builder(context, Channel.SERVER_PROBLEM)
            .setSmallIcon(android.R.drawable.stat_sys_warning)
            .setContentTitle(context.getString(R.string.server_problem_title))
            .setContentText(reason)
            .setStyle(NotificationCompat.BigTextStyle().bigText(reason))
            .setContentIntent(openApp(context))
            .setAutoCancel(true)
            .build()
        show(context, SERVER_PROBLEM_ID, notification)
    }

    private fun manager(context: Context) = context.getSystemService(NotificationManager::class.java)
}
