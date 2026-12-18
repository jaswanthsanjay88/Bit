package com.bit.activity

import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.ViewModelProvider
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.bit.data.AppSettingsDataStore
import com.bit.data.SetupDataStore
import com.bit.data.TermsDataStore
import com.bit.data.VaultManager
import com.bit.di.AppContainer
import com.bit.models.enums.ProviderType
import com.bit.ui.screen.guide.GuideScreen
import com.bit.ui.screen.guide.TermsAndConditionsScreen
import com.bit.ui.screen.home.HomeScreen
import com.bit.ui.screen.memory.AiMemoryScreen
import com.bit.ui.screen.memory.MemoryVaultScreen
import com.bit.ui.screen.model_config.ModelConfigEditorScreen
import com.bit.ui.screen.model_store.ModelStoreScreen
import com.bit.ui.screen.settings.SettingsScreen
import com.bit.ui.screen.setup.ImageGenSetupScreen
import com.bit.ui.screen.setup.EmbeddingSetupScreen
import com.bit.ui.screen.setup.SetupScreen
import com.bit.ui.theme.MotionDuration
import com.bit.ui.theme.MotionEasing
import com.bit.ui.theme.NeuroVerseTheme
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import com.bit.viewmodel.ChatViewModel
import com.bit.viewmodel.LLMModelViewModel
import com.bit.worker.LlmModelWorker
import com.bit.worker.NotificationPermissionHelper
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.bit.global.AppPaths
import java.io.File

@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    @Inject
    lateinit var ragRepository: com.bit.repo.RagRepository

    @Volatile
    private var isAppReady = false

    @Volatile
    private var isFirstRunOnboarding = false

    @Volatile
    private var firstRunWelcomeReady = false

    private val pendingChatId = kotlinx.coroutines.flow.MutableStateFlow<String?>(null)
    private val pendingBenchmarkScenario = kotlinx.coroutines.flow.MutableStateFlow(false)
    private val resumeTick = kotlinx.coroutines.flow.MutableStateFlow(0)
    @Volatile
    private var lastBackgroundAtMs = 0L

    override fun onResume() {
        super.onResume()
        com.bit.agent.runtime.AgentRuntimeCoordinator.setForegroundVisibility(true)
        resumeTick.value += 1
    }

    override fun onPause() {
        super.onPause()
        lastBackgroundAtMs = android.os.SystemClock.elapsedRealtime()
        com.bit.agent.runtime.AgentRuntimeCoordinator.setForegroundVisibility(false)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        extractAndSetChatId(intent)
    }

    private fun extractAndSetChatId(intent: Intent?) {
        val chatId = intent?.getStringExtra("chat_id")
            ?: intent?.getStringExtra("chatId")
            ?: intent?.getStringExtra(com.bit.receiver.AgentNotificationActionReceiver.EXTRA_SESSION_ID)
            ?: intent?.getStringExtra("EXTRA_SESSION_ID")
            ?: intent?.data?.getQueryParameter("chatId")
        if (!chatId.isNullOrBlank()) {
            pendingChatId.value = chatId
        }
        if (intent?.action == "com.bit.BENCHMARK_STREAM" ||
            intent?.getBooleanExtra("benchmark_stream_scenario", false) == true
        ) {
            pendingBenchmarkScenario.value = true
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        val splashScreen = installSplashScreen()
        val splashStartTime = System.currentTimeMillis()
        splashScreen.setKeepOnScreenCondition {
            if (isFirstRunOnboarding) {
                !firstRunWelcomeReady
            } else {
                !isAppReady && (System.currentTimeMillis() - splashStartTime < 1500L)
            }
        }

        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (savedInstanceState == null) {
            extractAndSetChatId(intent)
        }

        // Bind LLM service after activity is created (Android 14+ requirement)
        LlmModelWorker.bindService(applicationContext)

        setContent {
            val appSettings = remember { AppSettingsDataStore(this@MainActivity) }
            val rumbleStyle by appSettings.rumbleStyle.collectAsState(initial = com.bit.data.RumbleStyle())
            val showSiteIcons by appSettings.showSiteIcons.collectAsState(initial = true)
            LaunchedEffect(Unit) {
                appSettings.ensureRumbleCombo()
            }
            NeuroVerseTheme {
                com.bit.ui.motion.ProvideBitMotionPolicy {
                    androidx.compose.runtime.CompositionLocalProvider(
                        com.bit.ui.theme.LocalRumbleStyle provides rumbleStyle,
                        com.bit.ui.theme.LocalBitHaptics provides com.bit.ui.theme.rememberBitHaptics(
                            enabled = rumbleStyle.enabled,
                            style = rumbleStyle
                        ),
                        com.bit.ui.run.LocalShowSiteIcons provides showSiteIcons
                    ) {
                val context = this@MainActivity

                // Compute target destination from onboarding state + installed models
                var targetDestination by remember { mutableStateOf<String?>(null) }
                var hasModelsInstalled by remember { mutableStateOf(false) }
                var needsMigration by remember { mutableStateOf(false) }

                LaunchedEffect(Unit) {
                    val destination = try {
                        withContext(Dispatchers.IO) {
                            // Parallelize DataStore reads — each opens a separate file
                            val (termsAccepted, setupDone, guideSeen) = coroutineScope {
                                val t = async { TermsDataStore(context).hasAcceptedTerms.first() }
                                val s = async { SetupDataStore(context).isSetupDone.first() }
                                val g = async { AppSettingsDataStore(context).guideSeen.first() }
                                Triple(t.await(), s.await(), g.await())
                            }

                            // Auto-init vault for returning users (exists on disk but not yet opened)
                            if (!VaultManager.isReady.value && VaultManager.exists(context)) {
                                VaultManager.initPlaintext(context)
                                AppContainer.ensureVaultInitialized()
                            }

                            val vaultReady = VaultManager.isReady.value

                            // Check for legacy data that needs migration
                            val roomDb = context.getDatabasePath("llm_models_database").exists()
                            val vault = AppPaths.vaultFile(context).exists()
                            needsMigration = roomDb || vault

                            // Only check models and chats if vault is ready
                            val hasModel = if (vaultReady) {
                                try {
                                    val modelRepository = AppContainer.getModelRepository()
                                    val models = modelRepository.getAllModels().first()
                                    models.any {
                                        it.providerType == ProviderType.GGUF ||
                                            it.providerType == ProviderType.API
                                    }
                                } catch (_: Exception) { false }
                            } else false
                            hasModelsInstalled = hasModel

                            val hasChatHistory = if (vaultReady) {
                                runCatching {
                                    VaultManager.chatRepo?.getAllChats()?.isNotEmpty() == true
                                }.getOrDefault(false)
                            } else false

                            // The UMS vault and Room DB are both created eagerly during app
                            // startup, so their existence proves nothing. Only real user data
                            // (chats or installed models) marks an existing install; a truly
                            // fresh install still gets onboarding.
                            val isExistingInstall = hasModel || hasChatHistory
                            val skipOnboarding = isExistingInstall
                            if (skipOnboarding) {
                                runCatching { TermsDataStore(context).acceptTerms() }
                                runCatching { SetupDataStore(context).completeSetup() }
                                runCatching { AppSettingsDataStore(context).saveGuideSeen(true) }
                            }

                            android.util.Log.d("MainActivity", "Onboarding check: termsAccepted=$termsAccepted, setupDone=$setupDone, guideSeen=$guideSeen, vaultReady=$vaultReady, hasModel=$hasModel, hasChatHistory=$hasChatHistory, skipOnboarding=$skipOnboarding")

                            // Existing installs and completed onboarding go to chat.
                            // Everything else runs the mascot onboarding (BYOK vs Offline).
                            val onboardingComplete = termsAccepted && setupDone
                            if (skipOnboarding || onboardingComplete) {
                                Screen.Chat.route
                            } else {
                                Screen.OnboardingSetup.createRoute(replay = false)
                            }
                        }
                    } catch (t: Throwable) {
                        android.util.Log.w("MainActivity", "Onboarding gate failed; defaulting to chat", t)
                        Screen.Chat.route
                    }
                    targetDestination = destination
                    if (destination.startsWith("setup")) {
                        isFirstRunOnboarding = true
                    } else {
                        isAppReady = true
                    }
                }

                // Non-blocking foreground update check with backoff retries + cooldown
                if (com.bit.update.UpdateChecker.isGitHubUpdateSupported(context)) {
                    val updateChecker = remember { com.bit.update.UpdateChecker(context) }
                    val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
                    val updateScope = rememberCoroutineScope()
                    var pendingUpdate by remember { mutableStateOf<com.bit.update.UpdateInfo?>(null) }
                    var lastSuccessCheckAtMs by remember { mutableStateOf(0L) }
                    var foregroundCheckJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }

                    androidx.compose.runtime.DisposableEffect(lifecycleOwner) {
                        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
                            if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME) {
                                if (com.bit.update.ForegroundUpdateChecks.shouldSkipCheck(
                                        nowMs = android.os.SystemClock.elapsedRealtime(),
                                        lastSuccessfulCheckAtMs = lastSuccessCheckAtMs
                                    )
                                ) {
                                    return@LifecycleEventObserver
                                }
                                if (foregroundCheckJob?.isActive == true) return@LifecycleEventObserver
                                foregroundCheckJob = updateScope.launch(Dispatchers.IO) {
                                    for (delayMs in com.bit.update.ForegroundUpdateChecks.RETRY_DELAYS_MS) {
                                        if (delayMs > 0L) kotlinx.coroutines.delay(delayMs)
                                        when (val result = updateChecker.checkForUpdate()) {
                                            is com.bit.update.UpdateCheckResult.UpdateAvailable -> {
                                                lastSuccessCheckAtMs = android.os.SystemClock.elapsedRealtime()
                                                withContext(Dispatchers.Main) {
                                                    pendingUpdate = result.info
                                                }
                                                break
                                            }
                                            is com.bit.update.UpdateCheckResult.UpToDate,
                                            is com.bit.update.UpdateCheckResult.DisabledForStoreInstall -> {
                                                lastSuccessCheckAtMs = android.os.SystemClock.elapsedRealtime()
                                                break
                                            }
                                            is com.bit.update.UpdateCheckResult.Error -> Unit
                                        }
                                    }
                                }
                            }
                        }
                        lifecycleOwner.lifecycle.addObserver(observer)
                        onDispose {
                            lifecycleOwner.lifecycle.removeObserver(observer)
                            foregroundCheckJob?.cancel()
                        }
                    }

                    pendingUpdate?.let { info ->
                        com.bit.update.UpdateBottomSheet(
                            update = info,
                            updateChecker = updateChecker,
                            onDismiss = { pendingUpdate = null }
                        )
                    }
                }

                LaunchedEffect(Unit) {
                    AppSettingsDataStore(context).appMode.collect { mode ->
                        com.bit.api.LlmProviderResolver.currentAppMode = mode
                    }
                }

                val betaStatus = remember { com.bit.util.BetaExpiryManager.checkStatus(context) }

                val isBenchmarkIntent by pendingBenchmarkScenario.collectAsState()
                var lockedBenchmarkRoute by remember { mutableStateOf(false) }
                if (isBenchmarkIntent) lockedBenchmarkRoute = true
                val resolvedDest = if (lockedBenchmarkRoute) Screen.Chat.route else targetDestination
                if (resolvedDest != null) {
                    AppNavigation(
                        startDestination = resolvedDest,
                        targetDestination = Screen.Chat.route,
                        hasModelsInstalled = hasModelsInstalled,
                        needsMigration = needsMigration,
                        pendingChatIdFlow = pendingChatId,
                        pendingBenchmarkFlow = pendingBenchmarkScenario,
                        onOnboardingFirstFrameReady = {
                            firstRunWelcomeReady = true
                            isAppReady = true
                        }
                    )
                }

                    if (betaStatus is com.bit.util.BetaStatus.Expired) {
                        com.bit.ui.components.BetaExpiredDialog(status = betaStatus)
                    }

                    val allowScreenshots by appSettings.allowScreenshots.collectAsState(initial = true)
                    val appLockEnabled by appSettings.appLockEnabled.collectAsState(initial = false)
                    val appLockTimeoutMinutes by appSettings.appLockTimeoutMinutes.collectAsState(initial = 0)
                    val curResumeTick by resumeTick.collectAsState()
                    var isAppLocked by remember { mutableStateOf(false) }

                    LaunchedEffect(allowScreenshots) {
                        if (!allowScreenshots) {
                            window.addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE)
                        } else {
                            window.clearFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE)
                        }
                    }

                    LaunchedEffect(appLockEnabled, curResumeTick) {
                        if (!appLockEnabled) {
                            isAppLocked = false
                        } else if (curResumeTick > 0) {
                            val elapsedMs = if (lastBackgroundAtMs > 0L) {
                                android.os.SystemClock.elapsedRealtime() - lastBackgroundAtMs
                            } else {
                                Long.MAX_VALUE
                            }
                            val thresholdMs = appLockTimeoutMinutes * 60_000L
                            if (lastBackgroundAtMs == 0L || elapsedMs >= thresholdMs) {
                                isAppLocked = true
                            }
                        }
                    }

                    if (isAppLocked) {
                        LaunchedEffect(isAppLocked) {
                            com.bit.ui.components.TurboBiometricAuth.requireTurboApproval(
                                context = context,
                                title = "Unlock BIT",
                                subtitle = "Authenticate to continue",
                                onApproved = { isAppLocked = false },
                                onDenied = {}
                            )
                        }
                        androidx.compose.material3.Surface(
                            color = androidx.compose.material3.MaterialTheme.colorScheme.background,
                            modifier = Modifier.fillMaxSize()
                        ) {
                            androidx.compose.foundation.layout.Column(
                                modifier = Modifier.fillMaxSize().padding(24.dp),
                                verticalArrangement = androidx.compose.foundation.layout.Arrangement.Center,
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                com.bit.ui.bitbot.CustomizableBitAvatar(
                                    expression = com.bit.ui.bitbot.BitExpression.Neutral,
                                    size = 56.dp,
                                    staticBlinkOnly = true
                                )
                                androidx.compose.foundation.layout.Spacer(Modifier.height(16.dp))
                                androidx.compose.material3.Text(
                                    text = "BIT is locked",
                                    style = androidx.compose.material3.MaterialTheme.typography.titleLarge
                                )
                                androidx.compose.foundation.layout.Spacer(Modifier.height(8.dp))
                                androidx.compose.material3.Text(
                                    text = "Verify with fingerprint or device screen lock",
                                    style = androidx.compose.material3.MaterialTheme.typography.bodyMedium,
                                    color = androidx.compose.material3.MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                androidx.compose.foundation.layout.Spacer(Modifier.height(20.dp))
                                androidx.compose.material3.Button(
                                    onClick = {
                                        com.bit.ui.components.TurboBiometricAuth.requireTurboApproval(
                                            context = context,
                                            title = "Unlock BIT",
                                            subtitle = "Authenticate to continue",
                                            onApproved = { isAppLocked = false },
                                            onDenied = {}
                                        )
                                    }
                                ) {
                                    androidx.compose.material3.Text("Unlock")
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

    override fun onDestroy() {
        super.onDestroy()
        // Clear password cache when app terminates
        ragRepository.clearPasswordCache()
        LlmModelWorker.unbindService()
        AppContainer.shutdown()
    }
}

sealed class Screen(val route: String) {
    // Onboarding (flat routes so any can be used as startDestination)
    object Intro : Screen("intro")
    object Guide : Screen("guide")
    object Terms : Screen("terms")
    object OnboardingSetup : Screen("setup?replay={replay}") {
        fun createRoute(replay: Boolean = false) = "setup?replay=$replay"
    }

    // Main app
    object Chat : Screen("chat")
    object Store : Screen("store")
    object Editor : Screen("editor?modelId={modelId}") {
        fun createRoute(modelId: String? = null) =
            if (!modelId.isNullOrBlank()) "editor?modelId=$modelId" else "editor?modelId="
    }
    object Settings : Screen("settings?category={category}") {
        fun createRoute(category: String? = null) =
            if (!category.isNullOrBlank()) "settings?category=$category" else "settings"
    }
    object Learn : Screen("learn?lessonId={lessonId}") {
        fun createRoute(lessonId: String? = null) =
            if (!lessonId.isNullOrBlank()) "learn?lessonId=$lessonId" else "learn"
    }
    object AiMemory : Screen("ai_memory")
    object Update : Screen("update")
    object ImageGenSetup : Screen("image_gen_setup")
    object EmbeddingSetup : Screen("embedding_setup")
    object MemoryVault : Screen("memory_vault")
    object MemoryEditor : Screen("memory_editor?scope={scope}&path={path}&isNew={isNew}&type={type}&projectId={projectId}") {
        fun createRoute(
            scope: String = com.bit.memory.v2.MemoryService.GLOBAL_SCOPE,
            path: String? = null,
            isNew: Boolean = false,
            type: String = "reference",
            projectId: String? = null
        ): String {
            val encodedScope = android.net.Uri.encode(scope)
            val encodedPath = android.net.Uri.encode(path ?: "")
            val encodedType = android.net.Uri.encode(type)
            val encodedProject = android.net.Uri.encode(projectId ?: "")
            return "memory_editor?scope=$encodedScope&path=$encodedPath&isNew=$isNew&type=$encodedType&projectId=$encodedProject"
        }
    }
    object MemoryImport : Screen("memory_import")
    object NoteDetail : Screen("note_detail?noteId={noteId}&defaultType={defaultType}") {
        fun createRoute(noteId: String? = null, defaultType: String = "note") =
            "note_detail?noteId=${noteId ?: ""}&defaultType=$defaultType"
    }
    object NotesList : Screen("notes_list")
    object AiMemoryList : Screen("ai_memory_list")
    object DocumentsRag : Screen("documents_rag")
    object TaskList : Screen("task_list")
    object ConflictReview : Screen("conflict_review")
    object BackupSettings : Screen("backup_settings")
    object Workspace : Screen("workspace?id={id}&tab={tab}&terminal={terminal}") {
        fun createRoute(id: String? = null, tab: Int = 0, terminal: Boolean = false) =
            "workspace?id=${id ?: ""}&tab=$tab&terminal=$terminal"
    }
    object Automations : Screen("automations?taskId={taskId}") {
        fun createRoute(taskId: String? = null) =
            if (!taskId.isNullOrBlank()) "automations?taskId=$taskId" else "automations"
    }
    object Usage : Screen("usage")
    object ConnectGitHub : Screen("connect_github")
    object SubagentSession : Screen("subagent_session?id={id}") {
        fun createRoute(id: String) = "subagent_session?id=$id"
    }
}

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
fun AppNavigation(
    startDestination: String,
    targetDestination: String?,
    hasModelsInstalled: Boolean,
    needsMigration: Boolean,
    pendingChatIdFlow: kotlinx.coroutines.flow.StateFlow<String?>? = null,
    pendingBenchmarkFlow: kotlinx.coroutines.flow.MutableStateFlow<Boolean>? = null,
    onOnboardingFirstFrameReady: () -> Unit = {}
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val scope = rememberCoroutineScope()
    val navController = rememberNavController()

    // Activity-scoped ViewModels for shared state between Chat and Personas
    val chatViewModel: ChatViewModel = hiltViewModel()
    val llmModelViewModel: LLMModelViewModel = hiltViewModel()
    val allowSpatial = com.bit.ui.motion.LocalBitMotionPolicy.current.allowSpatialTransitions

    val triggerBenchmark by (pendingBenchmarkFlow ?: remember { kotlinx.coroutines.flow.MutableStateFlow(false) }).collectAsState()
    LaunchedEffect(triggerBenchmark) {
        if (triggerBenchmark) {
            pendingBenchmarkFlow?.value = false
            if (navController.currentDestination?.route != Screen.Chat.route) {
                navController.navigate(Screen.Chat.route) { launchSingleTop = true }
            }
            chatViewModel.runBenchmarkStreamScenario()
        }
    }

    val pendingChatId by (pendingChatIdFlow ?: remember { kotlinx.coroutines.flow.MutableStateFlow<String?>(null) }).collectAsState()
    LaunchedEffect(pendingChatId) {
        val targetId = pendingChatId
        if (!targetId.isNullOrBlank()) {
            chatViewModel.loadChat(targetId)
            if (navController.currentDestination?.route != Screen.Chat.route) {
                navController.navigate(Screen.Chat.route) {
                    launchSingleTop = true
                }
            }
        }
    }

    SharedTransitionLayout {
        var playOnboardingPayoff by remember { mutableStateOf(false) }
        LaunchedEffect(playOnboardingPayoff) {
            if (playOnboardingPayoff) {
                kotlinx.coroutines.delay(600L)
                playOnboardingPayoff = false
            }
        }
        androidx.compose.runtime.CompositionLocalProvider(
            com.bit.ui.screen.subagent.LocalSubagentNav provides { id ->
                navController.navigate(Screen.SubagentSession.createRoute(id))
            },
            com.bit.ui.screen.memory.LocalOpenMemoryEditor provides { relativePath ->
                val normalized = relativePath.trim().removePrefix("/")
                val inferredScope = if (normalized.startsWith("projects/")) {
                    normalized.split("/").take(2).joinToString("/")
                } else {
                    com.bit.memory.v2.MemoryService.GLOBAL_SCOPE
                }
                navController.navigate(
                    Screen.MemoryEditor.createRoute(
                        scope = inferredScope,
                        path = normalized,
                        isNew = false,
                        projectId = chatViewModel.currentProjectId.value
                    )
                )
            },
            com.bit.ui.theme.LocalOnboardingPayoffPending provides playOnboardingPayoff
        ) {
        val useRootBackdrop = com.bit.ui.theme.LocalGlassEffectMode.current != com.bit.ui.theme.GlassEffectMode.OFF &&
            android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU
        val rootToastBackdrop = rememberLayerBackdrop()
        Box(modifier = Modifier.fillMaxSize()) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .then(if (useRootBackdrop) Modifier.layerBackdrop(rootToastBackdrop) else Modifier)
        ) {
        NavHost(
            navController = navController,
            startDestination = startDestination,
            enterTransition = { com.bit.ui.theme.Motion.pageEnterTransition(this, allowSpatial) },
            exitTransition = { com.bit.ui.theme.Motion.pageExitTransition(this, allowSpatial) },
            popEnterTransition = { com.bit.ui.theme.Motion.pagePopEnterTransition(this, allowSpatial) },
            popExitTransition = { com.bit.ui.theme.Motion.pagePopExitTransition(this, allowSpatial) }
        ) {

            // ============ ONBOARDING SCREENS ============

            composable(
                route = Screen.Intro.route,
                exitTransition = { fadeOut(animationSpec = tween(150)) }
            ) {
                com.bit.ui.screen.intro.IntroScreen(
                    innerPadding = PaddingValues(0.dp),
                    sharedTransitionScope = this@SharedTransitionLayout,
                    animatedVisibilityScope = this@composable,
                    targetDestination = targetDestination,
                    onFinish = { target ->
                        navController.navigate(target) {
                            popUpTo(Screen.Intro.route) { inclusive = true }
                        }
                    }
                )
            }



            composable(Screen.Guide.route) {
                val appSettings = remember { AppSettingsDataStore(context) }
                GuideScreen(
                    sharedTransitionScope = this@SharedTransitionLayout,
                    animatedVisibilityScope = this@composable,
                    onContinue = {
                        scope.launch {
                            appSettings.saveGuideSeen(true)
                            withContext(Dispatchers.Main) {
                                navController.navigate(Screen.Terms.route) {
                                    popUpTo(Screen.Guide.route) { inclusive = true }
                                }
                            }
                        }
                    }
                )
            }

            composable(Screen.Terms.route) {
                val termsDataStore = remember { TermsDataStore(context) }
                TermsAndConditionsScreen(
                    onAccept = {
                        scope.launch {
                            termsDataStore.acceptTerms()
                            withContext(Dispatchers.Main) {
                                if (hasModelsInstalled) {
                                    // Returning user: skip setup, go to chat
                                    navController.navigate(Screen.Chat.route) {
                                        popUpTo(0) { inclusive = true }
                                    }
                                } else {
                                    // New user: proceed to setup
                                    navController.navigate(Screen.OnboardingSetup.createRoute(replay = false)) {
                                        popUpTo(Screen.Terms.route) { inclusive = true }
                                    }
                                }
                            }
                        }
                    }
                )
            }

            composable(
                route = Screen.OnboardingSetup.route,
                arguments = listOf(
                    androidx.navigation.navArgument("replay") {
                        type = androidx.navigation.NavType.BoolType
                        defaultValue = false
                    }
                ),
                enterTransition = { EnterTransition.None },
                exitTransition = {
                    fadeOut(
                        tween(
                            durationMillis = com.bit.ui.theme.OnboardingMotionTokens.SwapOutDurationMs,
                            easing = com.bit.ui.theme.OnboardingMotionTokens.ExitEasing
                        )
                    )
                },
                popEnterTransition = { EnterTransition.None },
                popExitTransition = { ExitTransition.None }
            ) { backStackEntry ->
                val isReplay = backStackEntry.arguments?.getBoolean("replay") ?: false
                val context = LocalContext.current
                com.bit.ui.onboarding.OnboardingScreen(
                    onFinished = {
                        playOnboardingPayoff = true
                        navController.navigate(Screen.Chat.route) {
                            popUpTo(0) { inclusive = true }
                        }
                    },
                    onExitApp = {
                        if (isReplay) {
                            navController.popBackStack()
                        } else {
                            (context as? android.app.Activity)?.finish()
                        }
                    },
                    onOpenModelStore = {
                        navController.navigate("store?tab=models")
                    },
                    isReplay = isReplay,
                    onFirstFrameReady = onOnboardingFirstFrameReady,
                    sharedTransitionScope = this@SharedTransitionLayout,
                    animatedVisibilityScope = this@composable
                )
            }

            // ============ MAIN APP ROUTES ============
            composable(
                route = Screen.Chat.route,
                enterTransition = {
                    if (playOnboardingPayoff) {
                        fadeIn(
                            tween(
                                durationMillis = com.bit.ui.theme.OnboardingMotionTokens.SwapInDurationMs,
                                delayMillis = com.bit.ui.theme.OnboardingMotionTokens.SharedHeaderContentDelayMs,
                                easing = com.bit.ui.theme.OnboardingMotionTokens.EnterEasing
                            )
                        )
                    } else {
                        com.bit.ui.theme.Motion.pageEnterTransition(this, allowSpatial)
                    }
                }
            ) { _ ->
                HomeScreen(
                    sharedTransitionScope = this@SharedTransitionLayout,
                    animatedVisibilityScope = this@composable,
                    onSettingsClick = {
                        navController.navigate(Screen.Settings.createRoute())
                    },
                    onStoreButtonClicked = { tab ->
                        val route = if (tab != null) "store?tab=$tab" else "store"
                        navController.navigate(route)
                    },
                    onVaultManagerClick = {
                        navController.navigate(Screen.MemoryVault.route)
                    },
                    onWorkspaceClick = { wsId ->
                        navController.navigate(Screen.Workspace.createRoute(wsId))
                    },
                    onOpenWorkspaceFiles = { wsId ->
                        navController.navigate(Screen.Workspace.createRoute(id = wsId, tab = 1, terminal = false))
                    },
                    onOpenWorkspaceTerminal = { wsId ->
                        navController.navigate(Screen.Workspace.createRoute(id = wsId, tab = 0, terminal = true))
                    },
                    onOpenAvatarSettings = {
                        navController.navigate(Screen.Settings.createRoute("theme"))
                    },
                    onAutomationsClick = { taskId ->
                        navController.navigate(Screen.Automations.createRoute(taskId))
                    },
                    onImageGenSetupNeeded = {
                        navController.navigate(Screen.ImageGenSetup.route)
                    },
                    onOpenSkillsClick = {
                        navController.navigate(Screen.Settings.createRoute("skills"))
                    },
                    onModelSelectedNavigate = { model ->
                        val targetRoute = Screen.Chat.route
                        if (navController.currentDestination?.route != targetRoute) {
                            navController.navigate(targetRoute) {
                                launchSingleTop = true
                            }
                        }
                    },
                    chatViewModel = chatViewModel,
                    llmModelViewModel = llmModelViewModel
                )
            }

        composable(
            route = Screen.Editor.route,
            arguments = listOf(
                androidx.navigation.navArgument("modelId") {
                    type = androidx.navigation.NavType.StringType
                    nullable = true
                    defaultValue = null
                }
            )
        ) { backStackEntry ->
            val modelId = backStackEntry.arguments?.getString("modelId")
            ModelConfigEditorScreen(
                initialModelId = modelId,
                onBackClick = {
                    navController.popBackStack()
                }
            )
        }

        composable(
            route = "store?tab={tab}",
            arguments = listOf(
                androidx.navigation.navArgument("tab") {
                    type = androidx.navigation.NavType.StringType
                    nullable = true
                    defaultValue = null
                }
            )
        ) {
            ModelStoreScreen(
                onNavigateBack = { navController.popBackStack() },
                llmModelViewModel = llmModelViewModel
            )
        }

        composable(
            route = Screen.Settings.route,
            arguments = listOf(
                androidx.navigation.navArgument("category") {
                    type = androidx.navigation.NavType.StringType
                    nullable = true
                    defaultValue = null
                }
            )
        ) { backStackEntry ->
            val settingsContext = LocalContext.current
            val initialCat = backStackEntry.arguments?.getString("category")
            SettingsScreen(
                onNavigateBack = { navController.popBackStack() },
                onModelEditor = { navController.navigate(Screen.Editor.createRoute()) },
                onModelSelected = { model -> navController.navigate(Screen.Editor.createRoute(model.id)) },
                onAiMemoryClick = { navController.navigate(Screen.MemoryVault.route) },
                onNotesListClick = { navController.navigate(Screen.NotesList.route) },
                onEmbeddingSetupClick = { navController.navigate(Screen.EmbeddingSetup.route) },
                onNavigateToModelStore = { navController.navigate(Screen.Store.route) },
                onDiagnosticsClick = { settingsContext.startActivity(Intent(settingsContext, DiagnosticsActivity::class.java)) },
                onCheckForUpdates = { navController.navigate(Screen.Update.route) },
                onUsageClick = { navController.navigate(Screen.Usage.route) },
                onLearnClick = { navController.navigate(Screen.Learn.createRoute()) },
                onReplayWelcome = {
                    scope.launch {
                        SetupDataStore(settingsContext).resetForReplay()
                        navController.navigate(Screen.OnboardingSetup.createRoute(replay = true)) {
                            launchSingleTop = true
                        }
                    }
                },
                initialCategory = initialCat
            )
        }

        composable(
            route = Screen.Learn.route,
            arguments = listOf(
                androidx.navigation.navArgument("lessonId") {
                    type = androidx.navigation.NavType.StringType
                    nullable = true
                    defaultValue = null
                }
            )
        ) { backStackEntry ->
            val lessonId = backStackEntry.arguments?.getString("lessonId")
            com.bit.ui.screen.learn.LearnScreen(
                initialLessonId = lessonId,
                onNavigateBack = { navController.popBackStack() },
                onTryInApp = { target ->
                    when (target) {
                        "chat" -> navController.navigate(Screen.Chat.route) {
                            launchSingleTop = true
                        }
                        "models" -> navController.navigate("store?tab=models")
                        "automations" -> navController.navigate(Screen.Automations.createRoute())
                        "settings_theme" -> navController.navigate(Screen.Settings.createRoute("theme"))
                        "settings_operating_mode" -> navController.navigate(Screen.Settings.createRoute("operating_mode"))
                        "settings_memory" -> navController.navigate(Screen.Settings.createRoute("memory"))
                        "settings_services" -> navController.navigate(Screen.Settings.createRoute("services"))
                        "settings_agent_behavior" -> navController.navigate(Screen.Settings.createRoute("agent_behavior"))
                        "settings_notifications" -> navController.navigate(Screen.Settings.createRoute("notifications"))
                        "settings_workspaces" -> navController.navigate(Screen.Settings.createRoute("workspaces"))
                        "settings_github" -> navController.navigate(Screen.Settings.createRoute("github"))
                        "settings_skills" -> navController.navigate(Screen.Settings.createRoute("skills"))
                        "settings_storage" -> navController.navigate(Screen.Settings.createRoute("storage"))
                        "settings_haptics" -> navController.navigate(Screen.Settings.createRoute("haptics"))
                        "memory" -> navController.navigate(Screen.MemoryVault.route)
                        else -> navController.navigate(Screen.Chat.route) { launchSingleTop = true }
                    }
                }
            )
        }

        composable(Screen.Usage.route) {
            com.bit.ui.screen.settings.UsageStatsScreen(
                onBack = { navController.popBackStack() }
            )
        }


        composable(Screen.AiMemory.route) {
            AiMemoryScreen(
                onNavigateBack = { navController.popBackStack() }
            )
        }

        composable(
            route = Screen.ImageGenSetup.route,
            enterTransition = { com.bit.ui.theme.Motion.modalEnterTransition(this, allowSpatial) },
            exitTransition = { com.bit.ui.theme.Motion.modalExitTransition(this, allowSpatial) },
            popEnterTransition = { com.bit.ui.theme.Motion.modalPopEnterTransition(this, allowSpatial) },
            popExitTransition = { com.bit.ui.theme.Motion.modalPopExitTransition(this, allowSpatial) }
        ) {
            ImageGenSetupScreen(
                onComplete = {
                    llmModelViewModel.onQnnSetupComplete()
                    navController.popBackStack()
                },
                onSkip = {
                    llmModelViewModel.onQnnSetupDismissed()
                    navController.popBackStack()
                },
                onBack = {
                    llmModelViewModel.onQnnSetupDismissed()
                    navController.popBackStack()
                }
            )
        }
        composable(
            route = Screen.EmbeddingSetup.route,
            enterTransition = { com.bit.ui.theme.Motion.modalEnterTransition(this, allowSpatial) },
            exitTransition = { com.bit.ui.theme.Motion.modalExitTransition(this, allowSpatial) },
            popEnterTransition = { com.bit.ui.theme.Motion.modalPopEnterTransition(this, allowSpatial) },
            popExitTransition = { com.bit.ui.theme.Motion.modalPopExitTransition(this, allowSpatial) }
        ) {
            EmbeddingSetupScreen(
                onSetupComplete = {
                    navController.popBackStack()
                }
            )
        }
        composable(Screen.MemoryVault.route) {
            val activeProjectId by chatViewModel.currentProjectId.collectAsState()
            MemoryVaultScreen(
                onBackClick = {
                    navController.popBackStack()
                },
                onNoteClick = { noteId, defaultType ->
                    navController.navigate(Screen.NoteDetail.createRoute(noteId, defaultType))
                },
                onNotesListClick = { navController.navigate(Screen.NotesList.route) },
                onAiMemoryListClick = { navController.navigate(Screen.AiMemoryList.route) },
                onBackupSettingsClick = { navController.navigate(Screen.BackupSettings.route) },
                onOpenMemoryEditor = { scopeArg, pathArg, isNewArg, typeArg ->
                    navController.navigate(
                        Screen.MemoryEditor.createRoute(
                            scope = scopeArg,
                            path = pathArg,
                            isNew = isNewArg,
                            type = typeArg,
                            projectId = activeProjectId
                        )
                    )
                },
                onOpenImport = {
                    navController.navigate(Screen.MemoryImport.route)
                },
                activeProjectId = activeProjectId
            )
        }
        composable(
            route = Screen.MemoryEditor.route,
            arguments = listOf(
                androidx.navigation.navArgument("scope") {
                    type = androidx.navigation.NavType.StringType
                    defaultValue = com.bit.memory.v2.MemoryService.GLOBAL_SCOPE
                },
                androidx.navigation.navArgument("path") {
                    type = androidx.navigation.NavType.StringType
                    defaultValue = ""
                },
                androidx.navigation.navArgument("isNew") {
                    type = androidx.navigation.NavType.BoolType
                    defaultValue = false
                },
                androidx.navigation.navArgument("type") {
                    type = androidx.navigation.NavType.StringType
                    defaultValue = "reference"
                },
                androidx.navigation.navArgument("projectId") {
                    type = androidx.navigation.NavType.StringType
                    defaultValue = ""
                }
            ),
            enterTransition = { com.bit.ui.theme.Motion.pageEnterTransition(this, allowSpatial) },
            exitTransition = { com.bit.ui.theme.Motion.pageExitTransition(this, allowSpatial) },
            popEnterTransition = { com.bit.ui.theme.Motion.pagePopEnterTransition(this, allowSpatial) },
            popExitTransition = { com.bit.ui.theme.Motion.pagePopExitTransition(this, allowSpatial) }
        ) { backStackEntry ->
            val scopeArg = backStackEntry.arguments?.getString("scope")?.ifBlank { null }
                ?: com.bit.memory.v2.MemoryService.GLOBAL_SCOPE
            val pathArg = backStackEntry.arguments?.getString("path")?.ifBlank { null }
            val isNewArg = backStackEntry.arguments?.getBoolean("isNew") ?: false
            val typeArg = backStackEntry.arguments?.getString("type")?.ifBlank { null } ?: "reference"
            val projectIdArg = backStackEntry.arguments?.getString("projectId")?.ifBlank { null }
            com.bit.ui.screen.memory.MemoryEditorScreen(
                initialScope = scopeArg,
                initialPath = pathArg,
                isNew = isNewArg,
                initialType = typeArg,
                activeProjectId = projectIdArg,
                onBack = { navController.popBackStack() }
            )
        }
        composable(
            route = Screen.MemoryImport.route,
            enterTransition = { com.bit.ui.theme.Motion.pageEnterTransition(this, allowSpatial) },
            exitTransition = { com.bit.ui.theme.Motion.pageExitTransition(this, allowSpatial) },
            popEnterTransition = { com.bit.ui.theme.Motion.pagePopEnterTransition(this, allowSpatial) },
            popExitTransition = { com.bit.ui.theme.Motion.pagePopExitTransition(this, allowSpatial) }
        ) {
            com.bit.ui.screen.memory.MemoryImportScreen(
                onBackClick = { navController.popBackStack() },
                onImportFinished = { navController.popBackStack() }
            )
        }
        composable(
            route = "note_detail?noteId={noteId}&defaultType={defaultType}",
            arguments = listOf(
                androidx.navigation.navArgument("noteId") {
                    type = androidx.navigation.NavType.StringType
                    nullable = true
                    defaultValue = null
                },
                androidx.navigation.navArgument("defaultType") {
                    type = androidx.navigation.NavType.StringType
                    defaultValue = "note"
                }
            ),
            enterTransition = { com.bit.ui.theme.Motion.modalEnterTransition(this, allowSpatial) },
            exitTransition = { com.bit.ui.theme.Motion.modalExitTransition(this, allowSpatial) },
            popEnterTransition = { com.bit.ui.theme.Motion.modalPopEnterTransition(this, allowSpatial) },
            popExitTransition = { com.bit.ui.theme.Motion.modalPopExitTransition(this, allowSpatial) }
        ) { backStackEntry ->
            val noteId = backStackEntry.arguments?.getString("noteId")
            val defaultType = backStackEntry.arguments?.getString("defaultType") ?: "note"
            com.bit.ui.screen.memory.NoteDetailScreen(
                noteId = noteId,
                defaultType = defaultType,
                onBackClick = { navController.popBackStack() }
            )
        }
        composable(Screen.NotesList.route) {
            com.bit.ui.screen.memory.NotesListScreen(
                onBackClick = { navController.popBackStack() },
                onNoteClick = { noteId, defaultType ->
                    navController.navigate(Screen.NoteDetail.createRoute(noteId, defaultType))
                }
            )
        }
        composable(Screen.AiMemoryList.route) {
            com.bit.ui.screen.memory.AiMemoryListScreen(
                onBackClick = { navController.popBackStack() },
                onConflictBannerClick = { navController.navigate(Screen.ConflictReview.route) },
                onNoteClick = { noteId, defaultType ->
                    navController.navigate(Screen.NoteDetail.createRoute(noteId, defaultType))
                }
            )
        }

        composable(Screen.TaskList.route) {
            com.bit.ui.screen.memory.TaskListView(
                onBackClick = { navController.popBackStack() },
                onNoteClick = { noteId, defaultType ->
                    navController.navigate(Screen.NoteDetail.createRoute(noteId, defaultType))
                }
            )
        }
        composable(Screen.ConflictReview.route) {
            com.bit.ui.screen.memory.ConflictReviewScreen(
                onBackClick = { navController.popBackStack() }
            )
        }
        composable(Screen.Update.route) {
            com.bit.ui.screen.settings.UpdateScreen(
                onBack = { navController.popBackStack() }
            )
        }
        composable(Screen.BackupSettings.route) {
            com.bit.ui.screen.memory.BackupSettingsScreen(
                onBackClick = { navController.popBackStack() }
            )
        }

        // ============ LINUX PROOT WORKSPACE ============
        composable(
            route = Screen.Workspace.route,
            arguments = listOf(
                androidx.navigation.navArgument("id") {
                    type = androidx.navigation.NavType.StringType
                    nullable = true
                    defaultValue = null
                },
                androidx.navigation.navArgument("tab") {
                    type = androidx.navigation.NavType.IntType
                    defaultValue = 0
                },
                androidx.navigation.navArgument("terminal") {
                    type = androidx.navigation.NavType.BoolType
                    defaultValue = false
                }
            )
        ) { backStackEntry ->
            val wsId = backStackEntry.arguments?.getString("id")?.takeIf { it.isNotBlank() }
            val tab = backStackEntry.arguments?.getInt("tab") ?: 0
            val terminal = backStackEntry.arguments?.getBoolean("terminal") ?: false
            com.bit.ui.screen.workspace.WorkspaceHostScreen(
                initialWorkspaceId = wsId,
                initialTab = tab,
                openTerminalDirectly = terminal,
                onBack = { navController.popBackStack() }
            )
        }

        // ============ AUTOMATIONS ============
        composable(
            route = Screen.Automations.route,
            arguments = listOf(
                androidx.navigation.navArgument("taskId") {
                    type = androidx.navigation.NavType.StringType
                    nullable = true
                    defaultValue = null
                }
            )
        ) { backStackEntry ->
            val initialTaskId = backStackEntry.arguments?.getString("taskId")
            com.bit.ui.screen.automation.AutomationsScreen(
                onBackClick = { navController.popBackStack() },
                onOpenChat = { chatId ->
                    chatViewModel.loadChat(chatId)
                    navController.navigate(Screen.Chat.route) {
                        launchSingleTop = true
                    }
                },
                initialTaskId = initialTaskId
            )
        }

        // ============ GITHUB INTEGRATION ============
        composable(Screen.ConnectGitHub.route) {
            com.bit.github.ui.ConnectGitHubScreen(
                onNavigateBack = { navController.popBackStack() },
                onConnected = { navController.popBackStack() }
            )
        }

        // ============ SUBAGENT SESSION DRILL-DOWN ============
        composable(Screen.SubagentSession.route) { backStackEntry ->
            com.bit.ui.screen.subagent.SubagentSessionScreen(
                subagentId = backStackEntry.arguments?.getString("id").orEmpty(),
                onBack = { navController.popBackStack() }
            )
        }
    }
        }
        com.bit.ui.components.BitToastHost(
            backdrop = rootToastBackdrop,
            modifier = Modifier.align(Alignment.TopCenter)
        )
        com.bit.ui.components.WorkspaceInstallPromptHost()
        }
        }
    }
}
