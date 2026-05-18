package com.voicecoach.helloworld

import com.voicecoach.R
import android.Manifest
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Bundle
import android.util.Log
import android.widget.Button
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.lifecycle.lifecycleScope
import com.k2fsa.sherpa.onnx.SpeakerEmbeddingExtractor
import com.k2fsa.sherpa.onnx.SpeakerEmbeddingExtractorConfig
import com.k2fsa.sherpa.onnx.SpeakerEmbeddingManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class HelloWorldActivity : AppCompatActivity() {

    private val TAG = "SherpaHelloWorld"

    private val SAMPLE_RATE = 16000
    private val ENROLL_SECONDS = 10
    private val VERIFY_SECONDS = 5
    private val TOTAL_SECONDS = ENROLL_SECONDS + VERIFY_SECONDS
    private val CHANNEL = AudioFormat.CHANNEL_IN_MONO
    private val ENCODING = AudioFormat.ENCODING_PCM_16BIT

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        val btnRecord = findViewById<Button>(R.id.btnRecord)
        val tvStatus = findViewById<TextView>(R.id.tvStatus)
        val tvResult = findViewById<TextView>(R.id.tvResult)

        if (ActivityCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO)
            != PackageManager.PERMISSION_GRANTED
        ) {
            ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.RECORD_AUDIO), 1)
        }

        btnRecord.setOnClickListener {
            btnRecord.isEnabled = false
            tvResult.text = ""
            lifecycleScope.launch {
                runTest(tvStatus, tvResult)
                btnRecord.isEnabled = true
            }
        }
    }

    private suspend fun runTest(tvStatus: TextView, tvResult: TextView) =
        withContext(Dispatchers.IO) {

            // Step 1: Record 15s total
            withContext(Dispatchers.Main) { tvStatus.text = "Recording 15s — speak naturally…" }

            val totalSamples = SAMPLE_RATE * TOTAL_SECONDS
            val allSamples = ShortArray(totalSamples)
            val minBuf = AudioRecord.getMinBufferSize(SAMPLE_RATE, CHANNEL, ENCODING)
            val recorder = AudioRecord(
                MediaRecorder.AudioSource.MIC,
                SAMPLE_RATE, CHANNEL, ENCODING,
                maxOf(minBuf, SAMPLE_RATE * 2)
            )
            recorder.startRecording()
            try {
                var offset = 0
                while (offset < totalSamples) {
                    val toRead = minOf(minBuf / 2, totalSamples - offset)
                    val read = recorder.read(allSamples, offset, toRead)
                    if (read > 0) offset += read

                    val secondsDone = offset / SAMPLE_RATE
                    withContext(Dispatchers.Main) {
                        tvStatus.text = if (secondsDone < ENROLL_SECONDS)
                            "Enrolling… ${secondsDone}s / ${ENROLL_SECONDS}s"
                        else
                            "Verifying… ${secondsDone - ENROLL_SECONDS}s / ${VERIFY_SECONDS}s"
                    }
                }
            } finally {
                recorder.stop()
                recorder.release()
            }

            // Step 2: Split
            val enrollSamples = allSamples.copyOfRange(0, SAMPLE_RATE * ENROLL_SECONDS)
            val verifySamples = allSamples.copyOfRange(SAMPLE_RATE * ENROLL_SECONDS, totalSamples)

            withContext(Dispatchers.Main) { tvStatus.text = "Computing embeddings…" }

            // Step 3: Load model
            val config = SpeakerEmbeddingExtractorConfig(
                model = "voxceleb_resnet34.onnx",
                numThreads = 2
            )
            val extractor = SpeakerEmbeddingExtractor(assets, config)
            val manager = SpeakerEmbeddingManager(extractor.dim())

            // Step 4: Enroll
            val enrollStream = extractor.createStream()
            enrollStream.acceptWaveform(enrollSamples.toFloatNormalized(), SAMPLE_RATE)
            val enrollEmbedding = extractor.compute(enrollStream)
            manager.add("rutwik", enrollEmbedding)
            Log.d(TAG, "Enroll dim=${enrollEmbedding.size}  first3=${enrollEmbedding.take(3)}")

            // Step 5: Verify
            val verifyStream = extractor.createStream()
            verifyStream.acceptWaveform(verifySamples.toFloatNormalized(), SAMPLE_RATE)
            val verifyEmbedding = extractor.compute(verifyStream)
            Log.d(TAG, "Verify dim=${verifyEmbedding.size}  first3=${verifyEmbedding.take(3)}")

            val cosine = cosineSimilarity(enrollEmbedding, verifyEmbedding)
            val passed = manager.verify("rutwik", verifyEmbedding, 0.5f)
            Log.d(TAG, "=== RESULT: similarity=${"%.4f".format(cosine)}  passed=$passed ===")

            withContext(Dispatchers.Main) {
                tvStatus.text = if (passed) "sherpa-onnx: PASS" else "sherpa-onnx: FAIL"
                tvResult.text = "Similarity: ${"%.3f".format(cosine)}\n${if (passed) "✓ PASS — proceed to Phase 1" else "✗ FAIL — try CAM++ model"}"
                tvResult.setTextColor(
                    if (passed) getColor(android.R.color.holo_green_dark)
                    else getColor(android.R.color.holo_red_dark)
                )
            }
        }

    private fun ShortArray.toFloatNormalized(): FloatArray =
        FloatArray(size) { i -> this[i] / 32768.0f }

    private fun cosineSimilarity(a: FloatArray, b: FloatArray): Float {
        var dot = 0f; var normA = 0f; var normB = 0f
        for (i in a.indices) { dot += a[i] * b[i]; normA += a[i] * a[i]; normB += b[i] * b[i] }
        val denom = Math.sqrt(normA.toDouble()) * Math.sqrt(normB.toDouble())
        return if (denom == 0.0) 0f else (dot / denom).toFloat()
    }
}
