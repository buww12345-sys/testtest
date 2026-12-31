package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.modbus.ConnectionState
import com.example.modbus.DiagnosticsStats
import com.example.modbus.RoastBatchRecord
import com.example.modbus.RoastEvent
import com.example.modbus.RoastEventType
import com.example.ui.components.EventDropColor
import com.example.ui.components.EventFirstCrackColor
import com.example.ui.components.EventYellowingColor
import com.example.ui.components.IndustrialCard
import com.example.ui.components.RoastCurveChart
import com.example.ui.components.formatDateTime
import com.example.ui.components.formatDuration
import com.example.ui.theme.AirflowCyan
import com.example.ui.theme.CarbonVoid
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.SignalGreen
import com.example.ui.theme.SignalRed
import com.example.ui.theme.SteelBorder
import com.example.ui.theme.SteelBorderSubtle
import com.example.ui.theme.SteelElevated
import com.example.ui.theme.SteelSurface
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.ThermalAmber

@Composable
fun BatchHistoryScreen(
    connectionState: ConnectionState,
    diagnostics: DiagnosticsStats,
    batches: List<RoastBatchRecord>,
    onDeleteBatch: (Long) -> Unit,
    modifier: Modifier = Modifier
) {
    var pendingDeleteId by remember { mutableStateOf<Long?>(null) }

    pendingDeleteId?.let { id ->
        AlertDialog(
            onDismissRequest = { pendingDeleteId = null },
            containerColor = SteelElevated,
            title = { Text("刪除此筆烘焙紀錄？", color = TextPrimary) },
            text = { Text("刪除後將無法復原。", color = TextSecondary) },
            confirmButton = {
                Button(
                    onClick = {
                        onDeleteBatch(id)
                        pendingDeleteId = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = SignalRed, contentColor = TextPrimary)
                ) { Text("刪除") }
            },
            dismissButton = {
                TextButton(onClick = { pendingDeleteId = null }) { Text("取消") }
            }
        )
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // Clean Commercial Device Connection Health Card
        item {
            IndustrialCard(containerColor = SteelSurface) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            Icons.Filled.Wifi,
                            contentDescription = null,
                            tint = if (connectionState is ConnectionState.Connected) SignalGreen else TextMuted,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text("連線品質摘要", style = MaterialTheme.typography.titleSmall, color = TextPrimary)
                    }
                    val statusText = when (connectionState) {
                        is ConnectionState.Connected -> if (connectionState.isSimulated) "示範模式" else "運作正常"
                        is ConnectionState.Connecting -> "連線中"
                        is ConnectionState.Error -> "連線異常"
                        ConnectionState.Disconnected -> "未連線"
                    }
                    Text(statusText, style = MaterialTheme.typography.labelSmall, color = TextSecondary)
                }
                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    HealthStat("累計紀錄", "${batches.size} 批", ThermalAmber, Modifier.weight(1f))
                    HealthStat("即時回應", "${diagnostics.lastRttMs} ms", AirflowCyan, Modifier.weight(1f))
                    HealthStat("平均延遲", "${diagnostics.avgRttMs} ms", SignalGreen, Modifier.weight(1f))
                }
            }
        }

        if (batches.isEmpty()) {
            item {
                IndustrialCard(containerColor = SteelSurface) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 32.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Icon(
                            Icons.Filled.History,
                            contentDescription = null,
                            tint = TextMuted,
                            modifier = Modifier.size(36.dp)
                        )
                        Spacer(Modifier.height(8.dp))
                        Text("尚無已儲存的烘焙紀錄", style = MaterialTheme.typography.titleMedium, color = TextSecondary)
                        Spacer(Modifier.height(4.dp))
                        Text(
                            "在「即時監控」標記轉黃、一爆與下豆後，點擊「儲存至烘焙紀錄」即可永久保存。",
                            style = MaterialTheme.typography.bodyMedium,
                            color = TextMuted
                        )
                    }
                }
            }
        } else {
            items(batches, key = { it.id }) { batch ->
                BatchHistoryCard(
                    batch = batch,
                    onDelete = { pendingDeleteId = batch.id }
                )
            }
        }

        item { Spacer(Modifier.height(16.dp)) }
    }
}

@Composable
private fun BatchHistoryCard(
    batch: RoastBatchRecord,
    onDelete: () -> Unit
) {
    val eventsMap = buildMap {
        if (batch.yellowingSeconds != null && batch.yellowingTempCelsius != null) {
            put(
                RoastEventType.YELLOWING,
                RoastEvent(RoastEventType.YELLOWING, batch.yellowingSeconds, batch.yellowingTempCelsius)
            )
        }
        if (batch.firstCrackSeconds != null && batch.firstCrackTempCelsius != null) {
            put(
                RoastEventType.FIRST_CRACK,
                RoastEvent(RoastEventType.FIRST_CRACK, batch.firstCrackSeconds, batch.firstCrackTempCelsius)
            )
        }
        put(
            RoastEventType.DROP,
            RoastEvent(RoastEventType.DROP, batch.totalSeconds, batch.dropTempCelsius)
        )
    }

    IndustrialCard(containerColor = SteelSurface) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(batch.batchName, style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                val modeOrRecipeLabel = if (batch.recipeName == "手動模式") {
                    "手動模式"
                } else {
                    "使用配方：${batch.recipeName}"
                }
                Text(
                    text = "${formatDateTime(batch.createdAtMs)} · $modeOrRecipeLabel",
                    style = MaterialTheme.typography.labelSmall,
                    color = TextSecondary
                )
            }
            IconButton(
                onClick = onDelete,
                modifier = Modifier.testTag("delete_batch_${batch.id}")
            ) {
                Icon(Icons.Filled.Delete, contentDescription = "刪除批次", tint = TextMuted)
            }
        }

        Spacer(Modifier.height(8.dp))

        // Key Roast Milestones Summary Row
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            MilestoneSummaryPill(
                label = "轉黃",
                timeText = batch.yellowingSeconds?.let(::formatDuration) ?: "--:--",
                tempText = batch.yellowingTempCelsius?.let { "${"%.1f".format(it)}°" } ?: "--",
                color = EventYellowingColor,
                modifier = Modifier.weight(1f)
            )
            MilestoneSummaryPill(
                label = "一爆",
                timeText = batch.firstCrackSeconds?.let(::formatDuration) ?: "--:--",
                tempText = batch.firstCrackTempCelsius?.let { "${"%.1f".format(it)}°" } ?: "--",
                color = EventFirstCrackColor,
                modifier = Modifier.weight(1f)
            )
            MilestoneSummaryPill(
                label = "下豆",
                timeText = formatDuration(batch.totalSeconds),
                tempText = "${"%.1f".format(batch.dropTempCelsius)}°",
                color = EventDropColor,
                modifier = Modifier.weight(1f)
            )
            MilestoneSummaryPill(
                label = "發展率",
                timeText = batch.dtrPercent?.let { "${"%.1f".format(it)}%" } ?: "--%",
                tempText = "DTR",
                color = ThermalAmber,
                modifier = Modifier.weight(1f)
            )
        }

        if (batch.samplesSummary.size >= 2) {
            Spacer(Modifier.height(8.dp))
            RoastCurveChart(
                samples = batch.samplesSummary,
                events = eventsMap,
                chartHeightDp = 120,
                compactMode = true
            )
        }
    }
}

@Composable
private fun MilestoneSummaryPill(
    label: String,
    timeText: String,
    tempText: String,
    color: androidx.compose.ui.graphics.Color,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        color = CarbonVoid,
        shape = RoundedCornerShape(6.dp),
        border = BorderStroke(1.dp, color.copy(alpha = 0.4f))
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 4.dp, vertical = 6.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(label, fontSize = 10.sp, color = color, fontWeight = FontWeight.Bold)
            Text(timeText, fontSize = 12.sp, color = TextPrimary, fontWeight = FontWeight.Bold, fontFamily = JetBrainsMonoFamily)
            Text(tempText, fontSize = 10.sp, color = TextSecondary, fontFamily = JetBrainsMonoFamily)
        }
    }
}

@Composable
private fun HealthStat(
    label: String,
    value: String,
    color: androidx.compose.ui.graphics.Color,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        color = CarbonVoid,
        shape = RoundedCornerShape(6.dp),
        border = BorderStroke(1.dp, SteelBorderSubtle)
    ) {
        Column(
            modifier = Modifier.padding(vertical = 8.dp, horizontal = 6.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(label, fontSize = 10.sp, color = TextMuted)
            Spacer(Modifier.height(2.dp))
            Text(
                value,
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
                color = color,
                fontFamily = JetBrainsMonoFamily
            )
        }
    }
}
