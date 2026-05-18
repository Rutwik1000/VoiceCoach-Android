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
import be.tarsos.dsp.AudioDispatcher
import be.tarsos.dsp.AudioEvent
import be.tarsos.dsp.AudioProcessor
import be.tarsos.dsp.io.TarsosDSPAudioFormat
import be.tarsos.dsp.io.android.AndroidAudioInputStream
import be.tarsos.dsp.pitch.PitchDetectionHandler
import be.tarsos.dsp.pitch.PitchDetectionResult
import be.tarsos.dsp.pitch.PitchProcessor
import kotlin.math.sqrt

class PitchTestActivity : AppCompatActivity(), PitchDetectionHandler {

    private val TAG = "PitchTest"

    // 16kHz to match sherpa-onnx pipeline (VoiceCoach records at 16kHz)
    private val SAMPLE_RATE = 16000
    private val BUFFER_SIZE = 2048
    private val OVERLAP = 0

    private var audioDispatcher: AudioDispatcher? = null
    private var audioRecord: AudioRecord? = null
    private var dispatcherThread: Thread? = null
    private var isRecording = false

    private lateinit var btnStartStop: Button
    private lateinit var tvPitch: TextView
    private lateinit var tvRms: TextView
    private lateinit var tvStats: TextView
    private lateinit var tvLog: TextView

    private val pitchValues = mutableListOf<Float>()
    private val rmsValues = mutableListOf<Float>()
    private val logLines = mutableListOf<String>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_pitch_test)

        btnStartStop = findViewById(R.id.btnStartStop)
        tvPitch = findViewById(R.id.tvPitch)
        tvRms = findViewById(R.id.tvRms)
        tvStats = findViewById(R.id.tvStats)
        tvLog = findViewById(R.id.tvLog)

        if (ActivityCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO)
            != PackageManager.PERMISSION_GRANTED
        ) {
            ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.RECORD_AUDIO), 1)
        }

        btnStartStop.setOnClickListener {
            if (!isRecording) startListening() else stopListening()
        }
    }

    override fun handlePitch(result: PitchDetectionResult?, event: AudioEvent?) {
        val pitchHz = result?.pitch ?: -1f
        val probability = result?.probability ?: 0f
        val buffer = event?.floatBuffer

        val rms = if (buffer != null) {
            var sum = 0f
            for (sample in buffer) sum += sample * sample
            sqrt(sum / buffer.size)
        } else 0f

        if (pitchHz > 0) {
            pitchValues.add(pitchHz)
            rmsValues.add(rms)
        }

        val logEntry = if (pitchHz > 0) {
            "F0=%.1f Hz  prob=%.2f  RMS=%.4f".format(pitchHz, probability, rms)
        } else {
            "-- silence/unvoiced --  RMS=%.4f".format(rms)
        }

        Log.d(TAG, logEntry)

        runOnUiThread {
            if (pitchHz > 0) {
                tvPitch.text = "Pitch: %.1f Hz".format(pitchHz)
                tvRms.text = "RMS: %.4f".format(rms)
            } else {
                tvPitch.text = "Pitch: --"
                tvRms.text = "RMS: %.4f".format(rms)
            }

            logLines.add(logEntry)
            if (logLines.size > 50) logLines.removeAt(0)
            tvLog.text = logLines.joinToString("\n")

            if (pitchValues.isNotEmpty()) {
                val avgPitch = pitchValues.average()
                val minPitch = pitchValues.min()
                val maxPitch = pitchValues.max()
                val pitchVariance = pitchValues.map { (it - avgPitch) * (it - avgPitch) }.average()
                val avgRms = rmsValues.average()
                tvStats.text = "Samples: ${pitchValues.size}\n" +
                    "Avg F0: %.1f Hz | Min: %.1f | Max: %.1f\n".format(avgPitch, minPitch, maxPitch) +
                    "Pitch variance: %.1f\n".format(pitchVariance) +
                    "Avg RMS: %.4f".format(avgRms)
            }
        }
    }

    private fun startListening() {
        pitchValues.clear()
        rmsValues.clear()
        logLines.clear()

        val minBufSize = AudioRecord.getMinBufferSize(
            SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT
        )
        val bufferSize = maxOf(minBufSize / 2, BUFFER_SIZE)

        audioRecord = AudioRecord(
            MediaRecorder.AudioSource.MIC,
            SAMPLE_RATE,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
            bufferSize * 2
        )
        audioRecord!!.startRecording()

        val format = TarsosDSPAudioFormat(SAMPLE_RATE.toFloat(), 16, 1, true, false)
        val audioStream = AndroidAudioInputStream(audioRecord!!, format)

        audioDispatcher = AudioDispatcher(audioStream, bufferSize, OVERLAP).apply {
            addAudioProcessor(
                PitchProcessor(
                    PitchProcessor.PitchEstimationAlgorithm.YIN,
                    SAMPLE_RATE.toFloat(),
                    bufferSize,
                    this@PitchTestActivity
                )
            )
        }

        dispatcherThread = Thread(audioDispatcher, "TarsosDSP-Pitch").apply { start() }
        isRecording = true
        btnStartStop.text = "Stop Recording"
        Log.i(TAG, "Started TarsosDSP pitch detection at ${SAMPLE_RATE}Hz, buffer=$bufferSize")
    }

    private fun stopListening() {
        audioDispatcher?.stop()
        dispatcherThread = null
        audioDispatcher = null
        audioRecord = null
        isRecording = false
        btnStartStop.text = "Start Recording"

        Log.i(TAG, "Stopped. Total voiced frames: ${pitchValues.size}")
        if (pitchValues.isNotEmpty()) {
            Log.i(TAG, "Avg F0: %.1f Hz".format(pitchValues.average()))
            Log.i(TAG, "Range: %.1f - %.1f Hz".format(pitchValues.min(), pitchValues.max()))
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        if (isRecording) stopListening()
    }
}
