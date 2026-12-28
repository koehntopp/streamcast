package de.koehntopp.streamcast.feed

import de.koehntopp.streamcast.data.FEED_PARALLELISM
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.Dispatcher
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resumeWithException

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
        // Many shows share one hosting company; do not queue behind the default of 5.
        .dispatcher(Dispatcher().apply { maxRequestsPerHost = FEED_PARALLELISM })
        .build(),
) : FeedFetcher {

    /** Cancelling the coroutine aborts the request, so timeouts take effect at once. */
    override suspend fun fetch(url: String): String = suspendCancellableCoroutine { continuation ->
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", userAgent)
            .build()
        val call = client.newCall(request)
        continuation.invokeOnCancellation { call.cancel() }
        call.enqueue(
            object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    continuation.resumeWithException(e)
                }

                override fun onResponse(call: Call, response: Response) {
                    continuation.resumeWith(runCatching { response.use(::bodyOf) })
                }
            },
        )
    }

    private fun bodyOf(response: Response): String {
        if (!response.isSuccessful) throw FeedException.Http(response.code)
        return response.body?.string() ?: throw FeedException.EmptyBody
    }

    companion object {
        const val userAgent = "StreamCast/0.1 (Android)"
    }
}