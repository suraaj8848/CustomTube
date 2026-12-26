package app.vidora

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap

/** DeArrow: titles and pictures written by viewers, in place of the shouting ones. */
object Honest {
    data class Better(val title: String?, val picture: String?)
    private val none = MutableStateFlow<Better?>(null)
    private val all = ConcurrentHashMap<String, MutableStateFlow<Better?>>()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO + App.calm)
    private val waiting = LinkedHashSet<String>()

    fun of(id: String): StateFlow<Better?> = if (Prefs.dearrow.value) all[id] ?: none else none
    fun want(i: Item) {
        if (!Prefs.dearrow.value || i.kind != Kind.VIDEO || all.putIfAbsent(i.id, MutableStateFlow(null)) != null) return
        val first = synchronized(waiting) { waiting += i.id; waiting.size == 1 }
        // The cards of one screen are asked together.
        if (first) scope.launch { delay(150); val ids = synchronized(waiting) { waiting.toList().also { waiting.clear() } }; if (Prefs.dearrow.value) Yt.honest(ids).forEach { d -> if (d?.videoId != null) all[d.videoId]?.value = Better(d.title?.takeIf { it.isNotBlank() }, d.thumbnailUrl?.takeIf { it.isNotBlank() }) } }
    }
    fun clear() = all.clear()
}
