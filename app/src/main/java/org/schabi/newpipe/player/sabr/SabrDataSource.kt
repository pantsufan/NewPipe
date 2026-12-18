package org.schabi.newpipe.player.sabr

import android.net.Uri
import android.util.LruCache
import com.google.android.exoplayer2.C
import com.google.android.exoplayer2.upstream.BaseDataSource
import com.google.android.exoplayer2.upstream.DataSource
import com.google.android.exoplayer2.upstream.DataSpec
import com.google.android.exoplayer2.upstream.TransferListener
import java.io.IOException
import org.schabi.newpipe.extractor.stream.SabrConfig

/**
 * ExoPlayer {@link DataSource} backed by a {@link SabrSession} for streaming YouTube SABR media.
 */
class SabrDataSource(
    private val session: SabrSession
) : BaseDataSource(true) {

    class Factory(
        private val session: SabrSession,
        private val transferListener: TransferListener? = null
    ) : DataSource.Factory {
        override fun createDataSource(): DataSource {
            val ds = SabrDataSource(session)
            if (transferListener != null) {
                ds.addTransferListener(transferListener)
            }
            return ds
        }
    }

    private var uri: Uri? = null
    private var currentItag: Int = 0
    private var currentPosition: Long = 0L
    private var bytesRemaining: Long = 0L
    private var opened: Boolean = false

    @Throws(IOException::class)
    override fun open(dataSpec: DataSpec): Long {
        uri = dataSpec.uri
        currentItag = dataSpec.uri.getQueryParameter("itag")?.toIntOrNull()
            ?: throw IOException("Missing itag in SABR URI: ${dataSpec.uri}")
        currentPosition = dataSpec.position

        transferInitializing(dataSpec)
        opened = true
        transferStarted(dataSpec)

        val contentLength = session.getContentLength(currentItag)
        bytesRemaining = when {
            dataSpec.length != C.LENGTH_UNSET.toLong() -> dataSpec.length
            contentLength > 0 -> maxOf(0L, contentLength - dataSpec.position)
            else -> C.LENGTH_UNSET.toLong()
        }
        return bytesRemaining
    }

    @Throws(IOException::class)
    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) {
            return 0
        }
        if (bytesRemaining == 0L) {
            return C.RESULT_END_OF_INPUT
        }

        val toRead = if (bytesRemaining == C.LENGTH_UNSET.toLong()) {
            length
        } else {
            minOf(length.toLong(), bytesRemaining).toInt()
        }

        val bytesRead = session.read(currentItag, currentPosition, buffer, offset, toRead)
        if (bytesRead == -1) {
            return C.RESULT_END_OF_INPUT
        }

        currentPosition += bytesRead
        if (bytesRemaining != C.LENGTH_UNSET.toLong()) {
            bytesRemaining -= bytesRead
        }
        bytesTransferred(bytesRead)
        return bytesRead
    }

    override fun getUri(): Uri? = uri

    override fun close() {
        uri = null
        if (opened) {
            opened = false
            transferEnded()
        }
    }

    companion object {
        private val sessionCache = object : LruCache<String, SabrSession>(8) {}

        @JvmStatic
        @Synchronized
        fun getOrCreateSession(config: SabrConfig, totalDurationMs: Long): SabrSession {
            val key = "${config.videoId}:${config.cpn.orEmpty()}"
            return sessionCache.get(key) ?: SabrSession(config, totalDurationMs).also {
                sessionCache.put(key, it)
            }
        }
    }
}
