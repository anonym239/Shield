package dev.shield.core.checks

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SelfTestStepsTest {
    private fun ok(id: TestId) = TestResult(id, true, "ok")

    @Test
    fun publishesEachStepAndClearsTheMarkerAtTheEnd() = runTest {
        val seen = mutableListOf<SelfTestProgress>()
        val results = runSelfTestSteps(
            listOf(TestId.TUNNEL to { ok(TestId.TUNNEL) }, TestId.SYSTEM_DNS to { ok(TestId.SYSTEM_DNS) }),
        ) { seen += it }

        assertEquals(listOf(TestId.TUNNEL, TestId.SYSTEM_DNS), results.map { it.id })
        assertEquals(listOf(TestId.TUNNEL, TestId.SYSTEM_DNS, null), seen.map { it.current })
        assertEquals(2, seen.last().results.size)
    }

    /** The guardian cancels a running test when the tunnel restarts: no spinner may stay behind. */
    @Test
    fun cancelledRunLeavesNoRunningTest() = runTest {
        var last = SelfTestProgress()
        val secondStarted = CompletableDeferred<Unit>()
        val job = launch {
            runSelfTestSteps(
                listOf(
                    TestId.TUNNEL to { ok(TestId.TUNNEL) },
                    TestId.SYSTEM_DNS to {
                        secondStarted.complete(Unit)
                        awaitCancellation()
                    },
                ),
            ) { last = it }
        }
        secondStarted.await()
        assertEquals(TestId.SYSTEM_DNS, last.current)

        job.cancel()
        job.join()

        assertNull(last.current)
        assertEquals(listOf(TestId.TUNNEL), last.results.map { it.id })
    }
}
