package io.github.frxdwashere.knowly

import android.os.Trace

/**
 * Startup trace sections (Track AF).
 *
 * Named `android.os.Trace` sections around the cold-start critical
 * path so a Perfetto capture of the releaseProfile build (or a
 * Macrobenchmark trace from the :benchmark module) shows where
 * startup time actually goes instead of one opaque process-start
 * blob. Platform API only (API 18+), no dependency, and sections
 * are no-ops when no trace is being captured, so this costs
 * nothing in normal use.
 *
 * Section names are stable identifiers: the Macrobenchmark
 * runbook in docs/PERFORMANCE.md refers to them, so rename them
 * only together with that doc. Keep names short (Trace truncates
 * at 127 chars) and prefixed so they are findable in Perfetto's
 * slice search.
 */
internal object StartupTrace {

    const val APPLICATION_ON_CREATE = "knowly:Application.onCreate"
    const val MAIN_ACTIVITY_ON_CREATE = "knowly:MainActivity.onCreate"
    const val MAIN_ACTIVITY_SET_CONTENT = "knowly:MainActivity.setContent"

    /**
     * Runs [block] inside a trace section named [name]. The section
     * is always closed, including when [block] throws, so a failed
     * startup never leaves an unbalanced slice in the trace.
     */
    inline fun <T> section(name: String, block: () -> T): T {
        Trace.beginSection(name)
        try {
            return block()
        } finally {
            Trace.endSection()
        }
    }
}
