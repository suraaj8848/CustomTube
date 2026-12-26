package app.vidora

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.core.app.NotificationCompat
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import kotlin.coroutines.coroutineContext

object Downloads {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO + App.calm)
    val folder: File get() = App.context.filesDir.resolve("videos").apply { mkdirs() }
    val half: File get() = App.context.cacheDir.resolve("half").apply { mkdirs() }
    private val manager get() = WorkManager.getInstance(App.context)

    fun init() { scope.launch { runCatching { sweep() }; runCatching { rename() }; runCatching { arrange() }; if (Prefs.downloads.value && Store.nextFile() != null) start(false) } }
    /** Files that were left behind when the phone went off or the app was closed in the middle. */
    fun sweep() {
        if (!Loader.line.tryLock()) return
        try {
            if (!moving.tryLock()) return
            try {
                val known = Store.files().associateBy { it.item.id }
                (folder.listFiles().orEmpty().toList() + half.listFiles().orEmpty()).forEach { val s = known[it.name.substringBefore('.')]
                    // A copy that is left over after its file was moved out is of no use either.
                    if (it.name.endsWith(".part") || s == null || s.state == Saved.DONE && s.path != it.path) it.delete() }
            } finally { moving.unlock() }
        } finally { Loader.line.unlock() }
    }

    // --- Inside the app or in the phone's files ---

    private val moving = Mutex()
    /** Android 10 lets an app put files into Movies and Music without asking for all files. */
    val canGoOut get() = Build.VERSION.SDK_INT >= 29
    fun outside(path: String?) = path?.startsWith("content:") == true
    /** Is the file still there? The user can delete it in another app. */
    fun there(path: String): Boolean = if (outside(path)) runCatching { App.context.contentResolver.openFileDescriptor(Uri.parse(path), "r")!!.use { it.statSize > 0 } }.getOrDefault(false) else File(path).exists()
    fun throwAway(path: String) = delete(path)
    private fun delete(path: String) { if (outside(path)) runCatching { App.context.contentResolver.delete(Uri.parse(path), null, null) } else File(path).delete() }
    /** Files that were deleted outside of the app can be loaded again with a tap. */
    fun check() = scope.launch { Store.files().forEach { f -> if (f.state == Saved.DONE && outside(f.path) && !there(f.path!!)) Store.setFile(f.item.id, Saved.FAILED, problem = "The file is no longer on the phone. Tap to download it again.") } }

    fun place(done: (String) -> Unit) = scope.launch { val n = runCatching { arrange() }.getOrElse { -1 }
        withContext(Dispatchers.Main) { done(if (n < 0) "Some downloads could not be moved. Is the phone full?" else if (n == 0) (if (Prefs.filesOut.value) "New downloads go to Movies/CustomTube." else "New downloads stay inside the app.") else "$n ${if (n == 1) "download" else "downloads"} moved.") } }
    /** Brings every finished download to where the setting wants it. The video that is on is moved at the next start. */
    suspend fun arrange(): Int = moving.withLock { var n = 0; var bad = false
        if (!canGoOut) return 0
        val busy = withContext(Dispatchers.Main) { Now.id }
        for (f in Store.files()) { val path = f.path ?: continue; val out = Prefs.filesOut.value
            if (f.state != Saved.DONE || outside(path) == out || f.item.id == busy || !there(path)) continue
            try {
                val new = if (out) publish(File(path), f).toString() else File(folder, "${f.item.id}.${if (f.sound) "m4a" else "mp4"}").also { to ->
                    val part = File(to.path + ".part")
                    try { App.context.contentResolver.openInputStream(Uri.parse(path))!!.use { i -> part.outputStream().use { i.copyTo(it) } }; if (!part.renameTo(to)) throw IOException("rename") } finally { part.delete() } }.path
                if (Store.moved(f.item.id, new)) { delete(path); n++ } else delete(new)
            } catch (e: CancellationException) { throw e } catch (e: Exception) { android.util.Log.w("CustomTube", "move: ${e.message}"); bad = true }
        }
        if (bad) throw IOException("not all"); n
    }
    private const val FOLDER = "CustomTube"
    /** Until 1.2.0 the folders were called YouTube. Android moves its own files at once, without copying, and their address stays. */
    private fun rename() { if (!canGoOut) return; val c = App.context.contentResolver
        for (f in Store.files()) { val path = f.path ?: continue; if (f.state != Saved.DONE || !outside(path)) continue; val uri = Uri.parse(path)
            runCatching { val at = c.query(uri, arrayOf(MediaStore.MediaColumns.RELATIVE_PATH), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null }
                if (at == "Movies/YouTube/" || at == "Music/YouTube/") c.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.RELATIVE_PATH, at.replace("YouTube", FOLDER)) }, null, null) }.onFailure { android.util.Log.w("CustomTube", "folder: ${it.message}") } } }
    /** Puts a file into the phone's Movies or Music folder. */
    fun publish(from: File, saved: Saved): Uri {
        if (!canGoOut) throw YtError("This needs Android 10 or newer.")
        val c = App.context; val sound = saved.sound
        // File names may have 255 bytes, and many scripts need three for one letter.
        var name = saved.item.title.replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]"), "_").trim().trimStart('.').ifBlank { saved.item.id }.take(100); while (name.toByteArray().size > 180) name = name.dropLast(1)
        if (name.last().isHighSurrogate()) name = name.dropLast(1)
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, "$name.${from.extension}"); put(MediaStore.MediaColumns.MIME_TYPE, if (sound) "audio/mp4" else "video/mp4")
            put(MediaStore.MediaColumns.RELATIVE_PATH, (if (sound) Environment.DIRECTORY_MUSIC else Environment.DIRECTORY_MOVIES) + "/$FOLDER"); put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val uri = c.contentResolver.insert(if (sound) MediaStore.Audio.Media.EXTERNAL_CONTENT_URI else MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values) ?: throw IOException()
        try {
            c.contentResolver.openOutputStream(uri)!!.use { o -> from.inputStream().use { it.copyTo(o) } }
            c.contentResolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
        } catch (e: Exception) { c.contentResolver.delete(uri, null, null); throw e }
        return uri
    }

    /** Height 0 keeps only the sound. */
    fun add(item: Item, height: Int) = scope.launch { Store.addFile(item, height); start(false) }
    fun add(items: List<Item>, height: Int) = scope.launch { items.filter { it.kind == Kind.VIDEO && !it.live && !it.upcoming && Store.file(it.id) == null }.forEach { Store.addFile(it, height) }; start(false) }
    fun pause(id: String) = scope.launch { Store.file(id)?.let { Store.setFile(id, Saved.PAUSED) }; start(true) }
    fun go(id: String) = scope.launch { Store.setFile(id, Saved.WAITING); start(false) }
    fun remove(id: String) = scope.launch {
        val f = Store.file(id); Store.dropFile(id)
        f?.path?.let { delete(it) }
        half.listFiles { x -> x.name.startsWith("$id.") }?.forEach { it.delete() }
        if (f?.state == Saved.LOADING) start(true)
    }
    fun removeAll() = scope.launch { Store.files().forEach { remove(it.item.id) } }
    fun networkRule() = scope.launch { if (Prefs.downloads.value && Store.nextFile() != null) start(true) }
    /** Turned off, nothing loads any more. Finished downloads stay. Turned on, it goes on where it stopped. */
    fun switched() { if (Prefs.downloads.value) init() else manager.cancelUniqueWork("downloads") }

    private fun start(again: Boolean) {
        val net = if (Prefs.downloadWifiOnly.value) NetworkType.UNMETERED else NetworkType.CONNECTED
        manager.enqueueUniqueWork("downloads", if (again) ExistingWorkPolicy.REPLACE else ExistingWorkPolicy.APPEND_OR_REPLACE,
            OneTimeWorkRequestBuilder<Loader>().setConstraints(Constraints.Builder().setRequiredNetworkType(net).build()).build())
    }

    /** Copies a download to the phone's own Movies or Music folder, where other apps can see it. */
    fun share(saved: Saved, done: (String) -> Unit) = scope.launch {
        val message = runCatching {
            val sound = saved.sound; publish(File(saved.path!!), saved)
            "Copied to ${if (sound) "Music" else "Movies"}/$FOLDER."
        }.getOrElse { if (it is YtError) it.message!! else "It could not be copied." }
        withContext(Dispatchers.Main) { done(message) }
    }
}

class Loader(context: Context, p: WorkerParameters) : CoroutineWorker(context, p) {
    private val notes = context.getSystemService(NotificationManager::class.java)

    override suspend fun getForegroundInfo() = info("Getting ready…", 0)
    private fun info(title: String, percent: Int): ForegroundInfo {
        notes.createNotificationChannel(NotificationChannel("downloads", "Downloads", NotificationManager.IMPORTANCE_LOW))
        val open = PendingIntent.getActivity(applicationContext, 1, Intent(applicationContext, MainActivity::class.java).setAction("open-downloads"), PendingIntent.FLAG_IMMUTABLE)
        val note: Notification = NotificationCompat.Builder(applicationContext, "downloads").setSmallIcon(R.drawable.ic_note).setContentTitle(title).setContentText(if (percent > 0) "Downloading, $percent%" else "Downloading").setProgress(100, percent, percent == 0).setOngoing(true).setOnlyAlertOnce(true).setContentIntent(open).build()
        return if (Build.VERSION.SDK_INT >= 29) ForegroundInfo(7, note, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC) else ForegroundInfo(7, note)
    }

    /** One at a time. After a change Android starts the next one while the last one may still be waiting for an answer. */
    override suspend fun doWork(): Result = line.withLock { work() }
    private suspend fun work(): Result = withContext(Dispatchers.IO) {
        while (Prefs.downloads.value) {
            val next = Store.nextFile() ?: break
            runCatching { setForeground(info(next.item.title, next.percent)) }
            try { load(next) } catch (e: CancellationException) {
                Store.waitAgain(next.item.id)
                // Only this one was paused or removed? Then the others go on.
                coroutineContext.ensureActive()
            } catch (e: Exception) {
                android.util.Log.w("CustomTube", "download: ${e.javaClass.simpleName} ${e.message}")
                // Without internet it waits. Android starts this again when the connection is back.
                if (e is java.net.UnknownHostException || e.message == "No internet connection.") { Store.waitAgain(next.item.id); return@withContext Result.retry() }
                if (Store.file(next.item.id)?.state == Saved.LOADING) Store.setFile(next.item.id, Saved.FAILED, problem = when (e) { is Unplayable, is YtError -> e.message; else -> if (e.message?.contains("ENOSPC") == true) "The phone is full." else "The download did not work." })
            }
        }
        Result.success()
    }

    private class Part(val url: String, val size: Long, val tag: String, val height: Int)

    private suspend fun load(s: Saved) {
        val id = s.item.id
        keepGoing(Store.loading(id))
        var refusals = 0
        while (true) {
            val info = Yt.streams(id)
            if (info.isUnplayable) throw Unplayable(info.playabilityReason ?: "This video can't be downloaded.", false)
            if (info.isLive) throw YtError("Live videos can't be downloaded.")
            val all = info.adaptiveFormats.orEmpty().filter { it.url != null && !it.isOtf && !it.isDrc }
            // MP4 parts go into one file that every player understands.
            val sound = all.filter { it.mimeType.orEmpty().startsWith("audio/mp4") }.sortedWith(compareByDescending<com.liskovsoft.mediaserviceinterfaces.data.MediaFormat> { it.xtags?.contains("original") == true || it.xtags.isNullOrEmpty() }.thenByDescending { it.bitrate?.toLongOrNull() ?: 0 }).firstOrNull()
                ?: throw YtError("YouTube offers no sound file for this video.")
            val pictures = all.filter { it.mimeType.orEmpty().startsWith("video/mp4") && !it.mimeType.contains("av01") }.sortedByDescending { minOf(it.width, it.height) }
            val picture = if (s.sound) null else pictures.firstOrNull { minOf(it.width, it.height) <= s.height } ?: pictures.lastOrNull() ?: throw YtError("YouTube offers no video file that can be saved.")
            val parts = listOfNotNull(picture, sound).map { Part(it.url, it.clen?.toLongOrNull() ?: 0, it.iTag, minOf(it.width, it.height)) }
            val total = parts.sumOf { it.size }
            keepGoing(Store.loading(id, total = total, height = if (s.sound) 0 else parts[0].height.takeIf { it > 0 } ?: s.height))
            try {
                var before = 0L
                val files = parts.map { p -> val f = File(Downloads.half, "$id.${p.tag}.${p.size}"); fetch(p, f) { done -> report(s, before + done, total) }; before += p.size; f }
                val out = File(Downloads.folder, "$id.${if (s.sound) "m4a" else "mp4"}")
                try { join(files, out) } catch (e: CancellationException) { throw e } catch (e: Exception) {
                    // A damaged piece would fail again every time, so the next try starts anew.
                    files.forEach { it.delete() }; throw e
                }
                if (Store.file(id) == null) { out.delete(); files.forEach { it.delete() }; return }
                val size = out.length(); var path = out.path
                // If the phone's folder refuses, the download is kept inside the app and moved at the next start.
                if (Prefs.filesOut.value && Downloads.canGoOut) runCatching { Downloads.publish(out, s) }.onSuccess { path = it.toString(); out.delete() }
                if (Store.file(id) == null) { Downloads.throwAway(path); return }
                Store.setFile(id, Saved.DONE, size, size, path)
                Downloads.half.listFiles { x -> x.name.startsWith("$id.") }?.forEach { it.delete() }
                return
            } catch (e: Refused) {
                // A video with adverts is held back for as long as they would run.
                val wait = info.mediaReadyAtMs - android.os.SystemClock.elapsedRealtime()
                if (info.mediaReadyAtMs > 0 && wait > 0) { kotlinx.coroutines.delay(wait); continue }
                if (++refusals > 3) throw YtError("YouTube refuses to send this video right now. Try again later.")
                Yt.refused(id)
            }
        }
    }

    private class Refused : IOException()
    /** Paused or removed while it was loading. */
    private fun keepGoing(yes: Boolean) { if (!yes) throw CancellationException("stopped") }
    private var told = 0L
    private suspend fun report(s: Saved, done: Long, total: Long) {
        if (System.currentTimeMillis() - told < 700) return
        told = System.currentTimeMillis()
        keepGoing(Store.loading(s.item.id, done, total))
        runCatching { setForeground(info(s.item.title, if (total > 0) (done * 100 / total).toInt() else 0)) }
    }

    /** Goes on where it stopped. YouTube slows down long requests, so it asks for pieces. */
    private suspend fun fetch(p: Part, to: File, report: suspend (Long) -> Unit) {
        RandomAccessFile(to, "rw").use { f ->
            var at = f.length(); if (p.size in 1 until at) { f.setLength(0); at = 0 }; var size = p.size; var broken = 0
            while (size == 0L || at < size) {
                coroutineContext.ensureActive()
                val end = if (size > 0) minOf(at + PIECE, size) - 1 else at + PIECE - 1
                val before = at
                try {
                    App.http.newCall(Request.Builder().url(p.url).header("Range", "bytes=$at-$end").header("User-Agent", Sources.AGENT).build()).execute().use { r ->
                        if (r.code in setOf(403, 404, 410)) throw Refused()
                        if (r.code != 206 && !(r.code == 200 && at == 0L)) throw IOException("HTTP ${r.code}")
                        if (size == 0L) size = r.header("Content-Range")?.substringAfter('/')?.toLongOrNull() ?: r.body.contentLength().takeIf { it > 0 } ?: throw IOException("no size")
                        f.seek(at)
                        val buffer = ByteArray(128 * 1024); val stream = r.body.byteStream()
                        while (true) { val n = stream.read(buffer); if (n < 0) break; f.write(buffer, 0, n); at += n; report(at); coroutineContext.ensureActive() }
                    }
                    if (at == before) throw IOException("empty answer")
                    broken = 0
                } catch (e: IOException) {
                    if (e is Refused || ++broken > 4 || e is java.net.UnknownHostException) throw e
                    kotlinx.coroutines.delay(1000L * broken)
                }
            }
        }
    }

    /** Puts picture and sound into one file, without changing either. */
    private suspend fun join(parts: List<File>, out: File) {
        val temporary = File(out.path + ".part")
        val muxer = MediaMuxer(temporary.path, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        val sources = parts.map { MediaExtractor() }
        try {
            sources.forEachIndexed { n, e -> e.setDataSource(parts[n].path) }
            val tracks = sources.map { e -> val i = (0 until e.trackCount).first { e.getTrackFormat(it).getString(MediaFormat.KEY_MIME).orEmpty().let { m -> m.startsWith("video/") || m.startsWith("audio/") } }; e.selectTrack(i); muxer.addTrack(e.getTrackFormat(i)) }
            muxer.start()
            val buffer = ByteBuffer.allocateDirect(maxOf(4 * 1024 * 1024, sources.maxOf { e -> e.getTrackFormat(e.sampleTrackIndex.coerceAtLeast(0)).let { if (it.containsKey(MediaFormat.KEY_MAX_INPUT_SIZE)) it.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE) else 0 } })); val info = MediaCodec.BufferInfo()
            val open = sources.toMutableList()
            while (open.isNotEmpty()) {
                coroutineContext.ensureActive()
                // In order of time, so the file starts quickly wherever it is opened.
                val e = open.minBy { it.sampleTime }
                val n = e.readSampleData(buffer, 0)
                if (n < 0) { open -= e; continue }
                info.set(0, n, e.sampleTime, if (e.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC != 0) MediaCodec.BUFFER_FLAG_KEY_FRAME else 0)
                muxer.writeSampleData(tracks[sources.indexOf(e)], buffer, info)
                if (!e.advance()) open -= e
            }
            muxer.stop()
            if (!temporary.renameTo(out)) throw IOException("rename")
        } finally { sources.forEach { it.release() }; runCatching { muxer.release() }; temporary.delete() }
    }
    companion object { private const val PIECE = 8L * 1024 * 1024; val line = Mutex() }
}
