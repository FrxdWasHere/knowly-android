package io.github.frxdwashere.knowly

import io.github.frxdwashere.knowly.data.library.backup.PreservedBlobDropBlocker
import io.github.frxdwashere.knowly.data.library.backup.PreservedBlobDropBlockerKind
import io.github.frxdwashere.knowly.data.library.backup.PreservedBlobDropGateReport
import io.github.frxdwashere.knowly.data.library.backup.PreservedBlobDropGateRun
import io.github.frxdwashere.knowly.data.library.backup.PreservedBlobDropResult
import io.github.frxdwashere.knowly.data.library.backup.PreservedShadowBackfillReport
import io.github.frxdwashere.knowly.data.library.backup.verifyPreservedBlobDropGate
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/**
 * Track S startup wiring: every outcome is logged once and none of
 * them blocks or crashes startup; refusal logs counts/kinds only.
 */
class StartupBlobDropTest {

    private fun passingGate(): PreservedBlobDropGateReport =
        verifyPreservedBlobDropGate(
            generationIds = emptyList(),
            preservedBlobsByGeneration = emptyMap(),
            existingRowsByGeneration = emptyMap(),
        )

    private fun result(
        gate: PreservedBlobDropGateReport,
        dropped: List<String> = emptyList(),
        deleted: Int = 0,
    ) = PreservedBlobDropResult(
        gateRun = PreservedBlobDropGateRun(
            backfill = PreservedShadowBackfillReport(
                checkedGenerations = 0,
                rewrittenGenerations = 0,
                rowsWritten = 0,
            ),
            gate = gate,
        ),
        droppedGenerationIds = dropped,
        deletedBlobRows = deleted,
        postDropGate = if (deleted > 0) passingGate() else null,
    )

    @Test
    fun `no blob rows is a logged no-op`() = runBlocking {
        val logs = mutableListOf<String>()
        StartupBlobDrop.run(drop = { result(passingGate()) }, log = logs::add)
        assertEquals(1, logs.size)
        assertTrue(logs.single().contains("nothing to do"))
    }

    @Test
    fun `dropped rows are logged with exact counts`() = runBlocking {
        val logs = mutableListOf<String>()
        StartupBlobDrop.run(
            drop = {
                result(
                    passingGate(),
                    dropped = listOf("gen-a", "gen-b"),
                    deleted = 2,
                )
            },
            log = logs::add,
        )
        assertEquals(1, logs.size)
        assertTrue(logs.single().contains("deleted 2"))
        assertTrue(logs.single().contains("2 generation"))
        assertFalse(logs.single().contains("gen-a"))
    }

    @Test
    fun `refusal is silent-logged without generation ids`() = runBlocking {
        val refusedGate = passingGate().copy(
            blockers = listOf(
                PreservedBlobDropBlocker(
                    generationId = "secret-generation-id",
                    kind = PreservedBlobDropBlockerKind.UNREPRESENTABLE_BLOB,
                    entryIndex = null,
                    containerKind = null,
                    containerId = null,
                    questionId = null,
                    detail = "detail must not be logged either",
                ),
            ),
        )
        val logs = mutableListOf<String>()
        // Must not throw: refusal never blocks the user.
        StartupBlobDrop.run(drop = { result(refusedGate) }, log = logs::add)
        assertEquals(1, logs.size)
        assertTrue(logs.single().contains("refused"))
        assertTrue(logs.single().contains("1 blocker"))
        assertTrue(logs.single().contains("UNREPRESENTABLE_BLOB"))
        assertFalse(logs.single().contains("secret-generation-id"))
        assertFalse(logs.single().contains("detail must not"))
    }

    @Test
    fun `thrown failure is swallowed and logged by kind only`() = runBlocking {
        val logs = mutableListOf<String>()
        StartupBlobDrop.run(
            drop = { throw IllegalStateException("sensitive detail") },
            log = logs::add,
        )
        assertEquals(1, logs.size)
        assertTrue(logs.single().contains("IllegalStateException"))
        assertFalse(logs.single().contains("sensitive detail"))
    }

    @Test
    fun `cancellation still propagates`() = runBlocking {
        try {
            StartupBlobDrop.run(
                drop = { throw CancellationException("stop") },
                log = { fail("cancellation must not be logged as failure") },
            )
            fail("cancellation must propagate")
        } catch (expected: CancellationException) {
            // expected
        }
    }

    @Test
    fun `launch runs the drop on the given dispatcher`() = runBlocking {
        val logs = mutableListOf<String>()
        var ran = false
        StartupBlobDrop.launch(
            drop = {
                ran = true
                result(passingGate())
            },
            log = logs::add,
            dispatcher = Dispatchers.Unconfined,
        ).join()
        assertTrue(ran)
        assertEquals(1, logs.size)
    }
}
