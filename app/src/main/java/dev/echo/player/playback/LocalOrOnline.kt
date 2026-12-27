package dev.echo.player.playback

import android.content.Context
import android.net.Uri
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.ContentDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.TransferListener
import java.io.IOException

/**
 * Reads a file of this phone (`echo://file/<id>`) straight from where it lies, and everything else
 * through [online] with its caches: a file is never copied into them.
 */
@UnstableApi
class LocalOrOnline(private val context: Context, private val music: LocalMusic, private val online: DataSource) : DataSource {
    private val file by lazy { ContentDataSource(context).also { f -> listeners.forEach(f::addTransferListener) } }
    private val listeners = ArrayList<TransferListener>()
    private var open: DataSource? = null

    override fun addTransferListener(listener: TransferListener) {
        listeners += listener
        online.addTransferListener(listener)
    }

    override fun open(spec: DataSpec): Long {
        val id = Media.fileId(spec.uri)
        if (id == null) return online.also { open = it }.open(spec)
        val uri = music.uri(id) ?: throw IOException("The file is no longer on this phone")
        return file.also { open = it }.open(spec.withUri(uri))
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int = (open ?: online).read(buffer, offset, length)
    override fun getUri(): Uri? = open?.uri
    override fun getResponseHeaders(): Map<String, List<String>> = open?.responseHeaders ?: emptyMap()

    override fun close() {
        try {
            open?.close()
        } finally {
            open = null
        }
    }

    class Factory(private val context: Context, private val music: LocalMusic, private val online: DataSource.Factory) : DataSource.Factory {
        override fun createDataSource(): DataSource = LocalOrOnline(context, music, online.createDataSource())
    }
}
