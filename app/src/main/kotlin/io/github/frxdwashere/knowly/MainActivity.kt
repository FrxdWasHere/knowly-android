package io.github.frxdwashere.knowly

import android.content.res.Configuration
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.navigation3.ui.NavDisplay
import dagger.hilt.android.AndroidEntryPoint
import io.github.frxdwashere.knowly.core.designsystem.KnowlyTheme
import io.github.frxdwashere.knowly.core.navigation.DeckDetailKey
import io.github.frxdwashere.knowly.core.navigation.HomeKey
import io.github.frxdwashere.knowly.core.navigation.LibraryKey
import io.github.frxdwashere.knowly.core.navigation.MIXED_DECK_ID
import io.github.frxdwashere.knowly.core.navigation.MoreKey
import io.github.frxdwashere.knowly.core.navigation.ReviewKey
import io.github.frxdwashere.knowly.core.navigation.StudyKey
import io.github.frxdwashere.knowly.feature.home.DeckDetailScreen
import io.github.frxdwashere.knowly.feature.home.HomeScreen
import io.github.frxdwashere.knowly.feature.home.LibraryScreen
import io.github.frxdwashere.knowly.feature.home.MoreScreen
import io.github.frxdwashere.knowly.feature.home.ReviewScreen
import io.github.frxdwashere.knowly.feature.home.StudyScreen
import io.github.frxdwashere.knowly.feature.home.ThemeChoice
import java.util.Locale

/**
 * 0.1 demo shell: four working bottom-navigation surfaces (Home, Review,
 * Library, More) fed by the bundled demo decks. No network. Language and
 * theme choices apply immediately in memory; they are not persisted yet,
 * and the More surface says so plainly.
 */
@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent { KnowlyShell() }
    }
}

@Composable
private fun KnowlyShell() {
    val context = LocalContext.current
    val decks = remember(context) { DemoData.load(context) }
    var languageTag by rememberSaveable { mutableStateOf("en") }
    var themeChoiceName by rememberSaveable { mutableStateOf(ThemeChoice.SYSTEM.name) }
    var demoExited by rememberSaveable { mutableStateOf(false) }
    val themeChoice = ThemeChoice.valueOf(themeChoiceName)
    val darkTheme = when (themeChoice) {
        ThemeChoice.SYSTEM -> isSystemInDarkTheme()
        ThemeChoice.LIGHT -> false
        ThemeChoice.DARK -> true
    }

    // Apply the in-app language choice to every stringResource below.
    val baseConfiguration = LocalConfiguration.current
    val localizedConfiguration = remember(languageTag, baseConfiguration) {
        Configuration(baseConfiguration).apply { setLocale(Locale(languageTag)) }
    }
    val localizedContext = remember(languageTag, context, localizedConfiguration) {
        context.createConfigurationContext(localizedConfiguration)
    }

    CompositionLocalProvider(
        LocalContext provides localizedContext,
        LocalConfiguration provides localizedConfiguration,
    ) {
        KnowlyTheme(darkTheme = darkTheme) {
            val backStack = rememberNavBackStack(HomeKey)
            val current: NavKey? = backStack.lastOrNull()
            val selectedTab: NavKey = when (current) {
                is DeckDetailKey -> LibraryKey
                is StudyKey -> ReviewKey
                ReviewKey -> ReviewKey
                LibraryKey -> LibraryKey
                MoreKey -> MoreKey
                else -> HomeKey
            }
            fun goToTab(key: NavKey) {
                backStack.clear()
                backStack.add(key)
            }
            fun goBack() {
                if (backStack.size > 1) backStack.removeLastOrNull()
            }

            Scaffold(
                modifier = Modifier.fillMaxSize(),
                bottomBar = {
                    NavigationBar {
                        val tabs = listOf(
                            HomeKey to R.string.tab_home,
                            ReviewKey to R.string.tab_review,
                            LibraryKey to R.string.tab_library,
                            MoreKey to R.string.tab_more,
                        )
                        tabs.forEach { (key, labelRes) ->
                            val selected = selectedTab == key
                            NavigationBarItem(
                                selected = selected,
                                onClick = { goToTab(key) },
                                // Text labels always; the filled/empty marker
                                // means selection is never colour-only.
                                icon = {
                                    Text(
                                        text = if (selected) "●" else "○",
                                        modifier = Modifier.clearAndSetSemantics { },
                                    )
                                },
                                label = { Text(stringResource(labelRes)) },
                                alwaysShowLabel = true,
                            )
                        }
                    }
                },
            ) { innerPadding ->
                NavDisplay(
                    backStack = backStack,
                    onBack = { goBack() },
                    modifier = Modifier.padding(innerPadding),
                    entryProvider = entryProvider {
                        entry<HomeKey> {
                            HomeScreen(
                                decks = decks,
                                demoExited = demoExited,
                                onStartReview = { backStack.add(StudyKey(MIXED_DECK_ID)) },
                                onOpenDeck = { backStack.add(DeckDetailKey(it)) },
                                onReenterDemo = { demoExited = false },
                            )
                        }
                        entry<ReviewKey> {
                            ReviewScreen(
                                decks = decks,
                                demoExited = demoExited,
                                onStartMixed = { backStack.add(StudyKey(MIXED_DECK_ID)) },
                                onStartDeck = { backStack.add(StudyKey(it)) },
                                onReenterDemo = { demoExited = false },
                            )
                        }
                        entry<LibraryKey> {
                            LibraryScreen(
                                decks = decks,
                                demoExited = demoExited,
                                onOpenDeck = { backStack.add(DeckDetailKey(it)) },
                                onReenterDemo = { demoExited = false },
                            )
                        }
                        entry<MoreKey> {
                            MoreScreen(
                                languageTag = languageTag,
                                onLanguageChange = { languageTag = it },
                                themeChoice = themeChoice,
                                onThemeChange = { themeChoiceName = it.name },
                                demoExited = demoExited,
                                onExitDemo = { demoExited = true },
                                onReenterDemo = { demoExited = false },
                            )
                        }
                        entry<DeckDetailKey> { key ->
                            DeckDetailScreen(
                                deck = decks.firstOrNull { it.id == key.deckId },
                                onBack = { goBack() },
                                onStudy = { backStack.add(StudyKey(it)) },
                            )
                        }
                        entry<StudyKey> { key ->
                            val mixed = key.deckId == MIXED_DECK_ID
                            val deck = decks.firstOrNull { it.id == key.deckId }
                            StudyScreen(
                                title = if (mixed) {
                                    stringResource(R.string.study_mixed_title)
                                } else {
                                    deck?.title ?: stringResource(R.string.study_mixed_title)
                                },
                                questions = when {
                                    demoExited -> emptyList()
                                    mixed -> decks.flatMap { it.questions }
                                    else -> deck?.questions ?: emptyList()
                                },
                                seed = 42,
                                shuffleQuestions = mixed,
                                onBack = { goBack() },
                            )
                        }
                    },
                )
            }
        }
    }
}
