package app.vidora

import okhttp3.Request
import org.json.JSONArray
import java.net.URLEncoder
import java.security.MessageDigest

/** A part of a video that people marked, in milliseconds. */
data class Skip(val from: Long, val to: Long, val kind: String, val id: String = "")

/** SponsorBlock: which parts of a video to skip. */
object Skips {
    val kinds = linkedMapOf("sponsor" to "Sponsor", "selfpromo" to "Self-promotion", "interaction" to "“Like and subscribe” reminders", "intro" to "Intro", "outro" to "End cards and credits", "preview" to "Preview or recap", "music_offtopic" to "Talking in music videos", "filler" to "Jokes and filler")

    /**
     * SponsorBlock gets the first four characters of a hash, which fit thousands of videos. It answers with all of
     * them and never learns which one is playing. Blocks.
     */
    fun ask(id: String, wanted: Set<String>): List<Skip> {
        if (wanted.isEmpty()) return emptyList()
        val hash = MessageDigest.getInstance("SHA-256").digest(id.toByteArray()).joinToString("") { "%02x".format(it) }
        val list = URLEncoder.encode(JSONArray(wanted.sorted()).toString(), "UTF-8")
        App.http.newCall(Request.Builder().url("https://sponsor.ajay.app/api/skipSegments/${hash.take(4)}?categories=$list").build()).execute().use { r ->
            if (r.code == 404) return emptyList()
            if (!r.isSuccessful) throw YtError("SponsorBlock did not answer.")
            return parse(r.body.string(), id)
        }
    }

    fun parse(text: String, id: String): List<Skip> {
        val all = JSONArray(text).let { a -> List(a.length()) { a.getJSONObject(it) } }.filter { it.optString("videoID") == id }.flatMap { v -> v.getJSONArray("segments").let { s -> List(s.length()) { s.getJSONObject(it) } } }
            .filter { it.optString("actionType", "skip") == "skip" }
            .map { val s = it.getJSONArray("segment"); Skip((s.getDouble(0) * 1000).toLong().let { f -> if (f < 500) 0 else f }, (s.getDouble(1) * 1000).toLong(), it.optString("category"), it.optString("UUID")) }
            .filter { it.to - it.from > 500 }.sortedBy { it.from }
        // Overlapping marks become one.
        return all.fold(emptyList()) { l, s -> val last = l.lastOrNull(); if (last != null && s.from <= last.to + 300) l.dropLast(1) + last.copy(to = maxOf(last.to, s.to)) else l + s }
    }
}
