package com.voicecoach.helloworld

import android.Manifest
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Bundle
import android.util.Log
import android.view.View
import android.widget.Button
import android.widget.ProgressBar
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.lifecycle.lifecycleScope
import com.k2fsa.sherpa.onnx.OfflineModelConfig
import com.k2fsa.sherpa.onnx.OfflineRecognizer
import com.k2fsa.sherpa.onnx.OfflineRecognizerConfig
import com.k2fsa.sherpa.onnx.OfflineStream
import com.k2fsa.sherpa.onnx.OfflineTransducerModelConfig
import com.voicecoach.R
import com.voicecoach.inference.AsrModelManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

class AsrTimestampTestActivity : AppCompatActivity() {

    private val TAG = "AsrTimestampTest"
    private val SAMPLE_RATE = 16000
    private val RECORD_SECONDS = 10

    private lateinit var tvStatus: TextView
    private lateinit var tvOutput: TextView
    private lateinit var btnRecord: Button
    private lateinit var progressBar: ProgressBar

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_asr_timestamp_test)

        tvStatus = findViewById(R.id.tvStatus)
        tvOutput = findViewById(R.id.tvOutput)
        btnRecord = findViewById(R.id.btnRecord)
        progressBar = findViewById(R.id.progressBar)

        if (ActivityCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO)
            != PackageManager.PERMISSION_GRANTED
        ) {
            ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.RECORD_AUDIO), 1)
        }

        btnRecord.setOnClickListener { startTest() }
    }

    private fun startTest() {
        btnRecord.isEnabled = false
        tvOutput.text = ""
        progressBar.visibility = View.VISIBLE

        lifecycleScope.launch {
            try {
                ensureAsrModelReady()
                progressBar.max = RECORD_SECONDS
                progressBar.progress = 0
                val samples = recordAudio()
                tvStatus.text = "Transcribing..."
                val output = withContext(Dispatchers.Default) { transcribe(samples) }
                tvStatus.text = output.first
                tvOutput.text = output.second
            } catch (e: Exception) {
                tvStatus.text = "ERROR: ${e.message}"
                Log.e(TAG, "Test failed", e)
            } finally {
                progressBar.visibility = View.GONE
                btnRecord.isEnabled = true
            }
        }
    }

    private suspend fun ensureAsrModelReady() {
        if (AsrModelManager.isReady(this)) {
            tvStatus.text = "Parakeet ASR model ready."
            return
        }

        progressBar.max = 100
        progressBar.progress = 0
        tvStatus.text = "Downloading Parakeet ASR model..."

        val result = AsrModelManager.download(this) { dlMb, totalMb, pct ->
            runOnUiThread {
                progressBar.progress = pct
                tvStatus.text = "Downloading Parakeet ASR: %.0f / %.0f MB (%d%%)"
                    .format(dlMb, totalMb, pct)
            }
        }

        if (result.isFailure) {
            throw result.exceptionOrNull() ?: IllegalStateException("Parakeet ASR download failed")
        }
        tvStatus.text = "Parakeet ASR model ready."
    }

    private suspend fun recordAudio(): FloatArray = withContext(Dispatchers.IO) {
        val totalSamples = SAMPLE_RATE * RECORD_SECONDS
        val shorts = ShortArray(totalSamples)
        val minBuf = AudioRecord.getMinBufferSize(
            SAMPLE_RATE,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
        )
        val recorder = AudioRecord(
            MediaRecorder.AudioSource.MIC,
            SAMPLE_RATE,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
            maxOf(minBuf, SAMPLE_RATE * 2),
        )
        recorder.startRecording()
        try {
            var offset = 0
            while (offset < totalSamples) {
                val toRead = minOf(minBuf / 2, totalSamples - offset)
                val read = recorder.read(shorts, offset, toRead)
                if (read > 0) offset += read
                val sec = offset / SAMPLE_RATE
                withContext(Dispatchers.Main) {
                    tvStatus.text = "Recording... ${sec}s / ${RECORD_SECONDS}s"
                    progressBar.progress = sec
                }
            }
        } finally {
            recorder.stop()
            recorder.release()
        }
        FloatArray(totalSamples) { i -> shorts[i] / 32768.0f }
    }

    private fun transcribe(samples: FloatArray): Pair<String, String> {
        Log.d(TAG, "step1: building config")
        val modelDir = AsrModelManager.modelDir(this)
        val transducerConfig = OfflineTransducerModelConfig()
        transducerConfig.encoder = File(modelDir, "encoder.int8.onnx").absolutePath
        transducerConfig.decoder = File(modelDir, "decoder.int8.onnx").absolutePath
        transducerConfig.joiner = File(modelDir, "joiner.int8.onnx").absolutePath

        val modelConfig = OfflineModelConfig()
        modelConfig.transducer = transducerConfig
        modelConfig.tokens = File(modelDir, "tokens.txt").absolutePath
        modelConfig.numThreads = 2
        modelConfig.modelType = "nemo_transducer"

        val config = OfflineRecognizerConfig()
        config.modelConfig = modelConfig

        Log.d(TAG, "step2: creating recognizer")
        val recognizer = OfflineRecognizer(null, config)
        var stream: OfflineStream? = null

        val result = try {
            Log.d(TAG, "step3: createStream")
            stream = recognizer.createStream()
            Log.d(TAG, "step4: acceptWaveform samples=${samples.size}")
            stream.acceptWaveform(samples, SAMPLE_RATE)
            Log.d(TAG, "step5: decode")
            recognizer.decode(stream)
            Log.d(TAG, "step6: getResult")
            recognizer.getResult(stream)
        } finally {
            Log.d(TAG, "step7: release")
            stream?.release()
            recognizer.release()
        }

        val tokens = result.tokens
        val tsList = result.timestamps.toList()
        val durations = result.durations.toList()
        Log.d(TAG, "text=${result.text}")
        Log.d(TAG, "tokens.size=${tokens.size} timestamps.size=${tsList.size} durations.size=${durations.size}")

        val sb = StringBuilder()

        val sameLength = tokens.size == tsList.size
        val monotonic = if (tsList.size >= 2) tsList.zipWithNext().all { (a, b) -> b >= a } else true
        val firstEarly = tsList.isNotEmpty() && tsList[0] < 1.0f
        val passed = sameLength && monotonic && tokens.isNotEmpty()

        sb.appendLine("=== PASS CRITERIA ===")
        sb.appendLine("tokens non-empty: ${if (tokens.isNotEmpty()) "PASS (${tokens.size})" else "FAIL"}")
        sb.appendLine("timestamps.size == tokens.size: ${if (sameLength) "PASS" else "FAIL tokens=${tokens.size} ts=${tsList.size}"}")
        sb.appendLine("timestamps monotonic: ${if (monotonic) "PASS" else "FAIL"}")
        sb.appendLine("first timestamp < 1s: ${if (firstEarly) "PASS (${tsList[0]}s)" else "INFO (${tsList.firstOrNull()}s)"}")
        sb.appendLine("durations.size: ${durations.size}")
        sb.appendLine()
        sb.appendLine("=== TRANSCRIPT ===")
        sb.appendLine(result.text)
        sb.appendLine()
        sb.appendLine("=== TOKENS + TIMESTAMPS + DURATIONS ===")
        tokens.zip(tsList).forEachIndexed { i, (tok, ts) ->
            val duration = durations.getOrNull(i)
            val durationText = if (duration != null) {
                " dur=${String.format("%.2f", duration)}s"
            } else {
                ""
            }
            sb.appendLine("  [$i] \"$tok\" @${String.format("%.2f", ts)}s$durationText")
        }

        val status = if (passed) "PASS - timestamps valid" else "FAIL - check log"
        return Pair(status, sb.toString())
    }
}
