package io.github.frxdwashere.knowly

import android.util.Log
import io.github.frxdwashere.knowly.data.library.backup.PreservedBlobDropResult
import io.github.frxdwashere.knowly.data.library.db.KnowlyDatabase
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Startup wiring for the preserved-blob drop (Track S): once per
 * process, off the main thread, ask the DAO to drop the preserved
 * blob rows if — and only if — the all-generations gate proves the
 * shadow rows / quarantine / presence markers hold everything
 * ([io.github.frxdwashere.knowly.data.library.db.SettingsDao
 * .dropPreservedBlobsIfGatePasses], whose logic this file does not
 * touch).
 *
 * Contract:
 * - Async and never user-blocking: launched on [Dispatchers.IO]
 *   from `Application.onCreate`; first frame does not wait for it.
 * - Cheap no-op when no blob rows exist: the DAO's existence check
 *   returns before any sweep or proof, which is the steady state
 *   after a successful drop (a later pool write may recreate a
 *   blob row via the remaining dual-write; the next launch simply
 *   re-proves and re-drops).
 * - Refusal is silent to the user and logged, never surfaced: a
 *   failed gate keeps every blob row exactly as found, and the
 *   next launch retries. Counts/kinds only in the log — no
 *   generation ids, no blob content.
 * - A thrown failure (DB error mid-transaction, rolled back by
 *   Room) is likewise logged and swallowed; startup must not crash
 *   over a storage-split cleanup. Cancellation still propagates.
 */
internal object StartupBlobDrop {

    private const val TAG = "KnowlyBlobDrop"

    /** Fire-and-forget launch for `Application.onCreate`. */
    fun launch(database: KnowlyDatabase): Job =
        launch(
            drop = { database.settingsDao().dropPreservedBlobsIfGatePasses() },
        )

    /**
     * Seam for tests: [drop] is the DAO call, [log] receives one
     * line per outcome, [dispatcher] is where the work runs
     * (production: IO, off main).
     */
    fun launch(
        drop: suspend () -> PreservedBlobDropResult,
        log: (String) -> Unit = { message -> Log.i(TAG, message) },
        dispatcher: CoroutineDispatcher = Dispatchers.IO,
    ): Job = CoroutineScope(SupervisorJob() + dispatcher).launch {
        run(drop, log)
    }

    /** One attempt; never throws except on cancellation. */
    suspend fun run(
        drop: suspend () -> PreservedBlobDropResult,
        log: (String) -> Unit,
    ) {
        val result = try {
            drop()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Rolled back inside Room; blobs untouched. Log the
            // failure kind only and let startup continue — the
            // next launch retries the proof.
            log(
                "preserved blob drop failed (${e.javaClass.simpleName}); " +
                    "blobs kept, will retry next launch",
            )
            return
        }
        when {
            result.dropped -> log(
                "preserved blob drop: deleted ${result.deletedBlobRows} " +
                    "blob row(s) across " +
                    "${result.droppedGenerationIds.size} generation(s); " +
                    "post-drop proof passed",
            )
            result.refused -> {
                val blockers = result.gateRun.gate.blockers
                val kinds = blockers.map { it.kind.name }
                    .distinct().sorted().joinToString(",")
                log(
                    "preserved blob drop refused: ${blockers.size} " +
                        "blocker(s) [$kinds]; blobs kept, " +
                        "will retry next launch",
                )
            }
            else -> log(
                "preserved blob drop: no blob rows, nothing to do",
            )
        }
    }
}
