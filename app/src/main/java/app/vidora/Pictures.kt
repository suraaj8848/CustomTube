package app.vidora

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap

/** Pictures of videos and channels. */
object Pictures {
    fun of(video: String) = "https://i.ytimg.com/vi/$video/mqdefault.jpg"
    /** Wide and sharp enough for a phone. Not every video has it, so the screens fall back to `of`. */
    fun sharp(video: String) = "https://i.ytimg.com/vi/$video/hq720.jpg"

    /** By channel id. Lists rarely bring these, so each is asked once and then kept for a month. */
    val channels = MutableStateFlow<Map<String, String>>(emptyMap())
    val owners = MutableStateFlow<Map<String, String>>(emptyMap())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO + App.calm)
    private val asked = ConcurrentHashMap.newKeySet<String>()
    private val wanted = Channel<Item>(40, BufferOverflow.DROP_OLDEST) { asked.remove(it.key) }
    @Volatile private var restUntil = 0L

    init { repeat(2) { scope.launch { for (item in wanted) runCatching { find(item) }.onFailure { asked.remove(item.key); restUntil = System.currentTimeMillis() + 30_000 } } } }

    fun want(item: Item) { if (System.currentTimeMillis() > restUntil && (item.channelId ?: owners.value[item.id])?.let { it in channels.value } != true && asked.add(item.key)) wanted.trySend(item) }
    /** Search results bring the channel itself as well. Its name tells whose videos the others are. */
    fun learnNames(items: List<Item>) = items.forEach { if (it.kind == Kind.CHANNEL && it.id.startsWith("UC") && !it.picture.isNullOrEmpty()) { names[it.title] = it.id; learn(it.id, it.picture) } }
    private val names = ConcurrentHashMap<String, String>()
    fun learn(channel: String, url: String) { if (channels.value[channel] != url) { channels.update { it + (channel to url) }; scope.launch { Store.setPicture(channel, url) } } }

    private fun find(item: Item) {
        val channel = item.channelId ?: owners.value[item.id] ?: Store.owner(item.id) ?: names[item.maker] ?: item.menu?.let { Yt.channelOf(it) }?.also { Store.setOwner(item.id, it) } ?: return
        if (item.channelId == null) owners.update { it + (item.id to channel) }
        if (channel in channels.value) return
        val url = Yt.knownPictures()[channel] ?: Store.picture(channel) ?: Yt.picture(channel).also { Store.setPicture(channel, it) } ?: ""
        channels.update { it + (channel to url) }
    }
}
