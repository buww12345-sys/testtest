package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.material.icons.filled.BugReport
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.LinkOff
import androidx.compose.material.icons.filled.Save
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.modbus.ConnectionConfig
import com.example.ui.theme.AirflowCyan
import com.example.ui.theme.AirflowCyanGlow
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.modbus.ConnectionState
import com.example.modbus.ModbusRegisterMap
import com.example.ui.components.AlertBanner
import com.example.ui.components.IndustrialCard
import com.example.ui.theme.CarbonVoid
import com.example.ui.theme.SignalRed
import com.example.ui.theme.SignalYellow
import com.example.ui.theme.SignalYellowDim
import com.example.ui.theme.SteelBorder
import com.example.ui.theme.SteelHigh
import com.example.ui.theme.SteelSurface
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.ThermalAmber

@Composable
fun ConnectionScreen(
    config: ConnectionConfig,
    connectionState: ConnectionState,
    isSimulationEnabled: Boolean,
    isWebServerEnabled: Boolean,
    webServerUrl: String?,
    onSaveConfig: (ConnectionConfig) -> Unit,
    onConnect: () -> Unit,
    onDisconnect: () -> Unit,
    onToggleSimulation: (Boolean) -> Unit,
    onToggleSimulatedFault: () -> Unit,
    onToggleWebServer: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    val clipboard = LocalClipboardManager.current
    var ipText by remember { mutableStateOf(config.ip) }
    var portText by remember { mutableStateOf(config.port.toString()) }
    var unitIdText by remember { mutableStateOf(config.unitId.toString()) }

    LaunchedEffect(config.ip, config.port, config.unitId) {
        ipText = config.ip
        portText = config.port.toString()
        unitIdText = config.unitId.toString()
    }

    val isConnected = connectionState is ConnectionState.Connected

    fun buildConfig(): ConnectionConfig = config.copy(
        ip = ipText.trim(),
        port = portText.toIntOrNull()?.coerceIn(1, 65535) ?: ModbusRegisterMap.DEFAULT_PORT,
        unitId = unitIdText.toIntOrNull()?.coerceIn(0, 247) ?: ModbusRegisterMap.DEFAULT_UNIT_ID,
        pollWordCount = ModbusRegisterMap.POLL_WORDS_WITH_DROP_AIR,
        pollIntervalMs = 500L
    )

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        if (connectionState is ConnectionState.Error) {
            AlertBanner(
                message = connectionState.message,
                isCritical = true
            )
        }

        IndustrialCard(containerColor = SteelSurface) {
            Text("烘豆機連線設定", style = MaterialTheme.typography.titleMedium, color = TextPrimary)
            Spacer(Modifier.height(10.dp))

            OutlinedTextField(
                value = ipText,
                onValueChange = { ipText = it },
                label = { Text("設備 IP 位址") },
                placeholder = { Text("192.168.1.100") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().testTag("input_ip")
            )
            Spacer(Modifier.height(8.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = portText,
                    onValueChange = { if (it.length <= 5) portText = it.filter(Char::isDigit) },
                    label = { Text("連接埠") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    modifier = Modifier.weight(1f).testTag("input_port")
                )
                OutlinedTextField(
                    value = unitIdText,
                    onValueChange = { if (it.length <= 3) unitIdText = it.filter(Char::isDigit) },
                    label = { Text("設備站號") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    modifier = Modifier.weight(1f).testTag("input_unit_id")
                )
            }

            Spacer(Modifier.height(12.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = { onSaveConfig(buildConfig()) },
                    border = BorderStroke(1.dp, SteelBorder),
                    modifier = Modifier.heightIn(min = 50.dp).testTag("save_config_button")
                ) {
                    Icon(Icons.Filled.Save, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("儲存")
                }

                if (isConnected) {
                    Button(
                        onClick = onDisconnect,
                        colors = ButtonDefaults.buttonColors(containerColor = SignalRed, contentColor = TextPrimary),
                        modifier = Modifier.weight(1f).heightIn(min = 50.dp).testTag("disconnect_button")
                    ) {
                        Icon(Icons.Filled.LinkOff, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("中斷連線", fontWeight = FontWeight.Bold)
                    }
                } else {
                    Button(
                        onClick = {
                            onSaveConfig(buildConfig())
                            onConnect()
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = ThermalAmber, contentColor = CarbonVoid),
                        modifier = Modifier.weight(1f).heightIn(min = 50.dp).testTag("connect_button")
                    ) {
                        Icon(Icons.Filled.Link, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("連線烘豆機", fontWeight = FontWeight.Bold)
                    }
                }
            }
        }

        IndustrialCard(
            containerColor = if (isSimulationEnabled) SignalYellowDim else SteelSurface,
            borderColor = if (isSimulationEnabled) SignalYellow else SteelBorder
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("示範模式（離線演練）", style = MaterialTheme.typography.titleSmall, color = TextPrimary)
                    Text(
                        text = "未連接實體烘豆機時，可開啟此模式演練曲線記錄、轉黃、一爆與下豆標記流程。",
                        style = MaterialTheme.typography.bodyMedium,
                        color = TextSecondary
                    )
                }
                Spacer(Modifier.width(10.dp))
                Switch(
                    checked = isSimulationEnabled,
                    onCheckedChange = onToggleSimulation,
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = CarbonVoid,
                        checkedTrackColor = SignalYellow,
                        uncheckedTrackColor = SteelHigh
                    ),
                    modifier = Modifier.testTag("toggle_sim_mode")
                )
            }
            if (isSimulationEnabled) {
                Spacer(Modifier.height(10.dp))
                OutlinedButton(
                    onClick = onToggleSimulatedFault,
                    border = BorderStroke(1.dp, SignalRed),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = SignalRed),
                    modifier = Modifier.heightIn(min = 48.dp).testTag("sim_toggle_vfd_fault")
                ) {
                    Icon(Icons.Filled.BugReport, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("演練變頻器異常警示")
                }
            }
        }

        IndustrialCard(
            containerColor = if (isWebServerEnabled) AirflowCyanGlow else SteelSurface,
            borderColor = if (isWebServerEnabled) AirflowCyan else SteelBorder
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            Icons.Filled.Language,
                            contentDescription = null,
                            tint = if (isWebServerEnabled) AirflowCyan else TextSecondary,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text("手機網頁控制伺服器", style = MaterialTheme.typography.titleSmall, color = TextPrimary)
                    }
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "開啟後，同 Wi-Fi 下的 iPhone、平板或電腦瀏覽器皆可透過網頁同步監控與控制。",
                        style = MaterialTheme.typography.bodyMedium,
                        color = TextSecondary
                    )
                }
                Spacer(Modifier.width(10.dp))
                Switch(
                    checked = isWebServerEnabled,
                    onCheckedChange = onToggleWebServer,
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = CarbonVoid,
                        checkedTrackColor = AirflowCyan,
                        uncheckedTrackColor = SteelHigh
                    ),
                    modifier = Modifier.testTag("toggle_web_server")
                )
            }
            if (isWebServerEnabled && !webServerUrl.isNullOrBlank()) {
                Spacer(Modifier.height(10.dp))
                Surface(
                    color = CarbonVoid,
                    shape = RoundedCornerShape(8.dp),
                    border = BorderStroke(1.dp, AirflowCyan.copy(alpha = 0.5f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 12.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = webServerUrl,
                            color = AirflowCyan,
                            fontFamily = JetBrainsMonoFamily,
                            fontWeight = FontWeight.Bold,
                            style = MaterialTheme.typography.bodyMedium
                        )
                        IconButton(
                            onClick = { clipboard.setText(AnnotatedString(webServerUrl)) },
                            modifier = Modifier.testTag("copy_web_server_url")
                        ) {
                            Icon(
                                Icons.Filled.ContentCopy,
                                contentDescription = "複製網頁控制網址",
                                tint = AirflowCyan
                            )
                        }
                    }
                }
            }
        }

        Spacer(Modifier.height(16.dp))
    }
}
