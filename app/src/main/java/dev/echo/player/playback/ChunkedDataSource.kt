package dev.echo.player.playback

import android.net.Uri
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.HttpDataSource
import androidx.media3.datasource.TransferListener
import kotlin.math.min

/**
 * Reads a resource as a series of bounded range requests.
 * googlevideo.com throttles open-ended downloads to below playback speed,
 * while ranged requests come at full speed.
 *
 * [link] turns the resource's own address into one to read from. When that one is refused (expired,
 * or never meant to serve the whole song), it is asked for a fresh one, told the one that failed, and
 * reading goes on from the same byte: the listener hears nothing of it.
 */
@UnstableApi
class ChunkedDataSource(
    private val upstream: DataSource,
    private val link: (address: Uri, failed: Uri?) -> Uri,
    private val chunkSize: Long = 2L * 1024 * 1024,
) : DataSource {

    class Factory(private val upstream: DataSource.Factory, private val link: (Uri, Uri?) -> Uri) : DataSource.Factory {
        override fun createDataSource(): DataSource = ChunkedDataSource(upstream.createDataSource(), link)
    }

    private var spec: DataSpec? = null
    private var address: Uri = Uri.EMPTY
    private var position = 0L
    private var end = Long.MAX_VALUE // exclusive; MAX_VALUE while unknown
    private var chunkRemaining = 0L
    private var chunkOpen = false

    override fun addTransferListener(transferListener: TransferListener) {
        upstream.addTransferListener(transferListener)
    }

    override fun open(dataSpec: DataSpec): Long {
        address = dataSpec.uri
        val direct = dataSpec.withUri(link(address, null))
        spec = direct
        position = dataSpec.position
        val total = direct.uri.getQueryParameter("clen")?.toLongOrNull()
        end = when {
            dataSpec.length != C.LENGTH_UNSET.toLong() -> dataSpec.position + dataSpec.length
            total != null -> total
            else -> Long.MAX_VALUE
        }
        openChunk()
        return if (end == Long.MAX_VALUE) C.LENGTH_UNSET.toLong() else end - dataSpec.position
    }

    private fun openChunk() {
        val base = spec ?: return
        val length = min(chunkSize, end - position)
        if (length <= 0) {
            chunkRemaining = 0
            return
        }
        val opened = openFresh(base, length)
        chunkOpen = true
        chunkRemaining = if (opened == C.LENGTH_UNSET.toLong()) length else min(opened, length)
    }

    private fun openFresh(base: DataSpec, length: Long): Long {
        var from = base
        var tries = 0
        while (true) {
            try {
                return upstream.open(from.buildUpon().setPosition(position).setLength(length).build())
            } catch (e: HttpDataSource.InvalidResponseCodeException) {
                if (e.responseCode !in REFUSED || ++tries > FRESH_LINKS) throw e
                upstream.close()
                val fresh = link(address, from.uri)
                // Another length is another recording: its bytes don't go on from these.
                if (fresh.getQueryParameter("clen") != from.uri.getQueryParameter("clen")) throw e
                from = from.withUri(fresh)
                spec = from
            }
        }
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        if (position >= end) return C.RESULT_END_OF_INPUT
        if (chunkRemaining == 0L) {
            closeChunk()
            openChunk()
        }
        val read = upstream.read(buffer, offset, min(length.toLong(), chunkRemaining).toInt())
        if (read == C.RESULT_END_OF_INPUT) {
            // The server ended a chunk early: the resource is shorter than we thought.
            end = position
            return C.RESULT_END_OF_INPUT
        }
        position += read
        chunkRemaining -= read
        return read
    }

    private fun closeChunk() {
        if (chunkOpen) {
            chunkOpen = false
            upstream.close()
        }
    }

    override fun getUri(): Uri? = upstream.uri

    override fun getResponseHeaders(): Map<String, List<String>> = upstream.responseHeaders

    override fun close() {
        closeChunk()
        spec = null
    }

    private companion object {
        val REFUSED = setOf(403, 410)
        const val FRESH_LINKS = 2
    }
}
