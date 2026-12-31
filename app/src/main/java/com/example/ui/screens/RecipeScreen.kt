package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Air
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Save
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.modbus.ConnectionState
import com.example.modbus.ModbusRegisterMap
import com.example.modbus.RecipeCurveMath
import com.example.modbus.RecipeSegmentRamp
import com.example.modbus.RecipeStep
import com.example.modbus.RoastRecipe
import com.example.ui.components.IndustrialCard
import com.example.ui.components.RecipeProfileChart
import com.example.ui.components.formatDuration
import kotlin.math.roundToInt
import com.example.ui.theme.AirflowCyan
import com.example.ui.theme.CarbonVoid
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.SignalGreen
import com.example.ui.theme.SignalRed
import com.example.ui.theme.SteelBorder
import com.example.ui.theme.SteelBorderSubtle
import com.example.ui.theme.SteelElevated
import com.example.ui.theme.SteelHigh
import com.example.ui.theme.SteelSurface
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.ThermalAmber

private data class StepEditTarget(
    val stepIndex: Int,
    val fieldLabel: String,
    val fieldKey: String,
    val currentValue: Int,
    val minValue: Int,
    val maxValue: Int,
    val unit: String
)

@Composable
fun RecipeScreen(
    connectionState: ConnectionState,
    recipes: List<RoastRecipe>,
    editingRecipe: RoastRecipe,
    isSyncing: Boolean,
    isRoasting: Boolean = false,
    dropAirPercent: Int = ModbusRegisterMap.DEFAULT_DROP_AIR,
    dropAirReadback: Int? = null,
    onSelectRecipe: (RoastRecipe) -> Unit,
    onCreateNewRecipe: () -> Unit,
    onUpdateMeta: (String, String) -> Unit,
    onUpdateStep: (Int, Int?, Int?, Int?) -> Unit,
    onSaveRecipe: () -> Unit,
    onDeleteRecipe: (RoastRecipe) -> Unit,
    onSyncToPlc: () -> Unit,
    onReadFromPlc: () -> Unit,
    onWriteDropAir: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val isConnected = connectionState is ConnectionState.Connected
    var dropAirDraft by remember(dropAirPercent) { mutableIntStateOf(dropAirPercent) }
    var editTarget by remember { mutableStateOf<StepEditTarget?>(null) }
    var showDeleteConfirm by remember { mutableStateOf(false) }
    val ramps = remember(editingRecipe.steps) { RecipeCurveMath.buildRamps(editingRecipe.steps) }
    val rampMap = remember(ramps) { ramps.associateBy { it.toStepNumber } }
    val totalDuration = ramps.lastOrNull()?.endSecond ?: 0
    val firstPointSecond = ramps.firstOrNull()?.endSecond ?: 0
    var inspectSecond by remember(editingRecipe.id, totalDuration) { mutableIntStateOf(firstPointSecond) }
    val safeInspectSec = inspectSecond.coerceIn(0, totalDuration.coerceAtLeast(0))
    val inspectedPoint = remember(editingRecipe.steps, safeInspectSec) {
        RecipeCurveMath.interpolateAt(editingRecipe.steps, safeInspectSec)
    }

    editTarget?.let { target ->
        var text by remember(target) { mutableStateOf(target.currentValue.toString()) }
        AlertDialog(
            onDismissRequest = { editTarget = null },
            containerColor = SteelElevated,
            title = {
                Text("第 ${target.stepIndex + 1} 段 · 調整${target.fieldLabel}", color = TextPrimary)
            },
            text = {
                OutlinedTextField(
                    value = text,
                    onValueChange = { if (it.length <= 4) text = it.filter(Char::isDigit) },
                    label = { Text("範圍 ${target.minValue}~${target.maxValue} ${target.unit}") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true
                )
            },
            confirmButton = {
                Button(onClick = {
                    val v = text.toIntOrNull()?.coerceIn(target.minValue, target.maxValue) ?: target.currentValue
                    when (target.fieldKey) {
                        "SV" -> onUpdateStep(target.stepIndex, v, null, null)
                        "TIME" -> onUpdateStep(target.stepIndex, null, v, null)
                        "AIR" -> onUpdateStep(target.stepIndex, null, null, v)
                    }
                    editTarget = null
                }) { Text("確定") }
            },
            dismissButton = {
                TextButton(onClick = { editTarget = null }) { Text("取消") }
            }
        )
    }

    if (showDeleteConfirm) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirm = false },
            containerColor = SteelElevated,
            title = { Text("刪除配方「${editingRecipe.name}」？", color = TextPrimary) },
            text = { Text("此操作僅移除本機配方，不會影響烘豆機目前的設定。", color = TextSecondary) },
            confirmButton = {
                Button(
                    onClick = {
                        showDeleteConfirm = false
                        onDeleteRecipe(editingRecipe)
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = SignalRed, contentColor = TextPrimary)
                ) { Text("刪除") }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteConfirm = false }) { Text("取消") }
            }
        )
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        IndustrialCard(containerColor = SteelSurface) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text("我的烘焙配方", style = MaterialTheme.typography.titleSmall, color = TextPrimary)
                Text(
                    text = "共 ${recipes.size} 組",
                    style = MaterialTheme.typography.labelSmall,
                    color = TextSecondary
                )
            }
            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                recipes.forEach { recipe ->
                    val selected = recipe.id == editingRecipe.id
                    FilterChip(
                        selected = selected,
                        onClick = { onSelectRecipe(recipe) },
                        label = { Text(recipe.name, maxLines = 1) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = ThermalAmber.copy(alpha = 0.22f),
                            selectedLabelColor = ThermalAmber,
                            containerColor = SteelElevated,
                            labelColor = TextSecondary
                        ),
                        border = FilterChipDefaults.filterChipBorder(
                            enabled = true,
                            selected = selected,
                            borderColor = SteelBorderSubtle,
                            selectedBorderColor = ThermalAmber
                        ),
                        modifier = Modifier.heightIn(min = 48.dp)
                    )
                }
                OutlinedButton(
                    onClick = onCreateNewRecipe,
                    border = BorderStroke(1.dp, SteelBorder),
                    modifier = Modifier.heightIn(min = 48.dp).testTag("new_recipe_button")
                ) {
                    Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("新增")
                }
            }
        }

        RecipeProfileChart(
            steps = editingRecipe.steps,
            chartHeightDp = 175,
            showRampBadges = true,
            currentElapsedSeconds = if (totalDuration > 0) safeInspectSec else null
        )

        if (totalDuration > 0 && inspectedPoint != null) {
            IndustrialCard(containerColor = SteelSurface) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "逐秒目標點預覽",
                        style = MaterialTheme.typography.titleSmall,
                        color = TextPrimary
                    )
                    Text(
                        text = "第 ${inspectedPoint.elapsedSeconds} 秒 (${formatDuration(inspectedPoint.elapsedSeconds)})",
                        style = MaterialTheme.typography.labelLarge.copy(fontFamily = JetBrainsMonoFamily),
                        color = SignalGreen
                    )
                }
                Spacer(Modifier.height(6.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "目標溫：${"%.1f".format(inspectedPoint.targetSv)}°C",
                        style = MaterialTheme.typography.bodyMedium.copy(
                            fontFamily = JetBrainsMonoFamily,
                            fontWeight = FontWeight.Bold
                        ),
                        color = ThermalAmber
                    )
                    Text(
                        text = "風量：${inspectedPoint.targetAir.roundToInt()}%",
                        style = MaterialTheme.typography.bodyMedium.copy(
                            fontFamily = JetBrainsMonoFamily,
                            fontWeight = FontWeight.Bold
                        ),
                        color = AirflowCyan
                    )
                    Text(
                        text = RecipeCurveMath.formatRatePerSecond(inspectedPoint.ratePerSecond),
                        style = MaterialTheme.typography.bodyMedium.copy(
                            fontFamily = JetBrainsMonoFamily,
                            fontWeight = FontWeight.Bold
                        ),
                        color = SignalGreen
                    )
                }
                Slider(
                    value = safeInspectSec.toFloat(),
                    onValueChange = { inspectSecond = it.roundToInt() },
                    valueRange = 0f..totalDuration.toFloat(),
                    colors = SliderDefaults.colors(
                        thumbColor = SignalGreen,
                        activeTrackColor = SignalGreen,
                        inactiveTrackColor = SteelHigh
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("recipe_curve_scrubber")
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    TextButton(
                        onClick = { inspectSecond = (safeInspectSec - 1).coerceAtLeast(0) },
                        modifier = Modifier.heightIn(min = 48.dp)
                    ) {
                        Text("-1 秒", fontFamily = JetBrainsMonoFamily, color = TextSecondary)
                    }
                    Text(
                        text = if (inspectedPoint.fromStepNumber != null) {
                            "區間：第 ${inspectedPoint.fromStepNumber} → ${inspectedPoint.stepNumber} 段"
                        } else {
                            "區間：第 ${inspectedPoint.stepNumber} 段基準 (到達 ${inspectedPoint.stepDurationSeconds}s)"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = TextMuted,
                        modifier = Modifier.align(Alignment.CenterVertically)
                    )
                    TextButton(
                        onClick = { inspectSecond = (safeInspectSec + 1).coerceAtMost(totalDuration) },
                        modifier = Modifier.heightIn(min = 48.dp)
                    ) {
                        Text("+1 秒", fontFamily = JetBrainsMonoFamily, color = TextSecondary)
                    }
                }
            }
        }

        IndustrialCard(containerColor = SteelSurface) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("曲線同步", style = MaterialTheme.typography.titleSmall, color = TextPrimary)
                    Text(
                        text = if (isRoasting) {
                            "烘焙執行中 · 可隨時修改並即時覆寫傳送至烘豆機"
                        } else {
                            "預計總烘焙時間：${formatDuration(editingRecipe.totalDurationSeconds)}"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = if (isRoasting) SignalGreen else TextSecondary
                    )
                }
                if (isSyncing) {
                    CircularProgressIndicator(modifier = Modifier.size(20.dp), color = ThermalAmber, strokeWidth = 2.dp)
                }
            }
            Spacer(Modifier.height(10.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(
                    onClick = onSyncToPlc,
                    enabled = isConnected && !isSyncing,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = ThermalAmber,
                        contentColor = CarbonVoid,
                        disabledContainerColor = SteelHigh,
                        disabledContentColor = TextMuted
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 50.dp)
                        .testTag("sync_recipe_plc_button")
                ) {
                    Icon(Icons.Filled.CloudUpload, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(if (isRoasting) "即時覆寫至烘豆機" else "傳送至烘豆機", fontWeight = FontWeight.Bold)
                }
                OutlinedButton(
                    onClick = onReadFromPlc,
                    enabled = isConnected && !isSyncing,
                    border = BorderStroke(1.dp, AirflowCyan),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = AirflowCyan),
                    modifier = Modifier
                        .heightIn(min = 50.dp)
                        .testTag("read_recipe_plc_button")
                ) {
                    Icon(Icons.Filled.CloudDownload, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("讀取")
                }
            }
        }

        IndustrialCard(containerColor = SteelSurface) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Filled.Air,
                        contentDescription = null,
                        tint = AirflowCyan,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Column {
                        Text("下豆風量設置", style = MaterialTheme.typography.titleSmall, color = TextPrimary)
                        Text(
                            text = "設備目前下豆風量：${dropAirReadback?.let { "$it%" } ?: "--%"}",
                            style = MaterialTheme.typography.labelSmall,
                            color = TextSecondary
                        )
                    }
                }
                Text(
                    text = "$dropAirDraft%",
                    style = MaterialTheme.typography.titleLarge.copy(
                        fontFamily = JetBrainsMonoFamily,
                        fontWeight = FontWeight.Bold
                    ),
                    color = AirflowCyan
                )
            }
            Spacer(Modifier.height(6.dp))
            Slider(
                value = dropAirDraft.toFloat(),
                onValueChange = { dropAirDraft = it.roundToInt().coerceIn(ModbusRegisterMap.MIN_AIR, ModbusRegisterMap.MAX_AIR) },
                valueRange = ModbusRegisterMap.MIN_AIR.toFloat()..ModbusRegisterMap.MAX_AIR.toFloat(),
                colors = SliderDefaults.colors(
                    thumbColor = AirflowCyan,
                    activeTrackColor = AirflowCyan,
                    inactiveTrackColor = SteelHigh
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("drop_air_slider")
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedButton(
                    onClick = { dropAirDraft = (dropAirDraft - 5).coerceAtLeast(ModbusRegisterMap.MIN_AIR) },
                    border = BorderStroke(1.dp, SteelBorder),
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Text("-5%", fontFamily = JetBrainsMonoFamily, color = TextPrimary)
                }
                OutlinedButton(
                    onClick = { dropAirDraft = (dropAirDraft + 5).coerceAtMost(ModbusRegisterMap.MAX_AIR) },
                    border = BorderStroke(1.dp, SteelBorder),
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Text("+5%", fontFamily = JetBrainsMonoFamily, color = TextPrimary)
                }
                Spacer(Modifier.weight(1f))
                Button(
                    onClick = { onWriteDropAir(dropAirDraft) },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = AirflowCyan,
                        contentColor = CarbonVoid
                    ),
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("write_drop_air_button")
                ) {
                    Text("套用下豆風量", fontWeight = FontWeight.Bold)
                }
            }
        }

        IndustrialCard(containerColor = SteelSurface) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = editingRecipe.name,
                    onValueChange = { onUpdateMeta(it, editingRecipe.description) },
                    label = { Text("配方名稱") },
                    singleLine = true,
                    modifier = Modifier.weight(1f).testTag("recipe_name_input")
                )
                IconButton(
                    onClick = onSaveRecipe,
                    modifier = Modifier.testTag("save_recipe_button")
                ) {
                    Icon(Icons.Filled.Save, contentDescription = "儲存配方", tint = SignalGreen)
                }
                if (editingRecipe.id != 0L) {
                    IconButton(
                        onClick = { showDeleteConfirm = true },
                        modifier = Modifier.testTag("delete_recipe_button")
                    ) {
                        Icon(Icons.Filled.Delete, contentDescription = "刪除配方", tint = SignalRed)
                    }
                }
            }
            Spacer(Modifier.height(10.dp))

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("階段", style = MaterialTheme.typography.labelSmall, color = TextMuted, modifier = Modifier.width(60.dp))
                Text("目標溫 (°C)", style = MaterialTheme.typography.labelSmall, color = ThermalAmber, textAlign = TextAlign.Center, modifier = Modifier.weight(1f))
                Text("時間 (秒)", style = MaterialTheme.typography.labelSmall, color = TextSecondary, textAlign = TextAlign.Center, modifier = Modifier.weight(1f))
                Text("風量 (%)", style = MaterialTheme.typography.labelSmall, color = AirflowCyan, textAlign = TextAlign.Center, modifier = Modifier.weight(1f))
            }

            Spacer(Modifier.height(4.dp))

            editingRecipe.steps.forEachIndexed { idx, step ->
                RecipeStepRow(
                    step = step,
                    ramp = rampMap[step.stepNumber],
                    onTapSv = {
                        editTarget = StepEditTarget(idx, "目標溫度", "SV", step.sv, ModbusRegisterMap.MIN_SV, ModbusRegisterMap.MAX_SV, "°C")
                    },
                    onTapTime = {
                        editTarget = StepEditTarget(idx, "持續時間", "TIME", step.timeSeconds, ModbusRegisterMap.MIN_STEP_TIME, ModbusRegisterMap.MAX_STEP_TIME, "秒")
                    },
                    onTapAir = {
                        editTarget = StepEditTarget(idx, "風量", "AIR", step.airPercent, ModbusRegisterMap.MIN_AIR, ModbusRegisterMap.MAX_AIR, "%")
                    }
                )
                if (idx < editingRecipe.steps.lastIndex) {
                    Spacer(Modifier.height(6.dp))
                }
            }
        }

        Spacer(Modifier.height(16.dp))
    }
}

@Composable
private fun RecipeStepRow(
    step: RecipeStep,
    ramp: RecipeSegmentRamp?,
    onTapSv: () -> Unit,
    onTapTime: () -> Unit,
    onTapAir: () -> Unit
) {
    Surface(
        color = CarbonVoid,
        shape = RoundedCornerShape(8.dp),
        border = BorderStroke(1.dp, SteelBorderSubtle)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 5.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = "第 ${step.stepNumber} 段",
                    style = MaterialTheme.typography.labelLarge,
                    color = TextPrimary,
                    modifier = Modifier.width(56.dp)
                )
                StepValueCell("${step.sv}°", ThermalAmber, onTapSv, Modifier.weight(1f))
                StepValueCell("${step.timeSeconds}s", TextPrimary, onTapTime, Modifier.weight(1f))
                StepValueCell("${step.airPercent}%", AirflowCyan, onTapAir, Modifier.weight(1f))
            }
            if (ramp != null) {
                val desc = if (ramp.fromStepNumber != null && ramp.durationSeconds > 0) {
                    "點位 ${ramp.endSecond}s (${formatDuration(ramp.endSecond)}) · 平滑 ${ramp.startSv}°→${ramp.endSv}° / ${ramp.durationSeconds}s：${
                        RecipeCurveMath.formatRatePerSecond(ramp.ratePerSecond)
                    } (${RecipeCurveMath.formatRatePerMinute(ramp.ratePerSecond)})"
                } else {
                    "點位 ${ramp.endSecond}s (${formatDuration(ramp.endSecond)}) · 第 ${ramp.toStepNumber} 段基準 ${ramp.endSv}°C"
                }
                Spacer(Modifier.height(3.dp))
                Text(
                    text = desc,
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFamily),
                    color = when {
                        ramp.fromStepNumber == null -> TextSecondary
                        ramp.ratePerSecond > 0.0 -> ThermalAmber.copy(alpha = 0.85f)
                        ramp.ratePerSecond < 0.0 -> AirflowCyan.copy(alpha = 0.85f)
                        else -> TextMuted
                    },
                    modifier = Modifier.padding(start = 62.dp)
                )
            }
        }
    }
}

@Composable
private fun StepValueCell(
    text: String,
    textColor: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        onClick = onClick,
        color = SteelElevated,
        shape = RoundedCornerShape(6.dp),
        border = BorderStroke(1.dp, SteelBorder),
        modifier = modifier.heightIn(min = 48.dp)
    ) {
        Box(contentAlignment = Alignment.Center) {
            Text(
                text = text,
                style = MaterialTheme.typography.labelLarge.copy(
                    fontFamily = JetBrainsMonoFamily,
                    fontWeight = FontWeight.Bold
                ),
                color = textColor,
                textAlign = TextAlign.Center
            )
        }
    }
}
