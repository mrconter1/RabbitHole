package com.rabbithole.app.feature.morse

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.text.DateFormat
import java.util.Date
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/** What the article screen shows while Morse plays. */
data class MorseState(
    val playing: Boolean = false,
    val title: String = "",
    val word: String = "",
    val wordIndex: Int = 0,
    val wordCount: Int = 0,
    val charWpm: Int = 0,
    val endsAtMs: Long = 0,
)

/**
 * Plays article text as Morse tones. A foreground media service, so it keeps playing
 * with the screen off (the phone's app freezer stops ordinary background work), and it
 * stops by itself at the sleep timer.
 */
class MorseService : Service() {

    @Volatile private var stopRequested = false
    private var worker: Thread? = null
    private var wakeLock: PowerManager.WakeLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            finish()
            return START_NOT_STICKY
        }
        val text = pendingText ?: run { stopSelf(); return START_NOT_STICKY }
        pendingText = null
        val title = intent?.getStringExtra(EXTRA_TITLE).orEmpty()
        val cfg = config
        val startedAt = System.currentTimeMillis()
        val endsAt = startedAt + cfg.minutes * 60_000L
        this.title = title

        startForegroundCompat(notification(title, endsAt))

        // Replace any article already playing.
        stopRequested = true
        worker?.join(1_000)
        stopRequested = false

        wakeLock?.let { if (it.isHeld) it.release() }
        wakeLock = getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "rabbithole:morse")
            .apply { acquire(MAX_MINUTES * 60_000L + 60_000L) } // the timer can be raised while playing

        val words = MorseCode.indexedWords(text)
        val total = (words.lastOrNull()?.first ?: -1) + 1
        _state.value = MorseState(true, title, "", -1, total, cfg.charWpm, endsAt)
        worker = Thread({ play(words, startedAt) }, "morse").apply { start() }
        return START_NOT_STICKY
    }

    private var title = ""

    private fun play(words: List<Pair<Int, String>>, startedAt: Long) {
        val rate = 22_050
        val minBuf = AudioTrack.getMinBufferSize(rate, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT)
        val track = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build(),
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setSampleRate(rate)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .build(),
            )
            .setBufferSizeInBytes(maxOf(minBuf, rate / 5 * 2)) // ~0.2 s, so Stop is quick
            .setTransferMode(AudioTrack.MODE_STREAM)
            .build()

        // Settings can change while playing; they are picked up at the next word.
        var used = config
        var t = MorseCode.timing(used.charWpm, used.effectiveWpm)
        var dit = tone(t.ditMs, used.toneHz, rate)
        var dah = tone(3 * t.ditMs, used.toneHz, rate)
        var endsAt = startedAt + used.minutes * 60_000L
        val silence = ShortArray(rate / 20) // 50 ms slices, so Stop is heard within a slice
        fun gap(ms: Double) {
            var left = (ms * rate / 1000).roundToInt()
            while (left > 0 && !stopRequested) {
                val n = minOf(left, silence.size)
                track.write(silence, 0, n)
                left -= n
            }
        }

        try {
            track.play()
            gap(300.0)
            for ((i, w) in words) {
                val now = config
                if (now != used) {
                    if (now.charWpm != used.charWpm || now.effectiveWpm != used.effectiveWpm || now.toneHz != used.toneHz) {
                        t = MorseCode.timing(now.charWpm, now.effectiveWpm)
                        dit = tone(t.ditMs, now.toneHz, rate)
                        dah = tone(3 * t.ditMs, now.toneHz, rate)
                    }
                    if (now.minutes != used.minutes) {
                        endsAt = startedAt + now.minutes * 60_000L
                        runCatching {
                            getSystemService(NotificationManager::class.java)
                                .notify(NOTIFICATION_ID, notification(title, endsAt))
                        }
                    }
                    used = now
                    _state.value = _state.value.copy(charWpm = now.charWpm, endsAtMs = endsAt)
                }
                if (stopRequested || System.currentTimeMillis() >= endsAt) break
                _state.value = _state.value.copy(word = w, wordIndex = i)
                for ((isTone, ms) in MorseCode.elements(w, t)) {
                    if (stopRequested) break
                    if (isTone) {
                        val buf = if (ms > t.ditMs * 1.5) dah else dit
                        track.write(buf, 0, buf.size)
                    } else gap(ms)
                }
                gap(t.wordGapMs)
            }
            if (!stopRequested) gap(200.0) // let the last tone leave the buffer
        } catch (e: Exception) {
            Log.w(TAG, "playback failed", e)
        } finally {
            runCatching { track.pause(); track.flush() }
            track.release()
        }
        if (!stopRequested) {
            // Reached the end of the text or the sleep timer.
            ContextCompat.getMainExecutor(this).execute { finish() }
        }
    }

    /** A sine tone with 5 ms raised-cosine edges, so keying does not click. */
    private fun tone(ms: Double, hz: Int, rate: Int): ShortArray {
        val n = (ms * rate / 1000).roundToInt()
        val ramp = minOf((0.005 * rate).toInt(), n / 2)
        return ShortArray(n) { i ->
            val env = when {
                i < ramp -> 0.5 * (1 - cos(PI * i / ramp))
                i >= n - ramp -> 0.5 * (1 - cos(PI * (n - 1 - i) / ramp))
                else -> 1.0
            }
            (sin(2 * PI * hz * i / rate) * env * 0.6 * Short.MAX_VALUE).toInt().toShort()
        }
    }

    private fun finish() {
        stopRequested = true
        _state.value = MorseState()
        wakeLock?.let { if (it.isHeld) it.release() }
        wakeLock = null
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        stopRequested = true
        _state.value = MorseState()
        wakeLock?.let { if (it.isHeld) it.release() }
        super.onDestroy()
    }

    private fun startForegroundCompat(n: android.app.Notification) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTIFICATION_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
        } else {
            startForeground(NOTIFICATION_ID, n)
        }
    }

    private fun notification(title: String, endsAt: Long): android.app.Notification {
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL, "Morse playback", NotificationManager.IMPORTANCE_LOW),
        )
        val stop = PendingIntent.getService(
            this, 0,
            Intent(this, MorseService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val at = DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(endsAt))
        return NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(android.R.drawable.ic_media_play)
            .setContentTitle("Morse: $title")
            .setContentText("Stops at $at")
            .setOngoing(true)
            .addAction(android.R.drawable.ic_media_pause, "Stop", stop)
            .build()
    }

    companion object {
        private const val TAG = "MorseService"
        private const val CHANNEL = "morse"
        private const val NOTIFICATION_ID = 4201
        private const val ACTION_PLAY = "play"
        private const val ACTION_STOP = "stop"
        private const val EXTRA_TITLE = "title"
        const val MAX_MINUTES = 120

        data class Config(val charWpm: Int, val effectiveWpm: Int, val toneHz: Int, val minutes: Int)

        @Volatile private var config = Config(25, 15, 600, 30)

        /** New speed, tone or timer; a playing article picks it up at its next word. */
        fun update(charWpm: Int, effectiveWpm: Int, toneHz: Int, minutes: Int) {
            config = Config(charWpm, minOf(effectiveWpm, charWpm), toneHz, minutes.coerceIn(1, MAX_MINUTES))
        }

        /** Article text can exceed the Intent size limit, so it is handed over here. */
        @Volatile private var pendingText: String? = null

        private val _state = MutableStateFlow(MorseState())
        val state: StateFlow<MorseState> = _state.asStateFlow()

        fun start(
            context: Context, title: String, text: String,
            charWpm: Int, effectiveWpm: Int, toneHz: Int, minutes: Int,
        ) {
            pendingText = text
            update(charWpm, effectiveWpm, toneHz, minutes)
            val i = Intent(context, MorseService::class.java)
                .setAction(ACTION_PLAY)
                .putExtra(EXTRA_TITLE, title)
            ContextCompat.startForegroundService(context, i)
        }

        fun stop(context: Context) {
            if (!_state.value.playing) return
            context.startService(Intent(context, MorseService::class.java).setAction(ACTION_STOP))
        }
    }
}
