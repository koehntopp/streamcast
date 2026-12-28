package de.koehntopp.streamcast.data

import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.decodeFromStream
import kotlinx.serialization.json.encodeToStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream

/** Everything the database holds, as written to a library file. */
@Serializable
data class Library(
    val podcasts: List<Podcast>,
    val episodes: List<Episode>,
    val chapters: List<Chapter>,
)

/**
 * The library file: gzipped JSON. Fields added to the entities later need a
 * default value, or files written before that can no longer be read.
 */
@OptIn(ExperimentalSerializationApi::class)
object LibraryFile {

    private const val FORMAT = 1

    @Serializable
    private data class Content(val streamcastLibrary: Int, val library: Library)

    private val json = Json {
        ignoreUnknownKeys = true
        explicitNulls = false
    }

    fun write(library: Library, out: OutputStream) {
        GZIPOutputStream(out).use { json.encodeToStream(Content(FORMAT, library), it) }
    }

    /** Throws [IOException] or [IllegalArgumentException] when [input] is not a library file. */
    fun read(input: InputStream): Library {
        val content = GZIPInputStream(input).use { json.decodeFromStream<Content>(it) }
        require(content.streamcastLibrary <= FORMAT) { "written by a newer version" }
        return content.library
    }
}
