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

object ModelManager {

    private const val HF_URL =
        "https://huggingface.co/litert-community/gemma-4-E2B-it-litert-lm" +
        "/resolve/7fa1d78473894f7e736a21d920c3aa80f950c0db/gemma-4-E2B-it.litertlm"
    private const val MODEL_FILENAME = "gemma-4-E2B-it.litertlm"
    private const val MIN_MODEL_BYTES = 2_000_000_000L

    // Candidate paths checked in order before downloading.
    // Gallery's Android/data/ is sandboxed on Android 11+ — use adb cp to copy to the
    // voicecoach external path, then it will be found here automatically.
    private val GALLERY_CANDIDATE_PATHS = listOf(
        // Copied via adb to our own external storage (recommended workaround)
        "/storage/emulated/0/Android/data/com.voicecoach/files/models/gemma-4-E2B-it.litertlm",
        // Gallery external storage — only readable on Android 10 and below
        "/storage/emulated/0/Android/data/com.google.ai.edge.gallery/files/Gemma_4_E2B_it/6e5c4f1e395deb959c494953478fa5cec4b8008f/gemma-4-E2B-it.litertlm",
        "/storage/emulated/0/Android/data/com.google.ai.edge.gallery/files/Gemma_4_E2B_it/7fa1d78473894f7e736a21d920c3aa80f950c0db/gemma-4-E2B-it.litertlm",
    )

    private val client = OkHttpClient.Builder()
        .connectTimeout(5, TimeUnit.MINUTES)
        .readTimeout(10, TimeUnit.MINUTES)
        .writeTimeout(10, TimeUnit.MINUTES)
        .followRedirects(true)
        .build()

    fun modelFile(context: Context): File =
        File(context.filesDir, "models/$MODEL_FILENAME")

    // Returns the Gallery model file if found, otherwise our own downloaded copy.
    fun findModel(context: Context): File? {
        GALLERY_CANDIDATE_PATHS.forEach { path ->
            val f = File(path)
            if (isUsableModel(f)) return f
        }
        val own = modelFile(context)
        return if (isUsableModel(own)) own else null
    }

    fun isModelReady(context: Context): Boolean = findModel(context) != null

    suspend fun download(
        context: Context,
        onProgress: (downloadedMb: Float, totalMb: Float, percent: Int) -> Unit,
    ): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            val dest = modelFile(context).also { it.parentFile?.mkdirs() }
            val existing = if (dest.exists()) dest.length() else 0L

            val reqBuilder = Request.Builder()
                .url(HF_URL)
                .header("Accept", "*/*")
            if (existing > 0) reqBuilder.header("Range", "bytes=$existing-")

            client.newCall(reqBuilder.build()).execute().use { response ->
                val body = response.body
                    ?: return@withContext Result.failure(IOException("Empty response body"))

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
                    else -> return@withContext Result.failure(
                        IOException("HTTP ${response.code}: ${response.message}")
                    )
                }
            }
            if (!isUsableModel(dest)) {
                return@withContext Result.failure(
                    IOException("Downloaded Gemma 4 model is incomplete (${dest.length()} bytes)")
                )
            }
            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private fun isUsableModel(file: File): Boolean =
        file.exists() && file.length() >= MIN_MODEL_BYTES

    private fun stream(
        total: Long,
        input: java.io.InputStream,
        dest: File,
        offset: Long,
        onProgress: (Float, Float, Int) -> Unit,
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
                    onProgress(written / 1_048_576f, t / 1_048_576f, ((written * 100) / t).toInt())
                }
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
}
