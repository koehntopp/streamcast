package de.koehntopp.streamcast.data

import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

/** How many feeds are fetched at the same time. */
const val FEED_PARALLELISM = 8

/** Like map, but runs up to [limit] blocks at once; results keep their order. */
suspend fun <T, R> Iterable<T>.mapParallel(
    limit: Int = FEED_PARALLELISM,
    block: suspend (T) -> R,
): List<R> = coroutineScope {
    val permits = Semaphore(limit)
    map { item -> async { permits.withPermit { block(item) } } }.awaitAll()
}
