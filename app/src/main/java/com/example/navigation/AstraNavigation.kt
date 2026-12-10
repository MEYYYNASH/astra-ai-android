package com.example.navigation

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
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
import com.example.feature.AstraViewModel
import com.example.feature.assistant.AssistantScreen
import com.example.feature.history.HistoryScreen
import com.example.feature.home.HomeScreen
import com.example.feature.quiz.LocalTestQuizScreen
import com.example.feature.settings.SettingsScreen
import kotlinx.serialization.Serializable

@Serializable data object HomeRoute
@Serializable data object AssistantRoute
@Serializable data object HistoryRoute
@Serializable data object SettingsRoute
@Serializable data object TestQuizRoute

private data class TopLevelDestination(
    val route: Any,
    val label: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val testTag: String
)

private val topLevelDestinations = listOf(
    TopLevelDestination(HomeRoute, "Home", Icons.Filled.Home, Icons.Outlined.Home, "nav_home"),
    TopLevelDestination(AssistantRoute, "Assistant", Icons.Filled.AutoAwesome, Icons.Outlined.AutoAwesome, "nav_assistant"),
    TopLevelDestination(HistoryRoute, "History", Icons.Filled.History, Icons.Outlined.History, "nav_history"),
    TopLevelDestination(SettingsRoute, "Settings", Icons.Filled.Settings, Icons.Outlined.Settings, "nav_settings")
)

@Composable
fun AstraAppShell(
    viewModel: AstraViewModel,
    modifier: Modifier = Modifier
) {
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentDestination = backStackEntry?.destination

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

    val showNavChrome = currentDestination?.hasRoute<TestQuizRoute>() != true

    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val useNavRail = maxWidth >= 600.dp

        Scaffold(
            contentWindowInsets = WindowInsets.safeDrawing,
            containerColor = MaterialTheme.colorScheme.background,
            bottomBar = {
                if (showNavChrome && !useNavRail) {
                    NavigationBar(containerColor = MaterialTheme.colorScheme.surface) {
                        topLevelDestinations.forEach { dest ->
                            val selected = currentDestination?.hasRoute(dest.route::class) == true
                            NavigationBarItem(
                                selected = selected,
                                onClick = { navigateTopLevel(dest.route) },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) dest.selectedIcon else dest.unselectedIcon,
                                        contentDescription = dest.label
                                    )
                                },
                                label = { Text(dest.label) },
                                modifier = Modifier.testTag(dest.testTag)
                            )
                        }
                    }
                }
            }
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                if (showNavChrome && useNavRail) {
                    NavigationRail(
                        containerColor = MaterialTheme.colorScheme.surface,
                        modifier = Modifier.fillMaxHeight()
                    ) {
                        topLevelDestinations.forEach { dest ->
                            val selected = currentDestination?.hasRoute(dest.route::class) == true
                            NavigationRailItem(
                                selected = selected,
                                onClick = { navigateTopLevel(dest.route) },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) dest.selectedIcon else dest.unselectedIcon,
                                        contentDescription = dest.label
                                    )
                                },
                                label = { Text(dest.label) },
                                modifier = Modifier.testTag(dest.testTag)
                            )
                        }
                    }
                }

                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.TopCenter
                ) {
                    NavHost(
                        navController = navController,
                        startDestination = HomeRoute,
                        modifier = Modifier
                            .fillMaxSize()
                            .widthIn(max = 760.dp)
                    ) {
                        composable<HomeRoute> {
                            HomeScreen(
                                assistantState = assistantState,
                                preferences = preferences,
                                totalQuestions = totalQuestions,
                                recentQuestions = recentQuestions,
                                providerStats = providerStats,
                                onStartAssistant = { navigateTopLevel(AssistantRoute) },
                                onOpenSettings = { navigateTopLevel(SettingsRoute) },
                                onOpenHistory = { navigateTopLevel(HistoryRoute) },
                                onOpenTestQuiz = { navController.navigate(TestQuizRoute) }
                            )
                        }

                        composable<AssistantRoute> {
                            AssistantScreen(
                                state = assistantState,
                                preferences = preferences,
                                permissions = permissions,
                                onCreateCaptureIntent = { viewModel.createScreenCaptureIntent() },
                                onCaptureApproved = { viewModel.onCaptureSessionApproved() },
                                onStopCapture = { viewModel.stopCapture() },
                                onTogglePause = { viewModel.togglePauseCapture() },
                                onScanNow = { viewModel.scanActiveScreen() },
                                onImportScreenshot = { viewModel.analyzeScreenshotUri(it) },
                                onSelectMode = { viewModel.setSelectionMode(it) },
                                onStartOverlay = { viewModel.startFloatingOverlay() },
                                onOpenScanZoneEditor = { viewModel.openScanZoneEditor() },
                                onStopOverlay = { viewModel.stopFloatingOverlay() },
                                onToggleScanZone = { viewModel.setScanZoneEnabled(it) },
                                onResetScanZone = { viewModel.resetScanZone() },
                                onSelectScanZoom = { viewModel.setScanZoomFactor(it) },
                                onConfirmManual = { viewModel.confirmManualSelection() },
                                onTriggerAutoSelect = { viewModel.triggerAutoSelection() },
                                onRetry = { viewModel.retryCurrentQuestion() },
                                onCancelRequest = { viewModel.cancelActiveRequest() },
                                onOpenSettings = { navigateTopLevel(SettingsRoute) },
                                onRefreshPermissions = { viewModel.refreshPermissions() }
                            )
                        }

                        composable<HistoryRoute> {
                            HistoryScreen(
                                records = filteredHistory,
                                searchQuery = searchQuery,
                                selectedFilter = selectedTypeFilter,
                                onSearchQueryChange = { viewModel.updateSearchQuery(it) },
                                onFilterChange = { viewModel.updateTypeFilter(it) },
                                onDeleteRecord = { viewModel.deleteHistoryRecord(it) },
                                onClearAll = { viewModel.clearAllHistory() }
                            )
                        }

                        composable<SettingsRoute> {
                            SettingsScreen(
                                preferences = preferences,
                                configuredProviderIds = configuredProviderIds,
                                discoveredModels = discoveredModels,
                                permissions = permissions,
                                feedback = settingsFeedback,
                                updateState = updateState,
                                maskedKeyHintProvider = { viewModel.getMaskedKeyHint(it) },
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
                                onRedactSensitiveChange = { viewModel.setRedactSensitiveData(it) },
                                onSaveImageHistoryChange = { viewModel.setSaveImageHistory(it) },
                                onGithubRepoChange = { viewModel.setGithubOwnerRepo(it) },
                                onCheckUpdates = { repo -> viewModel.checkForUpdates(repo) },
                                onDownloadUpdate = { viewModel.downloadReleaseApk(it) },
                                onOpenReleasePage = { viewModel.openReleasePage(it) },
                                onClearAllData = { viewModel.clearAllApplicationData() }
                            )
                        }

                        composable<TestQuizRoute> {
                            LocalTestQuizScreen(
                                onBack = { navController.popBackStack() },
                                onAnalyzeInAssistant = { question ->
                                    viewModel.solveDetectedQuestion(question)
                                    navigateTopLevel(AssistantRoute)
                                }
                            )
                        }
                    }
                }
            }
        }
    }
}
