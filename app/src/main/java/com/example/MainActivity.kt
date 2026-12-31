package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.LocalFireDepartment
import androidx.compose.material.icons.filled.MenuBook
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.LocalFireDepartment
import androidx.compose.material.icons.outlined.MenuBook
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.delay
import com.example.modbus.OperationFeedback
import com.example.ui.components.StatusHeaderBar
import com.example.ui.screens.BatchHistoryScreen
import com.example.ui.screens.ConnectionScreen
import com.example.ui.screens.DashboardScreen
import com.example.ui.screens.RecipeScreen
import com.example.ui.theme.CarbonVoid
import com.example.ui.theme.RoastLinkTheme
import com.example.ui.theme.SteelSurface
import com.example.ui.theme.TextMuted
import com.example.ui.theme.ThermalAmber
import com.example.viewmodel.RoasterViewModel

enum class AppDestination(
    val label: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val testTag: String
) {
    DASHBOARD("即時監控", Icons.Filled.LocalFireDepartment, Icons.Outlined.LocalFireDepartment, "nav_dashboard"),
    RECIPES("曲線配方", Icons.Filled.MenuBook, Icons.Outlined.MenuBook, "nav_recipes"),
    HISTORY("烘焙紀錄", Icons.Filled.History, Icons.Outlined.History, "nav_history"),
    CONNECTION("連線設定", Icons.Filled.Settings, Icons.Outlined.Settings, "nav_connection")
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        )
        setContent {
            RoastLinkTheme {
                RoastLinkApp()
            }
        }
    }
}

@Composable
fun RoastLinkApp(
    viewModel: RoasterViewModel = viewModel()
) {
    var currentDestination by rememberSaveable { mutableStateOf(AppDestination.DASHBOARD) }
    var headerFeedback by remember { mutableStateOf<OperationFeedback?>(null) }

    val connectionConfig by viewModel.connectionConfig.collectAsStateWithLifecycle()
    val connectionState by viewModel.connectionState.collectAsStateWithLifecycle()
    val isSimEnabled by viewModel.isSimulationEnabled.collectAsStateWithLifecycle()
    val isWebServerEnabled by viewModel.isWebServerEnabled.collectAsStateWithLifecycle()
    val webServerUrl by viewModel.webServerUrl.collectAsStateWithLifecycle()
    val telemetry by viewModel.telemetry.collectAsStateWithLifecycle()
    val manualHistory by viewModel.manualHistory.collectAsStateWithLifecycle()
    val autoHistory by viewModel.autoHistory.collectAsStateWithLifecycle()
    val manualRoastEvents by viewModel.manualRoastEvents.collectAsStateWithLifecycle()
    val autoRoastEvents by viewModel.autoRoastEvents.collectAsStateWithLifecycle()
    val batchHistory by viewModel.batchHistory.collectAsStateWithLifecycle()
    val diagnostics by viewModel.diagnostics.collectAsStateWithLifecycle()
    val manualSvDraft by viewModel.manualSvDraft.collectAsStateWithLifecycle()
    val manualAirDraft by viewModel.manualAirDraft.collectAsStateWithLifecycle()
    val activePulseLabel by viewModel.activePulseLabel.collectAsStateWithLifecycle()
    val feedback by viewModel.feedback.collectAsStateWithLifecycle()
    val recipes by viewModel.recipes.collectAsStateWithLifecycle()
    val editingRecipe by viewModel.editingRecipe.collectAsStateWithLifecycle()
    val isSyncingRecipe by viewModel.isSyncingRecipe.collectAsStateWithLifecycle()
    val activeControlMode by viewModel.activeControlMode.collectAsStateWithLifecycle()
    val lockedRunMode by viewModel.lockedRunMode.collectAsStateWithLifecycle()

    val history = if (activeControlMode == com.example.modbus.ControlMode.MANUAL) manualHistory else autoHistory
    val roastEvents = if (activeControlMode == com.example.modbus.ControlMode.MANUAL) manualRoastEvents else autoRoastEvents

    val dtrPercent = remember(roastEvents, activeControlMode, telemetry.totalSeconds) {
        viewModel.computeCurrentDtrPercent(activeControlMode)
    }

    LaunchedEffect(feedback) {
        feedback?.let { fb ->
            headerFeedback = fb
            viewModel.clearFeedback()
        }
    }

    LaunchedEffect(headerFeedback) {
        if (headerFeedback != null) {
            delay(2600L)
            headerFeedback = null
        }
    }

    if (currentDestination != AppDestination.DASHBOARD) {
        BackHandler { currentDestination = AppDestination.DASHBOARD }
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(CarbonVoid)
    ) {
        val useNavRail = maxWidth >= 600.dp

        Scaffold(
            modifier = Modifier.fillMaxSize(),
            containerColor = CarbonVoid,
            contentWindowInsets = WindowInsets.safeDrawing,
            bottomBar = {
                if (!useNavRail) {
                    NavigationBar(
                        containerColor = SteelSurface,
                        windowInsets = WindowInsets.navigationBars,
                        tonalElevation = 0.dp
                    ) {
                        AppDestination.entries.forEach { dest ->
                            val selected = currentDestination == dest
                            NavigationBarItem(
                                selected = selected,
                                onClick = { currentDestination = dest },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) dest.selectedIcon else dest.unselectedIcon,
                                        contentDescription = dest.label
                                    )
                                },
                                label = {
                                    Text(dest.label, fontSize = 11.sp, maxLines = 1)
                                },
                                colors = NavigationBarItemDefaults.colors(
                                    selectedIconColor = CarbonVoid,
                                    selectedTextColor = ThermalAmber,
                                    indicatorColor = ThermalAmber,
                                    unselectedIconColor = TextMuted,
                                    unselectedTextColor = TextMuted
                                ),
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
                if (useNavRail) {
                    NavigationRail(
                        containerColor = SteelSurface,
                        modifier = Modifier
                            .fillMaxHeight()
                            .windowInsetsPadding(WindowInsets(0.dp)),
                        content = {
                            AppDestination.entries.forEach { dest ->
                                val selected = currentDestination == dest
                                NavigationRailItem(
                                    selected = selected,
                                    onClick = { currentDestination = dest },
                                    icon = {
                                        Icon(
                                            imageVector = if (selected) dest.selectedIcon else dest.unselectedIcon,
                                            contentDescription = dest.label
                                        )
                                    },
                                    label = {
                                        Text(dest.label, fontSize = 10.sp, maxLines = 1)
                                    },
                                    colors = NavigationRailItemDefaults.colors(
                                        selectedIconColor = CarbonVoid,
                                        selectedTextColor = ThermalAmber,
                                        indicatorColor = ThermalAmber,
                                        unselectedIconColor = TextMuted,
                                        unselectedTextColor = TextMuted
                                    ),
                                    modifier = Modifier.testTag(dest.testTag)
                                )
                            }
                        }
                    )
                }

                Column(modifier = Modifier.weight(1f).fillMaxHeight()) {
                    StatusHeaderBar(
                        connectionState = connectionState,
                        activePulseLabel = activePulseLabel,
                        feedback = headerFeedback,
                        onQuickAction = { currentDestination = AppDestination.CONNECTION }
                    )

                    Box(modifier = Modifier.weight(1f)) {
                        when (currentDestination) {
                            AppDestination.DASHBOARD -> DashboardScreen(
                                connectionState = connectionState,
                                config = connectionConfig,
                                telemetry = telemetry,
                                history = history,
                                roastEvents = roastEvents,
                                dtrPercent = dtrPercent,
                                activeRecipe = editingRecipe,
                                manualSvDraft = manualSvDraft,
                                manualAirDraft = manualAirDraft,
                                onSendCommand = viewModel::sendCommand,
                                onRecordEvent = viewModel::recordRoastEvent,
                                onClearEvents = viewModel::clearRoastEvents,
                                onSaveBatch = viewModel::saveCurrentBatch,
                                onManualSvDraftChange = viewModel::updateManualSvDraft,
                                onWriteManualSv = viewModel::writeManualSv,
                                onManualAirDraftChange = viewModel::updateManualAirDraft,
                                onWriteManualAir = viewModel::writeManualAir,
                                onClearHistory = viewModel::clearChartHistory,
                                onNavigateToConnection = { currentDestination = AppDestination.CONNECTION },
                                onNavigateToRecipes = { currentDestination = AppDestination.RECIPES },
                                activeControlMode = activeControlMode,
                                lockedRunMode = lockedRunMode,
                                onSelectControlMode = viewModel::selectControlMode
                            )
                            AppDestination.RECIPES -> RecipeScreen(
                                connectionState = connectionState,
                                recipes = recipes,
                                editingRecipe = editingRecipe,
                                isSyncing = isSyncingRecipe,
                                isRoasting = telemetry.isRoasting,
                                dropAirPercent = connectionConfig.dropAirPercent,
                                dropAirReadback = telemetry.dropAirReadback,
                                onSelectRecipe = viewModel::selectRecipe,
                                onCreateNewRecipe = viewModel::createNewRecipe,
                                onUpdateMeta = viewModel::updateEditingRecipeMeta,
                                onUpdateStep = viewModel::updateEditingStep,
                                onSaveRecipe = viewModel::saveEditingRecipe,
                                onDeleteRecipe = viewModel::deleteRecipe,
                                onSyncToPlc = viewModel::syncRecipeToPlc,
                                onReadFromPlc = viewModel::readRecipeFromPlc,
                                onWriteDropAir = viewModel::writeDropAirPercent
                            )
                            AppDestination.HISTORY -> BatchHistoryScreen(
                                connectionState = connectionState,
                                diagnostics = diagnostics,
                                batches = batchHistory,
                                onDeleteBatch = viewModel::deleteBatch
                            )
                            AppDestination.CONNECTION -> ConnectionScreen(
                                config = connectionConfig,
                                connectionState = connectionState,
                                isSimulationEnabled = isSimEnabled,
                                isWebServerEnabled = isWebServerEnabled,
                                webServerUrl = webServerUrl,
                                onSaveConfig = viewModel::saveConfigExplicit,
                                onConnect = viewModel::connect,
                                onDisconnect = viewModel::disconnect,
                                onToggleSimulation = viewModel::setSimulationMode,
                                onToggleSimulatedFault = viewModel::toggleSimulatedVfdFault,
                                onToggleWebServer = viewModel::setWebServerEnabled
                            )
                        }
                    }
                }
            }
        }
    }
}
