package com.voicecoach.helloworld

import android.content.Intent
import android.os.Bundle
import android.util.Log
import android.view.View
import android.widget.Button
import android.widget.ProgressBar
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.voicecoach.R
import com.voicecoach.inference.EngineHolder
import com.voicecoach.inference.ModelManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

class GemmaCoachTestActivity : AppCompatActivity() {

    private val TAG = "GemmaCoachTest"

    private lateinit var tvStatus: TextView
    private lateinit var progressBar: ProgressBar
    private lateinit var btnRun: Button
    private lateinit var tvLatency: TextView
    private lateinit var tvOutput: TextView

    private lateinit var engine: EngineHolder
    private var isFirstStart = true

    // Hardcoded 3-sentence metrics blob — representative of a real speech with issues
    private val HARDCODED_USER_MESSAGE = """
SPEECH DATA:
Duration: 95s | Overall WPM: 112 | Speech segments: 8 | Silence gaps: 6

FILLERS:
Transcript fillers: 5 total (3.2/min) — like×3, basically×2
Hesitations (mid-sentence pauses 150-400ms): 6 (3.8/min), avg duration 270ms

CRUTCH PHRASES:
"as you can see" — 3× (1.9/min)

ACOUSTIC METRICS:
[
  {"sentence_index":1,"text":"Good morning, I want to talk about our retention numbers.","start_ms":800,"end_ms":5200,"pitch_hz_mean":188.2,"pitch_hz_variance":7.1,"pitch_label":"high and monotone","volume_rms":0.38,"volume_label":"adequate","energy_fade":0.09,"energy_fade_label":"stable","rate_wpm":118,"rate_label":"slightly slow","pause_before_ms":0,"pause_label":"opening"},
  {"sentence_index":2,"text":"We saw, like, a 14 percent drop and basically that was unexpected.","start_ms":6100,"end_ms":11400,"pitch_hz_mean":192.4,"pitch_hz_variance":5.8,"pitch_label":"monotone","volume_rms":0.26,"volume_label":"too quiet","energy_fade":0.47,"energy_fade_label":"strong fade at sentence end","rate_wpm":106,"rate_label":"slow","pause_before_ms":900,"pause_label":"long gap"},
  {"sentence_index":3,"text":"The main driver, as you can see, was churn in the mid-market segment.","start_ms":12500,"end_ms":17200,"pitch_hz_mean":186.1,"pitch_hz_variance":6.3,"pitch_label":"monotone","volume_rms":0.29,"volume_label":"slightly quiet","energy_fade":0.41,"energy_fade_label":"fading at end","rate_wpm":109,"rate_label":"slightly slow","pause_before_ms":1100,"pause_label":"hesitation"}
]

TRANSCRIPT:
Good morning, I want to talk about our retention numbers. We saw, like, a 14 percent drop and basically that was unexpected. The main driver, as you can see, was churn in the mid-market segment.
""".trimIndent()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_gemma_coach_test)

        tvStatus = findViewById(R.id.tvStatus)
        progressBar = findViewById(R.id.progressBar)
        btnRun = findViewById(R.id.btnRun)
        tvLatency = findViewById(R.id.tvLatency)
        tvOutput = findViewById(R.id.tvOutput)

        engine = EngineHolder(this)

        btnRun.setOnClickListener { runTest() }
        findViewById<Button>(R.id.btnAsrTest).setOnClickListener {
            startActivity(Intent(this, AsrTimestampTestActivity::class.java))
        }

        checkAndPrepareModel()
    }

    private fun checkAndPrepareModel() {
        val found = ModelManager.findModel(this)
        if (found != null) {
            tvStatus.text = "Model found at:\n${found.absolutePath}\nLoading engine..."
            loadEngine()
        } else {
            tvStatus.text = "Model not found locally. Starting download (~2.5 GB)..."
            progressBar.visibility = View.VISIBLE
            downloadModel()
        }
    }

    private fun downloadModel() {
        lifecycleScope.launch {
            val result = ModelManager.download(this@GemmaCoachTestActivity) { dlMb, totalMb, pct ->
                runOnUiThread {
                    tvStatus.text = "Downloading: %.0f / %.0f MB (%d%%)".format(dlMb, totalMb, pct)
                    progressBar.progress = pct
                }
            }
            if (result.isSuccess) {
                progressBar.visibility = View.GONE
                tvStatus.text = "Download complete. Loading engine..."
                loadEngine()
            } else {
                tvStatus.text = "Download failed: ${result.exceptionOrNull()?.message}"
                Log.e(TAG, "Download failed", result.exceptionOrNull())
            }
        }
    }

    private fun loadEngine() {
        lifecycleScope.launch {
            val file = ModelManager.findModel(this@GemmaCoachTestActivity)!!
            tvStatus.text = "Loading model (first load ~60s)..."
            val result = engine.loadModel(file)
            if (result.isSuccess) {
                tvStatus.text = "Model loaded. Ready."
                btnRun.isEnabled = true
            } else {
                tvStatus.text = "Load failed: ${result.exceptionOrNull()?.message}"
                Log.e(TAG, "Load failed", result.exceptionOrNull())
            }
        }
    }

    private fun runTest() {
        btnRun.isEnabled = false
        tvLatency.text = ""
        tvOutput.text = "Running..."
        tvStatus.text = "Sending coaching prompt..."

        lifecycleScope.launch {
            val startMs = System.currentTimeMillis()
            val result = engine.runCoachingCall(HARDCODED_USER_MESSAGE)
            val elapsedMs = System.currentTimeMillis() - startMs

            val rawOutput = result.getOrNull() ?: ""
            Log.d(TAG, "Raw output (${elapsedMs}ms):\n$rawOutput")

            val (valid, report) = withContext(Dispatchers.Default) { validateJson(rawOutput) }

            runOnUiThread {
                tvLatency.text = "Latency: ${elapsedMs}ms (${elapsedMs / 1000}s)"
                tvLatency.setTextColor(
                    if (elapsedMs < 15000) getColor(android.R.color.holo_green_dark)
                    else getColor(android.R.color.holo_orange_dark)
                )

                if (result.isFailure) {
                    tvStatus.text = "ERROR: ${result.exceptionOrNull()?.message}"
                    tvOutput.text = result.exceptionOrNull()?.stackTraceToString()
                } else {
                    tvStatus.text = if (valid) "✓ PASS — valid JSON coaching report" else "✗ FAIL — invalid JSON"
                    tvOutput.text = report
                }
                btnRun.isEnabled = true
            }
        }
    }

    private fun validateJson(raw: String): Pair<Boolean, String> {
        return try {
            // Strip markdown code fences if present
            val cleaned = raw.removePrefix("```json").removePrefix("```").removeSuffix("```").trim()
            val json = JSONObject(cleaned)
            val priority = json.optString("priority_dimension", "")
            val observations = json.optString("observations", "")
            val recommendation = json.optString("recommendation", "")
            val exercise = json.optString("exercise", "")

            val sb = StringBuilder()
            sb.appendLine("=== PASS CRITERIA ===")
            sb.appendLine("observations: ${if (observations.isNotEmpty()) "✓" else "✗ empty"}")
            sb.appendLine("priority_dimension: ${if (priority.isNotEmpty()) "✓ $priority" else "✗ empty"}")
            sb.appendLine("recommendation words: ${recommendation.split(" ").size}")
            sb.appendLine()
            sb.appendLine("=== OBSERVATIONS ===")
            sb.appendLine(observations.ifEmpty { "(empty)" })
            sb.appendLine()
            sb.appendLine("=== EXERCISE ===")
            sb.appendLine(exercise.ifEmpty { "(empty)" })
            sb.appendLine()
            sb.appendLine("=== RECOMMENDATION ===")
            sb.appendLine(recommendation)
            sb.appendLine()
            sb.appendLine("=== RAW OUTPUT ===")
            sb.appendLine(raw)

            val passed = priority.isNotEmpty() && observations.isNotEmpty() && recommendation.split(" ").size >= 10
            Pair(passed, sb.toString())
        } catch (e: Exception) {
            Pair(false, "JSON parse error: ${e.message}\n\nRaw output:\n$raw")
        }
    }

    override fun onStop() {
        super.onStop()
        engine.close()
        btnRun.isEnabled = false
    }

    override fun onStart() {
        super.onStart()
        // Re-load engine if we released it when going to background (e.g. ASR test activity)
        if (!isFirstStart && ModelManager.isModelReady(this)) {
            tvStatus.text = "Reloading engine…"
            loadEngine()
        }
        isFirstStart = false
    }

    override fun onDestroy() {
        super.onDestroy()
    }
}
