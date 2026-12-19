package io.github.frxdwashere.knowly

import android.content.Context

/**
 * Bundled demo seed access. The shell seeds the isolated DEMO profile
 * through `KnowlyRepository.ensureProfile(AppProfile.DEMO, loadText())`
 * exactly once; screens then read the demo library from the repository
 * like any other profile. Demo content is never exported or merged
 * into the local profile, and no network is involved.
 */
object DemoData {
    private const val ASSET_NAME = "demo-decks.json"

    /**
     * Raw bundled demo seed text (`{decks: [...]}`), or null when the
     * asset is unreadable; the shell then shows its honest empty states.
     */
    fun loadText(context: Context): String? = try {
        context.assets.open(ASSET_NAME).bufferedReader().use { it.readText() }
    } catch (e: Exception) {
        null
    }
}
