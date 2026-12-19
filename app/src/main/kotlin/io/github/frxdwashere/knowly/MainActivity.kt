package io.github.frxdwashere.knowly

import android.content.res.Configuration
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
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
import io.github.frxdwashere.knowly.core.domain.SessionMode
import io.github.frxdwashere.knowly.core.model.Deck
import io.github.frxdwashere.knowly.core.model.Question
import io.github.frxdwashere.knowly.core.model.QuestionId
import io.github.frxdwashere.knowly.core.model.SrsCard
import io.github.frxdwashere.knowly.core.navigation.DeckDetailKey
import io.github.frxdwashere.knowly.core.navigation.HomeKey
import io.github.frxdwashere.knowly.core.navigation.ImportExportKey
import io.github.frxdwashere.knowly.core.navigation.LibraryKey
import io.github.frxdwashere.knowly.core.navigation.MIXED_DECK_ID
import io.github.frxdwashere.knowly.core.navigation.MoreKey
import io.github.frxdwashere.knowly.core.navigation.ReviewKey
import io.github.frxdwashere.knowly.core.navigation.StudyKey
import io.github.frxdwashere.knowly.data.library.AppProfile
import io.github.frxdwashere.knowly.data.library.DeviceSettings
import io.github.frxdwashere.knowly.data.library.DeviceSettingsStore
import io.github.frxdwashere.knowly.data.library.ExportPayload
import io.github.frxdwashere.knowly.data.library.KnowlyRepository
import io.github.frxdwashere.knowly.data.library.LibraryState
import io.github.frxdwashere.knowly.data.library.SearchResult
import io.github.frxdwashere.knowly.feature.home.DeckDetailScreen
import io.github.frxdwashere.knowly.feature.home.HomeScreen
import io.github.frxdwashere.knowly.feature.home.LibraryScreen
import io.github.frxdwashere.knowly.feature.home.MoreScreen
import io.github.frxdwashere.knowly.feature.home.ReviewScreen
import io.github.frxdwashere.knowly.feature.home.ThemeChoice
import io.github.frxdwashere.knowly.feature.home.importexport.ImportExportScreen
import io.github.frxdwashere.knowly.feature.home.study.StudySessionScreen
import java.util.Locale
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 0.1 shell (Wave 3): four bottom-navigation surfaces over the Room
 * repository. Local and demo profiles are isolated generations; device
 * settings (theme/language/Potato/active profile) persist in DataStore.
 * No network anywhere in this graph.
 */
@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    @Inject lateinit var repository: KnowlyRepository
    @Inject lateinit var settingsStore: DeviceSettingsStore

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent { KnowlyShell(repository, settingsStore) }
    }
}

private data class StudyLoad(
    val title: String,
    val questions: List<Question>,
    val srs: Map<QuestionId, SrsCard>,
    val questionDeckIds: Map<QuestionId, String>,
)

@Composable
private fun KnowlyShell(
    repository: KnowlyRepository,
    settingsStore: DeviceSettingsStore,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val settings by settingsStore.settings.collectAsState(initial = DeviceSettings())
    val profile = settings.activeProfile
    val isDemo = profile == AppProfile.DEMO

    LaunchedEffect(profile) {
        repository.ensureProfile(
            profile,
            demoSeedJson = if (isDemo) DemoData.loadText(context) else null,
        )
    }
    val library by repository.observeLibrary(profile).collectAsState(
        initial = LibraryState(profile = profile, isDemo = isDemo),
    )

    val darkTheme = when (settings.theme) {
        "light" -> false
        "dark" -> true
        else -> isSystemInDarkTheme()
    }
    val baseConfiguration = LocalConfiguration.current
    val localizedConfiguration = remember(settings.languageTag, baseConfiguration) {
        Configuration(baseConfiguration).apply {
            setLocale(Locale(settings.languageTag))
        }
    }
    val localizedContext = remember(settings.languageTag, context, localizedConfiguration) {
        context.createConfigurationContext(localizedConfiguration)
    }

    val snackbar = remember { SnackbarHostState() }
    val exportUnavailable = stringResource(R.string.shell_export_unavailable)
    val exportSaved = stringResource(R.string.shell_export_saved)
    val exportFailed = stringResource(R.string.shell_export_failed)
    var pendingExport by remember { mutableStateOf<ExportPayload?>(null) }
    val createDocument = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json"),
    ) { uri ->
        val payload = pendingExport
        pendingExport = null
        if (uri != null && payload != null) {
            scope.launch {
                val ok = withContext(Dispatchers.IO) {
                    runCatching {
                        context.contentResolver.openOutputStream(uri)?.use { out ->
                            out.write(payload.jsonText.toByteArray(Charsets.UTF_8))
                        } ?: error("no output stream")
                    }.isSuccess
                }
                snackbar.showSnackbar(if (ok) exportSaved else exportFailed)
            }
        }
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
                MoreKey, ImportExportKey -> MoreKey
                else -> HomeKey
            }
            fun goToTab(key: NavKey) {
                backStack.clear()
                backStack.add(key)
            }
            fun goBack() {
                if (backStack.size > 1) backStack.removeLastOrNull()
            }
            fun switchProfile(next: AppProfile) {
                scope.launch { settingsStore.setActiveProfile(next) }
                goToTab(HomeKey)
            }

            Scaffold(
                modifier = Modifier.fillMaxSize(),
                snackbarHost = { SnackbarHost(snackbar) },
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
                                state = library,
                                onStartReview = {
                                    backStack.add(StudyKey(MIXED_DECK_ID, "review"))
                                },
                                onOpenDeck = { backStack.add(DeckDetailKey(it)) },
                                onImportExport = { backStack.add(ImportExportKey) },
                                onExitDemo = { switchProfile(AppProfile.LOCAL) },
                                onReenterDemo = { switchProfile(AppProfile.DEMO) },
                            )
                        }
                        entry<ReviewKey> {
                            ReviewScreen(
                                state = library,
                                onStartReview = {
                                    backStack.add(StudyKey(MIXED_DECK_ID, "review"))
                                },
                                onStartDeck = { backStack.add(StudyKey(it, "review")) },
                            )
                        }
                        entry<LibraryKey> {
                            var query by rememberSaveable { mutableStateOf("") }
                            var results by remember { mutableStateOf<List<SearchResult>>(emptyList()) }
                            var searching by remember { mutableStateOf(false) }
                            LaunchedEffect(query, profile, library.totalQuestions) {
                                if (query.isBlank()) {
                                    results = emptyList()
                                    searching = false
                                } else {
                                    searching = true
                                    delay(250)
                                    results = repository.search(profile, query)
                                    searching = false
                                }
                            }
                            LibraryScreen(
                                state = library,
                                query = query,
                                onQueryChange = { query = it },
                                searchResults = results,
                                searching = searching,
                                onOpenDeck = { backStack.add(DeckDetailKey(it)) },
                                onImportExport = { backStack.add(ImportExportKey) },
                            )
                        }
                        entry<MoreKey> {
                            MoreScreen(
                                settings = settings,
                                isDemo = isDemo,
                                onThemeChange = { choice ->
                                    scope.launch {
                                        settingsStore.setTheme(
                                            when (choice) {
                                                ThemeChoice.SYSTEM -> "system"
                                                ThemeChoice.LIGHT -> "light"
                                                ThemeChoice.DARK -> "dark"
                                            },
                                        )
                                    }
                                },
                                onLanguageChange = { tag ->
                                    scope.launch { settingsStore.setLanguageTag(tag) }
                                },
                                onPotatoChange = { enabled ->
                                    scope.launch { settingsStore.setPotatoMode(enabled) }
                                },
                                onExitDemo = { switchProfile(AppProfile.LOCAL) },
                                onReenterDemo = { switchProfile(AppProfile.DEMO) },
                                onImportExport = { backStack.add(ImportExportKey) },
                            )
                        }
                        entry<ImportExportKey> {
                            ImportExportScreen(
                                repository = repository,
                                profile = profile,
                                isDemo = isDemo,
                                onBack = { goBack() },
                                onImported = { goToTab(LibraryKey) },
                            )
                        }
                        entry<DeckDetailKey> { key ->
                            val deck by repository.observeDeck(profile, key.deckId)
                                .collectAsState(initial = null)
                            var loaded by remember(key.deckId, profile) {
                                mutableStateOf(false)
                            }
                            LaunchedEffect(key.deckId, profile) {
                                repository.deck(profile, key.deckId)
                                loaded = true
                            }
                            DeckDetailScreen(
                                deck = deck,
                                loading = !loaded && deck == null,
                                onBack = { goBack() },
                                onStudy = { backStack.add(StudyKey(it, "study")) },
                                onToggleBookmark = { qid, bookmarked ->
                                    scope.launch {
                                        repository.setBookmarked(
                                            profile, key.deckId, qid, bookmarked,
                                        )
                                    }
                                },
                                onToggleSuspended = { qid, suspended ->
                                    scope.launch {
                                        repository.setSuspended(
                                            profile, key.deckId, qid, suspended,
                                        )
                                    }
                                },
                                onExportDeck = { deckId ->
                                    scope.launch {
                                        val payload = repository.exportDeck(profile, deckId)
                                        if (payload == null) {
                                            snackbar.showSnackbar(exportUnavailable)
                                        } else {
                                            pendingExport = payload
                                            createDocument.launch(payload.fileName)
                                        }
                                    }
                                },
                            )
                        }
                        entry<StudyKey> { key ->
                            val mixedTitle = stringResource(R.string.study_mixed_title)
                            val load by produceState<StudyLoad?>(
                                initialValue = null,
                                key.deckId, key.mode, profile,
                            ) {
                                value = if (key.deckId == MIXED_DECK_ID) {
                                    val queue = repository.reviewQueue(
                                        profile, System.currentTimeMillis(),
                                    )
                                    StudyLoad(
                                        title = mixedTitle,
                                        questions = queue.map { it.question },
                                        srs = queue.mapNotNull { item ->
                                            item.srs?.let { item.question.id to it }
                                        }.toMap(),
                                        questionDeckIds = queue.associate {
                                            it.question.id to it.deckId
                                        },
                                    )
                                } else {
                                    val deck: Deck? = repository.deck(profile, key.deckId)
                                    if (deck == null) {
                                        StudyLoad(mixedTitle, emptyList(), emptyMap(), emptyMap())
                                    } else if (key.mode == "review") {
                                        val queue = repository.reviewQueue(
                                            profile, System.currentTimeMillis(),
                                        ).filter { it.deckId == key.deckId }
                                        StudyLoad(
                                            title = deck.title,
                                            questions = queue.map { it.question },
                                            srs = queue.mapNotNull { item ->
                                                item.srs?.let { item.question.id to it }
                                            }.toMap(),
                                            questionDeckIds = queue.associate {
                                                it.question.id to it.deckId
                                            },
                                        )
                                    } else {
                                        StudyLoad(
                                            title = deck.title,
                                            questions = deck.activeQuestions,
                                            srs = deck.srs,
                                            questionDeckIds = deck.questions.associate {
                                                it.id to deck.id.value
                                            },
                                        )
                                    }
                                }
                            }
                            val loaded = load
                            if (loaded == null) {
                                Box(
                                    modifier = Modifier.fillMaxSize(),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(stringResource(R.string.shell_loading))
                                }
                            } else {
                                StudySessionScreen(
                                    repository = repository,
                                    profile = profile,
                                    title = loaded.title,
                                    deckId = key.deckId.takeIf { it != MIXED_DECK_ID },
                                    mode = if (key.mode == "review") {
                                        SessionMode.REVIEW
                                    } else {
                                        SessionMode.STUDY
                                    },
                                    questions = loaded.questions,
                                    initialSrs = loaded.srs,
                                    seed = rememberSaveable(key.deckId, key.mode) {
                                        (profile.name + key.deckId + key.mode).hashCode()
                                    },
                                    onBack = { goBack() },
                                    onFinished = { goBack() },
                                    questionDeckIds = loaded.questionDeckIds,
                                )
                            }
                        }
                    },
                )
            }
        }
    }
}
