package io.github.frxdwashere.knowly.core.navigation

import androidx.navigation3.runtime.NavKey
import kotlinx.serialization.Serializable

/**
 * Typed route keys. Cross-feature movement goes through these keys; features
 * never depend on each other. Destinations are added by the PR that ships
 * the destination — no placeholder tabs.
 */
@Serializable
data object HomeKey : NavKey
