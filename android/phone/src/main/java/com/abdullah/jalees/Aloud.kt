package com.abdullah.jalees

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.drawable.Icon
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMetadata
import android.media.MediaMuxer
import android.media.MediaPlayer
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import android.util.Log
import androidx.core.content.ContextCompat
import jalees.base.tr
import jalees.data.Library
import jalees.gemini.ReadAloud
import jalees.gemini.Speaker
import java.io.File
import java.util.Locale

/** What sounds while Jalees reads aloud: Gemini's files, the phone's own voice, the lock screen's player and the headphones' buttons. */
class PhoneSpeaker(private val app: Context) : Speaker {
    private val main = Handler(Looper.getMainLooper()); private val sound = app.getSystemService(AudioManager::class.java)
    private val spoken = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build()

    // the files

    private var player: MediaPlayer? = null; private var ready = false; private var wanted = 1f; /** paused before it was ready */ private var held = false
    override fun play(f: File, at: Double, speed: Float, over: (Boolean) -> Unit) { stop(); held = false; wanted = speed; val p = MediaPlayer(); player = p; ready = false; fun end(ok: Boolean) { if (player === p) { player = null; ready = false; p.release(); over(ok) } }
        try { p.setAudioAttributes(spoken); p.setWakeMode(app, PowerManager.PARTIAL_WAKE_LOCK); p.setDataSource(f.path); p.setOnCompletionListener { end(true) }; p.setOnErrorListener { _, a, b -> Log.w("jalees", "sound $a $b"); end(false); true }
            p.setOnPreparedListener { if (player !== p) return@setOnPreparedListener; ready = true; if (at > 0) p.seekTo((at * 1000).toLong(), MediaPlayer.SEEK_CLOSEST); if (!held) { focus(); p.start(); rate(p) } }; p.prepareAsync() } catch (e: Exception) { Log.w("jalees", "sound", e); main.post { end(false) } } }
    /** (setting a speed starts a paused player: only while it plays) */
    private fun rate(p: MediaPlayer) { try { if (wanted != p.playbackParams.speed) p.playbackParams = p.playbackParams.setSpeed(wanted).setPitch(1f) } catch (_: Exception) {} }
    override fun speed(v: Float) { wanted = v; player?.let { if (ready && it.isPlaying) rate(it) } }
    override val at get() = player?.takeIf { ready }?.let { try { it.currentPosition / 1000.0 } catch (_: IllegalStateException) { 0.0 } } ?: 0.0
    override val length get() = player?.takeIf { ready }?.let { try { it.duration / 1000.0 } catch (_: IllegalStateException) { 0.0 } } ?: 0.0
    override fun pause() { held = true; player?.let { if (ready && it.isPlaying) it.pause() }; if (saying != null) { saying = null; tts?.stop() } }
    override fun resume() { held = false; player?.let { if (ready) { focus(); it.start(); rate(it) } } }
    override fun stop() { player?.let { player = null; ready = false; try { it.release() } catch (_: Exception) {} }; if (saying != null) { saying = null; tts?.stop() } }

    // the phone's own voice

    private var tts: TextToSpeech? = null; private var up: Boolean? = null; private val waiting = ArrayList<() -> Unit>(); private var saying: Pair<String, (Boolean) -> Unit>? = null; private var n = 0
    private fun voiced(f: () -> Unit) { if (up != null) return f(); waiting.add(f); if (tts != null) return; tts = TextToSpeech(app) { s -> main.post { up = s == TextToSpeech.SUCCESS; if (up == true) tts?.setAudioAttributes(spoken); tts?.setOnUtteranceProgressListener(heard); waiting.toList().also { waiting.clear() }.forEach { it() } } } }
    private val heard = object : UtteranceProgressListener() { override fun onStart(id: String?) {}; override fun onDone(id: String?) = over(id, true); @Deprecated("old") override fun onError(id: String?) = over(id, false); override fun onError(id: String?, code: Int) { Log.w("jalees", "voice $code"); over(id, false) }
        private fun over(id: String?, ok: Boolean) { main.post { val s = saying; if (s != null && s.first == id) { saying = null; s.second(ok) } } } }
    override fun say(text: String, lang: String, voice: String, speed: Float, over: (Boolean) -> Unit) { val id = "r${++n}"; saying = id to over; voiced { if (saying?.first != id) return@voiced; val t = tts; if (up != true || t == null) { saying = null; return@voiced over(false) }; focus()
        val v = voices1(lang).let { l -> l.firstOrNull { it.name == voice } ?: l.firstOrNull() }; if (v != null) t.voice = v else if (t.setLanguage(Locale.forLanguageTag(if (lang == "ar") "ar-SA" else "en-US")) < 0) { saying = null; return@voiced over(false) }
        t.setSpeechRate(speed); if (t.speak(text.take(TextToSpeech.getMaxSpeechInputLength() - 1), TextToSpeech.QUEUE_FLUSH, null, id) != TextToSpeech.SUCCESS) { saying = null; over(false) } } }
    private fun voices1(lang: String): List<Voice> = try { tts?.voices?.filter { it.locale.language == lang && TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED !in (it.features ?: emptySet()) }?.sortedWith(compareBy({ it.isNetworkConnectionRequired }, { -it.quality }, { it.name })) ?: emptyList() } catch (_: Exception) { emptyList() }
    override fun voices(lang: String): List<Pair<String, String>> { voiced {}; return voices1(lang).mapIndexed { i, v -> v.name to (if (lang == "ar") "صوت {}" else "صوت إنجليزي {}").tr.replace("{}", "${i + 1}") + " · " + v.locale.displayCountry + (if (v.quality >= Voice.QUALITY_VERY_HIGH) " · " + "ممتاز".tr else if (v.quality >= Voice.QUALITY_HIGH) " · " + "محسّن".tr else "") } }

    // the samples, as a tenth of their size

    override fun keep(pcm: ByteArray, rate: Int, to: File): Boolean { val part = File(to.path + ".part"); var c: MediaCodec? = null; var m: MediaMuxer? = null
        return try { val f = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, rate, 1).apply { setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC); setInteger(MediaFormat.KEY_BIT_RATE, 48_000); setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 16_384) }
            c = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC).apply { configure(f, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE); start() }; m = MediaMuxer(part.path, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4); val info = MediaCodec.BufferInfo(); var at = 0; var fed = false; var track = -1
            while (true) { if (!fed) { val i = c.dequeueInputBuffer(10_000); if (i >= 0) { val b = c.getInputBuffer(i)!!; val k = minOf(b.capacity(), pcm.size - at) / 2 * 2; val t = at / 2 * 1_000_000L / rate; b.clear(); b.put(pcm, at, k); at += k; fed = pcm.size - at < 2; c.queueInputBuffer(i, 0, k, t, if (fed) MediaCodec.BUFFER_FLAG_END_OF_STREAM else 0) } }
                val o = c.dequeueOutputBuffer(info, 10_000); if (o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) { track = m.addTrack(c.outputFormat); m.start() } else if (o >= 0) { val b = c.getOutputBuffer(o)!!; if (info.size > 0 && track >= 0 && info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0) m.writeSampleData(track, b, info); c.releaseOutputBuffer(o, false); if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break } }
            m.stop(); m.release(); m = null; part.renameTo(to) } catch (e: Exception) { Log.w("jalees", "keep", e); part.delete(); false } finally { try { c?.release() } catch (_: Exception) {}; try { m?.release() } catch (_: Exception) {} } }

    // others' sound, the headphones

    private var byCall = false
    private val turns = AudioManager.OnAudioFocusChangeListener { g -> when (g) { AudioManager.AUDIOFOCUS_LOSS -> { byCall = false; ReadAloud.pause() }; AudioManager.AUDIOFOCUS_LOSS_TRANSIENT, AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> if (ReadAloud.playing) { byCall = true; ReadAloud.pause() }; AudioManager.AUDIOFOCUS_GAIN -> if (byCall) { byCall = false; ReadAloud.resume() } } }
    private val ask = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN).setAudioAttributes(spoken).setWillPauseWhenDucked(true).setOnAudioFocusChangeListener(turns, main).build()
    private fun focus() { sound?.requestAudioFocus(ask) }
    /** the headphones came off: it stops there, as music does */
    private val off = object : BroadcastReceiver() { override fun onReceive(c: Context?, i: Intent?) { ReadAloud.pause() } }; private var watching = false

    // the lock screen

    private var session: MediaSession? = null
    override fun shown(title: String?, novel: String, cover: String?, playing: Boolean) { if (title == null) { session?.run { isActive = false; release() }; session = null; sound?.abandonAudioFocusRequest(ask); if (watching) { watching = false; app.unregisterReceiver(off) }; AloudService.set(app, null); return }
        if (!watching) { watching = true; ContextCompat.registerReceiver(app, off, IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY), ContextCompat.RECEIVER_NOT_EXPORTED) }
        val s = session ?: MediaSession(app, "jalees").also { session = it; it.setCallback(object : MediaSession.Callback() { override fun onPlay() = ReadAloud.resume(); override fun onPause() = ReadAloud.pause(); override fun onStop() = ReadAloud.stop(); override fun onSkipToNext() = ReadAloud.skip(1); override fun onSkipToPrevious() = ReadAloud.skip(-1) }, main); it.isActive = true }
        val art = Library.imageBytes(cover)?.let { d -> try { BitmapFactory.decodeByteArray(d, 0, d.size)?.let { b -> val k = minOf(1f, 512f / maxOf(b.width, b.height)); Bitmap.createScaledBitmap(b, (b.width * k).toInt().coerceAtLeast(1), (b.height * k).toInt().coerceAtLeast(1), true) } } catch (_: OutOfMemoryError) { null } }
        s.setMetadata(MediaMetadata.Builder().putString(MediaMetadata.METADATA_KEY_TITLE, title).putString(MediaMetadata.METADATA_KEY_ARTIST, novel).apply { if (art != null) putBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART, art) }.build())
        s.setPlaybackState(PlaybackState.Builder().setActions(PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PAUSE or PlaybackState.ACTION_PLAY_PAUSE or PlaybackState.ACTION_SKIP_TO_NEXT or PlaybackState.ACTION_SKIP_TO_PREVIOUS or PlaybackState.ACTION_STOP).setState(if (playing) PlaybackState.STATE_PLAYING else PlaybackState.STATE_PAUSED, PlaybackState.PLAYBACK_POSITION_UNKNOWN, 1f).build())
        AloudService.set(app, AloudService.Shown(title, novel, art, playing, s.sessionToken)) }
}

/** The reading goes on with the phone locked while this stands, with its player among the notifications. */
class AloudService : Service() {
    class Shown(val title: String, val novel: String, val art: Bitmap?, val playing: Boolean, val token: MediaSession.Token)
    override fun onBind(intent: Intent?): IBinder? = null
    override fun onStartCommand(i: Intent?, flags: Int, startId: Int): Int { when (i?.action) { "toggle" -> ReadAloud.toggle(); "next" -> ReadAloud.skip(1); "back" -> ReadAloud.skip(-1); "stop" -> ReadAloud.stop() }
        up = this; val s = last; if (s == null) { end(); return START_NOT_STICKY }; try { if (Build.VERSION.SDK_INT >= 29) startForeground(ID, build(this, s), ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK) else startForeground(ID, build(this, s)) } catch (e: Exception) { Log.w("jalees", "aloud", e) }; return START_NOT_STICKY }
    private fun end() { up = null; stopForeground(STOP_FOREGROUND_REMOVE); stopSelf() }
    override fun onDestroy() { if (up === this) up = null; super.onDestroy() }
    /** swiped away from the recent apps: the book goes with it */
    override fun onTaskRemoved(i: Intent?) { ReadAloud.stop(); super.onTaskRemoved(i) }
    companion object { private const val ID = 79; private var up: AloudService? = null; private var last: Shown? = null
        fun set(c: Context, s: Shown?) { last = s; if (s == null) { up?.end(); return }; if (up != null) c.getSystemService(NotificationManager::class.java)?.let { try { it.notify(ID, build(c, s)) } catch (_: SecurityException) {} } else try { c.startForegroundService(Intent(c, AloudService::class.java)) } catch (e: Exception) { Log.w("jalees", "aloud", e) } }
        private fun act(c: Context, icon: Int, t: String, a: String) = Notification.Action.Builder(Icon.createWithResource(c, icon), t.tr, PendingIntent.getService(c, a.hashCode(), Intent(c, AloudService::class.java).setAction(a), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)).build()
        private fun build(c: Context, s: Shown): Notification = Notification.Builder(c, App.ALOUD).setSmallIcon(R.drawable.ic_stat).setColor(0xFF1D564C.toInt()).setContentTitle(s.title).setContentText(s.novel).setLargeIcon(s.art).setOngoing(s.playing).setOnlyAlertOnce(true).setShowWhen(false).setVisibility(Notification.VISIBILITY_PUBLIC).setCategory(Notification.CATEGORY_TRANSPORT).setContentIntent(SessionNote.open(c, "wird://aloud", ID))
            .addAction(act(c, android.R.drawable.ic_media_previous, "الفقرة السابقة", "back")).addAction(act(c, if (s.playing) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play, if (s.playing) "إيقاف مؤقت" else "تشغيل", "toggle")).addAction(act(c, android.R.drawable.ic_media_next, "الفقرة التالية", "next")).addAction(act(c, android.R.drawable.ic_menu_close_clear_cancel, "إيقاف القراءة الصوتية", "stop")).setStyle(Notification.MediaStyle().setMediaSession(s.token).setShowActionsInCompactView(0, 1, 2)).build()
    }
}
