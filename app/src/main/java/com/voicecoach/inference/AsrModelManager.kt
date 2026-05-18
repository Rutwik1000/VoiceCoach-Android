package com.voicecoach.inference

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.concurrent.TimeUnit

object AsrModelManager {

    private const val HF_BASE_URL =
        "https://huggingface.co/csukuangfj/sherpa-onnx-nemo-parakeet-tdt-0.6b-v2-int8" +
        "/resolve/1ab9323565ddb038682214b292f588070a538ce2"

    private val files = listOf(
        ModelFile("encoder.int8.onnx", 600_000_000L),
        ModelFile("decoder.int8.onnx", 6_000_000L),
        ModelFile("joiner.int8.onnx", 1_000_000L),
        ModelFile("tokens.txt", 1_000L),
    )

    private val client = OkHttpClient.Builder()
        .connectTimeout(5, TimeUnit.MINUTES)
        .readTimeout(10, TimeUnit.MINUTES)
        .writeTimeout(10, TimeUnit.MINUTES)
        .followRedirects(true)
        .build()

    fun modelDir(context: Context): File =
        File(context.filesDir, "models/parakeet-v2")

    fun isReady(context: Context): Boolean {
        val dir = modelDir(context)
        return files.all { it.isReadyIn(dir) }
    }

    suspend fun download(
        context: Context,
        onProgress: (downloadedMb: Float, totalMb: Float, percent: Int) -> Unit,
    ): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            val dir = modelDir(context).also { it.mkdirs() }
            files.forEach { file ->
                if (!file.isReadyIn(dir)) {
                    downloadFile(file, dir) { downloadedBytes, totalBytes ->
                        val completedBytes = completedBytesBefore(dir, file.name)
                        val downloadedTotal = completedBytes + downloadedBytes
                        val expectedTotal = totalExpectedBytes(dir, file.name, totalBytes)
                        val percent = if (expectedTotal > 0) {
                            ((downloadedTotal * 100) / expectedTotal).toInt().coerceIn(0, 100)
                        } else {
                            0
                        }
                        onProgress(
                            downloadedTotal / 1_048_576f,
                            expectedTotal / 1_048_576f,
                            percent,
                        )
                    }
                }
            }
            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private fun downloadFile(
        file: ModelFile,
        dir: File,
        onProgress: (downloadedBytes: Long, totalBytes: Long) -> Unit,
    ) {
        val dest = File(dir, file.name)
        val existing = if (dest.exists()) dest.length() else 0L

        val reqBuilder = Request.Builder()
            .url("$HF_BASE_URL/${file.name}")
            .header("Accept", "*/*")
        if (existing > 0) reqBuilder.header("Range", "bytes=$existing-")

        client.newCall(reqBuilder.build()).execute().use { response ->
            val body = response.body ?: throw IOException("Empty response body for ${file.name}")

            when (response.code) {
                200 -> {
                    if (existing > 0) dest.delete()
                    stream(body.contentLength(), body.byteStream(), dest, 0L, onProgress)
                }
                206 -> {
                    val total = parseTotal(response.header("Content-Range"))
                        ?: (existing + body.contentLength())
                    stream(total, body.byteStream(), dest, existing, onProgress)
                }
                else -> throw IOException("HTTP ${response.code}: ${response.message} for ${file.name}")
            }
        }

        if (!file.isReadyIn(dir)) {
            throw IOException("Downloaded ${file.name} is incomplete (${dest.length()} bytes)")
        }
    }

    private fun stream(
        total: Long,
        input: java.io.InputStream,
        dest: File,
        offset: Long,
        onProgress: (Long, Long) -> Unit,
    ) {
        val buf = ByteArray(65536)
        var written = offset
        val out = if (offset > 0) FileOutputStream(dest, true) else FileOutputStream(dest)
        out.use { o ->
            input.use { i ->
                while (true) {
                    val n = i.read(buf)
                    if (n == -1) break
                    o.write(buf, 0, n)
                    written += n
                    val t = if (total > 0) total else written
                    onProgress(written, t)
                }
            }
        }
    }

    private fun completedBytesBefore(dir: File, currentName: String): Long =
        files.takeWhile { it.name != currentName }
            .sumOf { file ->
                val local = File(dir, file.name)
                local.length().coerceAtMost(file.minBytes)
            }

    private fun totalExpectedBytes(dir: File, currentName: String, currentTotal: Long): Long =
        files.sumOf { file ->
            when (file.name) {
                currentName -> currentTotal.coerceAtLeast(file.minBytes)
                else -> {
                    val local = File(dir, file.name)
                    if (local.length() >= file.minBytes) local.length() else file.minBytes
                }
            }
        }

    private fun parseTotal(header: String?): Long? {
        if (header == null) return null
        val slash = header.lastIndexOf('/')
        return if (slash in 0 until header.length - 1)
            header.substring(slash + 1).toLongOrNull()
        else null
    }

    private data class ModelFile(
        val name: String,
        val minBytes: Long,
    ) {
        fun isReadyIn(dir: File): Boolean {
            val file = File(dir, name)
            return file.exists() && file.length() >= minBytes
        }
    }
}
