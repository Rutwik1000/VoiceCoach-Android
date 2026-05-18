package com.voicecoach.conversation

import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch

/**
 * Channel-based single-coroutine actor that runs [InferenceJob]s strictly serially against a
 * warm engine. The actor itself owns no engine — it delegates work to a [JobHandler] so the
 * queue can be unit-tested with a fake handler.
 *
 * Callers submit via [submit] which returns a [CompletableDeferred]. Cancellation propagates:
 * cancelling the returned deferred is harmless (the actor will still run the job to completion,
 * but the caller stops awaiting). [close] cancels all pending and in-flight work.
 */
internal class SerializedInferenceQueue(
    private val handler: JobHandler,
    parent: Job = SupervisorJob(),
) {
    internal interface JobHandler {
        suspend fun handle(job: InferenceJob<*>)
    }

    private val scope = CoroutineScope(parent + Dispatchers.Default)
    private val channel = Channel<InferenceJob<*>>(capacity = Channel.UNLIMITED)

    init {
        scope.launch {
            for (job in channel) {
                try {
                    handler.handle(job)
                } catch (e: CancellationException) {
                    completeWithFailure(job, e)
                    throw e
                } catch (t: Throwable) {
                    // Complete the deferred FIRST so a hypothetical logging crash can never
                    // strand the caller in await(). Then log best-effort.
                    completeWithFailure(job, t)
                    runCatching { Log.e(TAG, "Job handler threw", t) }
                }
            }
        }
    }

    fun <T> submit(job: InferenceJob<T>): CompletableDeferred<Result<T>> {
        val sendResult = channel.trySend(job)
        if (sendResult.isFailure) {
            job.deferred.complete(Result.failure(IllegalStateException("Queue is closed")))
        }
        return job.deferred
    }

    fun close() {
        channel.close()
        scope.cancel()
    }

    @Suppress("UNCHECKED_CAST")
    private fun completeWithFailure(job: InferenceJob<*>, t: Throwable) {
        val deferred = job.deferred as CompletableDeferred<Result<Any?>>
        if (!deferred.isCompleted) deferred.complete(Result.failure(t))
    }

    companion object { private const val TAG = "InferenceQueue" }
}
