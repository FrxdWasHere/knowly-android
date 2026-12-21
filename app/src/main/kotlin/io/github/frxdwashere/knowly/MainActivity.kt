package io.github.frxdwashere.knowly

import android.content.res.Configuration
import android.provider.Settings
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.navigation3.ui.NavDisplay
import androidx.savedstate.compose.LocalSavedStateRegistryOwner
import dagger.hilt.android.AndroidEntryPoint
import io.github.frxdwashere.knowly.core.designsystem.KnowlyBanner
import io.github.frxdwashere.knowly.core.designsystem.KnowlyIcons
import io.github.frxdwashere.knowly.core.designsystem.KnowlyLoadingSpinner
import io.github.frxdwashere.knowly.core.designsystem.KnowlyLogo
import io.github.frxdwashere.knowly.core.designsystem.KnowlyNavBar
import io.github.frxdwashere.knowly.core.designsystem.KnowlyNavItem
import io.github.frxdwashere.knowly.core.designsystem.KnowlyNavRail
import io.github.frxdwashere.knowly.core.designsystem.KnowlyPrimaryButton
import io.github.frxdwashere.knowly.core.designsystem.KnowlySkeletonCard
import io.github.frxdwashere.knowly.core.designsystem.KnowlySpacing
import io.github.frxdwashere.knowly.core.designsystem.KnowlyStatus
import io.github.frxdwashere.knowly.core.designsystem.KnowlyTheme
import io.github.frxdwashere.knowly.core.designsystem.KnowlyToastData
import io.github.frxdwashere.knowly.core.designsystem.KnowlyToastHost
import io.github.frxdwashere.knowly.core.designsystem.knowlyPaperBackground
import io.github.frxdwashere.knowly.core.designsystem.LocalKnowlyPalette
import io.github.frxdwashere.knowly.core.domain.SessionMode
import io.github.frxdwashere.knowly.core.model.Deck
import io.github.frxdwashere.knowly.core.model.Question
import io.github.frxdwashere.knowly.core.model.QuestionId
import io.github.frxdwashere.knowly.core.model.SrsCard
import io.github.frxdwashere.knowly.core.navigation.AccountKey
import io.github.frxdwashere.knowly.core.navigation.CreateKey
import io.github.frxdwashere.knowly.core.navigation.DeckDetailKey
import io.github.frxdwashere.knowly.core.navigation.HomeKey
import io.github.frxdwashere.knowly.core.navigation.ImportExportKey
import io.github.frxdwashere.knowly.core.navigation.LibraryKey
import io.github.frxdwashere.knowly.core.navigation.MIXED_DECK_ID
import io.github.frxdwashere.knowly.core.navigation.MoreKey
import io.github.frxdwashere.knowly.core.navigation.NotebookEditorKey
import io.github.frxdwashere.knowly.core.navigation.NotebooksKey
import io.github.frxdwashere.knowly.core.navigation.PrintKey
import io.github.frxdwashere.knowly.core.navigation.SocialKey
import io.github.frxdwashere.knowly.core.navigation.StudySystemsKey
import io.github.frxdwashere.knowly.core.navigation.ReviewKey
import io.github.frxdwashere.knowly.core.navigation.StudyKey
import io.github.frxdwashere.knowly.data.library.AppProfile
import io.github.frxdwashere.knowly.data.library.DeviceSettings
import io.github.frxdwashere.knowly.data.library.DeviceSettingsStore
import io.github.frxdwashere.knowly.data.library.ExportPayload
import io.github.frxdwashere.knowly.data.library.KnowlyRepository
import io.github.frxdwashere.knowly.data.library.LibraryState
import io.github.frxdwashere.knowly.data.library.SearchResult
import io.github.frxdwashere.knowly.data.library.db.KnowlyDatabase
import io.github.frxdwashere.knowly.feature.create.FileDraftStore
import io.github.frxdwashere.knowly.feature.create.FileProductivityStore
import io.github.frxdwashere.knowly.feature.create.ui.CreateRoute
import io.github.frxdwashere.knowly.feature.home.FeatureRoute
import io.github.frxdwashere.knowly.feature.reader.ReaderLibraryKey
import io.github.frxdwashere.knowly.feature.reader.ReaderRoot
import java.io.File
import io.github.frxdwashere.knowly.feature.home.DeckDetailScreen
import io.github.frxdwashere.knowly.feature.home.HomeScreen
import io.github.frxdwashere.knowly.feature.home.LibraryScreen
import io.github.frxdwashere.knowly.feature.home.MoreScreen
import io.github.frxdwashere.knowly.feature.home.ReviewScreen
import io.github.frxdwashere.knowly.feature.home.ThemeChoice
import io.github.frxdwashere.knowly.feature.home.importexport.ImportExportScreen
import io.github.frxdwashere.knowly.feature.home.resolveLanguageTag
import io.github.frxdwashere.knowly.feature.home.study.StudySessionScreen
import java.util.Locale
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 0.1 shell (Wave 3, Wave 4 H9/H10/H13; Bound Edition reskin): four
 * floating-navigation surfaces (solid coral active pill, due badge,
 * rail on expanded windows, floating sheet toast instead of the stock
 * Snackbar)
 * over the Room repository. Local and demo profiles are isolated
 * generations; device settings (theme/language/Potato/active profile)
 * persist in DataStore. No network anywhere in this graph.
 *
 * First frames are honest: nothing renders from default settings/library
 * state — a loading surface shows until settings, profile bootstrap, and
 * the library have actually loaded, and every load/write failure is
 * surfaced with a retry instead of a crash, infinite spinner, or wrong
 * profile/theme/language flash. All user-facing strings resolve inside
 * the locale provider. The bottom bar exists only on tab roots, so it
 * cannot destroy a study session or staged import (M14).
 */
@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    @Inject lateinit var repository: KnowlyRepository
    @Inject lateinit var settingsStore: DeviceSettingsStore
    @Inject lateinit var database: KnowlyDatabase

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent { KnowlyShell(repository, settingsStore, database) }
    }
}

private data class StudyLoad(
    val title: String,
    val questions: List<Question>,
    val srs: Map<QuestionId, SrsCard>,
    val questionDeckIds: Map<QuestionId, String>,
    val bookmarks: Set<QuestionId> = emptySet(),
    val suspended: Set<QuestionId> = emptySet(),
)

private enum class ShellMessage {
    EXPORT_UNAVAILABLE, EXPORT_SAVED, EXPORT_FAILED,
    SETTINGS_SAVE_FAILED, PROFILE_SWITCH_FAILED, ACTION_FAILED,
}

/** Branded loading surface: logo, skeleton sheet, ring spinner, label. */
@Composable
private fun ShellLoading(label: String) {
    val palette = LocalKnowlyPalette.current
    Box(
        modifier = Modifier.fillMaxSize().background(palette.background).knowlyPaperBackground()
            .windowInsetsPadding(
                WindowInsets.statusBars.union(WindowInsets.displayCutout)
                    .only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal),
            )
            .padding(KnowlySpacing.Xl),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.semantics(mergeDescendants = true) {
                contentDescription = label
                liveRegion = LiveRegionMode.Polite
            },
        ) {
            KnowlyLogo(size = 56.dp)
            Spacer(Modifier.height(KnowlySpacing.Md))
            KnowlySkeletonCard()
            Spacer(Modifier.height(KnowlySpacing.Md))
            Row(verticalAlignment = Alignment.CenterVertically) {
                KnowlyLoadingSpinner()
                Spacer(Modifier.width(KnowlySpacing.Sm))
                Text(text = label, style = MaterialTheme.typography.bodyLarge)
            }
        }
    }
}

/** Full-screen load failure: destructive banner plus a real retry. */
@Composable
private fun ShellError(
    title: String,
    body: String,
    retryText: String,
    onRetry: () -> Unit,
    backText: String? = null,
    onBack: (() -> Unit)? = null,
) {
    val palette = LocalKnowlyPalette.current
    Box(
        modifier = Modifier.fillMaxSize().background(palette.background).knowlyPaperBackground()
            .windowInsetsPadding(
                WindowInsets.statusBars.union(WindowInsets.displayCutout)
                    .only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal),
            )
            .padding(KnowlySpacing.Xl),
        contentAlignment = Alignment.Center,
    ) {
        Column {
            KnowlyBanner(
                title = title,
                body = body,
                status = KnowlyStatus.Destructive,
                icon = KnowlyIcons.CircleX,
                modifier = Modifier.semantics { heading() },
            )
            Spacer(Modifier.height(KnowlySpacing.Md))
            KnowlyPrimaryButton(text = retryText, onClick = onRetry)
            if (backText != null && onBack != null) {
                Spacer(Modifier.height(KnowlySpacing.Sm))
                KnowlyPrimaryButton(text = backText, onClick = onBack)
            }
        }
    }
}

@Composable
private fun KnowlyShell(
    repository: KnowlyRepository,
    settingsStore: DeviceSettingsStore,
    database: KnowlyDatabase,
) {
    var settings by remember { mutableStateOf<DeviceSettings?>(null) }
    var settingsFailed by remember { mutableStateOf(false) }
    var settingsRetry by rememberSaveable { mutableStateOf(0) }
    LaunchedEffect(settingsRetry) {
        settingsFailed = false
        try {
            settingsStore.settings.collect { settings = it }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Before first load: full-screen retry. After: keep the last
            // good settings rather than blanking the app.
            if (settings == null) settingsFailed = true
        }
    }

    val loadedSettings = settings
    if (loadedSettings == null) {
        // No wrong profile/theme/language first frame: branded loading
        // (system theme only) until the real settings arrive.
        KnowlyTheme(darkTheme = isSystemInDarkTheme()) {
            if (settingsFailed) {
                ShellError(
                    title = stringResource(R.string.shell_load_error_title),
                    body = stringResource(R.string.shell_load_error_body),
                    retryText = stringResource(R.string.shell_retry),
                    onRetry = { settingsRetry++ },
                )
            } else {
                ShellLoading(stringResource(R.string.shell_loading_settings))
            }
        }
        return
    }

    val context = LocalContext.current
    val baseConfiguration = LocalConfiguration.current
    val systemLanguage = remember(baseConfiguration) {
        baseConfiguration.locales.get(0)?.language
    }
    val resolvedLanguage = resolveLanguageTag(loadedSettings.languageTag, systemLanguage)
    val localizedConfiguration = remember(resolvedLanguage, baseConfiguration) {
        Configuration(baseConfiguration).apply {
            setLocale(Locale.forLanguageTag(resolvedLanguage))
        }
    }
    val localizedContext = remember(resolvedLanguage, context, localizedConfiguration) {
        context.createConfigurationContext(localizedConfiguration)
    }
    val darkTheme = when (loadedSettings.theme) {
        "light" -> false
        "dark" -> true
        else -> isSystemInDarkTheme()
    }
    // Retint system bars when the in-app theme override flips, so a
    // light app on a dark system (or vice versa) keeps readable bars.
    SideEffect {
        (context as? ComponentActivity)?.enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.auto(
                android.graphics.Color.TRANSPARENT,
                android.graphics.Color.TRANSPARENT,
            ) { darkTheme },
            navigationBarStyle = SystemBarStyle.auto(
                android.graphics.Color.TRANSPARENT,
                android.graphics.Color.TRANSPARENT,
            ) { darkTheme },
        )
    }

    // The activity-bound owners are looked up through LocalContext, so
    // swapping in the localized configuration context hides them and
    // rememberLauncherForActivityResult / BackHandler crash with
    // "No ActivityResultRegistryOwner was provided" (Fred's emulator,
    // 2026-12-20). Capture them above the locale provider and carry
    // them across explicitly. The ViewModelStoreOwner belongs in the
    // same set: viewModel() (study/import screens) and
    // createSavedStateHandle() resolve it through LocalContext when no
    // LocalViewModelStoreOwner is provided, and the localized
    // configuration context does not unwrap to the activity — so the
    // owner must be carried, not rediscovered below the provider.
    val activityResultRegistryOwner = checkNotNull(
        LocalActivityResultRegistryOwner.current,
    ) { "KnowlyShell must be hosted by an ActivityResultRegistryOwner activity" }
    val onBackPressedDispatcherOwner = checkNotNull(
        LocalOnBackPressedDispatcherOwner.current,
    ) { "KnowlyShell must be hosted by an OnBackPressedDispatcherOwner activity" }
    val savedStateRegistryOwner = LocalSavedStateRegistryOwner.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val viewModelStoreOwner = checkNotNull(
        LocalViewModelStoreOwner.current,
    ) { "KnowlyShell must be hosted by a ViewModelStoreOwner activity" }

    CompositionLocalProvider(
        LocalContext provides localizedContext,
        LocalActivityResultRegistryOwner provides activityResultRegistryOwner,
        LocalOnBackPressedDispatcherOwner provides onBackPressedDispatcherOwner,
        LocalSavedStateRegistryOwner provides savedStateRegistryOwner,
        LocalLifecycleOwner provides lifecycleOwner,
        LocalViewModelStoreOwner provides viewModelStoreOwner,
        LocalConfiguration provides localizedConfiguration,
        LocalLayoutDirection provides if (
            resolvedLanguage == "ar" || resolvedLanguage == "he"
        ) {
            LayoutDirection.Rtl
        } else {
            LayoutDirection.Ltr
        },
    ) {
        // Potato + system reduced-motion (animator duration scale 0)
        // feed the design system's single motion/flattening path.
        val reducedMotion = remember(context) {
            Settings.Global.getFloat(
                context.contentResolver,
                Settings.Global.ANIMATOR_DURATION_SCALE,
                1f,
            ) == 0f
        }
        KnowlyTheme(
            darkTheme = darkTheme,
            potato = loadedSettings.potatoMode,
            reducedMotion = reducedMotion,
        ) {
            KnowlyShellContent(
                repository = repository,
                settingsStore = settingsStore,
                database = database,
                resolvedLanguage = resolvedLanguage,
                settings = loadedSettings,
            )
        }
    }
}

@Composable
private fun KnowlyShellContent(
    repository: KnowlyRepository,
    settingsStore: DeviceSettingsStore,
    database: KnowlyDatabase,
    resolvedLanguage: String,
    settings: DeviceSettings,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val profile = settings.activeProfile
    val isDemo = profile == AppProfile.DEMO

    var pendingMessage by remember { mutableStateOf<ShellMessage?>(null) }
    var editingPlan by rememberSaveable { mutableStateOf(false) }
    val messageText = pendingMessage?.let { message ->
        stringResource(
            when (message) {
                ShellMessage.EXPORT_UNAVAILABLE -> R.string.shell_export_unavailable
                ShellMessage.EXPORT_SAVED -> R.string.shell_export_saved
                ShellMessage.EXPORT_FAILED -> R.string.shell_export_failed
                ShellMessage.SETTINGS_SAVE_FAILED -> R.string.shell_settings_save_failed
                ShellMessage.PROFILE_SWITCH_FAILED -> R.string.shell_profile_switch_failed
                ShellMessage.ACTION_FAILED -> R.string.shell_action_failed
            },
        )
    }
    // Floating sheet toast (web Sonner), auto-dismissed; the caller
    // owns timing, the design system owns the surface.
    val toast = messageText?.let { text ->
        KnowlyToastData(
            title = text,
            status = when (pendingMessage) {
                ShellMessage.EXPORT_SAVED -> KnowlyStatus.Success
                ShellMessage.EXPORT_UNAVAILABLE -> KnowlyStatus.Info
                else -> KnowlyStatus.Destructive
            },
        )
    }
    LaunchedEffect(pendingMessage) {
        if (pendingMessage != null) {
            delay(4_500)
            pendingMessage = null
        }
    }

    // Profile bootstrap + library load, gated so no screen renders from
    // a not-yet-loaded (empty/wrong-profile) library.
    var ensuredProfile by remember { mutableStateOf<AppProfile?>(null) }
    var library by remember(profile) { mutableStateOf<LibraryState?>(null) }
    var loadFailed by remember(profile) { mutableStateOf(false) }
    var loadRetry by rememberSaveable { mutableStateOf(0) }
    LaunchedEffect(profile, loadRetry) {
        loadFailed = false
        try {
            if (ensuredProfile != profile) {
                repository.ensureProfile(
                    profile,
                    demoSeedJson = if (isDemo) DemoData.loadText(context) else null,
                )
                ensuredProfile = profile
            }
            repository.observeLibrary(profile).collect { library = it }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            loadFailed = true
            if (library != null) pendingMessage = ShellMessage.ACTION_FAILED
        }
    }

    // Deck export: pending deck/file survive rotation and process death;
    // the payload is re-prepared if the picker result arrives after
    // recreation, so a created file is never left empty by a no-op.
    var pendingExportDeckId by rememberSaveable { mutableStateOf<String?>(null) }
    var pendingExportPayload by remember { mutableStateOf<ExportPayload?>(null) }
    val createDocument = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json"),
    ) { uri ->
        val deckId = pendingExportDeckId
        pendingExportDeckId = null
        if (uri == null || deckId == null) {
            pendingExportPayload = null
            return@rememberLauncherForActivityResult
        }
        scope.launch {
            val payload = pendingExportPayload ?: try {
                repository.exportDeck(profile, deckId)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                null
            }
            pendingExportPayload = null
            if (payload == null) {
                pendingMessage = ShellMessage.EXPORT_FAILED
                return@launch
            }
            val ok = withContext(Dispatchers.IO) {
                runCatching {
                    context.contentResolver.openOutputStream(uri, "wt")?.use { out ->
                        out.write(payload.jsonText.toByteArray(Charsets.UTF_8))
                        out.flush()
                    } ?: error("no output stream")
                }.isSuccess
            }
            pendingMessage = if (ok) {
                ShellMessage.EXPORT_SAVED
            } else {
                ShellMessage.EXPORT_FAILED
            }
        }
    }

    val backStack = rememberNavBackStack(HomeKey)
    val current: NavKey? = backStack.lastOrNull()
    val selectedTab: NavKey = selectedTabFor(current)
    fun goToTab(key: NavKey) {
        if (tabTapIsNoOp(current, key)) return
        backStack.clear()
        backStack.add(key)
    }
    fun push(key: NavKey) {
        if (shouldPush(backStack.lastOrNull(), key)) backStack.add(key)
    }
    fun goBack() {
        if (backStack.size > 1) backStack.removeLastOrNull()
    }
    fun openFeature(route: String) {
        if (route.startsWith("study:")) {
            push(StudySystemsKey(route.removePrefix("study:")))
            return
        }
        push(
            when (route) {
                FeatureRoute.CREATE -> CreateKey
                FeatureRoute.STUDY -> StudySystemsKey()
                FeatureRoute.NOTEBOOKS -> NotebooksKey
                FeatureRoute.PRINT -> PrintKey()
                FeatureRoute.ACCOUNT -> AccountKey
                FeatureRoute.SOCIAL -> SocialKey
                else -> ReaderLibraryKey
            },
        )
    }

    var switchingTo by remember { mutableStateOf<AppProfile?>(null) }
    LaunchedEffect(profile, switchingTo) {
        if (switchingTo != null && profile == switchingTo) {
            switchingTo = null
            goToTab(HomeKey)
        }
    }
    fun switchProfile(next: AppProfile) {
        if (next == profile || switchingTo != null) return
        switchingTo = next
        scope.launch {
            try {
                // A staged preview never survives a profile flip (H9).
                repository.cancelAllImports()
                // Bootstrap the target first, then commit the switch, so
                // the old profile never flashes as the new one and a
                // failure leaves the user where they were (H13).
                repository.ensureProfile(
                    next,
                    demoSeedJson = if (next == AppProfile.DEMO) {
                        DemoData.loadText(context)
                    } else {
                        null
                    },
                )
                ensuredProfile = next
                settingsStore.setActiveProfile(next)
            } catch (e: CancellationException) {
                switchingTo = null
                throw e
            } catch (e: Exception) {
                switchingTo = null
                ensuredProfile = profile
                pendingMessage = ShellMessage.PROFILE_SWITCH_FAILED
            }
        }
    }
    fun saveSetting(write: suspend () -> Unit) {
        scope.launch {
            try {
                write()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                pendingMessage = ShellMessage.SETTINGS_SAVE_FAILED
            }
        }
    }

    val loadedLibrary = library
    val palette = LocalKnowlyPalette.current
    val navVisible = bottomBarVisible(current) && loadedLibrary != null && settings.onboardingDone && !editingPlan
    val dueCount = loadedLibrary?.dueCount?.coerceAtLeast(0) ?: 0
    val tabKeys = listOf(HomeKey, ReviewKey, LibraryKey, MoreKey)
    val navItems = listOf(
        KnowlyNavItem(
            label = stringResource(R.string.tab_home),
            icon = KnowlyIcons.Home,
        ),
        KnowlyNavItem(
            label = stringResource(R.string.tab_review),
            icon = KnowlyIcons.RotateCcw,
            badgeCount = dueCount,
            badgeContentDescription = if (dueCount > 0) {
                pluralStringResource(R.plurals.w5_due_badge, dueCount, dueCount)
            } else {
                null
            },
        ),
        KnowlyNavItem(
            label = stringResource(R.string.tab_library),
            icon = KnowlyIcons.Library,
        ),
        KnowlyNavItem(
            label = stringResource(R.string.tab_more),
            icon = KnowlyIcons.Ellipsis,
        ),
    )
    val selectedIndex = tabKeys.indexOf(selectedTab).coerceAtLeast(0)
    // Onboarding owns the whole window (full-bleed panel color, its own
    // inset-safe content and pinned footer): the shell must not wrap it
    // in the paper pattern, status-bar padding, demo strip, or bottom
    // spacer. The back stack still sits on HomeKey underneath it, which
    // is how the demo strip used to leak in below the panel.
    val onboardingActive = onboardingFullBleed(
        libraryLoaded = loadedLibrary != null,
        profileEnsured = ensuredProfile == profile,
        onboardingDone = settings.onboardingDone,
        editingPlan = editingPlan,
    )
    val bottomInset = WindowInsets.navigationBars.asPaddingValues()
        .calculateBottomPadding()
    BoxWithConstraints(
        modifier = Modifier.fillMaxSize().background(palette.background)
            .then(if (onboardingActive) Modifier else Modifier.knowlyPaperBackground()),
    ) {
        // Expanded windows get the rail variant of the same anatomy;
        // compact/medium get the floating sheet bar (web mobile shell).
        val expanded = maxWidth >= 840.dp
        // Edge-to-edge shell insets (Fred's Infinix punch-hole): the
        // background bleeds under the status bar/cutout, but every
        // destination's text and controls start below/beside them.
        // statusBars ∪ displayCutout, top + horizontal only; the
        // bottom is owned by the nav bar / bottom spacer below, and
        // windowInsetsPadding consumes these insets so destinations
        // must not re-apply them (no double padding).
        Row(
            modifier = Modifier.fillMaxSize().then(
                if (onboardingActive) {
                    Modifier
                } else {
                    Modifier.windowInsetsPadding(
                        WindowInsets.statusBars.union(WindowInsets.displayCutout)
                            .only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal),
                    )
                },
            ),
        ) {
            if (expanded && navVisible) {
                KnowlyNavRail(
                    items = navItems,
                    selectedIndex = selectedIndex,
                    onSelect = { goToTab(tabKeys[it]) },
                    header = {
                        KnowlyLogo(
                            contentDescription = stringResource(R.string.w5_brand),
                        )
                    },
                )
            }
            Column(modifier = Modifier.weight(1f).fillMaxSize()) {
                Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            when {
                loadFailed && loadedLibrary == null -> {
                    ShellError(
                        title = stringResource(R.string.shell_load_error_title),
                        body = stringResource(R.string.shell_load_error_body),
                        retryText = stringResource(R.string.shell_retry),
                        onRetry = { loadRetry++ },
                    )
                }

                loadedLibrary == null || ensuredProfile != profile -> {
                    ShellLoading(stringResource(R.string.shell_loading))
                }

                !settings.onboardingDone || editingPlan -> {
                    OnboardingScreen(
                        initial = settings,
                        onSkip = {
                            editingPlan = false
                            saveSetting { settingsStore.setOnboardingDone(true) }
                        },
                        onFinish = { answers ->
                            editingPlan = false
                            saveSetting {
                                settingsStore.saveOnboarding(
                                    goal = answers.goal,
                                    subjects = answers.subjects,
                                    level = answers.level,
                                    dailyMinutes = answers.dailyMinutes,
                                    examDate = answers.examDate,
                                    preferredMode = answers.preferredMode,
                                    notificationsWanted = answers.notificationsWanted,
                                )
                            }
                        },
                    )
                }

                else -> {
                    NavDisplay(
                        backStack = backStack,
                        onBack = { goBack() },
                        entryProvider = entryProvider {
                            entry<HomeKey> {
                                HomeScreen(
                                    state = loadedLibrary,
                                    onStartReview = {
                                        push(StudyKey(MIXED_DECK_ID, "review"))
                                    },
                                    onOpenDeck = { push(DeckDetailKey(it)) },
                                    onImportExport = { push(ImportExportKey) },
                                    onExitDemo = { switchProfile(AppProfile.LOCAL) },
                                    onReenterDemo = { switchProfile(AppProfile.DEMO) },
                                    onOpenFeature = ::openFeature,
                                    preferredMode = settings.preferredMode,
                                )
                            }
                            entry<ReviewKey> {
                                ReviewScreen(
                                    state = loadedLibrary,
                                    onStartReview = {
                                        push(StudyKey(MIXED_DECK_ID, "review"))
                                    },
                                    onStartDeck = { push(StudyKey(it, "review")) },
                                    onOpenFeature = ::openFeature,
                                )
                            }
                            entry<LibraryKey> {
                                var query by rememberSaveable { mutableStateOf("") }
                                var results by remember {
                                    mutableStateOf<List<SearchResult>>(emptyList())
                                }
                                var searching by remember { mutableStateOf(false) }
                                var searchFailed by remember { mutableStateOf(false) }
                                var searchRetry by rememberSaveable { mutableStateOf(0) }
                                LaunchedEffect(
                                    query,
                                    profile,
                                    loadedLibrary.totalQuestions,
                                    searchRetry,
                                ) {
                                    if (query.isBlank()) {
                                        results = emptyList()
                                        searching = false
                                        searchFailed = false
                                    } else {
                                        searching = true
                                        searchFailed = false
                                        delay(250)
                                        try {
                                            results = repository.search(profile, query)
                                        } catch (e: CancellationException) {
                                            throw e
                                        } catch (e: Exception) {
                                            searchFailed = true
                                            results = emptyList()
                                        }
                                        searching = false
                                    }
                                }
                                LibraryScreen(
                                    state = loadedLibrary,
                                    query = query,
                                    onQueryChange = { query = it },
                                    searchResults = results,
                                    searching = searching,
                                    onOpenDeck = { push(DeckDetailKey(it)) },
                                    onImportExport = { push(ImportExportKey) },
                                    searchFailed = searchFailed,
                                    onRetrySearch = { searchRetry++ },
                                    onOpenFeature = ::openFeature,
                                )
                            }
                            entry<MoreKey> {
                                MoreScreen(
                                    settings = settings,
                                    isDemo = isDemo,
                                    onThemeChange = { choice ->
                                        saveSetting {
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
                                        saveSetting { settingsStore.setLanguageTag(tag) }
                                    },
                                    onPotatoChange = { enabled ->
                                        saveSetting {
                                            settingsStore.setPotatoMode(enabled)
                                        }
                                    },
                                    onExitDemo = { switchProfile(AppProfile.LOCAL) },
                                    onReenterDemo = { switchProfile(AppProfile.DEMO) },
                                    onImportExport = { push(ImportExportKey) },
                                    onOpenFeature = ::openFeature,
                                    dueCount = loadedLibrary.dueCount,
                                    onEditPlan = { editingPlan = true },
                                )
                            }
                            entry<ImportExportKey> {
                                ImportExportScreen(
                                    repository = repository,
                                    profile = profile,
                                    isDemo = isDemo,
                                    onBack = { goBack() },
                                    onImported = { goToTab(LibraryKey) },
                                    existingDeckTitles = loadedLibrary.decks.associate {
                                        it.id.value to it.title
                                    },
                                )
                            }
                            entry<DeckDetailKey> { key ->
                                var deck by remember(key.deckId, profile) {
                                    mutableStateOf<Deck?>(null)
                                }
                                var deckLoaded by remember(key.deckId, profile) {
                                    mutableStateOf(false)
                                }
                                var deckFailed by remember(key.deckId, profile) {
                                    mutableStateOf(false)
                                }
                                var deckRetry by rememberSaveable(key.deckId) {
                                    mutableStateOf(0)
                                }
                                LaunchedEffect(key.deckId, profile, deckRetry) {
                                    deckFailed = false
                                    try {
                                        repository.observeDeck(profile, key.deckId)
                                            .collect {
                                                deck = it
                                                deckLoaded = true
                                            }
                                    } catch (e: CancellationException) {
                                        throw e
                                    } catch (e: Exception) {
                                        deckFailed = true
                                        deckLoaded = true
                                    }
                                }
                                DeckDetailScreen(
                                    deck = deck,
                                    loading = !deckLoaded,
                                    onBack = { goBack() },
                                    onStudy = { push(StudyKey(it, "study")) },
                                    onToggleBookmark = { qid, bookmarked ->
                                        scope.launch {
                                            try {
                                                repository.setBookmarked(
                                                    profile, key.deckId, qid, bookmarked,
                                                )
                                            } catch (e: CancellationException) {
                                                throw e
                                            } catch (e: Exception) {
                                                pendingMessage =
                                                    ShellMessage.ACTION_FAILED
                                            }
                                        }
                                    },
                                    onToggleSuspended = { qid, suspended ->
                                        scope.launch {
                                            try {
                                                repository.setSuspended(
                                                    profile, key.deckId, qid, suspended,
                                                )
                                            } catch (e: CancellationException) {
                                                throw e
                                            } catch (e: Exception) {
                                                pendingMessage =
                                                    ShellMessage.ACTION_FAILED
                                            }
                                        }
                                    },
                                    onExportDeck = { deckId ->
                                        if (isDemo) {
                                            pendingMessage =
                                                ShellMessage.EXPORT_UNAVAILABLE
                                        } else {
                                            scope.launch {
                                                val payload = try {
                                                    repository.exportDeck(profile, deckId)
                                                } catch (e: CancellationException) {
                                                    throw e
                                                } catch (e: Exception) {
                                                    null
                                                }
                                                if (payload == null) {
                                                    pendingMessage =
                                                        ShellMessage.EXPORT_FAILED
                                                } else {
                                                    pendingExportDeckId = deckId
                                                    pendingExportPayload = payload
                                                    createDocument.launch(payload.fileName)
                                                }
                                            }
                                        }
                                    },
                                    isDemo = isDemo,
                                    loadFailed = deckFailed,
                                    onRetryLoad = {
                                        deckLoaded = false
                                        deckRetry++
                                    },
                                    onToggleFavorite = { favorite ->
                                        scope.launch {
                                            val ok = runCatching {
                                                repository.setDeckFavorite(
                                                    profile, key.deckId, favorite,
                                                )
                                            }.getOrDefault(false)
                                            if (!ok) {
                                                pendingMessage =
                                                    ShellMessage.ACTION_FAILED
                                            }
                                        }
                                    },
                                    onSaveNote = { qid, note ->
                                        scope.launch {
                                            val ok = runCatching {
                                                repository.setQuestionNote(
                                                    profile, key.deckId, qid, note,
                                                )
                                            }.getOrDefault(false)
                                            if (!ok) {
                                                pendingMessage =
                                                    ShellMessage.ACTION_FAILED
                                            }
                                        }
                                    },
                                    onPrintDeck = { deckId ->
                                        push(PrintKey("deck", deckId))
                                    },
                                )
                            }
                            entry<StudyKey> { key ->
                                val mixedTitle = stringResource(R.string.study_mixed_title)
                                var load by remember(key.deckId, key.mode, profile) {
                                    mutableStateOf<StudyLoad?>(null)
                                }
                                var loadError by remember(key.deckId, key.mode, profile) {
                                    mutableStateOf(false)
                                }
                                var studyRetry by rememberSaveable(key.deckId, key.mode) {
                                    mutableStateOf(0)
                                }
                                LaunchedEffect(
                                    key.deckId,
                                    key.mode,
                                    profile,
                                    studyRetry,
                                ) {
                                    loadError = false
                                    load = null
                                    try {
                                        load = if (key.deckId == MIXED_DECK_ID) {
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
                                            val deck: Deck? =
                                                repository.deck(profile, key.deckId)
                                            if (deck == null) {
                                                StudyLoad(
                                                    mixedTitle,
                                                    emptyList(),
                                                    emptyMap(),
                                                    emptyMap(),
                                                )
                                            } else if (key.mode == "review") {
                                                val queue = repository.reviewQueue(
                                                    profile, System.currentTimeMillis(),
                                                ).filter { it.deckId == key.deckId }
                                                StudyLoad(
                                                    title = deck.title,
                                                    questions = queue.map { it.question },
                                                    srs = queue.mapNotNull { item ->
                                                        item.srs?.let {
                                                            item.question.id to it
                                                        }
                                                    }.toMap(),
                                                    questionDeckIds = queue.associate {
                                                        it.question.id to it.deckId
                                                    },
                                                    bookmarks = deck.bookmarks,
                                                    suspended = deck.suspended,
                                                )
                                            } else {
                                                StudyLoad(
                                                    title = deck.title,
                                                    questions = deck.activeQuestions,
                                                    srs = deck.srs,
                                                    questionDeckIds =
                                                        deck.questions.associate {
                                                            it.id to deck.id.value
                                                        },
                                                    bookmarks = deck.bookmarks,
                                                    suspended = deck.suspended,
                                                )
                                            }
                                        }
                                    } catch (e: CancellationException) {
                                        throw e
                                    } catch (e: Exception) {
                                        loadError = true
                                    }
                                }
                                val loaded = load
                                when {
                                    loadError -> {
                                        ShellError(
                                            title = stringResource(
                                                R.string.shell_study_load_error_title,
                                            ),
                                            body = stringResource(
                                                R.string.shell_study_load_error_body,
                                            ),
                                            retryText = stringResource(
                                                R.string.shell_retry,
                                            ),
                                            onRetry = { studyRetry++ },
                                            backText = stringResource(
                                                R.string.shell_back,
                                            ),
                                            onBack = { goBack() },
                                        )
                                    }

                                    loaded == null -> {
                                        ShellLoading(
                                            stringResource(R.string.shell_loading),
                                        )
                                    }

                                    else -> {
                                        StudySessionScreen(
                                            repository = repository,
                                            profile = profile,
                                            title = loaded.title,
                                            deckId = key.deckId.takeIf {
                                                it != MIXED_DECK_ID
                                            },
                                            mode = if (key.mode == "review") {
                                                SessionMode.REVIEW
                                            } else {
                                                SessionMode.STUDY
                                            },
                                            questions = loaded.questions,
                                            initialSrs = loaded.srs,
                                            seed = remember(
                                                key.deckId, key.mode, profile,
                                            ) {
                                                // Fresh shuffle per study entry;
                                                // restored snapshots keep their
                                                // saved seed in the codec.
                                                kotlin.random.Random.nextInt()
                                            },
                                            onBack = { goBack() },
                                            onFinished = { goBack() },
                                            questionDeckIds = loaded.questionDeckIds,
                                            isDemo = isDemo,
                                            initialBookmarks = loaded.bookmarks,
                                            initialSuspended = loaded.suspended,
                                        )
                                    }
                                }
                            }
                            entry<ReaderLibraryKey> {
                                ReaderRoot(
                                    repository = repository,
                                    profile = profile,
                                    onExit = { goBack() },
                                    onOpenDeck = { push(DeckDetailKey(it)) },
                                )
                            }
                            entry<CreateKey> {
                                val filesDir = LocalContext.current.filesDir
                                val profileDir = remember(filesDir, profile) {
                                    File(filesDir, "create-" + profile.name.lowercase())
                                        .apply { mkdirs() }
                                }
                                CreateRoute(
                                    repository = repository,
                                    profile = profile,
                                    isDemo = isDemo,
                                    draftStore = remember(profileDir) {
                                        FileDraftStore(File(profileDir, "drafts"))
                                    },
                                    productivityStore = remember(profileDir) {
                                        FileProductivityStore(
                                            File(profileDir, "productivity.json"),
                                        )
                                    },
                                    onBack = { goBack() },
                                )
                            }
                            entry<StudySystemsKey> { key ->
                                StudySystemsRoute(
                                    repository = repository,
                                    database = database,
                                    profile = profile,
                                    languageTag = resolvedLanguage,
                                    initialSurface = key.surface,
                                    onBack = { goBack() },
                                )
                            }
                            entry<NotebooksKey> {
                                NotebooksRoute(
                                    profile = profile,
                                    onOpenNotebook = { push(NotebookEditorKey(it)) },
                                    onBack = { goBack() },
                                )
                            }
                            entry<NotebookEditorKey> { key ->
                                NotebookEditorRoute(
                                    profile = profile,
                                    notebookId = key.notebookId,
                                    onBack = { goBack() },
                                )
                            }
                            entry<PrintKey> { key ->
                                PrintRoute(
                                    repository = repository,
                                    profile = profile,
                                    kind = key.kind,
                                    id = key.id,
                                    onBack = { goBack() },
                                    onOpenPrint = { kind, id ->
                                        push(PrintKey(kind, id))
                                    },
                                )
                            }
                            entry<AccountKey> {
                                AccountRoute(
                                    profile = profile,
                                    onBack = { goBack() },
                                    onToggleDemo = {
                                        switchProfile(
                                            if (isDemo) {
                                                AppProfile.LOCAL
                                            } else {
                                                AppProfile.DEMO
                                            },
                                        )
                                    },
                                )
                            }
                            entry<SocialKey> {
                                SocialRoute(profile = profile, onBack = { goBack() })
                            }
                        },
                    )
                }
            }

            if (switchingTo != null) {
                ShellLoading(stringResource(R.string.shell_profile_switching))
            }
                }
                // Demo banner in the shell only on Home itself: every
                // other demo surface carries its own in-content banner
                // (H9), and onboarding/login/loading — where the back
                // stack may still read HomeKey — never show the strip.
                if (
                    demoBannerVisible(
                        isDemo = isDemo,
                        current = current,
                        onboardingDone = settings.onboardingDone,
                        editingPlan = editingPlan,
                        libraryLoaded = loadedLibrary != null,
                        switchingProfile = switchingTo != null,
                    )
                ) {
                    KnowlyBanner(
                        title = stringResource(R.string.shell_demo_strip),
                        status = KnowlyStatus.Info,
                        icon = KnowlyIcons.FlaskConical,
                        modifier = Modifier
                            .padding(
                                horizontal = KnowlySpacing.Sm,
                                vertical = KnowlySpacing.Xs,
                            )
                            .semantics { liveRegion = LiveRegionMode.Polite },
                    )
                }
                if (!expanded && navVisible) {
                    KnowlyNavBar(
                        items = navItems,
                        selectedIndex = selectedIndex,
                        onSelect = { goToTab(tabKeys[it]) },
                        modifier = Modifier.padding(
                            start = KnowlySpacing.Sm,
                            end = KnowlySpacing.Sm,
                            top = KnowlySpacing.Xs,
                            bottom = bottomInset + KnowlySpacing.Sm,
                        ),
                    )
                } else if (!onboardingActive) {
                    // Onboarding insets its own footer above the gesture
                    // bar; a shell spacer would double-pad it and break
                    // the full-bleed panel.
                    Spacer(Modifier.height(bottomInset))
                }
            }
        }
        KnowlyToastHost(
            // Toast lives outside the inset-padded Row; keep it clear
            // of a landscape punch-hole on either side.
            modifier = Modifier.windowInsetsPadding(
                WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal),
            ),
            toast = toast,
            bottomPadding = if (navVisible && !expanded) {
                bottomInset + 112.dp
            } else {
                bottomInset + KnowlySpacing.Xl
            },
            closeContentDescription = stringResource(R.string.w5_close),
            onDismiss = { pendingMessage = null },
        )
    }
}
