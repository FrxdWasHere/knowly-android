package io.github.frxdwashere.knowly

import android.content.Intent
import android.content.res.Configuration
import android.provider.Settings
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.foundation.layout.ime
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
import androidx.compose.runtime.DisposableEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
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
import io.github.frxdwashere.knowly.core.designsystem.KnowlyBottomBar
import io.github.frxdwashere.knowly.core.designsystem.KnowlyBottomBarHeight
import io.github.frxdwashere.knowly.core.designsystem.KnowlyIcons
import io.github.frxdwashere.knowly.core.designsystem.KnowlyLoadingSpinner
import io.github.frxdwashere.knowly.core.designsystem.KnowlyLogo
import io.github.frxdwashere.knowly.core.designsystem.KnowlyNavItem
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
import io.github.frxdwashere.knowly.core.model.BinderLabel
import io.github.frxdwashere.knowly.core.model.Question
import io.github.frxdwashere.knowly.core.model.QuestionId
import io.github.frxdwashere.knowly.core.model.SrsCard
import io.github.frxdwashere.knowly.core.navigation.AccountKey
import io.github.frxdwashere.knowly.core.navigation.BookmarksKey
import io.github.frxdwashere.knowly.core.navigation.LabelsKey
import io.github.frxdwashere.knowly.core.navigation.PapersKey
import io.github.frxdwashere.knowly.core.navigation.TimetableKey
import io.github.frxdwashere.knowly.core.navigation.CreateKey
import io.github.frxdwashere.knowly.core.navigation.DeckDetailKey
import io.github.frxdwashere.knowly.core.navigation.ExamPaperKey
import io.github.frxdwashere.knowly.core.navigation.ExamPracticeKey
import io.github.frxdwashere.knowly.core.navigation.ExamsKey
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
import io.github.frxdwashere.knowly.auth.AccountAuthGateway
import io.github.frxdwashere.knowly.core.identity.AuthException
import io.github.frxdwashere.knowly.core.identity.AuthFailure
import io.github.frxdwashere.knowly.core.identity.AuthFlow
import io.github.frxdwashere.knowly.core.identity.AuthState
import io.github.frxdwashere.knowly.core.identity.CallbackResult
import io.github.frxdwashere.knowly.core.identity.ProfileKind
import io.github.frxdwashere.knowly.core.identity.SignOutScope
import io.github.frxdwashere.knowly.data.library.AppProfile
import io.github.frxdwashere.knowly.data.library.DeckToolsResult
import io.github.frxdwashere.knowly.data.library.DeviceSettings
import io.github.frxdwashere.knowly.data.library.DeviceSettingsStore
import io.github.frxdwashere.knowly.data.library.ExportPayload
import io.github.frxdwashere.knowly.data.library.KnowlyRepository
import io.github.frxdwashere.knowly.data.library.LibraryState
import io.github.frxdwashere.knowly.data.library.ReviewItem
import io.github.frxdwashere.knowly.data.library.SearchResult
import io.github.frxdwashere.knowly.data.library.db.KnowlyDatabase
import io.github.frxdwashere.knowly.feature.create.ArtifactKind
import io.github.frxdwashere.knowly.feature.create.FileDraftStore
import io.github.frxdwashere.knowly.feature.create.ForgeRequest
import io.github.frxdwashere.knowly.feature.create.ForgeNotebookSources
import io.github.frxdwashere.knowly.feature.create.ForgeSourceKind
import io.github.frxdwashere.knowly.feature.create.ForgeSourceMaterial
import io.github.frxdwashere.knowly.feature.create.ForgeSourceOption
import io.github.frxdwashere.knowly.feature.create.forgeNotebookMaterial
import io.github.frxdwashere.knowly.feature.create.FileProductivityStore
import io.github.frxdwashere.knowly.feature.create.ui.CreateRoute
import io.github.frxdwashere.knowly.feature.home.FeatureRoute
import io.github.frxdwashere.knowly.feature.notebooks.data.FileNotebookStore
import io.github.frxdwashere.knowly.feature.notebooks.model.textFromPage
import io.github.frxdwashere.knowly.feature.reader.ReaderLibraryKey
import io.github.frxdwashere.knowly.feature.reader.ReaderRoot
import io.github.frxdwashere.knowly.feature.social.RealtimeHandle
import io.github.frxdwashere.knowly.feature.social.SocialNotificationCounts
import io.github.frxdwashere.knowly.feature.social.SocialRealtime
import io.github.frxdwashere.knowly.feature.social.ShareTokenParser
import io.github.frxdwashere.knowly.feature.social.SharedResource
import io.github.frxdwashere.knowly.feature.social.sharedDeckImportJson
import java.io.File
import io.github.frxdwashere.knowly.feature.home.DeckDetailScreen
import io.github.frxdwashere.knowly.feature.home.HomeScreen
import io.github.frxdwashere.knowly.feature.home.LibraryScreen
import io.github.frxdwashere.knowly.feature.home.MoreScreen
import io.github.frxdwashere.knowly.feature.home.ReviewScreen
import io.github.frxdwashere.knowly.feature.home.ThemeChoice
import io.github.frxdwashere.knowly.feature.home.importexport.ImportExportScreen
import io.github.frxdwashere.knowly.feature.home.library.bulkAddTag
import io.github.frxdwashere.knowly.feature.home.library.bulkDuplicate
import io.github.frxdwashere.knowly.feature.home.library.bulkExportFileName
import io.github.frxdwashere.knowly.feature.home.library.bulkExportZip
import io.github.frxdwashere.knowly.feature.home.library.bulkSetFavorite
import io.github.frxdwashere.knowly.feature.home.library.collectBulkExport
import io.github.frxdwashere.knowly.feature.home.resolveLanguageTag
import io.github.frxdwashere.knowly.feature.home.study.StudySessionScreen
import io.github.frxdwashere.knowly.feature.studysystems.ui.StudySurface
import java.util.Locale
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 0.1 shell (Wave 3, Wave 4 H9/H10/H13; Bound Edition reskin): an
 * Paper & Ink bottom bar on the five tab roots (Fred 2026-12-23:
 * back from the sidebar, which did not play nice; solid coral active
 * pill, due badge, floating sheet toast instead of the stock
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
 * the locale provider. The bottom bar exists only on the five tab roots
 * (Home/Review/Library/Import/More), so it cannot destroy a study
 * session (M14).
 */
@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    @Inject lateinit var repository: KnowlyRepository
    @Inject lateinit var settingsStore: DeviceSettingsStore
    @Inject lateinit var database: KnowlyDatabase
    @Inject lateinit var authGateway: AccountAuthGateway

    // Auth email-link deep link awaiting the shell; consumed once.
    private val pendingDeepLink = mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        // Trace sections (Track AF, see StartupTrace): outer section
        // covers Hilt member injection in super.onCreate() plus
        // edge-to-edge setup; inner section isolates setContent /
        // first composition scheduling from it in Perfetto and
        // Macrobenchmark traces.
        StartupTrace.section(StartupTrace.MAIN_ACTIVITY_ON_CREATE) {
            super.onCreate(savedInstanceState)
            enableEdgeToEdge()
            pendingDeepLink.value = intent?.dataString
            StartupTrace.section(StartupTrace.MAIN_ACTIVITY_SET_CONTENT) {
                setContent {
                    KnowlyShell(
                        repository = repository,
                        settingsStore = settingsStore,
                        database = database,
                        authGateway = authGateway,
                        deepLink = pendingDeepLink.value,
                        onDeepLinkConsumed = { pendingDeepLink.value = null },
                    )
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        pendingDeepLink.value = intent.dataString
    }
}

private data class StudyLoad(
    val title: String,
    val questions: List<Question>,
    val srs: Map<QuestionId, SrsCard>,
    val questionDeckIds: Map<QuestionId, String>,
    val bookmarks: Set<QuestionId> = emptySet(),
    val suspended: Set<QuestionId> = emptySet(),
    /** Exam-grade half of a Daily Review queue (29-type). */
    val examItems: List<ReviewItem> = emptyList(),
)

private enum class ShellMessage {
    EXPORT_UNAVAILABLE, EXPORT_SAVED, EXPORT_FAILED,
    SETTINGS_SAVE_FAILED, PROFILE_SWITCH_FAILED, ACTION_FAILED,
    ERASE_DONE, ERASE_FAILED, MERGE_DONE, SPLIT_DONE,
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
internal fun KnowlyShell(
    repository: KnowlyRepository,
    settingsStore: DeviceSettingsStore,
    database: KnowlyDatabase,
    authGateway: AccountAuthGateway,
    deepLink: String?,
    onDeepLinkConsumed: () -> Unit,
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
                authGateway = authGateway,
                deepLink = deepLink,
                onDeepLinkConsumed = onDeepLinkConsumed,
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
    authGateway: AccountAuthGateway,
    deepLink: String?,
    onDeepLinkConsumed: () -> Unit,
    resolvedLanguage: String,
    settings: DeviceSettings,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val profile = settings.activeProfile
    val isDemo = profile == AppProfile.DEMO

    var pendingMessage by remember { mutableStateOf<ShellMessage?>(null) }
    // knowly://share/<id> deep link awaiting the Social route
    // (Track W); kept across login, consumed by SocialRoute once
    // the signed-in repository opens it.
    var pendingShareLink by remember { mutableStateOf<String?>(null) }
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
                ShellMessage.ERASE_DONE -> R.string.shell_erase_done
                ShellMessage.ERASE_FAILED -> R.string.shell_erase_failed
                ShellMessage.MERGE_DONE -> R.string.shell_merge_done
                ShellMessage.SPLIT_DONE -> R.string.shell_split_done
            },
        )
    }
    // Floating sheet toast (web Sonner), auto-dismissed; the caller
    // owns timing, the design system owns the surface.
    val toast = messageText?.let { text ->
        KnowlyToastData(
            title = text,
            status = when (pendingMessage) {
                ShellMessage.EXPORT_SAVED,
                ShellMessage.ERASE_DONE,
                ShellMessage.MERGE_DONE,
                ShellMessage.SPLIT_DONE,
                -> KnowlyStatus.Success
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

    // Library bulk export: a ZIP of strict per-deck JSON files (a
    // combined multi-deck JSON would not re-import). Picked deck ids
    // survive recreation like the single-deck flow above; payloads are
    // re-collected if the picker result arrives after recreation, so a
    // created file is never left empty by a no-op. Ids are joined with
    // a unit separator, which generated/authored deck ids do not carry.
    var pendingBulkExportIds by rememberSaveable { mutableStateOf<String?>(null) }
    var pendingBulkExportBytes by remember { mutableStateOf<ByteArray?>(null) }
    val createBulkExportDocument = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/zip"),
    ) { uri ->
        val deckIds = pendingBulkExportIds
            ?.split('\u001F')
            ?.filter { it.isNotEmpty() }
            .orEmpty()
        pendingBulkExportIds = null
        if (uri == null || deckIds.isEmpty()) {
            pendingBulkExportBytes = null
            return@rememberLauncherForActivityResult
        }
        scope.launch {
            val bytes = pendingBulkExportBytes ?: try {
                val collected = collectBulkExport(repository, profile, deckIds)
                if (collected.payloads.isEmpty()) {
                    null
                } else {
                    bulkExportZip(collected.payloads)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                null
            }
            pendingBulkExportBytes = null
            if (bytes == null) {
                pendingMessage = ShellMessage.EXPORT_FAILED
                return@launch
            }
            val ok = withContext(Dispatchers.IO) {
                runCatching {
                    context.contentResolver.openOutputStream(uri, "wt")?.use { out ->
                        out.write(bytes)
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
                FeatureRoute.CREATE -> CreateKey()
                FeatureRoute.STUDY -> StudySystemsKey()
                FeatureRoute.NOTEBOOKS -> NotebooksKey
                FeatureRoute.PRINT -> PrintKey()
                FeatureRoute.EXAMS -> ExamsKey
                FeatureRoute.ACCOUNT -> AccountKey
                FeatureRoute.SOCIAL -> SocialKey
                FeatureRoute.BOOKMARKS -> BookmarksKey
                FeatureRoute.TIMETABLE -> TimetableKey
                FeatureRoute.LABELS -> LabelsKey
                FeatureRoute.PAPERS -> PapersKey
                else -> ReaderLibraryKey
            },
        )
    }

    // Course/module/deck Exam buttons: Forge opens Prompt Forge
    // prefilled with that source selected; Build saves a paper
    // from its questions and opens the sitting.
    fun forgeExamFrom(
        kind: String,
        id: String,
        title: String,
        subject: String,
    ) {
        val sourceKind = when (kind) {
            "course" -> "COURSE"
            "module" -> "MODULE"
            else -> "DECK"
        }
        push(
            CreateKey(
                forgeKind = ArtifactKind.EXAM.name,
                forgeTopic = title,
                forgeSubject = subject,
                forgeSourceKey = "$sourceKind:$id",
            ),
        )
    }
    fun buildExamFrom(kind: String, id: String) {
        scope.launch {
            val examId = try {
                buildAndSaveExamFrom(repository, profile, kind, id)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                null
            }
            if (examId != null) {
                push(ExamPaperKey(examId))
            } else {
                pendingMessage = ShellMessage.ACTION_FAILED
            }
        }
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

    // Fred's entry ruling, committed from the login page: new/local/
    // demo choices route to onboarding then dashboard, an existing
    // account straight to dashboard (plan marked done — it was
    // onboarded elsewhere). Bootstrap the target profile first, then
    // persist choice + profile atomically, so a failure leaves the
    // user on the login page instead of half-entered (H13 pattern).
    fun chooseEntry(choice: EntryChoice, target: AppProfile) {
        if (switchingTo != null) return
        switchingTo = target
        scope.launch {
            try {
                repository.cancelAllImports()
                repository.ensureProfile(
                    target,
                    demoSeedJson = if (target == AppProfile.DEMO) {
                        DemoData.loadText(context)
                    } else {
                        null
                    },
                )
                ensuredProfile = target
                settingsStore.setEntryChoice(
                    choice = choice.stored,
                    profile = target,
                    // Existing account skips onboarding; every other
                    // login-page choice runs it (even on a device that
                    // onboarded before a sign-out).
                    onboardingDone = choice == EntryChoice.EXISTING_ACCOUNT,
                )
                // Dashboard root underneath login/onboarding, so
                // finishing either lands on Home — never back on the
                // account page the choice was made from.
                goToTab(HomeKey)
                // Same-profile choice: settings may not change the
                // profile, so the switching effect never fires.
                if (target == profile) switchingTo = null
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

    // ---- Account auth (optional Supabase login; fail-closed when
    // unconfigured). Only a proved session routes: new account ->
    // onboarding, existing -> dashboard. Awaiting-confirmation stays
    // on the login page with the reason shown; the email link comes
    // back as a deep link and finishes the pending choice.
    val authState by authGateway.state.collectAsStateWithLifecycle()
    var authBusy by remember { mutableStateOf(false) }
    var authError by rememberSaveable { mutableStateOf<String?>(null) }
    var pendingAuthChoice by rememberSaveable { mutableStateOf<String?>(null) }
    // A reset deep link signed the user in; the password-entry
    // screen owns the window until the new password is set or the
    // reset is cancelled. Saveable so process death mid-reset
    // returns to the entry screen (startup restore re-proves the
    // session; the repository's recent-auth window still applies).
    var passwordResetPending by rememberSaveable { mutableStateOf(false) }
    var resetLinkSentEmail by rememberSaveable { mutableStateOf<String?>(null) }
    var liveProofLines by remember { mutableStateOf<List<String>>(emptyList()) }
    var liveProofBusy by remember { mutableStateOf(false) }
    var syncBusy by remember { mutableStateOf(false) }
    var syncStatusMessage by remember { mutableStateOf<String?>(null) }
    // Remote revision the pending conflict choice is bound to;
    // resolution refuses if the cloud moved since it was shown.
    var syncConflictRevision by remember {
        mutableStateOf<io.github.frxdwashere.knowly.core.sync.Revision?>(null)
    }
    // Per-side counts the coordinator computed for that
    // conflict; shown above the choices, cleared with it.
    var syncConflictMine by remember {
        mutableStateOf<
            io.github.frxdwashere.knowly.core.sync
                .CloudSnapshotCodec.SnapshotCounts?,
            >(null)
    }
    var syncConflictTheirs by remember {
        mutableStateOf<
            io.github.frxdwashere.knowly.core.sync
                .CloudSnapshotCodec.SnapshotCounts?,
            >(null)
    }
    val authErrorText = authError?.let { failure ->
        stringResource(
            when (failure) {
                AuthFailure.INVALID_CREDENTIALS_OR_UNCONFIRMED.name ->
                    R.string.auth_error_invalid
                AuthFailure.WEAK_PASSWORD.name -> R.string.auth_error_weak
                AuthFailure.CONFIRMATION_MISMATCH.name ->
                    R.string.auth_error_mismatch
                AuthFailure.RATE_LIMITED.name -> R.string.auth_error_rate
                AuthFailure.NETWORK.name -> R.string.auth_error_network
                AuthFailure.GATE_CLOSED.name -> R.string.auth_error_gate
                AuthFailure.REAUTH_REQUIRED.name -> R.string.auth_error_reauth
                AuthFailure.SESSION_EXPIRED.name ->
                    R.string.auth_error_session_expired
                "DEMO_REFUSED" -> R.string.auth_error_demo
                "LINK_REJECTED" -> R.string.auth_error_link
                else -> R.string.auth_error_unknown
            },
        )
    }
    val authSurface = AuthSurfaceState(
        gateOpen = authGateway.isConfigured,
        signedInEmail = (authState as? AuthState.SignedIn)?.session?.email,
        busy = authBusy,
        error = authErrorText,
        awaitingConfirmationEmail =
            (authState as? AuthState.AwaitingConfirmation)?.email,
        resetLinkSentEmail = resetLinkSentEmail,
        diagnosticsLine = authGateway.diagnostics().summaryLine(),
        liveProofLines = liveProofLines,
        liveProofBusy = liveProofBusy,
        syncBusy = syncBusy,
        syncStatusMessage = syncStatusMessage,
        syncConflictPending = syncConflictRevision != null,
        syncConflictMine = syncConflictMine,
        syncConflictTheirs = syncConflictTheirs,
    )

    // ---- Social notification badge (Track S): in-app only, no
    // push/FCM. The chat-notifications / friendships private
    // channels live here at shell level so the More-tab and
    // Social-entry badges update even when Social is closed;
    // realtime only signals, REST notificationCounts() is the
    // truth (join failure falls back to the same refresh on a 30s
    // poll inside SocialRealtime). Demo/signed-out/unconfigured
    // never fetch and render zero. Unread is measured against the
    // device last-seen watermark (no server read-state column);
    // leaving Social marks seen, clearing unread while incoming
    // friend requests stay until acted on.
    val socialAccountId =
        (authState as? AuthState.SignedIn)?.session?.accountId
    val socialBadgeLiveNow = socialBadgeLive(
        profile, socialAccountId, authGateway.isConfigured,
    )
    val socialSeenStore = remember(context) { SocialSeenStore(context) }
    var socialCounts by remember(socialAccountId) {
        mutableStateOf(SocialNotificationCounts.Zero)
    }
    var socialNotificationTick by remember { mutableIntStateOf(0) }
    var socialUnreadSince by remember(socialAccountId) {
        mutableLongStateOf(0L)
    }
    var socialRealtime by remember { mutableStateOf<SocialRealtime?>(null) }
    DisposableEffect(socialBadgeLiveNow, socialAccountId) {
        val accountId = socialAccountId
        if (!socialBadgeLiveNow || accountId == null) {
            socialCounts = SocialNotificationCounts.Zero
            onDispose { }
        } else {
            socialUnreadSince = socialSeenStore.watermark(
                accountId, System.currentTimeMillis(),
            )
            var refreshGeneration = 0
            fun refresh() {
                val generation = ++refreshGeneration
                scope.launch {
                    try {
                        if (!authGateway.activateAccountProfile(
                                ProfileKind.LOCAL,
                            )
                        ) {
                            return@launch
                        }
                        val repo = authGateway.socialRepository()
                            ?: return@launch
                        val counts = repo.notificationCounts(
                            socialSeenStore.watermark(
                                accountId, System.currentTimeMillis(),
                            ),
                        )
                        // Latest refresh wins; a slow stale response
                        // must not resurrect cleared counts.
                        if (generation == refreshGeneration) {
                            socialCounts = counts
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        // Keep the last honest counts; never invent
                        // or zero a badge on a transient failure.
                    }
                }
            }
            refresh()
            val rt = if (authGateway.activateAccountProfile(
                    ProfileKind.LOCAL,
                )
            ) {
                authGateway.socialRepository()?.realtime()
            } else {
                null
            }
            socialRealtime = rt
            val handles = mutableListOf<RealtimeHandle>()
            if (rt != null) {
                handles += rt.notifications(
                    me = accountId,
                    onNewMessage = {
                        socialNotificationTick++
                        refresh()
                    },
                    onRefresh = { refresh() },
                )
                handles += rt.friendships(
                    me = accountId,
                    onChanged = {
                        socialNotificationTick++
                        refresh()
                    },
                    onRefresh = { refresh() },
                )
            }
            onDispose {
                handles.forEach { it.close() }
                rt?.close()
                if (socialRealtime === rt) socialRealtime = null
            }
        }
    }
    // Keep joined badge channels on the current JWT across rotation.
    LaunchedEffect(socialRealtime) {
        val rt = socialRealtime ?: return@LaunchedEffect
        while (true) {
            delay(60_000)
            rt.refreshAuth()
        }
    }
    var wasOnSocial by remember { mutableStateOf(false) }
    LaunchedEffect(current, socialAccountId) {
        val onSocial = current == SocialKey
        if (wasOnSocial && !onSocial && socialBadgeLiveNow &&
            socialAccountId != null
        ) {
            val now = System.currentTimeMillis()
            socialSeenStore.markSeen(socialAccountId, now)
            socialUnreadSince = now
            socialCounts = socialCounts.markedSeen()
        }
        wasOnSocial = onSocial
    }
    val socialBadge = socialBadgeCounts(socialBadgeLiveNow, socialCounts)

    fun beginAuthFlow(): Boolean {
        // On the login page no profile has been chosen yet, so the
        // user is leaving a local context even though the stored
        // default profile is demo. From inside the demo, sign-in is
        // refused (gateway + repository both enforce it).
        val from = if (
            EntryChoice.fromStored(settings.entryChoice) == EntryChoice.NONE ||
            EntryChoice.fromStored(settings.entryChoice) ==
            EntryChoice.SIGNED_OUT ||
            profile == AppProfile.LOCAL
        ) {
            ProfileKind.LOCAL
        } else {
            ProfileKind.DEMO
        }
        if (!authGateway.isConfigured) {
            authError = AuthFailure.GATE_CLOSED.name
            return false
        }
        if (!authGateway.beginAccountFlow(from)) {
            authError = "DEMO_REFUSED"
            return false
        }
        return true
    }

    fun runAuth(choice: EntryChoice, block: suspend () -> Unit) {
        if (authBusy || !beginAuthFlow()) return
        authBusy = true
        authError = null
        scope.launch {
            try {
                block()
                when (authGateway.state.value) {
                    is AuthState.SignedIn -> {
                        pendingAuthChoice = null
                        chooseEntry(choice, AppProfile.LOCAL)
                    }
                    is AuthState.AwaitingConfirmation ->
                        pendingAuthChoice = choice.stored
                    else -> authError = AuthFailure.UNKNOWN.name
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: AuthException) {
                authError = e.failure.name
            } catch (e: Exception) {
                authError = AuthFailure.UNKNOWN.name
            } finally {
                authBusy = false
            }
        }
    }

    fun signInExisting(email: String, password: String) =
        runAuth(EntryChoice.EXISTING_ACCOUNT) {
            authGateway.signIn(email, password)
        }

    fun createAccount(email: String, password: String, confirm: String) =
        runAuth(EntryChoice.NEW_ACCOUNT) {
            authGateway.signUp(email, password, confirm)
        }

    // Forgot password: request the reset email and stay on the
    // login page. The link returns as a deep link; only then does
    // the password-entry screen appear. Copy stays
    // enumeration-safe ("if an account exists…").
    fun forgotPassword(email: String) {
        if (authBusy || !beginAuthFlow()) return
        authBusy = true
        authError = null
        scope.launch {
            try {
                authGateway.requestPasswordReset(email)
                resetLinkSentEmail = email
            } catch (e: CancellationException) {
                throw e
            } catch (e: AuthException) {
                authError = e.failure.name
            } catch (e: Exception) {
                authError = AuthFailure.UNKNOWN.name
            } finally {
                authBusy = false
            }
        }
    }

    // Complete the reset: set the new password on the reset-link
    // session, then straight to the dashboard as an existing
    // account (login-first preserved — the link came from the
    // login flow, and the account was proved by mailbox control).
    fun submitNewPassword(newPassword: String, confirm: String) {
        if (authBusy) return
        authBusy = true
        authError = null
        scope.launch {
            try {
                authGateway.changePassword(newPassword, confirm)
                passwordResetPending = false
                resetLinkSentEmail = null
                pendingAuthChoice = null
                chooseEntry(EntryChoice.EXISTING_ACCOUNT, AppProfile.LOCAL)
            } catch (e: CancellationException) {
                throw e
            } catch (e: AuthException) {
                // REAUTH_REQUIRED (recent-auth window lapsed) and
                // SESSION_EXPIRED stay on the entry screen with the
                // reason shown; cancel signs out to login for a
                // fresh link. Weak/mismatch likewise retry here.
                authError = e.failure.name
            } catch (e: Exception) {
                authError = AuthFailure.UNKNOWN.name
            } finally {
                authBusy = false
            }
        }
    }

    fun signOutAccount(everywhere: Boolean) {
        scope.launch {
            try {
                authGateway.signOut(
                    if (everywhere) SignOutScope.GLOBAL else SignOutScope.LOCAL,
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // Local tokens die in the gateway's finally path even
                // when the network call fails; still leave the account.
                pendingMessage = ShellMessage.ACTION_FAILED
            }
            pendingAuthChoice = null
            passwordResetPending = false
            resetLinkSentEmail = null
            // Back to login-first; local library stays on device.
            chooseEntry(EntryChoice.SIGNED_OUT, AppProfile.LOCAL)
        }
    }

    // Whole-library sync (explicit user action only; gates removed
    // 2026-12-27). The coordinator converts the local backup export
    // to the web cloud snapshot format (never pushes the Android
    // backup blob), persists a recovery copy before any transfer,
    // and decides push/pull/conflict from the last-synced baseline.
    // Pull/keep-both apply through the repository's staged backup
    // import (preview must be a valid whole-library replace).
    val syncSyncingText = stringResource(R.string.sync_status_syncing)
    val syncPushedText = stringResource(R.string.sync_status_pushed)
    val syncPulledText = stringResource(R.string.sync_status_pulled)
    val syncCurrentText = stringResource(R.string.sync_status_current)
    val syncConflictText = stringResource(R.string.sync_status_conflict)
    val syncAmbiguousText = stringResource(R.string.sync_status_ambiguous)
    val syncRefusedTemplate = stringResource(R.string.sync_status_refused)
    val syncFailedText = stringResource(
        io.github.frxdwashere.knowly.feature.social.R.string.sync_status_failed,
    )
    fun runSync(
        block: suspend (
            io.github.frxdwashere.knowly.core.sync.SyncCoordinator,
        ) -> io.github.frxdwashere.knowly.core.sync.SyncCoordinator.Outcome,
    ) {
        if (syncBusy) return
        // Demo never syncs; the account library is the LOCAL
        // profile generation. Refuse from any other profile.
        if (profile != AppProfile.LOCAL ||
            !authGateway.activateAccountProfile(ProfileKind.LOCAL)
        ) {
            syncStatusMessage = syncFailedText
            return
        }
        val coordinator = authGateway.syncCoordinator(
            appVersion = BuildConfig.VERSION_NAME,
        )
        if (coordinator == null) {
            syncStatusMessage = syncFailedText
            return
        }
        syncBusy = true
        syncStatusMessage = syncSyncingText
        scope.launch {
            try {
                val outcome = withContext(Dispatchers.IO) { block(coordinator) }
                when (outcome) {
                    is io.github.frxdwashere.knowly.core.sync
                        .SyncCoordinator.Outcome.Pushed -> {
                        syncConflictRevision = null
                        syncConflictMine = null
                        syncConflictTheirs = null
                        syncStatusMessage = syncPushedText
                    }
                    is io.github.frxdwashere.knowly.core.sync
                        .SyncCoordinator.Outcome.Pulled -> {
                        syncConflictRevision = null
                        syncConflictMine = null
                        syncConflictTheirs = null
                        syncStatusMessage = syncPulledText
                    }
                    io.github.frxdwashere.knowly.core.sync
                        .SyncCoordinator.Outcome.AlreadyCurrent -> {
                        syncConflictRevision = null
                        syncConflictMine = null
                        syncConflictTheirs = null
                        syncStatusMessage = syncCurrentText
                    }
                    is io.github.frxdwashere.knowly.core.sync
                        .SyncCoordinator.Outcome.Conflict -> {
                        syncConflictRevision = outcome.remoteRevision
                        syncConflictMine = outcome.mine
                        syncConflictTheirs = outcome.theirs
                        syncStatusMessage = syncConflictText
                    }
                    is io.github.frxdwashere.knowly.core.sync
                        .SyncCoordinator.Outcome.Ambiguous -> {
                        syncStatusMessage = syncAmbiguousText
                    }
                    is io.github.frxdwashere.knowly.core.sync
                        .SyncCoordinator.Outcome.Refused -> {
                        syncStatusMessage = String.format(
                            syncRefusedTemplate,
                            outcome.reason,
                        )
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                syncStatusMessage = syncFailedText
            } finally {
                syncBusy = false
            }
        }
    }

    // Local library seam for the coordinator, over the repository.
    suspend fun exportLocalBackupForSync(): String? =
        repository.exportBackup(AppProfile.LOCAL)?.jsonText

    suspend fun applyBackupForSync(backupText: String): Boolean {
        val preview = repository.previewImport(
            AppProfile.LOCAL,
            "knowly-cloud-sync.json",
            backupText,
        )
        if (preview.kind !=
            io.github.frxdwashere.knowly.data.library.ImportSourceKind.BACKUP_V2 ||
            !preview.replacesLibrary ||
            preview.report.errors.isNotEmpty()
        ) {
            repository.cancelImport(preview.id)
            return false
        }
        return repository.confirmImport(preview.id).success
    }

    /**
     * Import a previewed shared deck (Track W) through the same
     * staged deck importer as a picked file: payloadJson snapshot
     * envelope stripped by [sharedDeckImportJson], preview must
     * validate as a deck with no errors, then confirm. Anything
     * else cancels the preview and reports false — never a
     * partial or fabricated import.
     */
    suspend fun importSharedDeck(resource: SharedResource): Boolean {
        val json = sharedDeckImportJson(resource) ?: return false
        val preview = repository.previewImport(
            AppProfile.LOCAL,
            "shared-deck.json",
            json,
        )
        if (preview.kind !=
            io.github.frxdwashere.knowly.data.library
                .ImportSourceKind.DECK_JSON ||
            preview.report.errors.isNotEmpty()
        ) {
            repository.cancelImport(preview.id)
            return false
        }
        return repository.confirmImport(preview.id).success
    }

    fun syncNow() {
        runSync { coordinator ->
            coordinator.syncNow(
                exportLocalBackup = { exportLocalBackupForSync() },
                applyBackup = { applyBackupForSync(it) },
            )
        }
    }

    fun resolveSyncConflict(
        choice: io.github.frxdwashere.knowly.core.sync.ConflictChoice,
    ) {
        val revision = syncConflictRevision ?: return
        runSync { coordinator ->
            coordinator.resolveConflict(
                choice = choice,
                remoteRevision = revision,
                exportLocalBackup = { exportLocalBackupForSync() },
                applyBackup = { applyBackupForSync(it) },
            )
        }
    }

    fun cancelPasswordReset() {
        passwordResetPending = false
        resetLinkSentEmail = null
        authError = null
        // Sign the reset-link session out; never let a half-finished
        // reset silently become a normal signed-in session.
        signOutAccount(everywhere = false)
    }

    // Startup session proof, once per process: restore the stored
    // session (no network) and refresh it if the access token
    // expired, so a returning signed-in user is re-proved instead
    // of the account surface reading signed-out. Only account /
    // no-choice entries restore (local/demo/signed-out never
    // resurrect account state); a pending password reset always
    // does, so its entry screen survives process death. Offline
    // refresh failure keeps the session and the stored destination
    // — the local library never waits on the network. A session
    // proved revoked/corrupt routes an account entry back to
    // login-first, exactly like a sign-out.
    var startupAuthChecked by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(settings.entryChoice) {
        if (startupAuthChecked) return@LaunchedEffect
        startupAuthChecked = true
        // Cold start from an email link: the deep-link handler owns
        // routing this launch. Startup proof routing underneath it
        // could land a SIGNED_OUT choice over the session the link
        // is exchanging; next launch proves as usual.
        if (deepLink != null) return@LaunchedEffect
        val choice = EntryChoice.fromStored(settings.entryChoice)
        if (
            !authGateway.isConfigured ||
            !startupRestoreWanted(choice, passwordResetPending) ||
            !authGateway.beginAccountFlow(ProfileKind.LOCAL)
        ) {
            return@LaunchedEffect
        }
        authGateway.restore()
        if (authGateway.state.value is AuthState.SignedIn) {
            try {
                authGateway.refreshIfNeeded()
            } catch (e: CancellationException) {
                throw e
            } catch (e: AuthException) {
                // SESSION_EXPIRED: the repository already cleared
                // the session into ReauthRequired, routed below.
                // NETWORK/rate-limit: session kept, try again next
                // launch; no startup error banner for being offline.
                Unit
            } catch (e: Exception) {
                Unit
            }
        }
        val state = authGateway.state.value
        when (
            startupAuthRoute(
                choice = choice,
                onboardingDone = settings.onboardingDone,
                signedIn = state is AuthState.SignedIn,
                reauthRequired = state is AuthState.ReauthRequired,
                passwordResetPending = passwordResetPending,
            )
        ) {
            StartupAuthRoute.EXISTING_TO_DASHBOARD ->
                chooseEntry(EntryChoice.EXISTING_ACCOUNT, AppProfile.LOCAL)
            StartupAuthRoute.SIGNED_OUT_TO_LOGIN -> {
                authError = AuthFailure.SESSION_EXPIRED.name
                chooseEntry(EntryChoice.SIGNED_OUT, AppProfile.LOCAL)
            }
            StartupAuthRoute.STAY -> {
                if (passwordResetPending && state !is AuthState.SignedIn) {
                    // Reset session is gone (expired/cleared while
                    // the process was dead): the entry screen has
                    // nothing to set a password on. Back to login
                    // with the link reason; a fresh link restarts it.
                    passwordResetPending = false
                    authError = "LINK_REJECTED"
                }
            }
        }
    }

    // Email confirmation / reset deep link. A rejected link changes
    // nothing and never replaces an existing session.
    LaunchedEffect(deepLink) {
        val link = deepLink ?: return@LaunchedEffect
        // Share deep link (Track W): not an auth callback. Route
        // to Social, which opens it once signed in (login-first
        // still owns the window until then; the link is kept, not
        // dropped). Only the exact knowly://share/<id> shape the
        // manifest allowlists reaches here, and the parser
        // re-validates the identifier.
        if (link.startsWith("knowly://share/", ignoreCase = true) &&
            ShareTokenParser.parse(link) != null
        ) {
            pendingShareLink = link
            push(SocialKey)
            onDeepLinkConsumed()
            return@LaunchedEffect
        }
        try {
            if (!beginAuthFlow()) return@LaunchedEffect
            authBusy = true
            when (val result = authGateway.handleDeepLink(link)) {
                is CallbackResult.Accepted -> {
                    authError = null
                    if (result.callback.flow == AuthFlow.CALLBACK) {
                        val choice = pendingAuthChoice
                            ?.let { EntryChoice.fromStored(it) }
                            ?.takeIf { it != EntryChoice.NONE }
                            ?: EntryChoice.NEW_ACCOUNT
                        pendingAuthChoice = null
                        chooseEntry(choice, AppProfile.LOCAL)
                    } else {
                        // Reset link: exchanging the code signed the
                        // user in, but the reset is not done until a
                        // new password is set. The entry screen owns
                        // the window from here (submit -> dashboard
                        // as existing account; cancel -> sign out
                        // to login).
                        resetLinkSentEmail = null
                        passwordResetPending = true
                    }
                }
                is CallbackResult.Rejected -> authError = "LINK_REJECTED"
                null -> Unit // Not an auth link; route elsewhere.
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: AuthException) {
            authError = e.failure.name
        } catch (e: Exception) {
            authError = AuthFailure.UNKNOWN.name
        } finally {
            authBusy = false
            onDeepLinkConsumed()
        }
    }

    val loadedLibrary = library
    // Binder labels for Library chips/filter + deck picker.
    // Reloaded on profile/route/library change: label writes bump
    // the library version, and returning from the manager is a
    // route change, so neither path can show a stale list.
    var binderLabels by remember(profile) {
        mutableStateOf<List<BinderLabel>>(emptyList())
    }
    LaunchedEffect(profile, current, loadedLibrary?.decks) {
        binderLabels = try {
            repository.binderLabels(profile)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            binderLabels
        }
    }
    val palette = LocalKnowlyPalette.current
    val destination = entryDestination(
        choice = EntryChoice.fromStored(settings.entryChoice),
        onboardingDone = settings.onboardingDone,
        editingPlan = editingPlan,
    )
    val navVisible = bottomBarVisible(current) && loadedLibrary != null &&
        destination == EntryDestination.DASHBOARD && !passwordResetPending
    val dueCount = loadedLibrary?.dueCount?.coerceAtLeast(0) ?: 0
    val tabKeys = listOf(
        HomeKey, ReviewKey, LibraryKey, ImportExportKey, MoreKey,
    )
    // Import keeps its own bottom-bar item, never buried in More.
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
            label = stringResource(R.string.tab_import),
            icon = KnowlyIcons.Download,
        ),
        KnowlyNavItem(
            label = stringResource(R.string.tab_more),
            icon = KnowlyIcons.Ellipsis,
            badgeCount = socialBadge.total,
            badgeContentDescription = if (socialBadge.total > 0) {
                pluralStringResource(
                    R.plurals.social_badge,
                    socialBadge.total,
                    socialBadge.total,
                )
            } else {
                null
            },
        ),
    )
    val selectedIndex = tabKeys.indexOf(selectedTab).coerceAtLeast(0)
    val bottomNavigationLabel = stringResource(R.string.bottom_navigation)
    // Login and onboarding own the whole window (full-bleed panel
    // color, their own inset-safe content): the shell must not wrap
    // them in the paper pattern, status-bar padding, demo strip, or
    // bottom spacer. The back stack still sits on HomeKey underneath
    // them, which is how the demo strip used to leak in below the
    // onboarding panel.
    val entryActive = entryFullBleed(
        destination = destination,
        libraryLoaded = loadedLibrary != null,
        profileEnsured = ensuredProfile == profile,
        passwordResetPending = passwordResetPending,
    )
    val bottomInset = WindowInsets.navigationBars.asPaddingValues()
        .calculateBottomPadding()
    Box(
        modifier = Modifier.fillMaxSize().background(palette.background)
            .then(if (entryActive) Modifier else Modifier.knowlyPaperBackground()),
    ) {
        // Edge-to-edge shell insets (Fred's Infinix punch-hole): the
        // background bleeds under the status bar/cutout, but every
        // destination's text and controls start below/beside them.
        // The column takes the top + horizontal cutout insets; the
        // bottom is owned by the bottom bar (or the spacer on pushed
        // destinations) below the content. windowInsetsPadding
        // consumes these insets so destinations must not re-apply them.
        Column(
            modifier = Modifier.fillMaxSize().then(
                if (entryActive) {
                    Modifier
                } else {
                    Modifier.windowInsetsPadding(
                        WindowInsets.statusBars.union(WindowInsets.displayCutout)
                            .only(
                                WindowInsetsSides.Top +
                                    WindowInsetsSides.Horizontal,
                            ),
                    )
                },
            ),
        ) {
                Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            when {
                // Password entry after a reset link owns the window
                // ahead of every entry destination until the new
                // password is set or the reset is cancelled.
                passwordResetPending -> {
                    PasswordResetRoute(
                        auth = authSurface,
                        onSubmitNewPassword = ::submitNewPassword,
                        onCancelPasswordReset = ::cancelPasswordReset,
                    )
                }

                // Login page first (Fred's entry ruling): it shows as
                // soon as settings load, while the library keeps
                // loading behind it. Choosing local/demo/new routes
                // to onboarding; existing goes straight to dashboard.
                destination == EntryDestination.LOGIN -> {
                    EntryLoginRoute(
                        profile = profile,
                        auth = authSurface,
                        onLocalAccount = {
                            chooseEntry(EntryChoice.LOCAL, AppProfile.LOCAL)
                        },
                        onExploreDemo = {
                            chooseEntry(EntryChoice.DEMO, AppProfile.DEMO)
                        },
                        onCreateAccount = ::createAccount,
                        onSignInExisting = ::signInExisting,
                        onForgotPassword = ::forgotPassword,
                    )
                }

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

                destination == EntryDestination.ONBOARDING -> {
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
                                var readinessItems by remember(profile) {
                                    mutableStateOf(
                                        emptyList<io.github.frxdwashere.knowly.core.domain.ReadinessItem>(),
                                    )
                                }
                                LaunchedEffect(profile, loadedLibrary.decks) {
                                    readinessItems = try {
                                        repository.readinessItems(profile)
                                    } catch (e: CancellationException) {
                                        throw e
                                    } catch (e: Exception) {
                                        emptyList()
                                    }
                                }
                                ReviewScreen(
                                    state = loadedLibrary,
                                    onStartReview = {
                                        push(StudyKey(MIXED_DECK_ID, "review"))
                                    },
                                    onStartDeck = { push(StudyKey(it, "review")) },
                                    onOpenFeature = ::openFeature,
                                    readinessItems = readinessItems,
                                    examPlanDate = settings.examPlanDate,
                                    examPlanCapacity = settings.examPlanCapacity,
                                    onSaveExamPlan = { date, capacity ->
                                        saveSetting {
                                            settingsStore.saveExamPlan(date, capacity)
                                        }
                                    },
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
                                    binderLabels = binderLabels,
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
                                    // Multi-select bulk actions: real
                                    // repository work lives in
                                    // LibraryBulkActions; any per-deck
                                    // failure surfaces as ACTION_FAILED.
                                    onBulkSetFavorite = { deckIds, favorite ->
                                        if (isDemo) {
                                            pendingMessage =
                                                ShellMessage.ACTION_FAILED
                                        } else {
                                            scope.launch {
                                                val result = bulkSetFavorite(
                                                    repository,
                                                    profile,
                                                    deckIds,
                                                    favorite,
                                                )
                                                if (result.hasFailures) {
                                                    pendingMessage =
                                                        ShellMessage.ACTION_FAILED
                                                }
                                            }
                                        }
                                    },
                                    onBulkAddTag = { deckIds, tag ->
                                        if (isDemo) {
                                            pendingMessage =
                                                ShellMessage.ACTION_FAILED
                                        } else {
                                            scope.launch {
                                                val result = bulkAddTag(
                                                    repository,
                                                    profile,
                                                    deckIds,
                                                    tag,
                                                )
                                                if (result.hasFailures) {
                                                    pendingMessage =
                                                        ShellMessage.ACTION_FAILED
                                                }
                                            }
                                        }
                                    },
                                    onBulkDuplicate = { deckIds, copySuffix ->
                                        if (isDemo) {
                                            pendingMessage =
                                                ShellMessage.ACTION_FAILED
                                        } else {
                                            scope.launch {
                                                val result = bulkDuplicate(
                                                    repository,
                                                    profile,
                                                    deckIds,
                                                    copySuffix,
                                                )
                                                if (result.hasFailures) {
                                                    pendingMessage =
                                                        ShellMessage.ACTION_FAILED
                                                }
                                            }
                                        }
                                    },
                                    onBulkExport = { deckIds ->
                                        if (isDemo) {
                                            pendingMessage =
                                                ShellMessage.EXPORT_UNAVAILABLE
                                        } else {
                                            scope.launch {
                                                val collected = try {
                                                    collectBulkExport(
                                                        repository,
                                                        profile,
                                                        deckIds,
                                                    )
                                                } catch (
                                                    e: CancellationException
                                                ) {
                                                    throw e
                                                } catch (e: Exception) {
                                                    null
                                                }
                                                if (collected == null ||
                                                    collected.payloads.isEmpty()
                                                ) {
                                                    pendingMessage =
                                                        ShellMessage.EXPORT_FAILED
                                                } else {
                                                    // Decks with no cards
                                                    // are skipped, as the
                                                    // confirm dialog says.
                                                    pendingBulkExportIds =
                                                        deckIds.joinToString(
                                                            "\u001F",
                                                        )
                                                    pendingBulkExportBytes =
                                                        bulkExportZip(
                                                            collected.payloads,
                                                        )
                                                    createBulkExportDocument
                                                        .launch(
                                                            bulkExportFileName(
                                                                collected
                                                                    .payloads
                                                                    .size,
                                                            ),
                                                        )
                                                }
                                            }
                                        }
                                    },
                                    // Merge (web deck-tools): the
                                    // repository swap replaces the
                                    // picks with one deck; success
                                    // and failure both surface, never
                                    // optimistic.
                                    onMergeDecks = { deckIds, title, subject ->
                                        if (isDemo) {
                                            pendingMessage =
                                                ShellMessage.ACTION_FAILED
                                        } else {
                                            scope.launch {
                                                val result = try {
                                                    repository.mergeDecks(
                                                        profile,
                                                        deckIds,
                                                        title,
                                                        subject,
                                                    )
                                                } catch (
                                                    e: CancellationException
                                                ) {
                                                    throw e
                                                } catch (e: Exception) {
                                                    null
                                                }
                                                pendingMessage = if (
                                                    result is
                                                        DeckToolsResult.Done
                                                ) {
                                                    ShellMessage.MERGE_DONE
                                                } else {
                                                    ShellMessage.ACTION_FAILED
                                                }
                                            }
                                        }
                                    },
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
                                    socialBadge = if (
                                        socialBadge.total > 0
                                    ) {
                                        pluralStringResource(
                                            R.plurals.social_badge,
                                            socialBadge.total,
                                            socialBadge.total,
                                        )
                                    } else {
                                        null
                                    },
                                    onEditPlan = { editingPlan = true },
                                    onEraseLocalData = {
                                        // #101: erase every local copy,
                                        // then leave More so in-memory
                                        // route state (sitting
                                        // controllers, saved-state
                                        // snapshots) is disposed and
                                        // cannot resurrect erased data.
                                        val erased = try {
                                            repository.cancelAllImports()
                                            repository.eraseLocalProfile(profile)
                                        } catch (e: CancellationException) {
                                            throw e
                                        } catch (_: Exception) {
                                            false
                                        }
                                        if (erased) {
                                            goToTab(HomeKey)
                                            pendingMessage =
                                                ShellMessage.ERASE_DONE
                                        } else {
                                            pendingMessage =
                                                ShellMessage.ERASE_FAILED
                                        }
                                        erased
                                    },
                                )
                            }
                            entry<ImportExportKey> {
                                ImportExportScreen(
                                    repository = repository,
                                    profile = profile,
                                    isDemo = isDemo,
                                    // Import is a bottom-bar root: pushed
                                    // entries pop back to their pusher,
                                    // the root itself returns Home
                                    // instead of dead-ending.
                                    onBack = {
                                        if (backStack.size > 1) {
                                            goBack()
                                        } else {
                                            goToTab(HomeKey)
                                        }
                                    },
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
                                var examGradeIds by remember(
                                    key.deckId, profile,
                                ) { mutableStateOf<Set<QuestionId>>(emptySet()) }
                                // Live, not one-shot: the deck below
                                // is observed, so an edit/replace
                                // landing while detail stays open
                                // must refresh the exam-grade
                                // counts/practice entry too — a
                                // preserved-only edit may not even
                                // change the Deck value, which is
                                // why this collects the repository's
                                // dedicated ids flow rather than
                                // re-reading on deck emissions.
                                // deckRetry resubscribes it with
                                // the deck load, so Retry refreshes
                                // both. A missing deck reads as no
                                // exam-grade ids; a failed flow
                                // reads empty, as the old one-shot
                                // load did, until Retry.
                                LaunchedEffect(
                                    key.deckId, profile, deckRetry,
                                ) {
                                    try {
                                        repository
                                            .observeDeckExamGradeIds(
                                                profile, key.deckId,
                                            )
                                            .collect { examGradeIds = it }
                                    } catch (e: CancellationException) {
                                        throw e
                                    } catch (e: Exception) {
                                        examGradeIds = emptySet()
                                    }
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
                                    binderLabels = binderLabels,
                                    onSetDeckLabelIds = { labelIds ->
                                        if (isDemo) {
                                            pendingMessage =
                                                ShellMessage.ACTION_FAILED
                                        } else {
                                            scope.launch {
                                                val ok = try {
                                                    repository.setDeckLabelIds(
                                                        profile,
                                                        key.deckId,
                                                        labelIds,
                                                    )
                                                } catch (
                                                    e: CancellationException
                                                ) {
                                                    throw e
                                                } catch (e: Exception) {
                                                    false
                                                }
                                                if (!ok) {
                                                    pendingMessage =
                                                        ShellMessage
                                                            .ACTION_FAILED
                                                }
                                            }
                                        }
                                    },
                                    onManageLabels = {
                                        push(LabelsKey)
                                    },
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
                                    examGradeIds = examGradeIds,
                                    onExamGradePractice = { deckId ->
                                        push(
                                            ExamPracticeKey(
                                                container = "deck",
                                                containerId = deckId,
                                                title = deck?.title ?: "",
                                            ),
                                        )
                                    },
                                    // Split (web deck-tools): on
                                    // success the original deck is
                                    // gone, so leave detail for the
                                    // Library the pieces land in.
                                    onSplitDeck = { mode, size, pickedTags ->
                                        if (isDemo) {
                                            pendingMessage =
                                                ShellMessage.ACTION_FAILED
                                        } else {
                                            scope.launch {
                                                val result = try {
                                                    repository.splitDeck(
                                                        profile,
                                                        key.deckId,
                                                        mode,
                                                        size,
                                                        pickedTags,
                                                    )
                                                } catch (
                                                    e: CancellationException
                                                ) {
                                                    throw e
                                                } catch (e: Exception) {
                                                    null
                                                }
                                                if (
                                                    result is
                                                        DeckToolsResult.Done
                                                ) {
                                                    goBack()
                                                    pendingMessage =
                                                        ShellMessage.SPLIT_DONE
                                                } else {
                                                    pendingMessage =
                                                        ShellMessage.ACTION_FAILED
                                                }
                                            }
                                        }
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
                                                questions = queue.mapNotNull {
                                                    it.question
                                                },
                                                srs = queue.mapNotNull { item ->
                                                    val q = item.question
                                                        ?: return@mapNotNull null
                                                    item.srs?.let { q.id to it }
                                                }.toMap(),
                                                questionDeckIds = queue
                                                    .mapNotNull { item ->
                                                        item.question?.let {
                                                            it.id to item.deckId
                                                        }
                                                    }.toMap(),
                                                examItems = queue.filter {
                                                    it.examQuestion != null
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
                                                    questions = queue
                                                        .mapNotNull { it.question },
                                                    srs = queue.mapNotNull { item ->
                                                        val q = item.question
                                                            ?: return@mapNotNull null
                                                        item.srs?.let { q.id to it }
                                                    }.toMap(),
                                                    questionDeckIds = queue
                                                        .mapNotNull { item ->
                                                            item.question?.let {
                                                                it.id to item.deckId
                                                            }
                                                        }.toMap(),
                                                    bookmarks = deck.bookmarks,
                                                    suspended = deck.suspended,
                                                    examItems = queue.filter {
                                                        it.examQuestion != null
                                                    },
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
                                        // Daily Review, exam-grade half
                                        // first: preserved deck questions
                                        // sit as a paper and commit SRS,
                                        // then the nine-type session runs
                                        // (skipped when it is empty).
                                        var examDone by remember(
                                            key.deckId, key.mode, profile,
                                        ) { mutableStateOf(false) }
                                        if (loaded.examItems.isNotEmpty() &&
                                            !examDone
                                        ) {
                                            ExamReviewHostScreen(
                                                repository = repository,
                                                profile = profile,
                                                items = loaded.examItems,
                                                title = loaded.title,
                                                languageTag = resolvedLanguage,
                                                onDone = {
                                                    if (loaded.questions
                                                            .isEmpty()
                                                    ) {
                                                        goBack()
                                                    } else {
                                                        examDone = true
                                                    }
                                                },
                                            )
                                        } else StudySessionScreen(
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
                                                // saved seed in the codec. DEMO
                                                // (the profile the study smoke
                                                // drives) instead deals the
                                                // fixed sittingSeed, salted
                                                // under QUESTION_BANK as a
                                                // namespace only, so the
                                                // 06-study-question frame is
                                                // reproducible run to run;
                                                // that frame was already
                                                // near-stable in qa-baselines
                                                // reports (never `changed`;
                                                // <=0.19% diff), so this is
                                                // uniformity, not a noisy-
                                                // frame fix. Real profiles
                                                // keep Random.nextInt()
                                                // exactly -- sittingSeed's
                                                // real branch is wall-clock
                                                // and must not replace it.
                                                if (profile == AppProfile.DEMO) {
                                                    sittingSeed(
                                                        profile,
                                                        StudySurface.QUESTION_BANK,
                                                    )
                                                } else {
                                                    kotlin.random.Random.nextInt()
                                                }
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
                                    onManageLabels = {
                                        push(LabelsKey)
                                    },
                                    onOpenDeck = { push(DeckDetailKey(it)) },
                                    onBuildExam = { kind, id, _, _ ->
                                        buildExamFrom(kind, id)
                                    },
                                    onForgeExam = { kind, id, title, subject ->
                                        forgeExamFrom(
                                            kind, id, title, subject,
                                        )
                                    },
                                )
                            }
                            entry<CreateKey> { key ->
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
                                    initialForgeRequest =
                                        if (key.forgeKind.isNotBlank()) {
                                            ForgeRequest(
                                                kind = runCatching {
                                                    ArtifactKind.valueOf(
                                                        key.forgeKind,
                                                    )
                                                }.getOrDefault(
                                                    ArtifactKind.EXAM,
                                                ),
                                                topic = key.forgeTopic,
                                                subject = key.forgeSubject,
                                                targetCount = 30,
                                            )
                                        } else {
                                            null
                                        },
                                    initialForgeSourceKeys =
                                        listOfNotNull(
                                            key.forgeSourceKey
                                                .takeIf { it.isNotBlank() },
                                        ),
                                    // Forge source picker (#98): notebooks
                                    // live in the file store Wave2Screens
                                    // uses (filesDir/notebooks-<profile>).
                                    notebookSources = remember(filesDir, profile) {
                                        val store = FileNotebookStore(
                                            File(
                                                filesDir,
                                                "notebooks-" +
                                                    profile.name.lowercase(),
                                            ),
                                        )
                                        object : ForgeNotebookSources {
                                            override suspend fun options():
                                                List<ForgeSourceOption> =
                                                store.list().map { meta ->
                                                    ForgeSourceOption(
                                                        kind =
                                                            ForgeSourceKind.NOTEBOOK,
                                                        id = meta.id,
                                                        title = meta.title,
                                                        subject = meta.subject,
                                                        itemCount =
                                                            meta.pageIds.size,
                                                    )
                                                }

                                            override suspend fun load(
                                                option: ForgeSourceOption,
                                            ): ForgeSourceMaterial? {
                                                val notebook =
                                                    store.load(option.id)
                                                        ?: return null
                                                return forgeNotebookMaterial(
                                                    title = notebook.meta.title,
                                                    subject =
                                                        notebook.meta.subject,
                                                    pageTexts = notebook
                                                        .orderedPages()
                                                        .map { textFromPage(it) },
                                                )
                                            }
                                        }
                                    },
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
                                    isDemo = isDemo,
                                )
                            }
                            entry<AccountKey> {
                                AccountRoute(
                                    profile = profile,
                                    auth = authSurface,
                                    onBack = { goBack() },
                                    onChooseProfile = { switchProfile(it) },
                                    onCreateAccount = ::createAccount,
                                    onSignInExisting = ::signInExisting,
                                    onForgotPassword = ::forgotPassword,
                                    onSignOut = { signOutAccount(false) },
                                    onSyncNow = { syncNow() },
                                    onSyncChoice = { resolveSyncConflict(it) },
                                    onRunLiveProof = {
                                        if (!liveProofBusy) {
                                            liveProofBusy = true
                                            scope.launch {
                                                try {
                                                    liveProofLines =
                                                        authGateway.runLiveProof()
                                                            .summaryLines()
                                                } catch (e: CancellationException) {
                                                    throw e
                                                } catch (e: Exception) {
                                                    liveProofLines =
                                                        listOf("live_proof=FAIL detail=unknown")
                                                } finally {
                                                    liveProofBusy = false
                                                }
                                            }
                                        }
                                    },
                                )
                            }
                            entry<SocialKey> {
                                // Full decks (with questions) for the
                                // live-room create picker (Track U):
                                // summaries carry no questions, and
                                // hosting snapshots the picked deck.
                                var socialDecks by remember(profile) {
                                    mutableStateOf<List<Deck>>(emptyList())
                                }
                                LaunchedEffect(
                                    profile,
                                    loadedLibrary.decks,
                                ) {
                                    socialDecks = try {
                                        loadedLibrary.decks.mapNotNull {
                                            repository.deck(
                                                profile,
                                                it.id.value,
                                            )
                                        }
                                    } catch (
                                        e: CancellationException
                                    ) {
                                        throw e
                                    } catch (_: Exception) {
                                        // Picker shows its honest
                                        // no-deck state; social itself
                                        // must not blank on a deck read.
                                        emptyList()
                                    }
                                }
                                SocialRoute(
                                    profile = profile,
                                    authGateway = authGateway,
                                    onBack = { goBack() },
                                    decks = socialDecks,
                                    initialNotifications = socialBadge,
                                    unreadSinceEpochMs = socialUnreadSince,
                                    notificationTick =
                                        socialNotificationTick,
                                    onNotificationsChanged = { counts ->
                                        socialCounts = counts
                                    },
                                    initialShareLink = pendingShareLink,
                                    onInitialShareLinkConsumed = {
                                        pendingShareLink = null
                                    },
                                    onImportSharedDeck = { resource ->
                                        importSharedDeck(resource)
                                    },
                                    // Track Y/AA: finished-room XP
                                    // recorded as a local quiz
                                    // session + lifetime XP grant,
                                    // once per room+player
                                    // (deterministic session id +
                                    // grant ledger).
                                    onRecordLiveRoomSession = { award ->
                                        recordLiveRoomSession(
                                            repository = repository,
                                            profile = profile,
                                            award = award,
                                        )
                                    },
                                    // Track AA: duel win bonus
                                    // recorded as a local session
                                    // + lifetime XP grant, once
                                    // per duel+winner.
                                    onRecordDuelWinBonus = { award ->
                                        recordDuelWinBonus(
                                            repository = repository,
                                            profile = profile,
                                            award = award,
                                        )
                                    },
                                    // Track Y: local history for
                                    // league XP sync, read only on
                                    // league opt-in.
                                    leagueHistoryProvider = {
                                        parseLeagueHistorySnapshot(
                                            repository.exportBackup(
                                                AppProfile.LOCAL,
                                            )?.jsonText,
                                        )
                                    },
                                    // Track AG: local study days
                                    // for streak-race backfill.
                                    // Demo days never leave the
                                    // demo profile.
                                    studyDays = if (
                                        profile == AppProfile.DEMO
                                    ) {
                                        emptyMap()
                                    } else {
                                        loadedLibrary.progress
                                            .studyDays
                                    },
                                )
                            }
                            entry<BookmarksKey> {
                                BookmarksRoute(
                                    repository = repository,
                                    profile = profile,
                                    deckIds = loadedLibrary.decks.map {
                                        it.id.value
                                    },
                                    isDemo = isDemo,
                                    onBack = { goBack() },
                                    onOpenDeck = { push(DeckDetailKey(it)) },
                                    onStudyDeck = { push(StudyKey(it)) },
                                )
                            }
                            entry<TimetableKey> {
                                TimetableRoute(
                                    repository = repository,
                                    profile = profile,
                                    deckOptions = loadedLibrary.decks.map {
                                        it.id.value to it.title
                                    },
                                    isDemo = isDemo,
                                    onBack = { goBack() },
                                    onOpenDeck = { push(DeckDetailKey(it)) },
                                )
                            }
                            entry<LabelsKey> {
                                LabelsRoute(
                                    repository = repository,
                                    profile = profile,
                                    deckLabelIds = loadedLibrary.decks
                                        .map { it.labelIds },
                                    isDemo = isDemo,
                                    onBack = { goBack() },
                                )
                            }
                            entry<PapersKey> {
                                PapersRoute(
                                    repository = repository,
                                    profile = profile,
                                    isDemo = isDemo,
                                    onBack = { goBack() },
                                    onManageLabels = {
                                        push(LabelsKey)
                                    },
                                    onReprint = {
                                        push(PrintKey("paper", it))
                                    },
                                )
                            }
                            entry<ExamsKey> {
                                ExamsListScreen(
                                    repository = repository,
                                    profile = profile,
                                    isDemo = isDemo,
                                    onOpenExam = { push(ExamPaperKey(it)) },
                                    onImport = { push(ImportExportKey) },
                                    onPrint = {
                                        push(PrintKey("proper-exam", it))
                                    },
                                    onForge = { push(CreateKey()) },
                                    onForgeExam = { kind, id, title, subject ->
                                        forgeExamFrom(
                                            kind, id, title, subject,
                                        )
                                    },
                                    onMessage = { ok ->
                                        if (!ok) {
                                            pendingMessage =
                                                ShellMessage.ACTION_FAILED
                                        }
                                    },
                                )
                            }
                            entry<ExamPracticeKey> { key ->
                                ExamPracticeHostScreen(
                                    repository = repository,
                                    profile = profile,
                                    container = key.container,
                                    containerId = key.containerId,
                                    title = key.title,
                                    languageTag = resolvedLanguage,
                                    onDone = { goBack() },
                                )
                            }
                            entry<ExamPaperKey> { key ->
                                ExamPaperHostScreen(
                                    repository = repository,
                                    profile = profile,
                                    examId = key.examId,
                                    languageTag = resolvedLanguage,
                                    onDone = { goBack() },
                                    onMessage = { ok ->
                                        if (!ok) {
                                            pendingMessage =
                                                ShellMessage.ACTION_FAILED
                                        }
                                    },
                                )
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
                        destination = destination,
                        libraryLoaded = loadedLibrary != null,
                        switchingProfile = switchingTo != null,
                        passwordResetPending = passwordResetPending,
                    )
                ) {
                    KnowlyBanner(
                        title = stringResource(R.string.shell_demo_strip),
                        status = KnowlyStatus.Info,
                        icon = KnowlyIcons.FlaskConical,
                        compact = true,
                        modifier = Modifier
                            .padding(
                                horizontal = KnowlySpacing.Sm,
                                vertical = KnowlySpacing.Xs,
                            )
                            .semantics { liveRegion = LiveRegionMode.Polite },
                    )
                }
                if (navVisible) {
                    // Bottom bar on the five tab roots. The sheet
                    // bleeds to the bottom/side edges; only its items
                    // are inset from the gesture bar.
                    KnowlyBottomBar(
                        items = navItems,
                        selectedIndex = selectedIndex,
                        onSelect = { goToTab(tabKeys[it]) },
                        navigationLabel = bottomNavigationLabel,
                        contentPadding = PaddingValues(bottom = bottomInset),
                    )
                } else if (!entryActive) {
                    // Pushed destinations: the spacer alone keeps
                    // content above the gesture bar. Login/onboarding
                    // inset their own footers; a shell spacer would
                    // double-pad them and break the full-bleed panel.
                    Spacer(Modifier.height(bottomInset))
                }
        }
        KnowlyToastHost(
            // Toast lives outside the inset-padded column; keep it clear
            // of a landscape punch-hole on either side.
            modifier = Modifier.windowInsetsPadding(
                WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal),
            ),
            toast = toast,
            bottomPadding = bottomInset + KnowlySpacing.Xl +
                if (navVisible) KnowlyBottomBarHeight else 0.dp,
            closeContentDescription = stringResource(R.string.w5_close),
            onDismiss = { pendingMessage = null },
        )
    }
}
