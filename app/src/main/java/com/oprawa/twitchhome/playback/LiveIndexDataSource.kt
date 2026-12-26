package com.oprawa.twitchhome.playback

import android.net.Uri
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.ByteArrayDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import com.oprawa.twitchhome.data.LiveSource
import java.io.ByteArrayOutputStream

/** Reuse the initial manifest of this exact session, then fetch every rendition live. */
@androidx.annotation.OptIn(UnstableApi::class)
internal class LiveIndexDataSource(
    private val network: DataSource,
    private val session: LiveSource,
) : DataSource by network {
    private var handoff: ByteArrayDataSource? = null
    private var capture: ByteArrayOutputStream? = null
    private var requestId = 0L

    override fun open(dataSpec: DataSpec): Long {
        if (dataSpec.uri.toString() != session.url || dataSpec.position != 0L ||
            dataSpec.length != C.LENGTH_UNSET.toLong() || dataSpec.httpMethod != DataSpec.HTTP_METHOD_GET) {
            return network.open(dataSpec)
        }
        val request = session.begin()
        if (request.index != null) {
            android.util.Log.i("TwitchPlayback", "live_index_handoff=1")
            return ByteArrayDataSource(request.index).also { handoff = it }.open(dataSpec)
        }
        val size = network.open(dataSpec)
        // A redirected playlist may have relative URIs based on a different URL.
        if (network.uri == dataSpec.uri && size <= LiveSource.MAX_MASTER_BYTES) {
            requestId = request.id
            capture = ByteArrayOutputStream(8192)
        }
        return size
    }

    override fun getUri(): Uri? = handoff?.uri ?: network.uri

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        handoff?.let { return it.read(buffer, offset, length) }
        val count = network.read(buffer, offset, length)
        val sink = capture ?: return count
        when {
            count == C.RESULT_END_OF_INPUT -> {
                capture = null
                session.loaded(requestId, sink.toByteArray())
            }
            count > LiveSource.MAX_MASTER_BYTES - sink.size() -> capture = null
            count > 0 -> sink.write(buffer, offset, count)
        }
        return count
    }

    override fun close() {
        capture = null
        val local = handoff
        handoff = null
        if (local != null) local.close() else network.close()
    }
}
