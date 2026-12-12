package pk.docwise.app

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.Manifest
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.work.*
import java.util.concurrent.TimeUnit

/**
 * The old app used Expo push tokens; a native app can't use those. So the app checks the in-app inbox
 * in the background every ~15 minutes and shows a normal Android notification for new unread items
 * (respecting the user's notification settings). No backend change and no Firebase needed.
 */
object Notifier {
    private const val CH = "docwise"
    private const val WORK = "docwise-notifications"

    fun start(ctx: Context) {
        val req = PeriodicWorkRequestBuilder<NotifWorker>(15, TimeUnit.MINUTES)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()).build()
        WorkManager.getInstance(ctx).enqueueUniquePeriodicWork(WORK, ExistingPeriodicWorkPolicy.KEEP, req)
    }

    fun cancel(ctx: Context) {
        WorkManager.getInstance(ctx).cancelUniqueWork(WORK)
        ctx.getSharedPreferences("docwise_seen", Context.MODE_PRIVATE).edit().clear().apply()
    }

    fun show(ctx: Context, id: Int, title: String, body: String) {
        if (ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED &&
            android.os.Build.VERSION.SDK_INT >= 33) return
        val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.createNotificationChannel(NotificationChannel(CH, "DocWise", NotificationManager.IMPORTANCE_DEFAULT))
        val open = PendingIntent.getActivity(ctx, 0, Intent(ctx, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        nm.notify(id, NotificationCompat.Builder(ctx, CH).setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle(title).setContentText(body).setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setContentIntent(open).setAutoCancel(true).build())
    }
}

class NotifWorker(ctx: Context, p: WorkerParameters) : CoroutineWorker(ctx, p) {
    override suspend fun doWork(): Result {
        if (Session.token == null) return Result.success()
        val sp = applicationContext.getSharedPreferences("docwise_seen", Context.MODE_PRIVATE)
        return try {
            val prefs = Api.get("/notifications/preferences")
            val all = Api.get("/notifications").list
            val unread = all.filter { !it["read"].b }
            val first = !sp.contains("ids")
            val seen = sp.getStringSet("ids", emptySet()) ?: emptySet()
            if (prefs["pushEnabled"].b && !first) {
                unread.filter { it["id"].s !in seen }.forEach { n ->
                    val c = n["category"].s; val flag = prefs["categories"][c]
                    if (c == "account" || !flag.has || flag.b) Notifier.show(applicationContext, n["id"].s.hashCode(), n["title"].s, n["body"].s)
                }
            }
            sp.edit().putStringSet("ids", unread.map { it["id"].s }.toSet()).apply()
            Result.success()
        } catch (e: ApiError) {
            if (e.status == 0) Result.retry() else Result.success()
        }
    }
}
