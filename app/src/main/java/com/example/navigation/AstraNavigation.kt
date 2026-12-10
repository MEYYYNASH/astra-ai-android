package com.example.navigation

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.example.core.design.AmbientGlowBackground
import com.example.core.design.DynamicGlassNav
import com.example.core.design.GlassNavItem
import com.example.core.design.StatusIsland
import com.example.feature.AstraViewModel
import com.example.feature.assistant.AssistantScreen
import com.example.feature.history.HistoryScreen
import com.example.feature.home.HomeScreen
import com.example.feature.quiz.LocalTestQuizScreen
import com.example.feature.settings.SettingsScreen
import com.example.ui.theme.LocalAstraGlass
import kotlinx.serialization.Serializable

@Serializable data object HomeRoute
@Serializable data object AssistantRoute
@Serializable data object HistoryRoute
@Serializable data object SettingsRoute
@Serializable data object TestQuizRoute

private const val TAB_HOME = "home"
private const val TAB_SOLVE = "solve"
private const val TAB_SETTINGS = "settings"

private val dynamicNavItems = listOf(
    GlassNavItem(
        id = TAB_HOME,
        label = "Home",
        selectedIcon = Icons.Filled.Home,
        unselectedIcon = Icons.Outlined.Home,
        testTag = "nav_home"
    ),
    GlassNavItem(
        id = TAB_SOLVE,
        label = "Solve",
        selectedIcon = Icons.Filled.AutoAwesome,
        unselectedIcon = Icons.Outlined.AutoAwesome,
        testTag = "nav_assistant"
    ),
    GlassNavItem(
        id = TAB_SETTINGS,
        label = "Settings",
        selectedIcon = Icons.Filled.Settings,
        unselectedIcon = Icons.Outlined.Settings,
        testTag = "nav_settings"
    )
)

@Composable
fun AstraAppShell(
    viewModel: AstraViewModel,
    modifier: Modifier = Modifier
) {
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentDestination = backStackEntry?.destination
    val glass = LocalAstraGlass.current

    val preferences by viewModel.preferences.collectAsStateWithLifecycle()
    val assistantState by viewModel.assistantState.collectAsStateWithLifecycle()
    val configuredProviderIds by viewModel.configuredProviderIds.collectAsStateWithLifecycle()
    val discoveredModels by viewModel.discoveredModels.collectAsStateWithLifecycle()
    val providerStats by viewModel.providerStats.collectAsStateWithLifecycle()
    val totalQuestions by viewModel.totalQuestionsCount.collectAsStateWithLifecycle()
    val recentQuestions by viewModel.recentQuestions.collectAsStateWithLifecycle()
    val filteredHistory by viewModel.filteredHistory.collectAsStateWithLifecycle()
    val searchQuery by viewModel.searchQuery.collectAsStateWithLifecycle()
    val selectedTypeFilter by viewModel.selectedTypeFilter.collectAsStateWithLifecycle()
    val permissions by viewModel.permissions.collectAsStateWithLifecycle()
    val settingsFeedback by viewModel.settingsFeedback.collectAsStateWithLifecycle()
    val updateState by viewModel.updateState.collectAsStateWithLifecycle()

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                viewModel.refreshPermissions()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    fun navigateTopLevel(route: Any) {
        navController.navigate(route) {
            popUpTo(navController.graph.findStartDestination().id) {
                saveState = true
            }
            launchSingleTop = true
            restoreState = true
        }
    }

    val activeTabId = when {
        currentDestination?.hasRoute<AssistantRoute>() == true -> TAB_SOLVE
        currentDestination?.hasRoute<SettingsRoute>() == true -> TAB_SETTINGS
        else -> TAB_HOME
    }

    val showBottomNav = currentDestination?.hasRoute<TestQuizRoute>() != true &&
        currentDestination?.hasRoute<HistoryRoute>() != true

    // Shrink floating nav pill to icons on scroll down, restore on scroll up
    var navCompact by remember { mutableStateOf(false) }
    LaunchedEffect(activeTabId) {
        navCompact = false
    }
    val navScrollConnection = remember {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (available.y < -12f) {
                    navCompact = true
                } else if (available.y > 12f) {
                    navCompact = false
                }
                return Offset.Zero
            }
        }
    }

    val totalCalls = providerStats.sumOf { it.requestCount } + assistantState.totalRequestsThisSession
    val totalTokens = providerStats.sumOf { it.totalTokens } + assistantState.totalTokensThisSession.toLong()

    val statusTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

    AmbientGlowBackground(modifier = modifier) {
        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val useNavRail = maxWidth >= 600.dp

            val screenPadding = PaddingValues(
                start = 18.dp,
                end = 18.dp,
                top = statusTop + 76.dp,
                bottom = if (showBottomNav && !useNavRail) navBottom + 104.dp else navBottom + 24.dp
            )

            Row(modifier = Modifier.fillMaxSize()) {
                if (useNavRail) {
                    NavigationRail(
                        containerColor = glass.navFill,
                        modifier = Modifier
                            .fillMaxHeight()
                            .statusBarsPadding()
                            .navigationBarsPadding()
                    ) {
                        dynamicNavItems.forEach { item ->
                            val selected = item.id == activeTabId
                            NavigationRailItem(
                                selected = selected,
                                onClick = {
                                    when (item.id) {
                                        TAB_HOME -> navigateTopLevel(HomeRoute)
                                        TAB_SOLVE -> navigateTopLevel(AssistantRoute)
                                        TAB_SETTINGS -> navigateTopLevel(SettingsRoute)
                                    }
                                },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) item.selectedIcon else item.unselectedIcon,
                                        contentDescription = item.label
                                    )
                                },
                                label = { Text(item.label) },
                                modifier = Modifier.testTag(item.testTag)
                            )
                        }
                    }
                }

                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .nestedScroll(navScrollConnection),
                    contentAlignment = Alignment.TopCenter
                ) {
                    NavHost(
                        navController = navController,
                        startDestination = HomeRoute,
                        modifier = Modifier
                            .fillMaxSize()
                            .widthIn(max = 680.dp)
                    ) {
                        composable<HomeRoute> {
                            HomeScreen(
                                assistantState = assistantState,
                                preferences = preferences,
                                permissions = permissions,
                                recentQuestions = recentQuestions,
                                onCreateCaptureIntent = { viewModel.createScreenCaptureIntent() },
                                onCaptureApproved = { viewModel.onCaptureSessionApproved() },
                                onScanNowAndOpenSolve = {
                                    viewModel.scanActiveScreen()
                                    navigateTopLevel(AssistantRoute)
                                },
                                onImportScreenshotAndOpenSolve = { uri ->
                                    viewModel.analyzeScreenshotUri(uri)
                                    navigateTopLevel(AssistantRoute)
                                },
                                onStartOverlay = { viewModel.startFloatingOverlay() },
                                onStopOverlay = { viewModel.stopFloatingOverlay() },
                                onOpenRecordInSolve = { record ->
                                    viewModel.openHistoryRecordInSolve(record)
                                    navigateTopLevel(AssistantRoute)
                                },
                                onOpenSettings = { navigateTopLevel(SettingsRoute) },
                                onOpenHistory = { navController.navigate(HistoryRoute) },
                                onOpenTestQuiz = { navController.navigate(TestQuizRoute) },
                                onRefreshPermissions = { viewModel.refreshPermissions() },
                                contentPadding = screenPadding
                            )
                        }

                        composable<AssistantRoute> {
                            AssistantScreen(
                                state = assistantState,
                                preferences = preferences,
                                permissions = permissions,
                                totalSolvedCount = totalQuestions,
                                onCreateCaptureIntent = { viewModel.createScreenCaptureIntent() },
                                onCaptureApproved = { viewModel.onCaptureSessionApproved() },
                                onStopCapture = { viewModel.stopCapture() },
                                onTogglePause = { viewModel.togglePauseCapture() },
                                onScanNow = { viewModel.scanActiveScreen(forceRescan = false) },
                                onForceRescan = { viewModel.scanActiveScreen(forceRescan = true) },
                                onImportScreenshot = { viewModel.analyzeScreenshotUri(it) },
                                onOpenScanZoneEditor = { viewModel.openScanZoneEditor() },
                                onToggleScanZone = { viewModel.setScanZoneEnabled(it) },
                                onResetScanZone = { viewModel.resetScanZone() },
                                onSelectScanZoom = { viewModel.setScanZoomFactor(it) },
                                onTriggerAutoSelect = { viewModel.triggerAutoSelection() },
                                onRetry = { viewModel.retryCurrentQuestion() },
                                onCancelRequest = { viewModel.cancelActiveRequest() },
                                onOpenSettings = { navigateTopLevel(SettingsRoute) },
                                onOpenTestQuiz = { navController.navigate(TestQuizRoute) },
                                onRefreshPermissions = { viewModel.refreshPermissions() },
                                contentPadding = screenPadding
                            )
                        }

                        composable<HistoryRoute> {
                            HistoryScreen(
                                records = filteredHistory,
                                searchQuery = searchQuery,
                                selectedFilter = selectedTypeFilter,
                                onBack = { navController.popBackStack() },
                                onOpenRecord = { record ->
                                    viewModel.openHistoryRecordInSolve(record)
                                    navigateTopLevel(AssistantRoute)
                                },
                                onSearchQueryChange = { viewModel.updateSearchQuery(it) },
                                onFilterChange = { viewModel.updateTypeFilter(it) },
                                onDeleteRecord = { viewModel.deleteHistoryRecord(it) },
                                onClearAll = { viewModel.clearAllHistory() },
                                contentPadding = screenPadding
                            )
                        }

                        composable<SettingsRoute> {
                            SettingsScreen(
                                preferences = preferences,
                                configuredProviderIds = configuredProviderIds,
                                discoveredModels = discoveredModels,
                                feedback = settingsFeedback,
                                updateState = updateState,
                                maskedKeyHintProvider = { viewModel.getMaskedKeyHint(it) },
                                canInstallPackages = { viewModel.canRequestPackageInstalls() },
                                createInstallUnknownAppsIntent = { viewModel.createInstallUnknownAppsIntent() },
                                onSelectProvider = { viewModel.selectProvider(it) },
                                onSaveApiKey = { p, k -> viewModel.saveApiKeyAndDiscoverModels(p, k) },
                                onDeleteApiKey = { viewModel.deleteApiKey(it) },
                                onFetchModels = { viewModel.fetchModelsForActiveProvider() },
                                onTestConnection = { viewModel.testActiveProviderConnection() },
                                onSelectModel = { p, m -> viewModel.selectModel(p, m) },
                                onCustomBaseUrlChange = { viewModel.setCustomBaseUrl(it) },
                                onHighThinkingChange = { viewModel.setHighThinkingEnabled(it) },
                                onIncludeImageChange = { viewModel.setIncludeImageInput(it) },
                                onLanguageChange = { viewModel.setDefaultLanguage(it) },
                                onThemeChange = { viewModel.setTheme(it) },
                                onSelectionModeChange = { viewModel.setSelectionMode(it) },
                                onHapticFeedbackChange = { viewModel.setHapticFeedbackEnabled(it) },
                                onSoundEffectsChange = { viewModel.setSoundEffectsEnabled(it) },
                                onRedactSensitiveChange = { viewModel.setRedactSensitiveData(it) },
                                onGithubRepoChange = { viewModel.setGithubOwnerRepo(it) },
                                onCheckUpdates = { repo -> viewModel.checkForUpdates(repo) },
                                onDownloadUpdate = { viewModel.downloadReleaseApk(it) },
                                onInstallApk = { path -> viewModel.installDownloadedApk(path) },
                                onOpenReleasePage = { viewModel.openReleasePage(it) },
                                onClearAllData = { viewModel.clearAllApplicationData() },
                                contentPadding = screenPadding
                            )
                        }

                        composable<TestQuizRoute> {
                            LocalTestQuizScreen(
                                onBack = { navController.popBackStack() },
                                onAnalyzeInAssistant = { question ->
                                    viewModel.solveDetectedQuestion(question)
                                    navigateTopLevel(AssistantRoute)
                                },
                                contentPadding = screenPadding
                            )
                        }
                    }

                    // Top-center Status Island (the ONLY place for app status)
                    StatusIsland(
                        assistantState = assistantState,
                        updateState = updateState,
                        totalCalls = totalCalls,
                        totalTokens = totalTokens,
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .statusBarsPadding()
                            .padding(top = 10.dp, start = 18.dp, end = 18.dp)
                    )

                    // Bottom-center Dynamic Floating Glass Nav (3 tabs: Home, Solve, Settings)
                    if (showBottomNav && !useNavRail) {
                        DynamicGlassNav(
                            items = dynamicNavItems,
                            selectedId = activeTabId,
                            compact = navCompact,
                            onSelect = { item ->
                                when (item.id) {
                                    TAB_HOME -> navigateTopLevel(HomeRoute)
                                    TAB_SOLVE -> navigateTopLevel(AssistantRoute)
                                    TAB_SETTINGS -> navigateTopLevel(SettingsRoute)
                                }
                            },
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .navigationBarsPadding()
                                .padding(bottom = 14.dp)
                        )
                    }
                }
            }
        }
    }
}
