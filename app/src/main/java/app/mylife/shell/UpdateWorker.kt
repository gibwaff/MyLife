package app.mylife.shell

import android.app.*
import android.content.Context
import android.content.Intent
import androidx.work.*
import java.io.IOException
import java.util.concurrent.TimeUnit

class UpdateWorker(context: Context, params: WorkerParameters) : Worker(context, params) {
    override fun doWork(): Result {
        val feed = ReleaseFeed(applicationContext)
        if (feed.address.isBlank()) return Result.success()
        return try {
            val release = feed.latest()
            if (release != null) notifyAvailable(applicationContext, release)
            feed.prefs.edit().putLong("checked", System.currentTimeMillis()).apply()
            Result.success()
        } catch (_: IOException) { Result.retry() }
        catch (_: Exception) { Result.failure() }
    }

    companion object {
        const val channel = "releases"
        fun schedule(context: Context) {
            val manager = context.getSystemService(NotificationManager::class.java)
            manager.createNotificationChannel(NotificationChannel(channel, "Обновления MyLife", NotificationManager.IMPORTANCE_DEFAULT))
            val work = PeriodicWorkRequest.Builder(UpdateWorker::class.java, 12, TimeUnit.HOURS)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()).build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(channel, ExistingPeriodicWorkPolicy.KEEP, work)
        }
        @Synchronized fun notifyAvailable(context: Context, release: Release) {
            val feed = ReleaseFeed(context)
            val manager = context.getSystemService(NotificationManager::class.java)
            if (!manager.areNotificationsEnabled() || manager.getNotificationChannel(channel)?.importance == NotificationManager.IMPORTANCE_NONE) return
            if (feed.prefs.getInt("notified", 0) == release.code) return
            if (feed.prefs.getInt("later", 0) == release.code && feed.prefs.getLong("until", 0) > System.currentTimeMillis()) return
            val intent = Intent(context, UpdateActivity::class.java)
            val open = PendingIntent.getActivity(context, 0, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            manager.notify(10, Notification.Builder(context, channel)
                .setSmallIcon(R.drawable.mark).setContentTitle("MyLife ${release.name}")
                .setContentText("Доступно обновление. Посмотреть изменения").setContentIntent(open).setAutoCancel(true).build())
            feed.prefs.edit().putInt("notified", release.code).apply()
        }
        fun onOpen(context: Context) {
            val feed = ReleaseFeed(context)
            if (feed.address.isBlank()) return
            schedule(context)
            if (System.currentTimeMillis() - feed.prefs.getLong("checked", 0) > TimeUnit.HOURS.toMillis(1)) {
                WorkManager.getInstance(context).enqueueUniqueWork("opening-check", ExistingWorkPolicy.KEEP,
                    OneTimeWorkRequest.Builder(UpdateWorker::class.java)
                        .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()).build())
            }
        }
    }
}
