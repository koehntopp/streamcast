package de.koehntopp.streamcast.search

import de.koehntopp.streamcast.feed.FeedFetcher
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import java.net.URLEncoder

data class PodcastSearchResult(
    val title: String,
    val author: String,
    val feedUrl: String,
    val artworkUrl: String?,
)

interface PodcastSearchProvider {
    suspend fun search(query: String): List<PodcastSearchResult>
}

/**
 * What the user typed into the add-podcast field: a pasted feed URL skips
 * search entirely (ADR 0004).
 */
sealed class AddInput {
    data class Query(val text: String) : AddInput()
    data class FeedUrl(val url: String) : AddInput()
}

object AddInputClassifier {
    fun classify(text: String): AddInput {
        val trimmed = text.trim()
        return if (trimmed.startsWith("http://", ignoreCase = true) ||
            trimmed.startsWith("https://", ignoreCase = true)
        ) {
            AddInput.FeedUrl(trimmed)
        } else {
            AddInput.Query(text)
        }
    }
}

class ItunesSearchProvider(private val fetcher: FeedFetcher) : PodcastSearchProvider {

    override suspend fun search(query: String): List<PodcastSearchResult> {
        val encoded = URLEncoder.encode(query.trim(), "UTF-8")
        val body = fetcher.fetch("$baseUrl?media=podcast&limit=25&term=$encoded")
        return parseResults(body)
    }

    /** Pure response parsing, unit-testable with fixtures. */
    fun parseResults(body: String): List<PodcastSearchResult> {
        val root = runCatching { json.parseToJsonElement(body) }.getOrNull()
            ?.let { runCatching { it.jsonObject }.getOrNull() }
            ?: return emptyList()
        val results = root["results"] as? JsonArray ?: return emptyList()
        return results.mapNotNull { element ->
            val obj = element as? JsonObject ?: return@mapNotNull null
            val feed = obj.string("feedUrl")
            if (feed.isNullOrBlank()) return@mapNotNull null
            PodcastSearchResult(
                title = obj.string("collectionName").orEmpty(),
                author = obj.string("artistName").orEmpty(),
                feedUrl = feed,
                artworkUrl = obj.string("artworkUrl100")
                    ?.replace("100x100", "600x600"),
            )
        }.distinctBy { it.feedUrl }
    }

    private fun JsonObject.string(key: String): String? =
        (this[key] as? kotlinx.serialization.json.JsonPrimitive)?.contentOrNull

    private val json = Json { ignoreUnknownKeys = true }

    companion object {
        const val baseUrl = "https://itunes.apple.com/search"
    }
}