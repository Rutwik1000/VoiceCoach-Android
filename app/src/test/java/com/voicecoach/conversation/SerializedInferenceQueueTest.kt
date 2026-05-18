package com.voicecoach.conversation

import com.voicecoach.pipeline.CapturedAudio
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger

/**
 * Validates strict serial execution of [SerializedInferenceQueue]. The test uses real
 * [InferenceJob.CounterQuestion] jobs because the sealed type cannot be extended outside the
 * main module. Order is asserted by having the handler stamp each job with an incrementing
 * sequence number and writing it into the resolved string.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class SerializedInferenceQueueTest {

    private fun question(starter: String) =
        InferenceJob.CounterQuestion(turns = emptyList(), starterPrompt = starter)

    @Test
    fun `jobs execute strictly in submission order`() = runTest {
        val seq = AtomicInteger(0)
        val order = CopyOnWriteArrayList<String>()
        val handler = object : SerializedInferenceQueue.JobHandler {
            override suspend fun handle(job: InferenceJob<*>) {
                val q = job as InferenceJob.CounterQuestion
                delay(20)
                val tag = "${q.starterPrompt}#${seq.incrementAndGet()}"
                order.add(tag)
                q.deferred.complete(Result.success(tag))
            }
        }
        val queue = SerializedInferenceQueue(handler)

        val deferreds = (0 until 5).map { i -> queue.submit(question("starter-$i")) }
        val resolved = deferreds.map { it.await().getOrThrow() }
        advanceUntilIdle()

        // Both the per-job tag order and the resolved-values order should be the submission order.
        assertEquals(
            listOf("starter-0#1", "starter-1#2", "starter-2#3", "starter-3#4", "starter-4#5"),
            resolved,
        )
        assertEquals(resolved, order.toList())
        queue.close()
    }

    @Test
    fun `handler exception completes deferred with failure`() = runTest {
        val handler = object : SerializedInferenceQueue.JobHandler {
            override suspend fun handle(job: InferenceJob<*>) {
                throw IllegalStateException("boom")
            }
        }
        val queue = SerializedInferenceQueue(handler)
        val deferred = queue.submit(question("starter"))
        val result = deferred.await()
        assertTrue(result.isFailure)
        assertEquals("boom", result.exceptionOrNull()?.message)
        queue.close()
    }

    @Test
    fun `submit after close fails the deferred`() = runTest {
        val handler = object : SerializedInferenceQueue.JobHandler {
            override suspend fun handle(job: InferenceJob<*>) {}
        }
        val queue = SerializedInferenceQueue(handler)
        queue.close()
        val deferred = queue.submit(question("starter"))
        val result = deferred.await()
        assertTrue(result.isFailure)
    }

    @Test
    fun `CancellationException from handler completes deferred with failure`() = runTest {
        val handler = object : SerializedInferenceQueue.JobHandler {
            override suspend fun handle(job: InferenceJob<*>) {
                throw CancellationException("test cancellation")
            }
        }
        val queue = SerializedInferenceQueue(handler)
        val deferred = queue.submit(question("starter"))
        val result = deferred.await()
        assertTrue(result.isFailure)
        assertTrue(result.exceptionOrNull() is CancellationException)
        queue.close()
    }

    @Test
    fun `regular exception after CancellationException still completes next deferred`() = runTest {
        var callCount = 0
        val handler = object : SerializedInferenceQueue.JobHandler {
            override suspend fun handle(job: InferenceJob<*>) {
                callCount++
                if (callCount == 1) throw IllegalStateException("first job boom")
                (job as InferenceJob.CounterQuestion).deferred.complete(Result.success("ok"))
            }
        }
        val queue = SerializedInferenceQueue(handler)
        val first = queue.submit(question("first"))
        val second = queue.submit(question("second"))
        advanceUntilIdle()
        assertTrue(first.await().isFailure)
        assertTrue(second.await().isSuccess)
        queue.close()
    }
}
