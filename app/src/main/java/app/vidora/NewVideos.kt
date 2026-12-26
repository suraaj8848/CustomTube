package app.vidora

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.app.NotificationCompat
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import java.util.concurrent.TimeUnit

/** Google's instant messages only reach Google's own app, so this one looks for new videos now and then. */
class NewVideos(context: Context, p: WorkerParameters) : CoroutineWorker(context, p) {
    override suspend fun doWork(): Result {
        if (!Prefs.notify.value) return Result.success()
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { Yt.waitForLogin() }
        if (!Yt.signedIn) return Result.success()
        val list = runCatching { Yt.subscriptions().items.filter { it.kind == Kind.VIDEO && !it.short && !it.upcoming }.take(30) }.getOrElse { return Result.retry() }
        val known = Prefs.store.getStringSet("seenVideos", null)
        Prefs.store.edit().putStringSet("seenVideos", list.map { it.id }.toSet() + known.orEmpty().take(200)).apply()
        // The first time everything is new, and nobody wants 30 messages.
        if (known == null) return Result.success()
        val notes = applicationContext.getSystemService(NotificationManager::class.java)
        notes.createNotificationChannel(NotificationChannel("new", "New videos", NotificationManager.IMPORTANCE_DEFAULT))
        list.filter { it.id !in known }.take(5).forEach {
            val open = PendingIntent.getActivity(applicationContext, it.id.hashCode(), Intent(applicationContext, MainActivity::class.java).setAction(Intent.ACTION_VIEW).setData(Uri.parse(it.link)), PendingIntent.FLAG_IMMUTABLE)
            runCatching { notes.notify(it.id.hashCode(), NotificationCompat.Builder(applicationContext, "new").setSmallIcon(R.drawable.ic_note).setContentTitle(it.channel.ifBlank { it.detail.substringBefore(" • ") }).setContentText(it.title).setContentIntent(open).setAutoCancel(true).setGroup("new").build()) }
        }
        return Result.success()
    }
    companion object {
        fun schedule(c: Context) {
            val m = WorkManager.getInstance(c)
            if (!Prefs.notify.value) { m.cancelUniqueWork("new"); return }
            m.enqueueUniquePeriodicWork("new", ExistingPeriodicWorkPolicy.KEEP, PeriodicWorkRequestBuilder<NewVideos>(1, TimeUnit.HOURS).setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()).build())
        }
    }
}
