package io.github.leonhardweiler.diffusion.manager

import android.Manifest
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.os.Build
import android.os.Bundle
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.speech.RecognitionListener
import android.speech.RecognitionSupport
import android.speech.RecognitionSupportCallback
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.system.ErrnoException
import android.system.Os
import android.system.OsConstants
import android.util.Log
import androidx.annotation.RequiresApi
import io.github.leonhardweiler.diffusion.data.index.speechLanguage
import io.github.leonhardweiler.diffusion.helper.NetworkMonitor
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.FileDescriptor
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Locale

private const val TAG = "SpeechReader"

/** Works on the phone only. The one that is set in the system may send the recording away. */
private val service = ComponentName(
    "com.google.android.tts",
    "com.google.android.apps.speech.tts.googletts.service.GoogleTTSRecognitionService",
)

/** Times real time. It fails on longer recordings if they come faster. */
private const val SPEED = 4

/** Real time at first: it says it is ready before it is, and fails if too much waits by then. */
private const val LOADING_MS = 5_000L

private const val HEARD_MS = 10 * 60_000L
private const val SPARE_MS = 30_000L
private const val SUPPORT_MS = 10_000L
private const val CODEC_WAIT_US = 10_000L
private const val FULL_PIPE_MS = 20L

class SpeechReader(private val context: Context, private val networkMonitor: NetworkMonitor) {

    /** What is said in the first 10 minutes. Empty if nothing is or [path] is no recording, null if it failed. */
    suspend fun textIn(path: String): String? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) throw NotNow("needs Android 13")
        if (context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED)
            throw NotNow("the microphone is not allowed")
        if (runCatching { context.packageManager.getServiceInfo(service, 0) }.isFailure)
            throw NotNow("no speech service")

        return withContext(Dispatchers.Main) {
            val recognizer = SpeechRecognizer.createSpeechRecognizer(context, service)
            try {
                val language = languageOf(recognizer)
                withTimeoutOrNull(HEARD_MS / SPEED + SPARE_MS) { hear(recognizer, language, path) }
                    ?: throw NotNow("the speech service does not answer")
            } finally {
                recognizer.destroy()
            }
        }.getOrNull()
    }

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    private suspend fun languageOf(recognizer: SpeechRecognizer): String {
        val asked = CompletableDeferred<RecognitionSupport>()
        recognizer.checkRecognitionSupport(intentFor(language = null), context.mainExecutor, object : RecognitionSupportCallback {
            override fun onSupportResult(support: RecognitionSupport) {
                asked.complete(support)
            }

            // the result can still come after it
            override fun onError(error: Int) = Unit
        })
        val support = withTimeoutOrNull(SUPPORT_MS) { asked.await() } ?: throw NotNow("the speech languages are unknown")

        val wanted = Locale.getDefault()
        speechLanguage(wanted, support.installedOnDeviceLanguages)?.let { return it }

        val missing = speechLanguage(wanted, support.supportedOnDeviceLanguages) ?: throw NotNow("no speech in this language")
        if (missing !in support.pendingOnDeviceLanguages && networkMonitor.awaitOnline(wifiOnly = true))
            recognizer.triggerModelDownload(intentFor(missing))
        throw NotNow("the speech language is not there yet")
    }

    private fun intentFor(language: String?) = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
        .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
        .putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
        .apply { language?.let { putExtra(RecognizerIntent.EXTRA_LANGUAGE, it) } }

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    private suspend fun hear(recognizer: SpeechRecognizer, language: String, path: String): Result<String?> = coroutineScope {
        val (source, sink) = ParcelFileDescriptor.createPipe()
        val sampleRate = CompletableDeferred<Int?>()

        val feeding = launch(Dispatchers.IO) {
            runCatching { sink.use { decode(path, sampleRate, it.fileDescriptor) } }.onFailure {
                ensureActive()
                Log.w(TAG, "could not decode a recording to its end: ${it.javaClass.simpleName}")
                if (it is MediaCodec.CodecException) sampleRate.completeExceptionally(NotNow("no decoder"))
            }
            sampleRate.complete(null)
        }

        try {
            val rate = sampleRate.await() ?: return@coroutineScope Result.success("")
            val heard = Heard()
            recognizer.setRecognitionListener(heard)
            recognizer.startListening(
                intentFor(language)
                    .putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE, source)
                    .putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_CHANNEL_COUNT, 1)
                    .putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_ENCODING, AudioFormat.ENCODING_PCM_16BIT)
                    .putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_SAMPLING_RATE, rate)
                    .putExtra(RecognizerIntent.EXTRA_SEGMENTED_SESSION, RecognizerIntent.EXTRA_AUDIO_SOURCE)
            )
            Result.success(heard.text.await())
        } finally {
            feeding.cancel()
            source.close()
        }
    }
}

private class Heard : RecognitionListener {
    val text = CompletableDeferred<String?>()
    private val segments = mutableListOf<String>()

    private fun add(results: Bundle) {
        results.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()
            ?.trim()?.takeIf { it.isNotEmpty() }?.let(segments::add)
    }

    private fun end() {
        text.complete(segments.joinToString(" "))
    }

    override fun onSegmentResults(segmentResults: Bundle) = add(segmentResults)

    override fun onEndOfSegmentedSession() = end()

    override fun onResults(results: Bundle) {
        add(results)
        end()
    }

    override fun onError(error: Int) {
        when (error) {
            SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> end()
            SpeechRecognizer.ERROR_CLIENT, SpeechRecognizer.ERROR_AUDIO -> {
                Log.w(TAG, "could not hear a recording: $error")
                text.complete(null)
            }
            else -> text.completeExceptionally(NotNow("the speech service failed with $error"))
        }
    }

    override fun onReadyForSpeech(params: Bundle?) = Unit
    override fun onBeginningOfSpeech() = Unit
    override fun onRmsChanged(rmsdB: Float) = Unit
    override fun onBufferReceived(buffer: ByteArray?) = Unit
    override fun onEndOfSpeech() = Unit
    override fun onPartialResults(partialResults: Bundle?) = Unit
    override fun onEvent(eventType: Int, params: Bundle?) = Unit
}

/** Into 16 bit mono at [SPEED]. [sampleRate] is known with the first sound and stays open if there is none. */
private suspend fun decode(path: String, sampleRate: CompletableDeferred<Int?>, sink: FileDescriptor) {
    // a write that waits for a reader which never comes could not be cancelled
    Os.fcntlInt(sink, OsConstants.F_SETFL, OsConstants.O_NONBLOCK)

    val extractor = MediaExtractor()
    var codec: MediaCodec? = null

    try {
        extractor.setDataSource(path)
        val track = (0 until extractor.trackCount).find {
            extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME).orEmpty().startsWith("audio/")
        } ?: return
        extractor.selectTrack(track)

        val format = extractor.getTrackFormat(track)
        val decoder = MediaCodec.createDecoderByType(format.getString(MediaFormat.KEY_MIME).orEmpty())
        codec = decoder
        decoder.configure(format, null, null, 0)
        decoder.start()

        val info = MediaCodec.BufferInfo()
        var startedAt = 0L
        var samples = 0L
        var isReadToEnd = false

        while (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM == 0) {
            if (!isReadToEnd) {
                val index = decoder.dequeueInputBuffer(CODEC_WAIT_US)
                val size = if (index < 0) 0 else decoder.getInputBuffer(index)?.let { extractor.readSampleData(it, 0) } ?: 0
                isReadToEnd = size < 0
                if (index >= 0) decoder.queueInputBuffer(
                    index, 0, maxOf(size, 0), maxOf(extractor.sampleTime, 0),
                    if (isReadToEnd) MediaCodec.BUFFER_FLAG_END_OF_STREAM else 0,
                )
                if (size > 0) extractor.advance()
            }

            val index = decoder.dequeueOutputBuffer(info, CODEC_WAIT_US)
            if (index < 0) {
                delay(0)
                continue
            }
            val output = decoder.getOutputFormat(index)
            val rate = output.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            val mono = decoder.getOutputBuffer(index)?.let { mono(it, output.getInteger(MediaFormat.KEY_CHANNEL_COUNT)) }
            decoder.releaseOutputBuffer(index, false)
            if (mono?.hasRemaining() != true) continue

            if (sampleRate.complete(rate)) startedAt = SystemClock.elapsedRealtime()
            samples += mono.remaining() / Short.SIZE_BYTES
            sink.writeAll(mono)

            val heard = samples * 1_000 / rate
            if (heard > HEARD_MS) return
            delay(minOf(heard, LOADING_MS + (heard - LOADING_MS) / SPEED) - (SystemClock.elapsedRealtime() - startedAt))
        }
    } finally {
        codec?.release()
        extractor.release()
    }
}

private fun mono(sound: ByteBuffer, channels: Int): ByteBuffer {
    val from = sound.order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
    val to = ByteBuffer.allocate(from.remaining() / channels * Short.SIZE_BYTES).order(ByteOrder.LITTLE_ENDIAN)

    while (from.remaining() >= channels) to.putShort((1..channels).sumOf { from.get().toInt() }.div(channels).toShort())
    to.flip()
    return to
}

private suspend fun FileDescriptor.writeAll(bytes: ByteBuffer) {
    while (bytes.hasRemaining()) try {
        Os.write(this, bytes)
    } catch (e: ErrnoException) {
        if (e.errno != OsConstants.EAGAIN) throw e
        delay(FULL_PIPE_MS)
    }
}
