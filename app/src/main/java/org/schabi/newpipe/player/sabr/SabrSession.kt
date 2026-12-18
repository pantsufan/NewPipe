package org.schabi.newpipe.player.sabr

import android.util.Log
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.util.TreeMap
import java.util.concurrent.ConcurrentHashMap
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.schabi.newpipe.DownloaderImpl
import org.schabi.newpipe.extractor.services.youtube.ItagItem
import org.schabi.newpipe.extractor.services.youtube.sabr.SabrProtocolHelper
import org.schabi.newpipe.extractor.services.youtube.sabr.SabrProtocolHelper.BufferedRangeSpec
import org.schabi.newpipe.extractor.services.youtube.sabr.SabrProtocolHelper.FormatSpec
import org.schabi.newpipe.extractor.stream.SabrConfig

/**
 * Manages a stateful SABR streaming session for a YouTube video, shared across
 * audio and video {@link SabrDataSource} instances for the same playback.
 */
class SabrSession(
    private val config: SabrConfig,
    private val totalDurationMs: Long
) {
    data class MediaSegment(
        val segmentNum: Int,
        val startMs: Long,
        val durationMs: Long,
        val startByteOffset: Long,
        val data: ByteArray
    ) {
        val endByteOffsetExclusive: Long
            get() = startByteOffset + data.size
    }

    private class TrackState(
        val formatSpec: FormatSpec,
        val contentLength: Long
    ) {
        var initSegment: ByteArray? = null
        val segmentsByOffset = TreeMap<Long, MediaSegment>()
        var nextSequentialOffset: Long = 0L
        var endSegmentNum: Long = -1L
        var maxBufferedMs: Long = 0L
        var maxSegmentNum: Int = 0
    }

    private val lock = Object()
    private val tracks = ConcurrentHashMap<Int, TrackState>()

    @Volatile
    private var currentUrl: String = config.serverAbrStreamingUrl

    @Volatile
    private var playbackCookie: ByteArray? = null

    @Volatile
    private var requestNumber: Int = 0

    private val sabrContexts = ConcurrentHashMap<Int, ByteArray>()
    private val unsentSabrContexts = mutableSetOf<Int>()

    private var selectedAudioItag: Int? = null
    private var selectedVideoItag: Int? = null

    fun registerTrack(itagItem: ItagItem, isAudio: Boolean) {
        synchronized(lock) {
            val spec = FormatSpec(itagItem.id, itagItem.lastModified, itagItem.xtags)
            tracks.putIfAbsent(itagItem.id, TrackState(spec, itagItem.contentLength))
            if (isAudio) {
                selectedAudioItag = itagItem.id
            } else {
                selectedVideoItag = itagItem.id
            }
        }
    }

    fun getContentLength(itag: Int): Long {
        return tracks[itag]?.contentLength ?: -1L
    }

    /**
     * Reads bytes from the track at [byteOffset] into [buffer] starting at [bufferOffset],
     * fetching segments via SABR if the requested range is not yet buffered.
     *
     * @return number of bytes read, or -1 on EOF
     */
    @Throws(IOException::class)
    fun read(
        itag: Int,
        byteOffset: Long,
        buffer: ByteArray,
        bufferOffset: Int,
        maxLength: Int
    ): Int {
        if (maxLength <= 0) return 0

        synchronized(lock) {
            val track = tracks[itag]
                ?: throw IOException("SABR track $itag not registered")

            if (track.contentLength > 0 && byteOffset >= track.contentLength) {
                return -1
            }

            var attempts = 0
            while (attempts < MAX_FETCH_ATTEMPTS) {
                val readCount = tryReadBuffered(track, byteOffset, buffer, bufferOffset, maxLength)
                if (readCount > 0) {
                    return readCount
                }

                // Check if we already reached end of track
                if (track.endSegmentNum > 0 && track.maxSegmentNum >= track.endSegmentNum) {
                    val lastEntry = track.segmentsByOffset.lastEntry()
                    if (lastEntry != null && byteOffset >= lastEntry.value.endByteOffsetExclusive) {
                        return -1
                    }
                }

                val targetTimeMs = estimateTimeMs(track, byteOffset)
                fetchFromServer(targetTimeMs)
                attempts++
            }

            return -1
        }
    }

    private fun tryReadBuffered(
        track: TrackState,
        byteOffset: Long,
        buffer: ByteArray,
        bufferOffset: Int,
        maxLength: Int
    ): Int {
        val init = track.initSegment
        if (init != null && byteOffset < init.size) {
            val available = (init.size - byteOffset).toInt()
            val toCopy = minOf(available, maxLength)
            System.arraycopy(init, byteOffset.toInt(), buffer, bufferOffset, toCopy)
            return toCopy
        }

        val floorEntry = track.segmentsByOffset.floorEntry(byteOffset)
        if (floorEntry != null) {
            val seg = floorEntry.value
            if (byteOffset < seg.endByteOffsetExclusive) {
                val inSegOffset = (byteOffset - seg.startByteOffset).toInt()
                val available = seg.data.size - inSegOffset
                val toCopy = minOf(available, maxLength)
                System.arraycopy(seg.data, inSegOffset, buffer, bufferOffset, toCopy)
                return toCopy
            }
        }
        return 0
    }

    private fun estimateTimeMs(track: TrackState, byteOffset: Long): Long {
        if (track.initSegment == null || byteOffset < (track.initSegment?.size ?: 0)) {
            return 0L
        }
        val floorEntry = track.segmentsByOffset.floorEntry(byteOffset)
        if (floorEntry != null && byteOffset == floorEntry.value.endByteOffsetExclusive) {
            return floorEntry.value.startMs + floorEntry.value.durationMs
        }
        if (track.contentLength > 0 && totalDurationMs > 0) {
            return ((byteOffset.toDouble() / track.contentLength.toDouble()) * totalDurationMs)
                .toLong()
                .coerceIn(0L, totalDurationMs)
        }
        return track.maxBufferedMs
    }

    @Throws(IOException::class)
    private fun fetchFromServer(playerTimeMs: Long) {
        var redirects = 0
        while (redirects < MAX_REDIRECTS) {
            val requestBytes = buildRequestBytes(playerTimeMs)
            val urlWithParams = appendSabrQueryParams(currentUrl)

            val httpRequest = Request.Builder()
                .url(urlWithParams)
                .post(requestBytes.toRequestBody(PROTOBUF_MEDIA_TYPE))
                .header("Accept", "application/vnd.yt-ump")
                .header("Accept-Encoding", "identity")
                .header("Origin", "https://www.youtube.com")
                .header("Referer", "https://www.youtube.com/")
                .header("User-Agent", DownloaderImpl.USER_AGENT)
                .build()

            val responseBytes: ByteArray
            val statusCode: Int
            var responseHeadersLog = ""
            DownloaderImpl.getInstance().client.newCall(httpRequest).execute().use { resp ->
                statusCode = resp.code
                if (statusCode >= 400) {
                    responseHeadersLog = resp.headers.toString()
                }
                responseBytes = resp.body.bytes()
            }

            if (statusCode == 403 || statusCode >= 400) {
                Log.e(
                    TAG,
                    "SABR HTTP $statusCode url=$urlWithParams poTokenPresent=${!config.poToken.isNullOrEmpty()} headers=$responseHeadersLog"
                )
                throw IOException("SABR request failed with HTTP $statusCode")
            }

            var redirected = false
            var sabrError: String? = null
            var mediaBytesReceived = 0
            val pendingHeaders = HashMap<Int, PendingSegment>()

            Log.d(TAG, "SABR HTTP $statusCode bytes=${responseBytes.size} playerTimeMs=$playerTimeMs")

            SabrProtocolHelper.parseUmpResponse(
                responseBytes,
                object : SabrProtocolHelper.ResponseCallback {
                    override fun onMediaHeader(
                        headerId: Int,
                        itag: Int,
                        isInitSegment: Boolean,
                        segmentNum: Int,
                        startMs: Long,
                        durationMs: Long,
                        startByteOffset: Long,
                        contentLength: Long
                    ) {
                        Log.d(TAG, "MediaHeader id=$headerId itag=$itag init=$isInitSegment seg=$segmentNum startMs=$startMs")
                        pendingHeaders[headerId] = PendingSegment(
                            itag = itag,
                            isInitSegment = isInitSegment,
                            segmentNum = segmentNum,
                            startMs = startMs,
                            durationMs = durationMs,
                            startByteOffset = startByteOffset
                        )
                    }

                    override fun onMediaData(headerId: Int, data: ByteArray) {
                        mediaBytesReceived += data.size
                        pendingHeaders[headerId]?.buffer?.write(data)
                    }

                    override fun onMediaEnd(headerId: Int) {
                        val pending = pendingHeaders.remove(headerId) ?: return
                        commitPendingSegment(pending)
                    }

                    override fun onNextRequestPolicy(
                        backoffTimeMs: Int,
                        playbackCookie: ByteArray?
                    ) {
                        if (playbackCookie != null && playbackCookie.isNotEmpty()) {
                            this@SabrSession.playbackCookie = playbackCookie
                        }
                    }

                    override fun onSabrRedirect(url: String) {
                        Log.d(TAG, "SabrRedirect -> $url")
                        currentUrl = url
                        redirected = true
                    }

                    override fun onSabrError(type: String, code: Int) {
                        Log.e(TAG, "SabrError type=$type code=$code")
                        sabrError = "SABR error $type ($code)"
                    }

                    override fun onStreamProtectionStatus(status: Int, maxRetries: Int) {
                        Log.d(TAG, "StreamProtectionStatus: status=$status maxRetries=$maxRetries")
                    }

                    override fun onFormatInitializationMetadata(
                        itag: Int,
                        endTimeMs: Long,
                        endSegmentNum: Long,
                        initStart: Int,
                        initEnd: Int,
                        indexStart: Int,
                        indexEnd: Int
                    ) {
                        tracks[itag]?.let { track ->
                            if (endSegmentNum > 0) {
                                track.endSegmentNum = endSegmentNum
                            }
                            if (indexEnd > 0 && track.nextSequentialOffset == 0L) {
                                track.nextSequentialOffset = (indexEnd + 1).toLong()
                            }
                        }
                    }

                    override fun onSabrContextUpdate(type: Int, value: ByteArray) {
                        sabrContexts[type] = value
                        unsentSabrContexts.remove(type)
                    }

                    override fun onSabrContextDiscard(type: Int) {
                        sabrContexts.remove(type)
                    }
                }
            )

            // Commit any segments that didn't receive an explicit MEDIA_END
            for (pending in pendingHeaders.values) {
                commitPendingSegment(pending)
            }

            if (sabrError != null) {
                throw IOException(sabrError)
            }
            if (!redirected) {
                return
            }
            redirects++
        }
        throw IOException("Too many SABR redirects")
    }

    private fun commitPendingSegment(pending: PendingSegment) {
        val bytes = pending.buffer.toByteArray()
        if (bytes.isEmpty()) return

        val track = tracks[pending.itag] ?: return
        if (pending.isInitSegment) {
            track.initSegment = bytes
            if (track.nextSequentialOffset < bytes.size) {
                track.nextSequentialOffset = bytes.size.toLong()
            }
            return
        }

        val offset = if (pending.startByteOffset > 0) {
            pending.startByteOffset
        } else {
            track.nextSequentialOffset
        }
        val seg = MediaSegment(
            segmentNum = pending.segmentNum,
            startMs = pending.startMs,
            durationMs = pending.durationMs,
            startByteOffset = offset,
            data = bytes
        )
        track.segmentsByOffset[offset] = seg
        if (seg.endByteOffsetExclusive > track.nextSequentialOffset) {
            track.nextSequentialOffset = seg.endByteOffsetExclusive
        }
        val segEndMs = pending.startMs + pending.durationMs
        if (segEndMs > track.maxBufferedMs) {
            track.maxBufferedMs = segEndMs
        }
        if (pending.segmentNum > track.maxSegmentNum) {
            track.maxSegmentNum = pending.segmentNum
        }
    }

    private fun buildRequestBytes(playerTimeMs: Long): ByteArray {
        val selectedAudio = selectedAudioItag?.let { tracks[it]?.formatSpec }
            ?.let { listOf(it) } ?: emptyList()
        val selectedVideo = selectedVideoItag?.let { tracks[it]?.formatSpec }
            ?.let { listOf(it) } ?: emptyList()

        val initFormats = mutableListOf<FormatSpec>()
        val bufferedRanges = mutableListOf<BufferedRangeSpec>()

        for (track in tracks.values) {
            if (track.initSegment == null) {
                initFormats.add(track.formatSpec)
            }
            if (track.maxSegmentNum > 0) {
                bufferedRanges.add(
                    BufferedRangeSpec(
                        track.formatSpec,
                        0L,
                        track.maxBufferedMs,
                        1,
                        track.maxSegmentNum
                    )
                )
            }
        }

        val trackBitfield = when {
            selectedAudio.isNotEmpty() && selectedVideo.isNotEmpty() -> 0
            selectedAudio.isNotEmpty() -> 1
            else -> 2
        }

        return SabrProtocolHelper.buildAbrRequest(
            config,
            playerTimeMs,
            trackBitfield,
            selectedAudio,
            selectedVideo,
            initFormats,
            bufferedRanges,
            playbackCookie,
            sabrContexts,
            unsentSabrContexts.toList()
        )
    }

    private fun appendSabrQueryParams(baseUrl: String): String {
        val sep = if (baseUrl.contains("?")) "&" else "?"
        val rn = requestNumber++
        val sb = StringBuilder(baseUrl)
            .append(sep).append("rn=").append(rn)
        if (!baseUrl.contains("cpn=") && !config.cpn.isNullOrEmpty()) {
            sb.append("&cpn=").append(config.cpn)
        }
        return sb.toString()
    }

    private class PendingSegment(
        val itag: Int,
        val isInitSegment: Boolean,
        val segmentNum: Int,
        val startMs: Long,
        val durationMs: Long,
        val startByteOffset: Long
    ) {
        val buffer = ByteArrayOutputStream()
    }

    companion object {
        private const val TAG = "SabrSession"
        private const val MAX_FETCH_ATTEMPTS = 8
        private const val MAX_REDIRECTS = 4
        private val PROTOBUF_MEDIA_TYPE = "application/x-protobuf".toMediaType()
    }
}
