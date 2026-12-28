package de.koehntopp.streamcast.chapter

import de.koehntopp.streamcast.feed.ParsedChapter
import de.koehntopp.streamcast.ui.TimeUtil
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject

/**
 * Parses Podcasting 2.0 chapter JSON files
 * (`{"chapters": [{"startTime": 63.5, "title": "..."}]}`).
 * startTime is seconds per spec; some feeds send "H:MM:SS" strings instead.
 */
object Podcast20ChapterParser {

    private val json = Json { ignoreUnknownKeys = true }

    fun parse(content: String): List<ParsedChapter> {
        val root = runCatching { json.parseToJsonElement(content) }.getOrNull()
            ?.let { runCatching { it.jsonObject }.getOrNull() }
            ?: return emptyList()
        val chapters = root["chapters"] as? JsonArray ?: return emptyList()
        return chapters.mapNotNull { element ->
            val obj = element as? JsonObject ?: return@mapNotNull null
            val startMs = startTimeMs(obj["startTime"]) ?: return@mapNotNull null
            val title = (obj["title"] as? JsonPrimitive)?.content?.trim().orEmpty()
            ParsedChapter(startMs, title)
        }.sortedBy { it.startMs }
    }

    private fun startTimeMs(element: kotlinx.serialization.json.JsonElement?): Long? {
        val primitive = element as? JsonPrimitive ?: return null
        if (primitive.isString) {
            val raw = primitive.content.trim()
            return raw.toDoubleOrNull()?.let { (it * 1000).toLong() }
                ?: TimeUtil.parseHmss(raw)
        }
        return primitive.doubleOrNull?.let { (it * 1000).toLong() }
    }
}