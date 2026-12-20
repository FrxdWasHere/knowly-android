package io.github.frxdwashere.knowly.core.identity

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AuthorizationHarnessTest {

    @Test
    fun `catalogue covers every gated feature with unique ids`() {
        val ids = AuthorizationHarness.CASES.map { it.id }
        assertEquals(ids.size, ids.toSet().size)
        for (feature in CloudFeature.entries) {
            assertTrue(
                "no harness cases for $feature",
                AuthorizationHarness.casesFor(feature).isNotEmpty(),
            )
        }
    }

    @Test
    fun `evidence only from a complete passing run`() = runBlocking {
        val passing = HarnessProbe { case ->
            HarnessObservation(case.id, passed = true, observed = "403 denied")
        }
        val report = AuthorizationHarness.runAll(
            passing, setOf(CloudFeature.SYNC), "staging",
        ) { 1_700_000_000_000L }
        assertNotNull(report.evidenceFor(CloudFeature.SYNC, "run-1"))
        // A feature that did not run gets no evidence.
        assertNull(report.evidenceFor(CloudFeature.SOCIAL, "run-1"))

        val oneFailure = HarnessProbe { case ->
            HarnessObservation(case.id, passed = case.id != "SYNC-14", observed = "200")
        }
        val failedReport = AuthorizationHarness.runAll(
            oneFailure, setOf(CloudFeature.SYNC), "staging",
        ) { 1_700_000_000_000L }
        assertNull(failedReport.evidenceFor(CloudFeature.SYNC, "run-2"))
    }

    @Test
    fun `observations are redacted before storage`() = runBlocking {
        val leaky = HarnessProbe { case ->
            HarnessObservation(
                case.id,
                passed = false,
                observed = "Bearer abc.def.ghi for learner@example.com " +
                    "https://x.test/f?token=sekret sb_secret_123",
            )
        }
        val report = AuthorizationHarness.runAll(
            leaky, setOf(CloudFeature.ACCOUNT), "staging",
        ) { 1L }
        val observed = report.observations.first().observed
        assertFalse(observed.contains("abc.def.ghi"))
        assertFalse(observed.contains("learner@example.com"))
        assertFalse(observed.contains("sekret"))
        assertFalse(observed.contains("sb_secret_123"))
    }
}
