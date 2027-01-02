package com.abdullah.jalees

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import java.io.ByteArrayOutputStream
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Ambient sounds: the loops are decoded once to raw audio and streamed round and round, so there's no gap at the seam.
 * They mix with other audio (an audiobook keeps playing). SoundService keeps them going with the screen off.
 */
object Ambient {
    private class Pcm(val data: ByteArray, val rate: Int, val channels: Int)

    private class Loop(val ctx: Context, val kind: String, @Volatile var vol: Float) : Thread("jalees-sound") {
        @Volatile var on = true
        @Volatile var track: AudioTrack? = null

        override fun run() {
            val pcm = cached(ctx, kind) ?: return
            if (!on) return
            val mask = if (pcm.channels == 1) AudioFormat.CHANNEL_OUT_MONO else AudioFormat.CHANNEL_OUT_STEREO
            val at = try {
                val minBuf = AudioTrack.getMinBufferSize(pcm.rate, mask, AudioFormat.ENCODING_PCM_16BIT)
                AudioTrack.Builder()
                    .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
                    .setAudioFormat(AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT).setSampleRate(pcm.rate).setChannelMask(mask).build())
                    .setBufferSizeInBytes(max(minBuf * 4, 65536))
                    .setTransferMode(AudioTrack.MODE_STREAM)
                    .build()
            } catch (e: Exception) {
                return
            }
            track = at
            try {
                at.setVolume(vol)
                at.play()
                var pos = 0
                val frame = 2 * pcm.channels
                val chunk = 16384 - 16384 % frame
                while (on) {
                    val n = min(chunk, pcm.data.size - pos)
                    val w = at.write(pcm.data, pos, n)
                    if (w < 0) break
                    pos += w
                    if (pos >= pcm.data.size) pos = 0
                }
            } catch (_: Exception) {
            } finally {
                try {
                    at.pause()
                    at.flush()
                    at.release()
                } catch (_: Exception) {
                }
                track = null
            }
        }

        fun halt() {
            on = false
            try {
                track?.pause()
                track?.flush()
            } catch (_: Exception) {
            }
        }
    }

    private var loop: Loop? = null
    private var volume = 0.6f
    private var cache: Pair<String, Pcm>? = null

    val playing: Boolean get() = loop?.on == true

    @Synchronized
    fun play(ctx: Context, kind: String, vol: Float) {
        volume = vol
        val cur = loop
        if (cur != null && cur.on && cur.kind == kind) {
            setVolume(vol)
            return
        }
        cur?.halt()
        val l = Loop(ctx.applicationContext, kind, vol)
        loop = l
        l.start()
    }

    @Synchronized
    fun setVolume(v: Float) {
        volume = v.coerceIn(0f, 1f)
        loop?.let {
            it.vol = volume
            try {
                it.track?.setVolume(volume)
            } catch (_: Exception) {
            }
        }
    }

    @Synchronized
    fun stop() {
        loop?.halt()
        loop = null
    }

    private fun cached(ctx: Context, kind: String): Pcm? {
        synchronized(this) { cache?.let { if (it.first == kind) return it.second } }
        val p = decode(ctx, kind) ?: return null
        synchronized(this) { cache = kind to p }
        return p
    }

    private fun decode(ctx: Context, kind: String): Pcm? {
        @Suppress("DiscouragedApi")
        val res = ctx.resources.getIdentifier(kind, "raw", ctx.packageName)
        if (res == 0) return null
        val ex = MediaExtractor()
        var codec: MediaCodec? = null
        try {
            ctx.resources.openRawResourceFd(res).use { fd -> ex.setDataSource(fd.fileDescriptor, fd.startOffset, fd.length) }
            var track = -1
            for (i in 0 until ex.trackCount) {
                if (ex.getTrackFormat(i).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true) {
                    track = i
                    break
                }
            }
            if (track < 0) return null
            ex.selectTrack(track)
            val fmt = ex.getTrackFormat(track)
            var rate = fmt.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            var channels = fmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            val c = MediaCodec.createDecoderByType(fmt.getString(MediaFormat.KEY_MIME) ?: return null)
            codec = c
            c.configure(fmt, null, null, 0)
            c.start()
            val out = ByteArrayOutputStream()
            val info = MediaCodec.BufferInfo()
            var inDone = false
            var outDone = false
            var idle = 0
            while (!outDone && idle < 500) {
                if (!inDone) {
                    val ii = c.dequeueInputBuffer(10000)
                    if (ii >= 0) {
                        val buf = c.getInputBuffer(ii)
                        val n = if (buf != null) ex.readSampleData(buf, 0) else -1
                        if (n < 0) {
                            c.queueInputBuffer(ii, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inDone = true
                        } else {
                            c.queueInputBuffer(ii, 0, n, ex.sampleTime, 0)
                            ex.advance()
                        }
                    }
                }
                val oi = c.dequeueOutputBuffer(info, 10000)
                when {
                    oi >= 0 -> {
                        idle = 0
                        val buf = c.getOutputBuffer(oi)
                        if (buf != null && info.size > 0) {
                            val chunk = ByteArray(info.size)
                            buf.position(info.offset)
                            buf.get(chunk, 0, info.size)
                            out.write(chunk)
                        }
                        c.releaseOutputBuffer(oi, false)
                        if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) outDone = true
                    }
                    oi == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        val of = c.outputFormat
                        rate = of.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                        channels = of.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                    }
                    else -> idle++
                }
            }
            val data = trim(out.toByteArray(), channels)
            return if (data.isEmpty()) null else Pcm(data, rate, channels)
        } catch (e: Exception) {
            return null
        } finally {
            try {
                codec?.stop()
            } catch (_: Exception) {
            }
            codec?.release()
            ex.release()
        }
    }

    /** The encoder's silent lead-in and tail would make a tiny gap at the seam: drop near-silent frames at both ends. */
    private fun trim(d: ByteArray, channels: Int): ByteArray {
        val frame = 2 * max(1, channels)
        val frames = d.size / frame
        if (frames < 8192) return d
        fun loud(f: Int): Boolean {
            for (ch in 0 until channels) {
                val i = f * frame + ch * 2
                val s = (d[i].toInt() and 0xff) or (d[i + 1].toInt() shl 8)
                if (abs(s.toShort().toInt()) > 24) return true
            }
            return false
        }
        var a = 0
        while (a < 4096 && !loud(a)) a++
        var b = frames - 1
        while (frames - 1 - b < 4096 && b > a && !loud(b)) b--
        return d.copyOfRange(a * frame, (b + 1) * frame)
    }
}
