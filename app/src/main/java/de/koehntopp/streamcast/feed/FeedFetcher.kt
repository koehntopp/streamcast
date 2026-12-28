package de.koehntopp.streamcast.feed

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

/** Fetches a URL and returns its body as a string. */
interface FeedFetcher {
    suspend fun fetch(url: String): String
}

sealed class FeedException(message: String) : Exception(message) {
    data class Http(val code: Int) : FeedException("HTTP $code")
    data class NotAFeed(val detail: String) : FeedException("Not a podcast feed: $detail")
    object EmptyBody : FeedException("Empty response body")
}

class HttpFetcher(
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .followRedirects(true)
        .build(),
) : FeedFetcher {

    override suspend fun fetch(url: String): String = withContext(Dispatchers.IO) {
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", userAgent)
            .build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw FeedException.Http(response.code)
            response.body?.string() ?: throw FeedException.EmptyBody
        }
    }

    companion object {
        const val userAgent = "StreamCast/0.1 (Android)"
    }
}