package com.example

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.example.control.MayaBackgroundService
import com.example.security.configureAppCheck
import com.example.ui.MayaRoutes
import com.example.ui.MayaViewModel
import com.example.ui.screens.AccessibilityHelperScreen
import com.example.ui.screens.BrowserScreen
import com.example.ui.screens.CarromScreen
import com.example.ui.screens.ChatScreen
import com.example.ui.screens.ChessScreen
import com.example.ui.screens.CodeProjectsScreen
import com.example.ui.screens.DocumentsScreen
import com.example.ui.screens.GamesHubScreen
import com.example.ui.screens.GodModeScreen
import com.example.ui.screens.HomeScreen
import com.example.ui.screens.LockOverlayScreen
import com.example.ui.screens.LudoScreen
import com.example.ui.screens.MarketingScreen
import com.example.ui.screens.MarketsScreen
import com.example.ui.screens.MayaHomeDashboardScreen
import com.example.ui.screens.MayaRulesScreen
import com.example.ui.screens.MemoriesScreen
import com.example.ui.screens.MyPicturesScreen
import com.example.ui.screens.NoticesScreen
import com.example.ui.screens.PcHubScreen
import com.example.ui.screens.ScannerScreen
import com.example.ui.screens.SettingsAppearanceScreen
import com.example.ui.screens.SettingsBackupScreen
import com.example.ui.screens.SettingsBehaviourScreen
import com.example.ui.screens.SettingsHubScreen
import com.example.ui.screens.SettingsMayaScreen
import com.example.ui.screens.SettingsPersonalScreen
import com.example.ui.screens.SettingsSafetyScreen
import com.example.ui.screens.SettingsThemeScreen
import com.example.ui.screens.SettingsVoiceScreen
import com.example.ui.screens.SnakesLaddersScreen
import com.example.ui.screens.TerminalScreen
import com.example.ui.screens.VibesScreen
import com.example.ui.screens.VoiceGuardianScreen
import com.example.ui.screens.WallpaperModeScreen
import com.example.ui.screens.WhiteboardScreen
import com.example.ui.shell.MayaShell
import com.example.ui.theme.MayaTheme
import com.example.voice.VoiceUiState
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private var voiceLaunchSignal by mutableIntStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // Configure Firebase App Check synchronously with launch intent before UI/ViewModels
        configureAppCheck(this, intent)

        enableEdgeToEdge()
        if (intent?.getBooleanExtra(com.example.control.MayaBackgroundService.EXTRA_START_VOICE, false) == true) {
            voiceLaunchSignal++
        }
        setContent {
            MayaRootApp(voiceLaunchSignal = voiceLaunchSignal)
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        configureAppCheck(this, intent)
        if (intent.getBooleanExtra(com.example.control.MayaBackgroundService.EXTRA_START_VOICE, false)) {
            voiceLaunchSignal++
        }
    }
}

@Composable
fun MayaRootApp(
    voiceLaunchSignal: Int = 0,
    viewModel: MayaViewModel = viewModel(),
) {
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val voiceState by viewModel.voiceState.collectAsStateWithLifecycle()
    val notices by viewModel.notices.collectAsStateWithLifecycle()
    val isLocked by viewModel.isAppLocked.collectAsStateWithLifecycle()
    val themeTokens = remember(
        settings.paletteKey,
        settings.surfaceStyleKey,
        settings.cornerStyleKey,
        settings.fontStyleKey,
        settings.textScaleKey,
    ) {
        settings.toThemeTokens()
    }

    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route ?: MayaRoutes.HOME

    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val micPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            if (settings.backgroundControlEnabled || settings.wakeWordEnabled) {
                runCatching { MayaBackgroundService.start(context) }
            }
            viewModel.startVoiceTurn()
        }
    }

    val controlPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        viewModel.onPermissionGrantResults(results)
        if (results.values.any { it }) {
            runCatching { com.example.control.MayaRuntime.getContextAwareness(context).start() }
            runCatching { viewModel.toggleBackgroundService(true) }
        }
    }

    val motionPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        // Start real-time accelerometer, step detector, 5s ActivityRecognition & GPS speed immediately
        runCatching { com.example.control.MayaRuntime.getContextAwareness(context).start() }
        if (results.values.any { it }) {
            runCatching { MayaBackgroundService.start(context) }
        }
    }

    LaunchedEffect(Unit) {
        val neededMotionPerms = buildList {
            if (ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION)
                != PackageManager.PERMISSION_GRANTED
            ) {
                add(Manifest.permission.ACCESS_FINE_LOCATION)
                add(Manifest.permission.ACCESS_COARSE_LOCATION)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q &&
                ContextCompat.checkSelfPermission(context, Manifest.permission.ACTIVITY_RECOGNITION)
                != PackageManager.PERMISSION_GRANTED
            ) {
                add(Manifest.permission.ACTIVITY_RECOGNITION)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED
            ) {
                add(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
        // Always start lightweight accelerometer & context engine right away
        runCatching { com.example.control.MayaRuntime.getContextAwareness(context).start() }
        if (neededMotionPerms.isNotEmpty()) {
            motionPermissionLauncher.launch(neededMotionPerms.toTypedArray())
        } else {
            runCatching { MayaBackgroundService.start(context) }
        }
    }

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(
        lifecycleOwner,
        settings.backgroundControlEnabled,
        settings.wakeWordEnabled,
    ) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> {
                    viewModel.voice.setAppInForeground(true)
                }
                Lifecycle.Event.ON_STOP -> {
                    if (settings.backgroundControlEnabled || settings.wakeWordEnabled) {
                        val hasMic = ContextCompat.checkSelfPermission(
                            context,
                            Manifest.permission.RECORD_AUDIO
                        ) == PackageManager.PERMISSION_GRANTED
                        if (hasMic) {
                            runCatching { MayaBackgroundService.start(context) }
                        }
                    }
                    viewModel.voice.setAppInForeground(false)
                }
                Lifecycle.Event.ON_RESUME -> {
                    viewModel.voice.setAppInForeground(true)
                    if (settings.backgroundControlEnabled || settings.wakeWordEnabled) {
                        val hasMic = ContextCompat.checkSelfPermission(
                            context,
                            Manifest.permission.RECORD_AUDIO
                        ) == PackageManager.PERMISSION_GRANTED
                        if (hasMic) {
                            runCatching { MayaBackgroundService.start(context) }
                        }
                    }
                }
                else -> {}
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    fun navigateTo(route: String) {
        if (route == currentRoute) return
        navController.navigate(route) {
            launchSingleTop = true
            restoreState = true
        }
    }

    LaunchedEffect(Unit) {
        viewModel.permissionRequests.collect { perms ->
            if (perms.isNotEmpty()) {
                controlPermissionLauncher.launch(perms)
            }
        }
    }

    LaunchedEffect(Unit) {
        viewModel.openRouteRequests.collect { route ->
            navigateTo(route)
        }
    }

    fun handleMicPress() {
        if (voiceState is VoiceUiState.Listening || voiceState is VoiceUiState.Speaking) {
            viewModel.stopVoice()
        } else {
            val ok = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
                PackageManager.PERMISSION_GRANTED
            if (ok) {
                viewModel.startVoiceTurn()
            } else {
                micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
            }
        }
    }

    MayaTheme(tokens = themeTokens) {
        if (isLocked && settings.appLockPin.isNotBlank()) {
            LockOverlayScreen(
                expectedPin = settings.appLockPin,
                onUnlocked = viewModel::unlockApp,
            )
            return@MayaTheme
        }

        MayaShell(
            currentRoute = currentRoute,
            settings = settings,
            unreadNotices = notices.count { !it.isRead },
            voiceState = voiceState,
            onNavigate = ::navigateTo,
            onNavigateBack = { navController.popBackStack() },
            onMicClick = ::handleMicPress,
            onLockNow = viewModel::lockAppNow,
        ) { contentModifier: Modifier ->
            NavHost(
                navController = navController,
                startDestination = MayaRoutes.HOME,
                modifier = contentModifier,
            ) {
                composable(MayaRoutes.HOME) {
                    val cloudTtsStatus by viewModel.cloudTtsStatus.collectAsStateWithLifecycle()
                    val pocketTtsHindiStatus by viewModel.pocketTtsHindiStatus.collectAsStateWithLifecycle()
                    val modelDownloadState by viewModel.modelDownloadState.collectAsStateWithLifecycle()
                    val homeAiState by viewModel.homeAiState.collectAsStateWithLifecycle()
                    val currentEmotion by viewModel.currentEmotion.collectAsStateWithLifecycle()
                    val isDeviceMediaMuted by viewModel.isDeviceMediaMuted.collectAsStateWithLifecycle()
                    val lastUserCaption by viewModel.lastUserCaption.collectAsStateWithLifecycle()
                    val wakeBanner by viewModel.wakeBanner.collectAsStateWithLifecycle()
                    val liveCodeState by viewModel.liveCodeBuildState.collectAsStateWithLifecycle()
                    val liveContext by viewModel.mayaLiveContext.collectAsStateWithLifecycle()
                    val mayaEyesEnabled by viewModel.mayaEyesEnabled.collectAsStateWithLifecycle()
                    val mayaEyesFrontCamera by viewModel.mayaEyesFrontCamera.collectAsStateWithLifecycle()
                    LaunchedEffect(voiceLaunchSignal) {
                        if (voiceLaunchSignal > 0) {
                            val ok = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
                                PackageManager.PERMISSION_GRANTED
                            if (ok) viewModel.startVoiceTurn()
                        } else {
                            viewModel.speakWelcomeIfFirstLaunch()
                        }
                    }
                    val moods = remember { listOf("happy", "warm", "sulky", "annoyed") }
                    HomeScreen(
                        settings = settings,
                        voiceState = voiceState,
                        mouthOpennessFlow = viewModel.mouthOpenness,
                        mouthRoundnessFlow = viewModel.mouthRoundness,
                        cloudTtsStatus = cloudTtsStatus,
                        pocketTtsHindiStatus = pocketTtsHindiStatus,
                        modelDownloadState = modelDownloadState,
                        isDeviceMediaMuted = isDeviceMediaMuted,
                        aiState = homeAiState,
                        emotion = currentEmotion,
                        lastUserCaption = lastUserCaption,
                        wakeBannerText = wakeBanner,
                        liveCodeState = liveCodeState,
                        liveContext = liveContext,
                        mayaEyesEnabled = mayaEyesEnabled,
                        mayaEyesFrontCamera = mayaEyesFrontCamera,
                        mayaEyesController = viewModel.mayaEyesController,
                        onDownloadPocketHindiModels = viewModel::downloadPocketTtsHindiModels,
                        onToggleMayaEyes = viewModel::toggleMayaEyes,
                        onFlipMayaEyes = viewModel::flipMayaEyesCamera,
                        onToggleVoiceOnlyMode = { enable ->
                            if (enable) {
                                val ok = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
                                    PackageManager.PERMISSION_GRANTED
                                viewModel.toggleVoiceOnlyMode(true)
                                if (!ok) {
                                    micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                                }
                            } else {
                                viewModel.toggleVoiceOnlyMode(false)
                            }
                        },
                        onToggleCodeMinimize = viewModel::toggleLiveCodeMinimized,
                        onDismissCodeOverlay = viewModel::dismissLiveCodeOverlay,
                        onOpenBuiltWebsite = viewModel::openWebsiteInApp,
                        onOrbClick = ::handleMicPress,
                        onAskPrompt = viewModel::askMayaFromHome,
                        onDismissReply = viewModel::dismissHomeReply,
                        onCycleMood = {
                            val nextIdx = (moods.indexOf(settings.mood) + 1) % moods.size
                            scope.launch { viewModel.prefs.updatePersona(mood = moods[nextIdx]) }
                        },
                        onToggleTts = {
                            scope.launch { viewModel.prefs.updateVoice(ttsEnabled = !settings.ttsEnabled) }
                        },
                        onToggleCharacterStage = {
                            scope.launch { viewModel.prefs.updateOrb(show3dCharacter = !settings.show3dCharacter) }
                        },
                        onOpenChat = { navigateTo(MayaRoutes.CHAT) },
                        onNavigate = ::navigateTo,
                    )
                }

                composable(MayaRoutes.GOD_MODE) {
                    val toolAiState by viewModel.toolAiState.collectAsStateWithLifecycle()
                    GodModeScreen(
                        settings = settings,
                        aiState = toolAiState,
                        onRunMission = viewModel::runGodModeMission,
                        onToggleAutoSave = { autoSave ->
                            scope.launch { viewModel.prefs.updatePowerModes(godModeAutoSave = autoSave) }
                        },
                        onSaveDoc = viewModel::saveDocument,
                    )
                }

                composable(MayaRoutes.VOICE_GUARDIAN) {
                    VoiceGuardianScreen(
                        settings = settings,
                        voiceState = voiceState,
                        onUpdateGuardianConfig = { phrase, mins ->
                            scope.launch { viewModel.prefs.updatePowerModes(guardianPhrase = phrase, guardianMinutes = mins) }
                        },
                        onStartVoiceListener = { onTranscript ->
                            viewModel.voice.startListening(settings.language, onTranscript)
                        },
                        onStopVoiceListener = viewModel.voice::stopListening,
                        onLogGuardianNotice = { title, body ->
                            viewModel.addNotice(title, body, "Guardian")
                        },
                    )
                }

                composable(MayaRoutes.WALLPAPER_MODE) {
                    WallpaperModeScreen(
                        settings = settings,
                        voiceState = voiceState,
                        onSelectWallpaperStyle = { style ->
                            scope.launch { viewModel.prefs.updatePowerModes(wallpaperStyle = style) }
                        },
                        onOrbOrMicClick = ::handleMicPress,
                    )
                }

                composable(MayaRoutes.SCANNER) {
                    val scannerAiState by viewModel.scannerAiState.collectAsStateWithLifecycle()
                    ScannerScreen(
                        aiState = scannerAiState,
                        onAnalyzeBitmap = viewModel::analyzeScannedBitmap,
                        onClearResult = viewModel::clearScannerState,
                    )
                }

                composable(MayaRoutes.MEMORIES) {
                    val memories by viewModel.memories.collectAsStateWithLifecycle()
                    MemoriesScreen(
                        memories = memories,
                        autoLearnEnabled = settings.autoLearnMemories,
                        onToggleAutoLearn = viewModel::toggleAutoLearnMemories,
                        onAddMemory = viewModel::addMemory,
                        onTogglePin = viewModel::toggleMemoryPin,
                        onDeleteMemory = viewModel::deleteMemory,
                        onExtractFromChat = viewModel::extractMemoriesFromRecentChat,
                    )
                }

                composable(MayaRoutes.CHAT) {
                    val chatMessages by viewModel.chatMessages.collectAsStateWithLifecycle()
                    val chatAiState by viewModel.chatAiState.collectAsStateWithLifecycle()
                    ChatScreen(
                        messages = chatMessages,
                        aiState = chatAiState,
                        persona = settings.persona,
                        onSendMessage = viewModel::sendChatMessage,
                        onSpeakText = { text -> viewModel.voice.speak(text, isManualReplay = true) },
                        onClearChat = viewModel::clearChat,
                        onExtractMemories = viewModel::extractMemoriesFromRecentChat,
                    )
                }

                composable(MayaRoutes.MAYA_HOME) {
                    val memories by viewModel.memories.collectAsStateWithLifecycle()
                    val documents by viewModel.documents.collectAsStateWithLifecycle()
                    val rules by viewModel.rules.collectAsStateWithLifecycle()
                    MayaHomeDashboardScreen(
                        settings = settings,
                        memoriesCount = memories.size,
                        docsCount = documents.size,
                        rulesCount = rules.size,
                        onNavigate = ::navigateTo,
                    )
                }

                composable(MayaRoutes.VIBES) {
                    val toolAiState by viewModel.toolAiState.collectAsStateWithLifecycle()
                    VibesScreen(
                        currentVibe = settings.vibe,
                        aiState = toolAiState,
                        onSelectVibe = { v -> scope.launch { viewModel.prefs.updatePersona(vibe = v) } },
                        onGenerateVibeBoost = { prompt -> viewModel.runToolPrompt(prompt) },
                    )
                }

                composable(MayaRoutes.MAYA_RULES) {
                    val rules by viewModel.rules.collectAsStateWithLifecycle()
                    val toolAiState by viewModel.toolAiState.collectAsStateWithLifecycle()
                    MayaRulesScreen(
                        rules = rules,
                        aiState = toolAiState,
                        onSaveRule = viewModel::saveRule,
                        onRunRule = viewModel::runRuleNow,
                        onDeleteRule = viewModel::deleteRule,
                    )
                }

                composable(MayaRoutes.NOTICES) {
                    NoticesScreen(
                        notices = notices,
                        onMarkAllRead = viewModel::markAllNoticesRead,
                        onClearAll = viewModel::clearNotices,
                    )
                }

                composable(MayaRoutes.PC_HUB) {
                    val toolAiState by viewModel.toolAiState.collectAsStateWithLifecycle()
                    PcHubScreen(
                        onAskRelay = { viewModel.runToolPrompt(it) },
                        aiState = toolAiState,
                    )
                }

                composable(MayaRoutes.MARKETS) {
                    val watchlist by viewModel.watchlist.collectAsStateWithLifecycle()
                    val toolAiState by viewModel.toolAiState.collectAsStateWithLifecycle()
                    MarketsScreen(
                        watchlist = watchlist,
                        aiState = toolAiState,
                        onSaveWatch = viewModel::saveWatchItem,
                        onDeleteWatch = viewModel::deleteWatchItem,
                        onAnalyzeMarket = { viewModel.runToolPrompt(it) },
                    )
                }

                composable(MayaRoutes.MARKETING) {
                    val marketingItems by viewModel.marketingItems.collectAsStateWithLifecycle()
                    val toolAiState by viewModel.toolAiState.collectAsStateWithLifecycle()
                    MarketingScreen(
                        items = marketingItems,
                        aiState = toolAiState,
                        onSaveItem = viewModel::saveMarketingItem,
                        onDeleteItem = viewModel::deleteMarketingItem,
                        onGenerateCopy = { viewModel.runToolPrompt(it) },
                    )
                }

                composable(MayaRoutes.DOCUMENTS) {
                    val documents by viewModel.documents.collectAsStateWithLifecycle()
                    val toolAiState by viewModel.toolAiState.collectAsStateWithLifecycle()
                    DocumentsScreen(
                        docs = documents,
                        aiState = toolAiState,
                        onSaveDoc = viewModel::saveDocument,
                        onDeleteDoc = viewModel::deleteDocument,
                        onAiAssistDoc = { viewModel.runToolPrompt(it) },
                    )
                }

                composable(MayaRoutes.MY_PICTURES) {
                    val generatedImages by viewModel.generatedImages.collectAsStateWithLifecycle()
                    val imageGenState by viewModel.imageGenState.collectAsStateWithLifecycle()
                    MyPicturesScreen(
                        images = generatedImages,
                        imageGenState = imageGenState,
                        onGenerateImage = viewModel::generateImage,
                        onDeleteImage = viewModel::deleteGeneratedImage,
                    )
                }

                composable(MayaRoutes.CODE_PROJECTS) {
                    val codeProjects by viewModel.codeProjects.collectAsStateWithLifecycle()
                    val toolAiState by viewModel.toolAiState.collectAsStateWithLifecycle()
                    CodeProjectsScreen(
                        projects = codeProjects,
                        aiState = toolAiState,
                        onSaveProject = viewModel::saveCodeProject,
                        onDeleteProject = viewModel::deleteCodeProject,
                        onAskCodeAi = { viewModel.runToolPrompt(it) },
                    )
                }

                composable(MayaRoutes.TERMINAL) {
                    val memories by viewModel.memories.collectAsStateWithLifecycle()
                    val rules by viewModel.rules.collectAsStateWithLifecycle()
                    val toolAiState by viewModel.toolAiState.collectAsStateWithLifecycle()
                    TerminalScreen(
                        memoriesCount = memories.size,
                        rulesCount = rules.size,
                        aiState = toolAiState,
                        onAskAi = { viewModel.runToolPrompt(it) },
                    )
                }

                composable(MayaRoutes.BROWSER) {
                    val pendingBrowserUrl by viewModel.pendingBrowserUrl.collectAsStateWithLifecycle()
                    BrowserScreen(
                        pendingUrl = pendingBrowserUrl,
                        onConsumePendingUrl = viewModel::consumePendingBrowserUrl,
                    )
                }

                composable(MayaRoutes.WHITEBOARD) {
                    val toolAiState by viewModel.toolAiState.collectAsStateWithLifecycle()
                    WhiteboardScreen(
                        aiState = toolAiState,
                        onSolveBitmap = viewModel::analyzeToolBitmap,
                    )
                }

                composable(MayaRoutes.ACCESSIBILITY) {
                    val liveContext by viewModel.mayaLiveContext.collectAsStateWithLifecycle()
                    AccessibilityHelperScreen(
                        settings = settings,
                        liveContext = liveContext,
                        onRunCommand = viewModel::askMayaFromHome,
                        onToggleBackground = viewModel::toggleBackgroundService,
                        onToggleWakeWord = viewModel::toggleWakeWord,
                        onToggleProactiveCompanion = viewModel::toggleProactiveCompanion,
                        onToggleAutoAnswer = viewModel::toggleBusyAutoAnswer,
                        onSaveUnlockGesture = viewModel::saveUnlockGesture,
                        onSaveUnlockPin = viewModel::saveUnlockPin,
                        onTestUnlockGesture = viewModel::testUnlockGesture,
                        onGetLaunchableApps = viewModel::getLaunchableApps,
                    )
                }

                composable(MayaRoutes.GAMES) {
                    GamesHubScreen(onOpenGame = ::navigateTo)
                }
                composable(MayaRoutes.GAME_CHESS) { ChessScreen() }
                composable(MayaRoutes.GAME_CARROM) { CarromScreen() }
                composable(MayaRoutes.GAME_LUDO) { LudoScreen() }
                composable(MayaRoutes.GAME_SNAKES) { SnakesLaddersScreen() }

                composable(MayaRoutes.SETTINGS) {
                    SettingsHubScreen(settings = settings, onNavigate = ::navigateTo)
                }
                composable(MayaRoutes.SETTINGS_THEME) {
                    SettingsThemeScreen(
                        settings = settings,
                        onSelectPalette = { scope.launch { viewModel.prefs.updatePalette(it) } },
                        onSelectSurface = { scope.launch { viewModel.prefs.updateSurfaceStyle(it) } },
                        onSelectCorners = { scope.launch { viewModel.prefs.updateCornerStyle(it) } },
                        onSelectFont = { scope.launch { viewModel.prefs.updateFontStyle(it) } },
                        onSelectScale = { scope.launch { viewModel.prefs.updateTextScale(it) } },
                    )
                }
                composable(MayaRoutes.SETTINGS_APPEARANCE) {
                    SettingsAppearanceScreen(
                        settings = settings,
                        onUpdateOrb = { st, hu, sz, rays, av, avName, c3d ->
                            scope.launch { viewModel.prefs.updateOrb(st, hu, sz, rays, av, avName, c3d) }
                        },
                    )
                }
                composable(MayaRoutes.SETTINGS_MAYA) {
                    SettingsMayaScreen(
                        settings = settings,
                        onUpdatePersona = { p, l, m, pm ->
                            scope.launch { viewModel.prefs.updatePersona(persona = p, language = l, mood = m, partnerMode = pm) }
                        },
                        onToggleProactiveCompanion = viewModel::toggleProactiveCompanion,
                    )
                }
                composable(MayaRoutes.SETTINGS_VOICE) {
                    val cloudTtsStatus by viewModel.voice.cloudTtsStatus.collectAsStateWithLifecycle()
                    val pocketTtsHindiStatus by viewModel.pocketTtsHindiStatus.collectAsStateWithLifecycle()
                    val modelDownloadState by viewModel.modelDownloadState.collectAsStateWithLifecycle()
                    val voiceQuotaStats by viewModel.voiceQuotaStats.collectAsStateWithLifecycle()
                    SettingsVoiceScreen(
                        settings = settings,
                        cloudTtsStatus = cloudTtsStatus,
                        pocketTtsHindiStatus = pocketTtsHindiStatus,
                        modelDownloadState = modelDownloadState,
                        voiceQuotaStats = voiceQuotaStats,
                        onUpdateVoice = { en, auto, preset, quotaSaver ->
                            if (!preset.isNullOrBlank()) {
                                viewModel.voice.setVoicePresetNow(preset)
                            }
                            scope.launch {
                                viewModel.prefs.updateVoice(
                                    ttsEnabled = en,
                                    autoSpeak = auto,
                                    voicePreset = preset,
                                    lockSameVoiceAlways = false,
                                    preferredLocalVoiceName = "",
                                    quotaSaverEnabled = quotaSaver,
                                )
                            }
                        },
                        onUpdateCsmServer = { csmEnabled, csmUrl ->
                            scope.launch {
                                viewModel.prefs.updateVoice(
                                    useCustomCsmVoice = csmEnabled,
                                    customCsmServerUrl = csmUrl,
                                )
                            }
                        },
                        onDownloadOfflineHindi = viewModel::downloadPocketTtsHindiModels,
                        onTestOfflineHindi = viewModel::testOfflinePocketTtsHindi,
                        onTestVoice = { text -> viewModel.voice.speak(text, isManualReplay = true) },
                        onRefreshVoice = viewModel.voice::refreshCloudVoice,
                        onClearVoiceCache = viewModel.voice::clearVoiceCache,
                    )
                }
                composable(MayaRoutes.SETTINGS_PERSONAL) {
                    SettingsPersonalScreen(
                        settings = settings,
                        onSaveProfile = { n, c -> scope.launch { viewModel.prefs.updateProfile(n, c) } },
                    )
                }
                composable(MayaRoutes.SETTINGS_BEHAVIOUR) {
                    SettingsBehaviourScreen(
                        settings = settings,
                        onUpdateBehaviour = { h, b -> scope.launch { viewModel.prefs.updateBehaviour(h, b) } },
                    )
                }
                composable(MayaRoutes.SETTINGS_BACKUP) {
                    SettingsBackupScreen(
                        onExportJson = viewModel::exportBackupJson,
                        onImportJson = viewModel::importBackupJson,
                    )
                }
                composable(MayaRoutes.SETTINGS_APP_LOCK) {
                    SettingsSafetyScreen(
                        mode = "app_lock",
                        settings = settings,
                        onSaveAppLock = { en, pin -> scope.launch { viewModel.prefs.updateAppLock(en, pin) } },
                        onSaveSos = { _, _, _ -> },
                    )
                }
                composable(MayaRoutes.SETTINGS_SOS) {
                    SettingsSafetyScreen(
                        mode = "sos",
                        settings = settings,
                        onSaveAppLock = { _, _ -> },
                        onSaveSos = { n, p, m -> scope.launch { viewModel.prefs.updateSos(n, p, m) } },
                    )
                }
                composable(MayaRoutes.PERMISSIONS) {
                    SettingsSafetyScreen(
                        mode = "permissions",
                        settings = settings,
                        onSaveAppLock = { _, _ -> },
                        onSaveSos = { _, _, _ -> },
                    )
                }
                composable(MayaRoutes.PRIVACY) {
                    SettingsSafetyScreen(
                        mode = "privacy",
                        settings = settings,
                        onSaveAppLock = { _, _ -> },
                        onSaveSos = { _, _, _ -> },
                    )
                }
                composable(MayaRoutes.ABOUT) {
                    SettingsSafetyScreen(
                        mode = "about",
                        settings = settings,
                        onSaveAppLock = { _, _ -> },
                        onSaveSos = { _, _, _ -> },
                    )
                }
            }
        }
    }
}
