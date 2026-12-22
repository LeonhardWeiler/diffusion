package io.github.leonhardweiler.diffusion.manager

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.MediaRecorder
import android.os.Build
import android.os.SystemClock
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

private const val TAG = "Audio"

const val VOICE = "Voice"

private const val BITS_PER_SECOND = 32_000

private const val TOO_SHORT_MS = 1_000

private val speech = AudioAttributes.Builder()
    .setUsage(AudioAttributes.USAGE_MEDIA)
    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
    .build()

/** The recorder and the player each have one, so starting one ends the other, as a call does. */
private class AudioFocus(context: Context, gain: Int, onLost: () -> Unit) {
    private val manager = context.getSystemService(AudioManager::class.java)

    private val request = AudioFocusRequest.Builder(gain)
        .setAudioAttributes(speech)
        .setOnAudioFocusChangeListener {
            if (it == AudioManager.AUDIOFOCUS_LOSS || it == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT) onLost()
        }
        .build()

    fun take() = manager.requestAudioFocus(request) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED

    fun leave() {
        manager.abandonAudioFocusRequest(request)
    }
}

/** Records voice messages into [attachments]. */
class Recorder(private val context: Context, private val scope: CoroutineScope, private val attachments: Attachments) {
    private class Running(val media: MediaRecorder, val file: File)

    private val focus = AudioFocus(context, AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_EXCLUSIVE, ::startStop)
    private val changing = Mutex()
    private var running: Running? = null

    private val _since = MutableStateFlow<Long?>(null)

    /** In [SystemClock.elapsedRealtime], null while nothing is recorded. */
    val since: StateFlow<Long?> = _since

    suspend fun start(): Result<Unit> = withContext(Dispatchers.IO) {
        changing.withLock {
            if (running != null) return@withLock Result.success(Unit)

            // an ogg file can be played up to where it ends, an mp4 file is lost if it is not closed
            val file = attachments.newTaken("$VOICE.ogg")
            val media = newMediaRecorder()

            runCatching {
                check(focus.take()) { "another app is using the audio" }
                media.setOnErrorListener { _, _, _ -> startStop() }
                media.setAudioSource(MediaRecorder.AudioSource.MIC)
                media.setOutputFormat(MediaRecorder.OutputFormat.OGG)
                media.setAudioEncoder(MediaRecorder.AudioEncoder.OPUS)
                media.setAudioSamplingRate(48_000)
                media.setAudioEncodingBitRate(BITS_PER_SECOND)
                media.setOutputFile(file)
                media.prepare()
                media.start()
                running = Running(media, file)
                _since.value = SystemClock.elapsedRealtime()
            }.onFailure {
                Log.e(TAG, "could not record", it)
                media.release()
                focus.leave()
                file.delete()
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun newMediaRecorder() =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) MediaRecorder(context) else MediaRecorder()

    /** What was recorded is attached. */
    suspend fun stop(): Unit = withContext(Dispatchers.IO) {
        changing.withLock {
            val (media, file) = running?.run { media to file } ?: return@withLock
            val length = SystemClock.elapsedRealtime() - (_since.value ?: 0)

            runCatching { media.stop() }.onFailure {
                Log.w(TAG, "the recording did not end well", it)
                if (length < TOO_SHORT_MS) file.delete()
            }
            media.release()
            focus.leave()
            attachments.addTaken()
            running = null
            _since.value = null
        }
    }

    fun startStop() {
        scope.launch { stop() }
    }
}

/** Plays one recording at a time. Only for the main thread. */
class Player(context: Context, private val scope: CoroutineScope, private val onFailed: () -> Unit) {
    private val focus = AudioFocus(context, AudioManager.AUDIOFOCUS_GAIN_TRANSIENT, ::pause)
    private var media: MediaPlayer? = null

    /** The recording that plays or is paused. A new tag moves the file, so its folder does not count. */
    var fileName by mutableStateOf<String?>(null)
        private set

    var isPlaying by mutableStateOf(false)
        private set

    val position: Int get() = if (fileName == null) 0 else media?.currentPosition ?: 0

    fun toggle(path: String) = when {
        path.substringAfterLast('/') != fileName -> open(path)
        isPlaying -> pause()
        else -> play()
    }

    private fun open(path: String) {
        close()
        val opened = MediaPlayer()
        media = opened

        scope.launch {
            val ready = withContext(Dispatchers.IO) {
                runCatching {
                    opened.setAudioAttributes(speech)
                    opened.setDataSource(path)
                    opened.prepare()
                }
            }
            if (media !== opened) return@launch

            ready.onFailure {
                Log.w(TAG, "could not play a recording", it)
                fail()
            }.onSuccess {
                opened.setOnErrorListener { _, _, _ -> fail(); true }
                opened.setOnCompletionListener { close() }
                fileName = path.substringAfterLast('/')
                play()
            }
        }
    }

    private fun fail() {
        close()
        onFailed()
    }

    private fun play() {
        if (!focus.take()) return onFailed()
        media?.start()
        isPlaying = true
    }

    fun pause() {
        if (!isPlaying) return
        media?.pause()
        isPlaying = false
        focus.leave()
    }

    fun seekTo(position: Int) {
        media?.seekTo(position.toLong(), MediaPlayer.SEEK_CLOSEST)
    }

    fun close() {
        pause()
        media?.release()
        media = null
        fileName = null
    }
}
