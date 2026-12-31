package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Air
import androidx.compose.material.icons.filled.AutoMode
import androidx.compose.material.icons.filled.BookmarkAdd
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.MenuBook
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Thermostat
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.outlined.LockOpen
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.modbus.ConnectionConfig
import com.example.modbus.ConnectionState
import com.example.modbus.ControlMode
import com.example.modbus.ModbusRegisterMap
import com.example.modbus.RecipeCurveMath
import com.example.modbus.RoastEvent
import com.example.modbus.RoastEventType
import com.example.modbus.RoastRecipe
import com.example.modbus.RoasterCommand
import com.example.modbus.RoasterTelemetry
import com.example.modbus.TelemetrySample
import com.example.ui.components.AlertBanner
import com.example.ui.components.EventDropColor
import com.example.ui.components.EventFirstCrackColor
import com.example.ui.components.EventYellowingColor
import com.example.ui.components.IndustrialCard
import com.example.ui.components.LedFlagIndicator
import com.example.ui.components.RecipeProfileChart
import com.example.ui.components.RoastCurveChart
import com.example.ui.components.formatDuration
import com.example.ui.theme.AirflowCyan
import com.example.ui.theme.AirflowCyanDark
import com.example.ui.theme.CarbonVoid
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.SignalGreen
import com.example.ui.theme.SignalRed
import com.example.ui.theme.SignalYellow
import com.example.ui.theme.SteelBorder
import com.example.ui.theme.SteelBorderSubtle
import com.example.ui.theme.SteelElevated
import com.example.ui.theme.SteelHigh
import com.example.ui.theme.SteelSurface
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.ThermalAmber
import com.example.ui.theme.ThermalAmberDark
import kotlin.math.roundToInt

@Composable
fun DashboardScreen(
    connectionState: ConnectionState,
    config: ConnectionConfig,
    telemetry: RoasterTelemetry,
    history: List<TelemetrySample>,
    roastEvents: Map<RoastEventType, RoastEvent>,
    dtrPercent: Double?,
    activeRecipe: RoastRecipe,
    manualSvDraft: Int,
    manualAirDraft: Int,
    onSendCommand: (RoasterCommand) -> Unit,
    onRecordEvent: (RoastEventType) -> Unit,
    onClearEvents: () -> Unit,
    onSaveBatch: (String) -> Unit,
    onManualSvDraftChange: (Int) -> Unit,
    onWriteManualSv: (Int) -> Unit,
    onManualAirDraftChange: (Int) -> Unit,
    onWriteManualAir: (Int) -> Unit,
    onClearHistory: () -> Unit,
    onNavigateToConnection: () -> Unit,
    onNavigateToRecipes: () -> Unit,
    activeControlMode: ControlMode,
    lockedRunMode: ControlMode?,
    onSelectControlMode: (ControlMode) -> Unit,
    modifier: Modifier = Modifier
) {
    val haptic = LocalHapticFeedback.current
    var pendingConfirmCommand by remember { mutableStateOf<RoasterCommand?>(null) }
    var showSaveBatchDialog by remember { mutableStateOf(false) }

    val handleCommand: (RoasterCommand) -> Unit = { cmd ->
        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
        if (cmd.requiresConfirmation) {
            pendingConfirmCommand = cmd
        } else {
            onSendCommand(cmd)
        }
    }

    pendingConfirmCommand?.let { cmd ->
        AlertDialog(
            onDismissRequest = { pendingConfirmCommand = null },
            containerColor = SteelElevated,
            titleContentColor = TextPrimary,
            textContentColor = TextSecondary,
            title = {
                Text("確認執行「${cmd.label}」？", style = MaterialTheme.typography.titleLarge)
            },
            text = {
                Text(
                    "確認後烘豆機將立即執行「${cmd.label}」操作，請留意現場安全。",
                    style = MaterialTheme.typography.bodyMedium
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        pendingConfirmCommand = null
                        onSendCommand(cmd)
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (cmd.isDestructive) SignalRed else ThermalAmber,
                        contentColor = if (cmd.isDestructive) TextPrimary else CarbonVoid
                    ),
                    modifier = Modifier.testTag("confirm_command_dialog_button")
                ) {
                    Text("確認執行")
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingConfirmCommand = null }) {
                    Text("取消", color = TextSecondary)
                }
            }
        )
    }

    if (showSaveBatchDialog) {
        var batchName by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showSaveBatchDialog = false },
            containerColor = SteelElevated,
            title = { Text("儲存本次烘焙紀錄", color = TextPrimary) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = if (activeControlMode == ControlMode.MANUAL) {
                            "將本次手動模式曲線與轉黃、一爆、下豆時間點儲存至「烘焙紀錄」（不記錄配方）。"
                        } else {
                            "將本次曲線與轉黃、一爆、下豆時間點儲存至「烘焙紀錄」。"
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = TextSecondary
                    )
                    OutlinedTextField(
                        value = batchName,
                        onValueChange = { batchName = it },
                        label = { Text("批次 / 豆種名稱") },
                        placeholder = { Text("例：衣索比亞 日曬 #01") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("batch_name_input")
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        onSaveBatch(batchName.ifBlank { "烘焙批次" })
                        showSaveBatchDialog = false
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = SignalGreen, contentColor = CarbonVoid),
                    modifier = Modifier.testTag("confirm_save_batch_button")
                ) {
                    Text("儲存紀錄", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showSaveBatchDialog = false }) {
                    Text("取消", color = TextSecondary)
                }
            }
        )
    }

    val isConnected = connectionState is ConnectionState.Connected

    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val isWide = maxWidth >= 600.dp

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 10.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            // Compact Safety Banner (only visible when active)
            if (telemetry.isVfdFault) {
                AlertBanner(
                    message = "警告：變頻器異常，請立即停機檢查設備！",
                    isCritical = true
                )
            }

            if (isWide) {
                // =========================================================================
                // LANDSCAPE COCKPIT: Curve pinned full-height on LEFT, Controls on RIGHT
                // Zero scrolling needed to see curve while adjusting SV/AIR or marking!
                // =========================================================================
                Row(
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    // LEFT PANE: Pinned Telemetry Strip + Full-Height Live Curve + Milestone Bar
                    Column(
                        modifier = Modifier.weight(1.18f).fillMaxHeight(),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        CompactTelemetryStrip(
                            telemetry = telemetry,
                            dtrPercent = dtrPercent,
                            mode = activeControlMode
                        )
                        RoastCurveChart(
                            samples = history,
                            events = roastEvents,
                            fillChartHeight = true,
                            recipeSteps = if (activeControlMode == ControlMode.AUTO) activeRecipe.steps else null,
                            modifier = Modifier.weight(1f).fillMaxWidth()
                        )
                        CompactMilestoneBar(
                            events = roastEvents,
                            canMark = telemetry.hasData,
                            canSave = telemetry.hasData || history.isNotEmpty() || roastEvents.isNotEmpty(),
                            onRecordEvent = { type ->
                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                onRecordEvent(type)
                            },
                            onSaveBatch = { showSaveBatchDialog = true },
                            onReset = {
                                onClearEvents()
                                onClearHistory()
                            }
                        )
                    }

                    // RIGHT PANE: Strictly separated Manual Mode vs Auto Mode cockpit
                    Column(
                        modifier = Modifier
                            .weight(0.82f)
                            .fillMaxHeight()
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        ControlModeSwitcher(
                            selectedMode = activeControlMode,
                            lockedRunMode = lockedRunMode,
                            onSelectMode = onSelectControlMode
                        )
                        if (!isConnected) {
                            ConnectPromptPill(onNavigateToConnection)
                        }
                        when (activeControlMode) {
                            ControlMode.MANUAL -> ManualControlPane(
                                telemetry = telemetry,
                                isConnected = isConnected,
                                startLocked = lockedRunMode != null,
                                lockedByOther = lockedRunMode == ControlMode.AUTO,
                                svDraft = manualSvDraft,
                                airDraft = manualAirDraft,
                                onSvDraftChange = onManualSvDraftChange,
                                onWriteSv = onWriteManualSv,
                                onAirDraftChange = onManualAirDraftChange,
                                onWriteAir = onWriteManualAir,
                                onCommand = handleCommand
                            )
                            ControlMode.AUTO -> AutoControlPane(
                                telemetry = telemetry,
                                isConnected = isConnected,
                                startLocked = lockedRunMode != null,
                                lockedByOther = lockedRunMode == ControlMode.MANUAL,
                                activeRecipe = activeRecipe,
                                onCommand = handleCommand,
                                onNavigateToRecipes = onNavigateToRecipes
                            )
                        }
                        Spacer(Modifier.height(4.dp))
                    }
                }
            } else {
                // =========================================================================
                // PORTRAIT COCKPIT: Top Curve + Readouts + Milestones ALWAYS PINNED!
                // Bottom area switches between 手動調整 (default) & 設備操作 so SV/AIR
                // sliders are ALWAYS visible simultaneously with the live curve!
                // =========================================================================
                CompactTelemetryStrip(
                    telemetry = telemetry,
                    dtrPercent = dtrPercent,
                    mode = activeControlMode
                )

                RoastCurveChart(
                    samples = history,
                    events = roastEvents,
                    chartHeightDp = 178,
                    recipeSteps = if (activeControlMode == ControlMode.AUTO) activeRecipe.steps else null
                )

                CompactMilestoneBar(
                    events = roastEvents,
                    canMark = telemetry.hasData,
                    canSave = telemetry.hasData || history.isNotEmpty() || roastEvents.isNotEmpty(),
                    onRecordEvent = { type ->
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        onRecordEvent(type)
                    },
                    onSaveBatch = { showSaveBatchDialog = true },
                    onReset = {
                        onClearEvents()
                        onClearHistory()
                    }
                )

                // Strictly separated Mode Switcher (Manual Mode vs Auto Mode)
                ControlModeSwitcher(
                    selectedMode = activeControlMode,
                    lockedRunMode = lockedRunMode,
                    onSelectMode = onSelectControlMode
                )

                // Bottom Control Pane (scrollable ONLY inside itself — Curve stays pinned above!)
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (!isConnected) {
                        ConnectPromptPill(onNavigateToConnection)
                    }
                    when (activeControlMode) {
                        ControlMode.MANUAL -> ManualControlPane(
                            telemetry = telemetry,
                            isConnected = isConnected,
                            startLocked = lockedRunMode != null,
                            lockedByOther = lockedRunMode == ControlMode.AUTO,
                            svDraft = manualSvDraft,
                            airDraft = manualAirDraft,
                            onSvDraftChange = onManualSvDraftChange,
                            onWriteSv = onWriteManualSv,
                            onAirDraftChange = onManualAirDraftChange,
                            onWriteAir = onWriteManualAir,
                            onCommand = handleCommand
                        )
                        ControlMode.AUTO -> AutoControlPane(
                            telemetry = telemetry,
                            isConnected = isConnected,
                            startLocked = lockedRunMode != null,
                            lockedByOther = lockedRunMode == ControlMode.MANUAL,
                            activeRecipe = activeRecipe,
                            onCommand = handleCommand,
                            onNavigateToRecipes = onNavigateToRecipes
                        )
                    }
                    Spacer(Modifier.height(4.dp))
                }
            }
        }
    }
}

@Composable
private fun CompactTelemetryStrip(
    telemetry: RoasterTelemetry,
    dtrPercent: Double?,
    mode: ControlMode
) {
    val btText = if (telemetry.hasData) "%.1f".format(telemetry.btCelsius) else "--.-"
    val rorText = telemetry.rorCelsiusPerMin?.let { "%+.1f".format(it) } ?: "--.-"
    val dtrText = dtrPercent?.let { "%.1f%%".format(it) } ?: "--.-%"
    val svValue = if (mode == ControlMode.MANUAL) telemetry.sv else telemetry.actualSv
    val airValue = if (mode == ControlMode.MANUAL) telemetry.manualAirPercent else telemetry.airflow
    val svText = if (telemetry.hasData) "$svValue°" else "--°"
    val airText = if (telemetry.hasData) "$airValue%" else "--%"
    val timeText = if (telemetry.hasData) formatDuration(telemetry.totalSeconds) else "--:--"

    IndustrialCard(
        containerColor = SteelSurface,
        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 7.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            // Left: Primary BT Temperature
            Row(verticalAlignment = Alignment.Bottom) {
                Text(
                    text = btText,
                    style = MaterialTheme.typography.displayMedium.copy(fontSize = 32.sp, lineHeight = 34.sp),
                    color = ThermalAmber
                )
                Spacer(Modifier.width(2.dp))
                Text(
                    text = "°C",
                    style = MaterialTheme.typography.titleSmall,
                    color = TextSecondary,
                    modifier = Modifier.padding(bottom = 4.dp)
                )
            }

            // Right: Compact High-Contrast Readout Grid
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                MiniStripStat("升溫率", "$rorText°", if ((telemetry.rorCelsiusPerMin ?: 0.0) >= 0) SignalGreen else AirflowCyan)
                MiniStripStat("目標溫", svText, AirflowCyan)
                MiniStripStat("風量", airText, TextPrimary)
                MiniStripStat("時間", timeText, SignalYellow)
                MiniStripStat("發展率", dtrText, if (dtrPercent != null) EventFirstCrackColor else TextMuted)
            }
        }
    }
}

@Composable
private fun MiniStripStat(label: String, value: String, color: Color) {
    Column(horizontalAlignment = Alignment.End) {
        Text(
            text = label,
            fontSize = 9.sp,
            color = TextMuted,
            maxLines = 1
        )
        Text(
            text = value,
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold,
            color = color,
            fontFamily = JetBrainsMonoFamily,
            maxLines = 1
        )
    }
}

@Composable
private fun CompactMilestoneBar(
    events: Map<RoastEventType, RoastEvent>,
    canMark: Boolean,
    canSave: Boolean,
    onRecordEvent: (RoastEventType) -> Unit,
    onSaveBatch: () -> Unit,
    onReset: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(5.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        CompactEventChip(
            type = RoastEventType.YELLOWING,
            recorded = events[RoastEventType.YELLOWING],
            accent = EventYellowingColor,
            enabled = canMark,
            onClick = { onRecordEvent(RoastEventType.YELLOWING) },
            modifier = Modifier.weight(1f).testTag("btn_mark_yellowing")
        )
        CompactEventChip(
            type = RoastEventType.FIRST_CRACK,
            recorded = events[RoastEventType.FIRST_CRACK],
            accent = EventFirstCrackColor,
            enabled = canMark,
            onClick = { onRecordEvent(RoastEventType.FIRST_CRACK) },
            modifier = Modifier.weight(1f).testTag("btn_mark_first_crack")
        )
        CompactEventChip(
            type = RoastEventType.DROP,
            recorded = events[RoastEventType.DROP],
            accent = EventDropColor,
            enabled = canMark,
            onClick = { onRecordEvent(RoastEventType.DROP) },
            modifier = Modifier.weight(1f).testTag("btn_mark_drop")
        )
        // Save Batch Button (48.dp+ touch target)
        Surface(
            onClick = onSaveBatch,
            enabled = canSave,
            color = if (canSave) SignalGreen.copy(alpha = 0.2f) else SteelElevated,
            shape = RoundedCornerShape(8.dp),
            border = BorderStroke(1.dp, if (canSave) SignalGreen else SteelBorderSubtle),
            modifier = Modifier.heightIn(min = 48.dp).testTag("save_batch_button")
        ) {
            Box(
                modifier = Modifier.padding(horizontal = 10.dp),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Filled.BookmarkAdd,
                    contentDescription = "儲存至烘焙紀錄",
                    tint = if (canSave) SignalGreen else TextMuted,
                    modifier = Modifier.size(20.dp)
                )
            }
        }
        // Reset Button (48.dp+ touch target)
        Surface(
            onClick = onReset,
            color = SteelElevated,
            shape = RoundedCornerShape(8.dp),
            border = BorderStroke(1.dp, SteelBorderSubtle),
            modifier = Modifier.heightIn(min = 48.dp).testTag("clear_chart_button")
        ) {
            Box(
                modifier = Modifier.padding(horizontal = 10.dp),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Filled.DeleteSweep,
                    contentDescription = "重設曲線與標記",
                    tint = TextSecondary,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}

@Composable
private fun CompactEventChip(
    type: RoastEventType,
    recorded: RoastEvent?,
    accent: Color,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val active = recorded != null
    Surface(
        onClick = onClick,
        enabled = enabled,
        color = if (active) accent.copy(alpha = 0.2f) else SteelSurface,
        shape = RoundedCornerShape(8.dp),
        border = BorderStroke(
            width = if (active) 1.5.dp else 1.dp,
            color = if (active) accent else if (enabled) accent.copy(alpha = 0.5f) else SteelBorderSubtle
        ),
        modifier = modifier.heightIn(min = 48.dp)
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(6.dp)
                        .clip(CircleShape)
                        .background(if (active || enabled) accent else TextMuted)
                )
                Spacer(Modifier.width(4.dp))
                Text(
                    text = type.shortLabel,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    color = if (active) accent else if (enabled) TextPrimary else TextMuted,
                    maxLines = 1
                )
            }
            if (recorded != null) {
                Text(
                    text = "${formatDuration(recorded.elapsedSeconds)} ${"%.0f".format(recorded.btCelsius)}°",
                    fontSize = 9.5.sp,
                    color = TextPrimary,
                    fontFamily = JetBrainsMonoFamily,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun ConnectPromptPill(onNavigateToConnection: () -> Unit) {
    Surface(
        onClick = onNavigateToConnection,
        color = SteelElevated,
        shape = RoundedCornerShape(8.dp),
        border = BorderStroke(1.dp, ThermalAmber.copy(alpha = 0.5f)),
        modifier = Modifier.fillMaxWidth().testTag("goto_connection_banner")
    ) {
        Text(
            text = "尚未連線：點此前往「連線設定」連線烘豆機或開啟示範模式",
            style = MaterialTheme.typography.bodyMedium,
            color = ThermalAmber,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp)
        )
    }
}

@Composable
private fun CompactManualOverrideCard(
    svDraft: Int,
    airDraft: Int,
    currentSv: Int?,
    currentManualAir: Int?,
    isConnected: Boolean,
    onSvDraftChange: (Int) -> Unit,
    onWriteSv: (Int) -> Unit,
    onAirDraftChange: (Int) -> Unit,
    onWriteAir: (Int) -> Unit
) {
    IndustrialCard(
        containerColor = SteelSurface,
        contentPadding = PaddingValues(10.dp)
    ) {
        CompactManualChannelRow(
            title = "目標溫度",
            readbackText = currentSv?.let { "現行 $it°C" } ?: "現行 --",
            value = svDraft,
            minVal = ModbusRegisterMap.MIN_SV,
            maxVal = ModbusRegisterMap.MAX_SV,
            accent = ThermalAmber,
            unit = "°C",
            icon = Icons.Filled.Thermostat,
            isConnected = isConnected,
            writeTestTag = "write_manual_sv_button",
            onValueChange = onSvDraftChange,
            onWrite = { onWriteSv(svDraft) }
        )

        Spacer(Modifier.height(8.dp))
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(1.dp)
                .background(SteelBorderSubtle)
        )
        Spacer(Modifier.height(8.dp))

        CompactManualChannelRow(
            title = "風量調整",
            readbackText = currentManualAir?.let { "現行 $it%" } ?: "現行 --",
            value = airDraft,
            minVal = ModbusRegisterMap.MIN_AIR,
            maxVal = ModbusRegisterMap.MAX_AIR,
            accent = AirflowCyan,
            unit = "%",
            icon = Icons.Filled.Air,
            isConnected = isConnected,
            writeTestTag = "write_manual_air_button",
            onValueChange = onAirDraftChange,
            onWrite = { onWriteAir(airDraft) }
        )
    }
}

@Composable
private fun CompactManualChannelRow(
    title: String,
    readbackText: String,
    value: Int,
    minVal: Int,
    maxVal: Int,
    accent: Color,
    unit: String,
    icon: ImageVector,
    isConnected: Boolean,
    writeTestTag: String,
    onValueChange: (Int) -> Unit,
    onWrite: () -> Unit
) {
    var showDirectInput by remember { mutableStateOf(false) }

    if (showDirectInput) {
        var text by remember(value) { mutableStateOf(value.toString()) }
        AlertDialog(
            onDismissRequest = { showDirectInput = false },
            containerColor = SteelElevated,
            title = { Text("輸入$title", color = TextPrimary) },
            text = {
                OutlinedTextField(
                    value = text,
                    onValueChange = { if (it.length <= 3) text = it.filter(Char::isDigit) },
                    label = { Text("範圍 $minVal~$maxVal $unit") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true
                )
            },
            confirmButton = {
                Button(onClick = {
                    text.toIntOrNull()?.let { onValueChange(it.coerceIn(minVal, maxVal)) }
                    showDirectInput = false
                }) { Text("確定") }
            },
            dismissButton = {
                TextButton(onClick = { showDirectInput = false }) { Text("取消") }
            }
        )
    }

    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(icon, contentDescription = null, tint = accent, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(5.dp))
                Text(title, style = MaterialTheme.typography.labelLarge, color = TextPrimary)
                Spacer(Modifier.width(8.dp))
                Text(readbackText, style = MaterialTheme.typography.labelSmall, color = TextMuted)
            }
            Surface(
                onClick = { showDirectInput = true },
                color = CarbonVoid,
                shape = RoundedCornerShape(6.dp),
                border = BorderStroke(1.dp, accent.copy(alpha = 0.6f))
            ) {
                Text(
                    text = "$value$unit",
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                    color = accent,
                    fontFamily = JetBrainsMonoFamily,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                )
            }
        }

        Slider(
            value = value.toFloat(),
            onValueChange = { onValueChange(it.roundToInt()) },
            valueRange = minVal.toFloat()..maxVal.toFloat(),
            colors = SliderDefaults.colors(
                thumbColor = accent,
                activeTrackColor = accent,
                inactiveTrackColor = SteelHigh
            ),
            modifier = Modifier.fillMaxWidth().height(30.dp)
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(5.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            FilledTonalButton(
                onClick = { onValueChange((value - 5).coerceIn(minVal, maxVal)) },
                contentPadding = PaddingValues(horizontal = 4.dp),
                modifier = Modifier.heightIn(min = 48.dp)
            ) { Text("-5", fontSize = 12.sp, fontFamily = JetBrainsMonoFamily) }
            IconButton(
                onClick = { onValueChange((value - 1).coerceIn(minVal, maxVal)) },
                modifier = Modifier.background(SteelHigh, RoundedCornerShape(8.dp))
            ) {
                Icon(Icons.Filled.Remove, contentDescription = "減 1", tint = TextPrimary)
            }
            IconButton(
                onClick = { onValueChange((value + 1).coerceIn(minVal, maxVal)) },
                modifier = Modifier.background(SteelHigh, RoundedCornerShape(8.dp))
            ) {
                Icon(Icons.Filled.Add, contentDescription = "加 1", tint = TextPrimary)
            }
            FilledTonalButton(
                onClick = { onValueChange((value + 5).coerceIn(minVal, maxVal)) },
                contentPadding = PaddingValues(horizontal = 4.dp),
                modifier = Modifier.heightIn(min = 48.dp)
            ) { Text("+5", fontSize = 12.sp, fontFamily = JetBrainsMonoFamily) }

            Spacer(Modifier.weight(1f))

            Button(
                onClick = onWrite,
                enabled = isConnected,
                contentPadding = PaddingValues(horizontal = 14.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = accent,
                    contentColor = CarbonVoid,
                    disabledContainerColor = SteelHigh,
                    disabledContentColor = TextMuted
                ),
                modifier = Modifier.heightIn(min = 48.dp).testTag(writeTestTag)
            ) {
                Text("套用", fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
private fun CompactStatusLedRow(telemetry: RoasterTelemetry) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        LedFlagIndicator("烘焙中", telemetry.isRoasting, ThermalAmber, Modifier.weight(1f))
        LedFlagIndicator("下豆中", telemetry.isDropping, AirflowCyan, Modifier.weight(1f))
        LedFlagIndicator("異常", telemetry.isVfdFault, SignalRed, Modifier.weight(1f))
    }
}

@Composable
private fun ControlModeSwitcher(
    selectedMode: ControlMode,
    lockedRunMode: ControlMode?,
    onSelectMode: (ControlMode) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        ControlMode.entries.forEach { mode ->
            val selected = selectedMode == mode
            val isLocked = lockedRunMode != null && lockedRunMode != mode
            val modeIcon = when {
                isLocked -> Icons.Filled.Lock
                mode == ControlMode.MANUAL -> Icons.Filled.Tune
                else -> Icons.Filled.AutoMode
            }
            val displayLabel = if (isLocked) "${mode.label} (鎖定)" else mode.label
            Surface(
                onClick = { onSelectMode(mode) },
                enabled = !isLocked,
                color = when {
                    isLocked -> CarbonVoid
                    selected -> SteelHigh
                    else -> SteelSurface
                },
                shape = RoundedCornerShape(8.dp),
                border = BorderStroke(
                    width = if (selected && !isLocked) 1.5.dp else 1.dp,
                    color = when {
                        isLocked -> SteelBorderSubtle
                        selected -> TextSecondary
                        else -> SteelBorderSubtle
                    }
                ),
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp)
                    .testTag("tab_${mode.name.lowercase()}")
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center,
                    modifier = Modifier.padding(horizontal = 8.dp)
                ) {
                    Icon(
                        imageVector = modeIcon,
                        contentDescription = if (isLocked) "${mode.label}已鎖定" else mode.label,
                        tint = when {
                            isLocked -> TextMuted
                            selected -> TextPrimary
                            else -> TextMuted
                        },
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = displayLabel,
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                        color = when {
                            isLocked -> TextMuted
                            selected -> TextPrimary
                            else -> TextSecondary
                        },
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@Composable
private fun ManualControlPane(
    telemetry: RoasterTelemetry,
    isConnected: Boolean,
    startLocked: Boolean,
    lockedByOther: Boolean,
    svDraft: Int,
    airDraft: Int,
    onSvDraftChange: (Int) -> Unit,
    onWriteSv: (Int) -> Unit,
    onAirDraftChange: (Int) -> Unit,
    onWriteAir: (Int) -> Unit,
    onCommand: (RoasterCommand) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        CompactStatusLedRow(telemetry = telemetry)

        // Manual-only Command Deck (Start/Stop + Drop Start)
        IndustrialCard(
            containerColor = SteelSurface,
            borderColor = SteelBorder,
            contentPadding = PaddingValues(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.Tune, contentDescription = null, tint = TextSecondary, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = "手動模式操作",
                        style = MaterialTheme.typography.titleSmall,
                        color = TextPrimary
                    )
                }
                Text(
                    text = when {
                        lockedByOther -> "自動執行中 · 已鎖定"
                        startLocked -> "執行中 · 開始鍵已鎖定"
                        else -> "獨立手動控制"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = if (startLocked) TextSecondary else TextMuted
                )
            }
            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                CommandActionButton(
                    label = "手動開始",
                    icon = if (startLocked) Icons.Filled.Lock else Icons.Filled.Tune,
                    enabled = isConnected && !startLocked,
                    onClick = { onCommand(RoasterCommand.MANUAL_START) },
                    modifier = Modifier.weight(1f).testTag("cmd_manual_start")
                )
                CommandActionButton(
                    label = "手動停止",
                    icon = Icons.Filled.Close,
                    enabled = isConnected,
                    onClick = { onCommand(RoasterCommand.MANUAL_STOP) },
                    modifier = Modifier.weight(1f).testTag("cmd_manual_stop")
                )
            }
            Spacer(Modifier.height(6.dp))
            DropStartControlRow(
                isEnabled = isConnected && (startLocked && !lockedByOther || (!startLocked && telemetry.isRoasting)),
                testTag = "cmd_manual_drop_start",
                onCommand = onCommand
            )
        }

        // Manual Temperature & Airflow Override Card
        CompactManualOverrideCard(
            svDraft = svDraft,
            airDraft = airDraft,
            currentSv = if (telemetry.hasData) telemetry.sv else null,
            currentManualAir = if (telemetry.hasData) telemetry.manualAirPercent else null,
            isConnected = isConnected,
            onSvDraftChange = onSvDraftChange,
            onWriteSv = onWriteSv,
            onAirDraftChange = onAirDraftChange,
            onWriteAir = onWriteAir
        )
    }
}

@Composable
private fun AutoControlPane(
    telemetry: RoasterTelemetry,
    isConnected: Boolean,
    startLocked: Boolean,
    lockedByOther: Boolean,
    activeRecipe: RoastRecipe,
    onCommand: (RoasterCommand) -> Unit,
    onNavigateToRecipes: () -> Unit
) {
    val ramps = remember(activeRecipe.steps) { RecipeCurveMath.buildRamps(activeRecipe.steps) }
    val totalDuration = ramps.lastOrNull()?.endSecond ?: 0
    val interpolated = remember(activeRecipe.steps, telemetry.totalSeconds) {
        RecipeCurveMath.interpolateAt(activeRecipe.steps, telemetry.totalSeconds)
    }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        CompactStatusLedRow(telemetry = telemetry)

        // Auto-only Command Deck (Start/Stop + Drop Start)
        IndustrialCard(
            containerColor = SteelSurface,
            borderColor = SteelBorder,
            contentPadding = PaddingValues(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.AutoMode, contentDescription = null, tint = TextSecondary, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = "自動模式操作",
                        style = MaterialTheme.typography.titleSmall,
                        color = TextPrimary
                    )
                }
                Text(
                    text = when {
                        lockedByOther -> "手動執行中 · 已鎖定"
                        startLocked -> "執行中 · 開始鍵已鎖定"
                        else -> "依平滑配方執行"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = if (startLocked) TextSecondary else TextMuted
                )
            }
            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                CommandActionButton(
                    label = "自動開始",
                    icon = if (startLocked) Icons.Filled.Lock else Icons.Filled.PlayArrow,
                    enabled = isConnected && !startLocked,
                    onClick = { onCommand(RoasterCommand.AUTO_START) },
                    modifier = Modifier.weight(1f).testTag("cmd_auto_start")
                )
                CommandActionButton(
                    label = "自動停止",
                    icon = Icons.Filled.Stop,
                    enabled = isConnected,
                    onClick = { onCommand(RoasterCommand.AUTO_STOP) },
                    modifier = Modifier.weight(1f).testTag("cmd_auto_stop")
                )
            }
            Spacer(Modifier.height(6.dp))
            DropStartControlRow(
                isEnabled = isConnected && (startLocked && !lockedByOther || (!startLocked && telemetry.isRoasting)),
                testTag = "cmd_auto_drop_start",
                onCommand = onCommand
            )
        }

        // Active Auto Recipe Smooth Progress Card
        IndustrialCard(
            containerColor = SteelSurface,
            contentPadding = PaddingValues(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "目前配方：${activeRecipe.name}",
                        style = MaterialTheme.typography.titleSmall,
                        color = TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = if (totalDuration > 0) "總時長 ${formatDuration(totalDuration)} · 執行中亦可改配方即時傳送" else "尚未設定配方時間",
                        style = MaterialTheme.typography.labelSmall,
                        color = TextSecondary
                    )
                }
                Spacer(Modifier.width(8.dp))
                FilledTonalButton(
                    onClick = onNavigateToRecipes,
                    contentPadding = PaddingValues(horizontal = 10.dp),
                    modifier = Modifier.heightIn(min = 48.dp).testTag("auto_edit_recipe_button")
                ) {
                    Icon(Icons.Filled.MenuBook, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("改配方", fontSize = 12.sp)
                }
            }

            if (interpolated != null && totalDuration > 0) {
                Spacer(Modifier.height(8.dp))
                val progress = (telemetry.totalSeconds.toFloat() / totalDuration.toFloat()).coerceIn(0f, 1f)
                LinearProgressIndicator(
                    progress = { progress },
                    color = ThermalAmber,
                    trackColor = SteelHigh,
                    modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp))
                )
                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    val segLabel = if (interpolated.fromStepNumber != null) {
                        "第 ${interpolated.fromStepNumber}→${interpolated.stepNumber} 段"
                    } else {
                        "第 ${interpolated.stepNumber} 段 (至 ${interpolated.stepDurationSeconds}s)"
                    }
                    MiniAutoStat("區間", segLabel, TextPrimary)
                    MiniAutoStat("平滑目標溫", "${"%.1f".format(interpolated.targetSv)}°C", ThermalAmber)
                    MiniAutoStat("斜率", RecipeCurveMath.formatRatePerSecond(interpolated.ratePerSecond), SignalGreen)
                }
            }
        }

        // Compact smooth recipe curve preview with live playback marker
        RecipeProfileChart(
            steps = activeRecipe.steps,
            chartHeightDp = 115,
            showRampBadges = false,
            currentElapsedSeconds = if (telemetry.isRoasting && totalDuration > 0) telemetry.totalSeconds else null
        )
    }
}

@Composable
private fun MiniAutoStat(label: String, value: String, color: Color) {
    Column {
        Text(text = label, fontSize = 10.sp, color = TextMuted)
        Text(
            text = value,
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold,
            color = color,
            fontFamily = JetBrainsMonoFamily
        )
    }
}

@Composable
private fun DropStartControlRow(
    isEnabled: Boolean,
    testTag: String,
    onCommand: (RoasterCommand) -> Unit
) {
    CommandActionButton(
        label = "下豆開始",
        icon = if (isEnabled) Icons.Outlined.LockOpen else Icons.Filled.Lock,
        enabled = isEnabled,
        onClick = { onCommand(RoasterCommand.DROP_START) },
        modifier = Modifier.fillMaxWidth().testTag(testTag)
    )
}

@Composable
private fun CommandActionButton(
    label: String,
    icon: ImageVector,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    // Intentionally calm, matte steel buttons so they never visually compete with bright status LEDs
    Surface(
        onClick = onClick,
        enabled = enabled,
        color = if (enabled) SteelHigh else SteelElevated,
        shape = RoundedCornerShape(8.dp),
        border = BorderStroke(1.dp, if (enabled) SteelBorder else SteelBorderSubtle),
        modifier = modifier.heightIn(min = 48.dp)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = if (enabled) TextSecondary else TextMuted,
                modifier = Modifier.size(18.dp)
            )
            Spacer(Modifier.width(5.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                color = if (enabled) TextPrimary else TextMuted,
                maxLines = 1
            )
        }
    }
}
