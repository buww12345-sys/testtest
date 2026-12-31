package com.example.viewmodel

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.BatchRepository
import com.example.data.ConnectionPreferencesRepository
import com.example.data.RecipeRepository
import com.example.data.RoastDatabase
import com.example.modbus.ConnectionConfig
import com.example.modbus.ConnectionState
import com.example.modbus.ControlMode
import com.example.modbus.DiagnosticsStats
import com.example.modbus.ModbusExceptionResponse
import com.example.modbus.ModbusRegisterMap
import com.example.modbus.ModbusTcpClient
import com.example.modbus.OperationFeedback
import com.example.modbus.PacketDirection
import com.example.modbus.PacketLogEntry
import com.example.modbus.RecipeStep
import com.example.modbus.RoastBatchRecord
import com.example.modbus.RoastEvent
import com.example.modbus.RoastEventType
import com.example.modbus.RoastRecipe
import com.example.modbus.RoasterCommand
import com.example.modbus.RoasterTelemetry
import com.example.modbus.SafetySimulatorTransport
import com.example.modbus.TelemetrySample
import com.example.web.LocalWebControlServer
import com.example.web.LocalWebControlServer.Companion.toRecipeSteps
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.atomic.AtomicLong

class RoasterViewModel(application: Application) : AndroidViewModel(application) {
    private val db = RoastDatabase.getInstance(application)
    private val prefsRepo = ConnectionPreferencesRepository(application)
    private val recipeRepo = RecipeRepository(db.recipeDao())
    private val batchRepo = BatchRepository(db.roastBatchDao())

    private val logIdCounter = AtomicLong(1L)
    private val maxLogEntries = 80
    private val maxChartSamples = 3600 // Full 60-minute roast at 1 sample/sec without truncation
    private var rttSumMs = 0L
    private var rttSamples = 0L
    private var pollJob: Job? = null
    private var simModeActive = false
    private var sawRoastingAfterStart = false

    private val _activeControlMode = MutableStateFlow(ControlMode.MANUAL)
    val activeControlMode: StateFlow<ControlMode> = _activeControlMode.asStateFlow()

    private val _lockedRunMode = MutableStateFlow<ControlMode?>(null)
    val lockedRunMode: StateFlow<ControlMode?> = _lockedRunMode.asStateFlow()

    private val _connectionConfig = MutableStateFlow(ConnectionConfig())
    val connectionConfig: StateFlow<ConnectionConfig> = _connectionConfig.asStateFlow()

    private val _connectionState = MutableStateFlow<ConnectionState>(ConnectionState.Disconnected)
    val connectionState: StateFlow<ConnectionState> = _connectionState.asStateFlow()

    private val _isSimulationEnabled = MutableStateFlow(false)
    val isSimulationEnabled: StateFlow<Boolean> = _isSimulationEnabled.asStateFlow()

    private val _isWebServerEnabled = MutableStateFlow(false)
    val isWebServerEnabled: StateFlow<Boolean> = _isWebServerEnabled.asStateFlow()

    private val _webServerUrl = MutableStateFlow<String?>(null)
    val webServerUrl: StateFlow<String?> = _webServerUrl.asStateFlow()

    private val _telemetry = MutableStateFlow(RoasterTelemetry())
    val telemetry: StateFlow<RoasterTelemetry> = _telemetry.asStateFlow()

    private val _manualHistory = MutableStateFlow<List<TelemetrySample>>(emptyList())
    val manualHistory: StateFlow<List<TelemetrySample>> = _manualHistory.asStateFlow()

    private val _autoHistory = MutableStateFlow<List<TelemetrySample>>(emptyList())
    val autoHistory: StateFlow<List<TelemetrySample>> = _autoHistory.asStateFlow()

    private val _manualRoastEvents = MutableStateFlow<Map<RoastEventType, RoastEvent>>(emptyMap())
    val manualRoastEvents: StateFlow<Map<RoastEventType, RoastEvent>> = _manualRoastEvents.asStateFlow()

    private val _autoRoastEvents = MutableStateFlow<Map<RoastEventType, RoastEvent>>(emptyMap())
    val autoRoastEvents: StateFlow<Map<RoastEventType, RoastEvent>> = _autoRoastEvents.asStateFlow()

    private val _batchHistory = MutableStateFlow<List<RoastBatchRecord>>(emptyList())
    val batchHistory: StateFlow<List<RoastBatchRecord>> = _batchHistory.asStateFlow()

    private val _packetLogs = MutableStateFlow<List<PacketLogEntry>>(emptyList())
    val packetLogs: StateFlow<List<PacketLogEntry>> = _packetLogs.asStateFlow()

    private val _isLogPaused = MutableStateFlow(false)
    val isLogPaused: StateFlow<Boolean> = _isLogPaused.asStateFlow()

    private val _diagnostics = MutableStateFlow(DiagnosticsStats())
    val diagnostics: StateFlow<DiagnosticsStats> = _diagnostics.asStateFlow()

    private val _manualSvDraft = MutableStateFlow(190)
    val manualSvDraft: StateFlow<Int> = _manualSvDraft.asStateFlow()

    private val _manualAirDraft = MutableStateFlow(50)
    val manualAirDraft: StateFlow<Int> = _manualAirDraft.asStateFlow()

    private val _activePulseLabel = MutableStateFlow<String?>(null)
    val activePulseLabel: StateFlow<String?> = _activePulseLabel.asStateFlow()

    private val _feedback = MutableStateFlow<OperationFeedback?>(null)
    val feedback: StateFlow<OperationFeedback?> = _feedback.asStateFlow()

    private val _recipes = MutableStateFlow<List<RoastRecipe>>(emptyList())
    val recipes: StateFlow<List<RoastRecipe>> = _recipes.asStateFlow()

    private val _editingRecipe = MutableStateFlow(createEmptyRecipe())
    val editingRecipe: StateFlow<RoastRecipe> = _editingRecipe.asStateFlow()

    private val _isSyncingRecipe = MutableStateFlow(false)
    val isSyncingRecipe: StateFlow<Boolean> = _isSyncingRecipe.asStateFlow()

    private val modbusClient = ModbusTcpClient { dir, fn, hex, detail, rtt ->
        recordPacket(dir, fn, hex, detail, rtt)
    }

    private val simulator = SafetySimulatorTransport { dir, fn, hex, detail, rtt ->
        recordPacket(dir, fn, hex, detail, rtt)
    }

    private val webServer = LocalWebControlServer(
        context = application.applicationContext,
        port = LocalWebControlServer.DEFAULT_PORT,
        onGetState = { buildWebStateJson() },
        onApiAction = { path, body -> handleWebApiAction(path, body) }
    )

    init {
        viewModelScope.launch {
            val saved = prefsRepo.configFlow.first()
            _connectionConfig.value = saved
        }
        viewModelScope.launch {
            recipeRepo.ensureStarterPresets()
            recipeRepo.recipesFlow.collect { list ->
                _recipes.value = list
                if (_editingRecipe.value.id == 0L && _editingRecipe.value.name == "新烘焙配方" && list.isNotEmpty()) {
                    _editingRecipe.value = list.first()
                }
            }
        }
        viewModelScope.launch {
            batchRepo.batchesFlow.collect { list ->
                _batchHistory.value = list
            }
        }
    }

    fun updateConnectionConfig(transform: (ConnectionConfig) -> ConnectionConfig) {
        val updated = transform(_connectionConfig.value).copy(
            pollWordCount = ModbusRegisterMap.POLL_WORDS_WITH_DROP_AIR,
            pollIntervalMs = 500L
        )
        _connectionConfig.value = updated
        viewModelScope.launch {
            prefsRepo.saveConfig(updated)
        }
    }

    fun selectControlMode(mode: ControlMode) {
        val locked = _lockedRunMode.value
        if (locked != null && locked != mode) {
            val msg = if (locked == ControlMode.MANUAL) {
                "手動烘焙執行中，已鎖定自動頁面"
            } else {
                "自動烘焙執行中，已鎖定手動頁面"
            }
            emitFeedback(OperationFeedback.Warning(msg))
            return
        }
        _activeControlMode.value = mode
    }

    fun saveConfigExplicit(config: ConnectionConfig) {
        val fixed = config.copy(
            pollWordCount = ModbusRegisterMap.POLL_WORDS_WITH_DROP_AIR,
            pollIntervalMs = 500L
        )
        _connectionConfig.value = fixed
        viewModelScope.launch {
            prefsRepo.saveConfig(fixed)
            emitFeedback(OperationFeedback.Success("已儲存連線設定"))
        }
    }

    fun connect() {
        val cfg = _connectionConfig.value
        if (!simModeActive) {
            if (!cfg.isValidIp) {
                emitFeedback(OperationFeedback.Failure("請輸入有效的設備 IP 位址"))
                return
            }
            if (!cfg.isValidPort) {
                emitFeedback(OperationFeedback.Failure("連接埠必須介於 1 ~ 65535"))
                return
            }
            if (!cfg.isValidUnitId) {
                emitFeedback(OperationFeedback.Failure("設備站號必須介於 0 ~ 247"))
                return
            }
        }

        pollJob?.cancel()
        pollJob = viewModelScope.launch {
            if (simModeActive) {
                _connectionState.value = ConnectionState.Connected(
                    target = "本機示範模式",
                    isSimulated = true
                )
                emitFeedback(OperationFeedback.Warning("已啟動示範模式（供離線預覽與操作演練）"))
                runPollingLoop(simulated = true)
            } else {
                val target = "${cfg.ip.trim()}:${cfg.port}"
                _connectionState.value = ConnectionState.Connecting(target)
                val connResult = modbusClient.connect(cfg)
                if (connResult.isFailure) {
                    val msg = "無法連線至烘豆機，請確認網路與設備電源"
                    _connectionState.value = ConnectionState.Error(msg)
                    emitFeedback(OperationFeedback.Failure(msg))
                    return@launch
                }
                _connectionState.value = ConnectionState.Connected(target, isSimulated = false)
                emitFeedback(OperationFeedback.Success("已連線至烘豆機"))
                runPollingLoop(simulated = false)
            }
        }
    }

    fun disconnect() {
        pollJob?.cancel()
        pollJob = null
        val wasSimulated = simModeActive
        _lockedRunMode.value = null
        sawRoastingAfterStart = false
        _connectionState.value = ConnectionState.Disconnected
        if (!wasSimulated) {
            viewModelScope.launch {
                modbusClient.disconnect()
            }
        }
        emitFeedback(OperationFeedback.Success("已中斷連線"))
    }

    fun setSimulationMode(enabled: Boolean) {
        if (simModeActive == enabled) return
        simModeActive = enabled
        _isSimulationEnabled.value = enabled
        _lockedRunMode.value = null
        sawRoastingAfterStart = false
        pollJob?.cancel()
        pollJob = null

        // Abort any hanging TCP socket immediately off the main thread without blocking simulator startup
        viewModelScope.launch(kotlinx.coroutines.Dispatchers.IO) {
            modbusClient.forceClose()
        }

        if (!enabled) {
            _connectionState.value = ConnectionState.Disconnected
            _telemetry.value = RoasterTelemetry()
            clearAllHistoriesAndEvents()
            emitFeedback(OperationFeedback.Success("已切回實機連線模式"))
        } else {
            clearAllHistoriesAndEvents()
            simulator.seedRecipe(_editingRecipe.value.steps)
            connect()
        }
    }

    fun toggleSimulatedVfdFault() {
        if (!simModeActive) return
        simulator.toggleVfdFaultForTest()
        emitFeedback(OperationFeedback.Warning("已切換變頻器異常測試警示"))
    }

    fun setWebServerEnabled(enabled: Boolean) {
        if (enabled) {
            val result = webServer.start()
            if (result.isSuccess) {
                val url = result.getOrThrow()
                _isWebServerEnabled.value = true
                _webServerUrl.value = url
                emitFeedback(OperationFeedback.Success("已開啟手機網頁控制：$url"))
            } else {
                _isWebServerEnabled.value = false
                _webServerUrl.value = null
                emitFeedback(OperationFeedback.Failure("無法啟動網頁伺服器 (Port ${LocalWebControlServer.DEFAULT_PORT})"))
            }
        } else {
            webServer.stop()
            _isWebServerEnabled.value = false
            _webServerUrl.value = null
            emitFeedback(OperationFeedback.Success("已關閉手機網頁控制伺服器"))
        }
    }

    private fun buildWebStateJson(): JSONObject {
        val cfg = _connectionConfig.value
        val connObj = when (val cs = _connectionState.value) {
            ConnectionState.Disconnected -> JSONObject().put("status", "disconnected").put("target", "").put("isSimulated", false).put("message", "")
            is ConnectionState.Connecting -> JSONObject().put("status", "connecting").put("target", cs.target).put("isSimulated", false).put("message", "")
            is ConnectionState.Connected -> JSONObject().put("status", "connected").put("target", cs.target).put("isSimulated", cs.isSimulated).put("message", "")
            is ConnectionState.Error -> JSONObject().put("status", "error").put("target", "").put("isSimulated", false).put("message", cs.message)
        }
        val t = _telemetry.value
        val telemetryObj = JSONObject()
            .put("hasData", t.hasData)
            .put("btCelsius", t.btCelsius)
            .put("statusFlags", t.statusFlags)
            .put("airflow", t.airflow)
            .put("sv", t.sv)
            .put("manualAirPercent", t.manualAirPercent)
            .put("totalSeconds", t.totalSeconds)
            .put("stepSeconds", t.stepSeconds)
            .put("stepNumber", t.stepNumber)
            .put("actualSv", t.actualSv)
            .put("dropAirReadback", t.dropAirReadback ?: JSONObject.NULL)
            .put("rorCelsiusPerMin", t.rorCelsiusPerMin ?: JSONObject.NULL)

        fun samplesToJson(list: List<TelemetrySample>): JSONArray {
            val arr = JSONArray()
            list.takeLast(600).forEach { s ->
                arr.put(
                    JSONObject()
                        .put("elapsedSeconds", s.elapsedSeconds)
                        .put("btCelsius", s.btCelsius)
                        .put("sv", s.sv)
                        .put("actualSv", s.actualSv)
                        .put("airflow", s.airflow)
                        .put("timestampMs", s.timestampMs)
                )
            }
            return arr
        }

        fun eventsToJson(map: Map<RoastEventType, RoastEvent>): JSONObject {
            val obj = JSONObject()
            map.forEach { (k, v) ->
                obj.put(
                    k.name,
                    JSONObject()
                        .put("type", v.type.name)
                        .put("elapsedSeconds", v.elapsedSeconds)
                        .put("btCelsius", v.btCelsius)
                        .put("recordedAtMs", v.recordedAtMs)
                )
            }
            return obj
        }

        val recipesArr = JSONArray()
        _recipes.value.forEach { r ->
            val stepsArr = JSONArray()
            r.steps.forEach { st ->
                stepsArr.put(
                    JSONObject()
                        .put("stepNumber", st.stepNumber)
                        .put("sv", st.sv)
                        .put("timeSeconds", st.timeSeconds)
                        .put("airPercent", st.airPercent)
                )
            }
            recipesArr.put(
                JSONObject()
                    .put("id", r.id)
                    .put("name", r.name)
                    .put("description", r.description)
                    .put("steps", stepsArr)
            )
        }

        val batchesArr = JSONArray()
        _batchHistory.value.forEach { b ->
            batchesArr.put(
                JSONObject()
                    .put("id", b.id)
                    .put("batchName", b.batchName)
                    .put("recipeName", b.recipeName)
                    .put("createdAtMs", b.createdAtMs)
                    .put("totalSeconds", b.totalSeconds)
                    .put("dropTempCelsius", b.dropTempCelsius)
                    .put("yellowingSeconds", b.yellowingSeconds ?: JSONObject.NULL)
                    .put("yellowingTempCelsius", b.yellowingTempCelsius ?: JSONObject.NULL)
                    .put("firstCrackSeconds", b.firstCrackSeconds ?: JSONObject.NULL)
                    .put("firstCrackTempCelsius", b.firstCrackTempCelsius ?: JSONObject.NULL)
                    .put("dtrPercent", b.dtrPercent ?: JSONObject.NULL)
                    .put("samplesSummary", samplesToJson(b.samplesSummary.takeLast(120)))
            )
        }

        val diag = _diagnostics.value
        val logsArr = JSONArray()
        _packetLogs.value.take(30).forEach { l ->
            logsArr.put(
                JSONObject()
                    .put("id", l.id)
                    .put("timestampMs", l.timestampMs)
                    .put("direction", l.direction.name)
                    .put("functionLabel", l.functionLabel)
                    .put("detail", l.detail)
                    .put("rttMs", l.rttMs ?: JSONObject.NULL)
            )
        }

        return JSONObject()
            .put(
                "connectionConfig",
                JSONObject()
                    .put("ip", cfg.ip)
                    .put("port", cfg.port)
                    .put("unitId", cfg.unitId)
                    .put("dropAirPercent", cfg.dropAirPercent)
            )
            .put("connectionState", connObj)
            .put("isSimulationEnabled", _isSimulationEnabled.value)
            .put("activeControlMode", _activeControlMode.value.name)
            .put("lockedRunMode", _lockedRunMode.value?.name ?: JSONObject.NULL)
            .put("telemetry", telemetryObj)
            .put("manualSvDraft", _manualSvDraft.value)
            .put("manualAirDraft", _manualAirDraft.value)
            .put("manualHistory", samplesToJson(_manualHistory.value))
            .put("autoHistory", samplesToJson(_autoHistory.value))
            .put("manualEvents", eventsToJson(_manualRoastEvents.value))
            .put("autoEvents", eventsToJson(_autoRoastEvents.value))
            .put("recipes", recipesArr)
            .put("batches", batchesArr)
            .put(
                "diagnostics",
                JSONObject()
                    .put("txCount", diag.txCount)
                    .put("rxCount", diag.rxCount)
                    .put("errorCount", diag.errorCount)
                    .put("lastRttMs", diag.lastRttMs)
                    .put("avgRttMs", diag.avgRttMs)
            )
            .put("packetLogs", logsArr)
    }

    private fun handleWebApiAction(path: String, body: JSONObject): JSONObject {
        when (path) {
            "/api/connect" -> {
                val cfg = _connectionConfig.value.copy(
                    ip = body.optString("ip", _connectionConfig.value.ip).trim(),
                    port = body.optInt("port", _connectionConfig.value.port).coerceIn(1, 65535),
                    unitId = body.optInt("unitId", _connectionConfig.value.unitId).coerceIn(0, 247)
                )
                saveConfigExplicit(cfg)
                connect()
            }
            "/api/disconnect" -> disconnect()
            "/api/sim" -> setSimulationMode(body.optBoolean("enabled", false))
            "/api/sim/fault" -> toggleSimulatedVfdFault()
            "/api/mode" -> {
                val mode = if (body.optString("mode") == "AUTO") ControlMode.AUTO else ControlMode.MANUAL
                selectControlMode(mode)
            }
            "/api/command" -> {
                val cmdName = body.optString("command")
                val cmd = RoasterCommand.entries.firstOrNull { it.name == cmdName }
                    ?: return JSONObject().put("ok", false).put("message", "無效指令")
                sendCommand(cmd)
            }
            "/api/manual/sv" -> writeManualSv(body.optInt("value", _manualSvDraft.value))
            "/api/manual/air" -> writeManualAir(body.optInt("value", _manualAirDraft.value))
            "/api/drop-air" -> writeDropAirPercent(body.optInt("value", _connectionConfig.value.dropAirPercent))
            "/api/recipe/sync" -> {
                val recipeObj = body.optJSONObject("recipe")
                if (recipeObj != null) {
                    val stepsArr = recipeObj.optJSONArray("steps")
                    val steps = stepsArr?.toRecipeSteps() ?: _editingRecipe.value.steps
                    _editingRecipe.update {
                        it.copy(
                            name = recipeObj.optString("name", it.name),
                            steps = steps
                        )
                    }
                }
                val dropAir = body.optInt("dropAirPercent", _connectionConfig.value.dropAirPercent)
                updateConnectionConfig { it.copy(dropAirPercent = dropAir.coerceIn(0, 100)) }
                syncRecipeToPlc()
            }
            "/api/recipe/read" -> {
                if (_connectionState.value !is ConnectionState.Connected) {
                    return JSONObject().put("ok", false).put("message", "請先連線烘豆機")
                }
                val cfg = _connectionConfig.value
                val res = kotlinx.coroutines.runBlocking {
                    if (simModeActive) {
                        Result.success(simulator.readRecipe(cfg.unitId))
                    } else {
                        modbusClient.readHoldingRegisters(
                            unitId = cfg.unitId,
                            startAddress = ModbusRegisterMap.ADDR_RECIPE_START,
                            quantity = ModbusRegisterMap.RECIPE_TOTAL_WORDS
                        ).map { ModbusRegisterMap.unpackRecipeRegisters(it) }
                    }
                }
                if (res.isFailure) {
                    return JSONObject().put("ok", false).put("message", "讀取配方失敗")
                }
                val steps = res.getOrThrow()
                _editingRecipe.update {
                    it.copy(
                        id = 0L,
                        name = "設備現行配方",
                        description = "從烘豆機讀回之現行曲線設定",
                        steps = steps
                    )
                }
                val stepsArr = JSONArray()
                steps.forEach { st ->
                    stepsArr.put(
                        JSONObject()
                            .put("stepNumber", st.stepNumber)
                            .put("sv", st.sv)
                            .put("timeSeconds", st.timeSeconds)
                            .put("airPercent", st.airPercent)
                    )
                }
                return JSONObject().put("ok", true).put("steps", stepsArr)
            }
            "/api/events/mark" -> {
                val typeName = body.optString("type")
                val type = RoastEventType.entries.firstOrNull { it.name == typeName }
                    ?: return JSONObject().put("ok", false)
                recordRoastEvent(type)
            }
            "/api/history/clear" -> clearChartHistory()
            "/api/recipes/save" -> {
                val id = body.optLong("id", 0L)
                val name = body.optString("name", "新烘焙配方").trim().ifEmpty { "未命名配方" }
                val desc = body.optString("description", "")
                val steps = body.optJSONArray("steps")?.toRecipeSteps() ?: _editingRecipe.value.steps
                _editingRecipe.value = RoastRecipe(id = id, name = name, description = desc, steps = steps)
                saveEditingRecipe()
            }
            "/api/recipes/delete" -> {
                val id = body.optLong("id", 0L)
                val target = _recipes.value.firstOrNull { it.id == id }
                if (target != null) deleteRecipe(target)
            }
            "/api/batches/save" -> {
                val name = body.optString("batchName", "烘焙批次")
                saveCurrentBatch(name)
            }
            "/api/batches/delete" -> {
                val id = body.optLong("id", 0L)
                if (id > 0L) deleteBatch(id)
            }
            else -> return JSONObject().put("ok", false).put("message", "Unknown API")
        }
        return JSONObject().put("ok", true)
    }

    private suspend fun runPollingLoop(simulated: Boolean) {
        var consecutiveErrors = 0
        while (viewModelScope.isActive) {
            val cfg = _connectionConfig.value
            val result = if (simulated) {
                runCatching { simulator.pollHoldingRegisters(cfg.unitId, ModbusRegisterMap.POLL_WORDS_WITH_DROP_AIR) }
            } else {
                modbusClient.readHoldingRegisters(
                    unitId = cfg.unitId,
                    startAddress = ModbusRegisterMap.POLL_START_ADDRESS,
                    quantity = ModbusRegisterMap.POLL_WORDS_WITH_DROP_AIR
                )
            }

            if (result.isSuccess) {
                consecutiveErrors = 0
                applyPolledRegisters(result.getOrThrow())
            } else {
                val ex = result.exceptionOrNull()
                val isAddrErr = ex is ModbusExceptionResponse && ex.exceptionCode == 0x02
                consecutiveErrors += 1
                if (isAddrErr) {
                    val msg = "設備通訊不相容，請確認烘豆機型號或聯繫技術人員"
                    _connectionState.value = ConnectionState.Error(msg, isAddressOutOfBounds = true)
                    emitFeedback(OperationFeedback.Failure(msg))
                    break
                }
                if (!simulated && (consecutiveErrors >= 3 || !modbusClient.isConnected)) {
                    val msg = "與烘豆機的連線已中斷"
                    _connectionState.value = ConnectionState.Error(msg)
                    emitFeedback(OperationFeedback.Failure(msg))
                    break
                }
            }
            delay(500L)
        }
    }

    private fun applyPolledRegisters(words: IntArray) {
        if (words.size < 10) return
        val now = System.currentTimeMillis()
        val btRaw = ModbusRegisterMap.toSignedShort(words[ModbusRegisterMap.OFFSET_BT_X10])
        val bt = btRaw / 10.0
        val statusFlags = words[ModbusRegisterMap.OFFSET_STATUS_FLAGS]
        val cmdReg = words[ModbusRegisterMap.OFFSET_COMMAND]
        val air = words[ModbusRegisterMap.OFFSET_AIR]
        val sv = words[ModbusRegisterMap.OFFSET_SV]
        val manualAir = words[ModbusRegisterMap.OFFSET_MANUAL_AIR]
        val totalSec = words[ModbusRegisterMap.OFFSET_TOTAL_SECONDS]
        val stepSec = words[ModbusRegisterMap.OFFSET_STEP_SECONDS]
        val stepNo = words[ModbusRegisterMap.OFFSET_STEP_NUMBER]
        val actualSv = words[ModbusRegisterMap.OFFSET_ACTUAL_SV]
        val dropAirReadback = words.getOrNull(ModbusRegisterMap.OFFSET_DROP_AIR)

        val isRoastingNow = (statusFlags and ModbusRegisterMap.FLAG_ROASTING) != 0
        val targetMode = _lockedRunMode.value ?: _activeControlMode.value
        val targetHistory = historyFlowFor(targetMode)
        val shouldRecordCurve = _lockedRunMode.value != null || isRoastingNow
        val previousSamples = targetHistory.value
        val updatedSamples = if (shouldRecordCurve) {
            val newSample = TelemetrySample(
                elapsedSeconds = totalSec,
                btCelsius = bt,
                sv = sv,
                actualSv = if (targetMode == ControlMode.MANUAL) sv else actualSv,
                airflow = if (targetMode == ControlMode.MANUAL) manualAir else air,
                timestampMs = now
            )
            val shouldAppend = previousSamples.isEmpty() ||
                (now - previousSamples.last().timestampMs >= 800L) ||
                totalSec != previousSamples.last().elapsedSeconds
            val next = if (shouldAppend) {
                (previousSamples + newSample).takeLast(maxChartSamples)
            } else {
                previousSamples
            }
            targetHistory.value = next
            next
        } else {
            previousSamples
        }

        val ror = if (shouldRecordCurve) computeRor(updatedSamples, bt, now) else null
        val wasFirstData = !_telemetry.value.hasData
        _telemetry.value = RoasterTelemetry(
            hasData = true,
            rawRegisters = words.toList(),
            btCelsius = bt,
            statusFlags = statusFlags,
            commandRegister = cmdReg,
            airflow = air,
            sv = sv,
            manualAirPercent = manualAir,
            totalSeconds = totalSec,
            stepSeconds = stepSec,
            stepNumber = stepNo,
            actualSv = actualSv,
            dropAirReadback = dropAirReadback,
            rorCelsiusPerMin = ror,
            lastUpdatedMs = now
        )

        if (wasFirstData) {
            _manualSvDraft.value = sv.coerceIn(ModbusRegisterMap.MIN_SV, ModbusRegisterMap.MAX_SV)
            _manualAirDraft.value = manualAir.coerceIn(ModbusRegisterMap.MIN_AIR, ModbusRegisterMap.MAX_AIR)
        }

        if (_lockedRunMode.value != null) {
            if (isRoastingNow) {
                sawRoastingAfterStart = true
            } else if (sawRoastingAfterStart) {
                _lockedRunMode.value = null
                sawRoastingAfterStart = false
            }
        }
    }

    private fun computeRor(samples: List<TelemetrySample>, currentBt: Double, nowMs: Long): Double? {
        if (samples.size < 3) return null
        val ref = samples.lastOrNull { (nowMs - it.timestampMs) in 12_000L..65_000L } ?: samples.first()
        val dtSec = (nowMs - ref.timestampMs) / 1000.0
        if (dtSec < 5.0) return null
        return ((currentBt - ref.btCelsius) / dtSec) * 60.0
    }

    fun recordRoastEvent(type: RoastEventType) {
        val t = _telemetry.value
        if (!t.hasData) {
            emitFeedback(OperationFeedback.Warning("請先連線烘豆機後再標記${type.shortLabel}"))
            return
        }
        val mode = _activeControlMode.value
        val event = RoastEvent(
            type = type,
            elapsedSeconds = t.totalSeconds,
            btCelsius = t.btCelsius,
            recordedAtMs = System.currentTimeMillis()
        )
        eventsFlowFor(mode).update { it + (type to event) }
        emitFeedback(
            OperationFeedback.Success(
                "已標記${type.shortLabel}：${formatClock(event.elapsedSeconds)} / ${"%.1f".format(event.btCelsius)}°C"
            )
        )
    }

    fun removeRoastEvent(type: RoastEventType) {
        eventsFlowFor(_activeControlMode.value).update { it - type }
    }

    fun clearRoastEvents() {
        eventsFlowFor(_activeControlMode.value).value = emptyMap()
        emitFeedback(OperationFeedback.Success("已清除本次轉黃、一爆與下豆標記"))
    }

    fun computeCurrentDtrPercent(mode: ControlMode = _activeControlMode.value): Double? {
        val events = eventsFlowFor(mode).value
        val fc = events[RoastEventType.FIRST_CRACK] ?: return null
        val samples = historyFlowFor(mode).value
        val endSec = events[RoastEventType.DROP]?.elapsedSeconds
            ?: samples.lastOrNull()?.elapsedSeconds
            ?: _telemetry.value.totalSeconds
        if (endSec <= fc.elapsedSeconds || endSec <= 0) return null
        return ((endSec - fc.elapsedSeconds).toDouble() / endSec.toDouble()) * 100.0
    }

    fun saveCurrentBatch(batchName: String) {
        val mode = _activeControlMode.value
        val events = eventsFlowFor(mode).value
        val samples = historyFlowFor(mode).value
        val t = _telemetry.value
        val dropEvent = events[RoastEventType.DROP]
        val yellowing = events[RoastEventType.YELLOWING]
        val firstCrack = events[RoastEventType.FIRST_CRACK]
        val totalSec = dropEvent?.elapsedSeconds ?: samples.lastOrNull()?.elapsedSeconds ?: t.totalSeconds
        val dropTemp = dropEvent?.btCelsius ?: samples.lastOrNull()?.btCelsius ?: t.btCelsius
        if (samples.isEmpty() && events.isEmpty()) {
            emitFeedback(OperationFeedback.Warning("尚無${mode.label}烘焙曲線資料可供儲存"))
            return
        }
        val dtr = if (firstCrack != null && totalSec > firstCrack.elapsedSeconds && totalSec > 0) {
            ((totalSec - firstCrack.elapsedSeconds).toDouble() / totalSec.toDouble()) * 100.0
        } else null

        val safeName = batchName.trim().ifEmpty { "烘焙批次" }
        val recipeLabel = if (mode == ControlMode.MANUAL) "手動模式" else _editingRecipe.value.name
        val record = RoastBatchRecord(
            batchName = safeName,
            recipeName = recipeLabel,
            totalSeconds = totalSec,
            dropTempCelsius = dropTemp,
            yellowingSeconds = yellowing?.elapsedSeconds,
            yellowingTempCelsius = yellowing?.btCelsius,
            firstCrackSeconds = firstCrack?.elapsedSeconds,
            firstCrackTempCelsius = firstCrack?.btCelsius,
            dtrPercent = dtr,
            samplesSummary = samples
        )
        viewModelScope.launch {
            batchRepo.saveBatch(record)
            emitFeedback(OperationFeedback.Success("已儲存烘焙紀錄「$safeName」"))
        }
    }

    fun deleteBatch(id: Long) {
        viewModelScope.launch {
            batchRepo.deleteBatch(id)
            emitFeedback(OperationFeedback.Success("已刪除烘焙紀錄"))
        }
    }

    fun sendCommand(command: RoasterCommand) {
        if (_connectionState.value !is ConnectionState.Connected) {
            emitFeedback(OperationFeedback.Warning("請先連線烘豆機"))
            return
        }
        val locked = _lockedRunMode.value
        if (command == RoasterCommand.DROP_START && locked == null && !_telemetry.value.isRoasting) {
            emitFeedback(OperationFeedback.Warning("請先按下手動開始或自動開始，再執行下豆開始"))
            return
        }
        if (command == RoasterCommand.MANUAL_START || command == RoasterCommand.AUTO_START) {
            if (locked != null) {
                val msg = when {
                    command == RoasterCommand.AUTO_START && locked == ControlMode.MANUAL ->
                        "手動烘焙執行中，無法執行自動開始"
                    command == RoasterCommand.MANUAL_START && locked == ControlMode.AUTO ->
                        "自動烘焙執行中，無法執行手動開始"
                    else -> "${locked.label}執行中，請先停止後再重新開始"
                }
                emitFeedback(OperationFeedback.Warning(msg))
                return
            }
            // Lock immediately to prevent duplicate taps during the 40ms pulse command
            val targetMode = if (command == RoasterCommand.MANUAL_START) ControlMode.MANUAL else ControlMode.AUTO
            _lockedRunMode.value = targetMode
            _activeControlMode.value = targetMode
            sawRoastingAfterStart = false
        }
        viewModelScope.launch {
            _activePulseLabel.value = "${command.label}指令傳送中…"
            val cfg = _connectionConfig.value
            val result = if (simModeActive) {
                if (command == RoasterCommand.AUTO_START) {
                    simulator.seedRecipe(_editingRecipe.value.steps)
                }
                simulator.sendPulseCommand(cfg.unitId, command.code, command.label)
                Result.success(Unit)
            } else {
                modbusClient.sendPulseCommand(cfg.unitId, command.code, command.label)
            }
            if (result.isSuccess) {
                when (command) {
                    RoasterCommand.MANUAL_START -> {
                        _manualHistory.value = emptyList()
                        _manualRoastEvents.value = emptyMap()
                        _lockedRunMode.value = ControlMode.MANUAL
                        _activeControlMode.value = ControlMode.MANUAL
                        sawRoastingAfterStart = false
                    }
                    RoasterCommand.AUTO_START -> {
                        _autoHistory.value = emptyList()
                        _autoRoastEvents.value = emptyMap()
                        _lockedRunMode.value = ControlMode.AUTO
                        _activeControlMode.value = ControlMode.AUTO
                        sawRoastingAfterStart = false
                    }
                    RoasterCommand.MANUAL_STOP -> {
                        if (_lockedRunMode.value == ControlMode.MANUAL) {
                            _lockedRunMode.value = null
                            sawRoastingAfterStart = false
                        }
                    }
                    RoasterCommand.AUTO_STOP -> {
                        if (_lockedRunMode.value == ControlMode.AUTO) {
                            _lockedRunMode.value = null
                            sawRoastingAfterStart = false
                        }
                    }
                    else -> Unit
                }
                emitFeedback(OperationFeedback.Success("已執行「${command.label}」"))
            } else {
                if (command == RoasterCommand.MANUAL_START || command == RoasterCommand.AUTO_START) {
                    _lockedRunMode.value = null
                    sawRoastingAfterStart = false
                }
                emitFeedback(OperationFeedback.Failure("操作失敗，請檢查連線狀態"))
            }
            delay(250L)
            _activePulseLabel.value = null
        }
    }

    fun updateManualSvDraft(value: Int) {
        _manualSvDraft.value = value.coerceIn(ModbusRegisterMap.MIN_SV, ModbusRegisterMap.MAX_SV)
    }

    fun updateManualAirDraft(value: Int) {
        _manualAirDraft.value = value.coerceIn(ModbusRegisterMap.MIN_AIR, ModbusRegisterMap.MAX_AIR)
    }

    fun writeManualSv(value: Int = _manualSvDraft.value) {
        val clamped = value.coerceIn(ModbusRegisterMap.MIN_SV, ModbusRegisterMap.MAX_SV)
        _manualSvDraft.value = clamped
        if (_connectionState.value !is ConnectionState.Connected) {
            emitFeedback(OperationFeedback.Warning("請先連線烘豆機"))
            return
        }
        viewModelScope.launch {
            val cfg = _connectionConfig.value
            val res = if (simModeActive) {
                simulator.writeManualSv(cfg.unitId, clamped)
                Result.success(Unit)
            } else {
                modbusClient.writeMultipleRegisters(
                    unitId = cfg.unitId,
                    startAddress = ModbusRegisterMap.ADDR_MANUAL_SV,
                    values = intArrayOf(clamped),
                    label = "手動溫度設定 $clamped°C"
                )
            }
            if (res.isSuccess) {
                emitFeedback(OperationFeedback.Success("已套用手動設定溫度 $clamped°C"))
            } else {
                emitFeedback(OperationFeedback.Failure("設定溫度套用失敗"))
            }
        }
    }

    fun writeManualAir(value: Int = _manualAirDraft.value) {
        val clamped = value.coerceIn(ModbusRegisterMap.MIN_AIR, ModbusRegisterMap.MAX_AIR)
        _manualAirDraft.value = clamped
        if (_connectionState.value !is ConnectionState.Connected) {
            emitFeedback(OperationFeedback.Warning("請先連線烘豆機"))
            return
        }
        viewModelScope.launch {
            val cfg = _connectionConfig.value
            val res = if (simModeActive) {
                simulator.writeManualAir(cfg.unitId, clamped)
                Result.success(Unit)
            } else {
                modbusClient.writeMultipleRegisters(
                    unitId = cfg.unitId,
                    startAddress = ModbusRegisterMap.ADDR_MANUAL_AIR,
                    values = intArrayOf(clamped),
                    label = "手動風量設定 $clamped%"
                )
            }
            if (res.isSuccess) {
                emitFeedback(OperationFeedback.Success("已套用手動風量 $clamped%"))
            } else {
                emitFeedback(OperationFeedback.Failure("風量設定套用失敗"))
            }
        }
    }

    fun writeDropAirPercent(airPercent: Int) {
        val clamped = airPercent.coerceIn(
            ModbusRegisterMap.MIN_AIR,
            ModbusRegisterMap.MAX_AIR
        )
        updateConnectionConfig { it.copy(dropAirPercent = clamped) }
        if (_connectionState.value !is ConnectionState.Connected) {
            emitFeedback(OperationFeedback.Warning("已儲存下豆風量 $clamped%，連線後即可套用"))
            return
        }
        viewModelScope.launch {
            val cfg = _connectionConfig.value
            val res = if (simModeActive) {
                simulator.writeDropAir(cfg.unitId, clamped)
                Result.success(Unit)
            } else {
                modbusClient.writeMultipleRegisters(
                    unitId = cfg.unitId,
                    startAddress = ModbusRegisterMap.ADDR_DROP_AIR,
                    values = intArrayOf(clamped),
                    label = "下豆風量設定 $clamped%"
                )
            }
            if (res.isSuccess) {
                emitFeedback(OperationFeedback.Success("已套用下豆風量 $clamped%"))
            } else {
                emitFeedback(OperationFeedback.Failure("下豆風量套用失敗，請確認連線狀態"))
            }
        }
    }

    fun selectRecipe(recipe: RoastRecipe) {
        _editingRecipe.value = recipe
    }

    fun createNewRecipe() {
        _editingRecipe.value = createEmptyRecipe()
    }

    fun updateEditingRecipeMeta(name: String, description: String) {
        _editingRecipe.update { it.copy(name = name, description = description) }
    }

    fun updateEditingStep(stepIndex: Int, sv: Int? = null, timeSeconds: Int? = null, airPercent: Int? = null) {
        _editingRecipe.update { current ->
            val updatedSteps = current.steps.mapIndexed { idx, step ->
                if (idx != stepIndex) step
                else step.copy(
                    sv = (sv ?: step.sv).coerceIn(ModbusRegisterMap.MIN_SV, ModbusRegisterMap.MAX_SV),
                    timeSeconds = (timeSeconds ?: step.timeSeconds).coerceIn(
                        ModbusRegisterMap.MIN_STEP_TIME,
                        ModbusRegisterMap.MAX_STEP_TIME
                    ),
                    airPercent = (airPercent ?: step.airPercent).coerceIn(
                        ModbusRegisterMap.MIN_AIR,
                        ModbusRegisterMap.MAX_AIR
                    )
                )
            }
            current.copy(steps = updatedSteps)
        }
    }

    fun saveEditingRecipe() {
        val current = _editingRecipe.value
        val trimmedName = current.name.trim().ifEmpty { "未命名配方" }
        viewModelScope.launch {
            val savedId = recipeRepo.saveRecipe(current.copy(name = trimmedName))
            _editingRecipe.update { it.copy(id = savedId, name = trimmedName) }
            emitFeedback(OperationFeedback.Success("已儲存配方「$trimmedName」"))
        }
    }

    fun deleteRecipe(recipe: RoastRecipe) {
        if (recipe.id == 0L) return
        viewModelScope.launch {
            recipeRepo.deleteRecipe(recipe.id)
            emitFeedback(OperationFeedback.Success("已刪除配方「${recipe.name}」"))
            if (_editingRecipe.value.id == recipe.id) {
                val next = _recipes.value.firstOrNull { it.id != recipe.id }
                _editingRecipe.value = next ?: createEmptyRecipe()
            }
        }
    }

    fun syncRecipeToPlc() {
        if (_connectionState.value !is ConnectionState.Connected) {
            emitFeedback(OperationFeedback.Warning("請先連線烘豆機再傳送配方"))
            return
        }
        val recipe = _editingRecipe.value
        val packed = ModbusRegisterMap.packRecipeRegisters(recipe.steps)
        viewModelScope.launch {
            _isSyncingRecipe.value = true
            val cfg = _connectionConfig.value
            val res = if (simModeActive) {
                simulator.writeRecipe(cfg.unitId, recipe.steps)
                simulator.writeDropAir(cfg.unitId, cfg.dropAirPercent)
                Result.success(Unit)
            } else {
                val recipeRes = modbusClient.writeMultipleRegisters(
                    unitId = cfg.unitId,
                    startAddress = ModbusRegisterMap.ADDR_RECIPE_START,
                    values = packed,
                    label = "同步烘焙配方「${recipe.name}」"
                )
                if (recipeRes.isSuccess) {
                    modbusClient.writeMultipleRegisters(
                        unitId = cfg.unitId,
                        startAddress = ModbusRegisterMap.ADDR_DROP_AIR,
                        values = intArrayOf(cfg.dropAirPercent.coerceIn(ModbusRegisterMap.MIN_AIR, ModbusRegisterMap.MAX_AIR)),
                        label = "同步下豆風量 ${cfg.dropAirPercent}%"
                    )
                } else {
                    recipeRes
                }
            }
            _isSyncingRecipe.value = false
            if (res.isSuccess) {
                emitFeedback(OperationFeedback.Success("已傳送配方「${recipe.name}」與下豆風量 ${cfg.dropAirPercent}% 至烘豆機"))
            } else {
                emitFeedback(OperationFeedback.Failure("配方傳送失敗，請確認連線狀態"))
            }
        }
    }

    fun readRecipeFromPlc() {
        if (_connectionState.value !is ConnectionState.Connected) {
            emitFeedback(OperationFeedback.Warning("請先連線烘豆機"))
            return
        }
        viewModelScope.launch {
            _isSyncingRecipe.value = true
            val cfg = _connectionConfig.value
            val res = if (simModeActive) {
                Result.success(simulator.readRecipe(cfg.unitId))
            } else {
                modbusClient.readHoldingRegisters(
                    unitId = cfg.unitId,
                    startAddress = ModbusRegisterMap.ADDR_RECIPE_START,
                    quantity = ModbusRegisterMap.RECIPE_TOTAL_WORDS
                ).map { ModbusRegisterMap.unpackRecipeRegisters(it) }
            }
            _isSyncingRecipe.value = false
            if (res.isSuccess) {
                val steps = res.getOrThrow()
                _editingRecipe.update {
                    it.copy(
                        id = 0L,
                        name = "設備現行配方",
                        description = "從烘豆機讀回之現行曲線設定",
                        steps = steps
                    )
                }
                emitFeedback(OperationFeedback.Success("已從烘豆機讀取現行配方"))
            } else {
                emitFeedback(OperationFeedback.Failure("讀取配方失敗"))
            }
        }
    }

    fun clearChartHistory() {
        val mode = _activeControlMode.value
        historyFlowFor(mode).value = emptyList()
        eventsFlowFor(mode).value = emptyMap()
        if (simModeActive && _lockedRunMode.value == null) simulator.resetRoastTimer()
        emitFeedback(OperationFeedback.Success("已重設${mode.label}曲線與標記"))
    }

    private fun historyFlowFor(mode: ControlMode): MutableStateFlow<List<TelemetrySample>> =
        if (mode == ControlMode.MANUAL) _manualHistory else _autoHistory

    private fun eventsFlowFor(mode: ControlMode): MutableStateFlow<Map<RoastEventType, RoastEvent>> =
        if (mode == ControlMode.MANUAL) _manualRoastEvents else _autoRoastEvents

    private fun clearAllHistoriesAndEvents() {
        _manualHistory.value = emptyList()
        _autoHistory.value = emptyList()
        _manualRoastEvents.value = emptyMap()
        _autoRoastEvents.value = emptyMap()
    }

    fun toggleLogPause() {
        _isLogPaused.update { !it }
    }

    fun clearPacketLogs() {
        _packetLogs.value = emptyList()
        rttSumMs = 0L
        rttSamples = 0L
        _diagnostics.value = DiagnosticsStats()
    }

    fun clearFeedback() {
        _feedback.value = null
    }

    private fun emitFeedback(feedback: OperationFeedback) {
        _feedback.value = feedback
    }

    private fun recordPacket(
        direction: PacketDirection,
        fnLabel: String,
        hexPayload: String,
        detail: String,
        rttMs: Long?
    ) {
        _diagnostics.update { stats ->
            var tx = stats.txCount
            var rx = stats.rxCount
            var err = stats.errorCount
            var lastErr = stats.lastError
            when (direction) {
                PacketDirection.TX, PacketDirection.RST -> tx += 1
                PacketDirection.RX -> rx += 1
                PacketDirection.ERR -> {
                    err += 1
                    lastErr = "通訊異常"
                }
                PacketDirection.INFO -> {}
            }
            var avg = stats.avgRttMs
            var lastRtt = stats.lastRttMs
            if (rttMs != null) {
                rttSumMs += rttMs
                rttSamples += 1
                avg = rttSumMs / rttSamples
                lastRtt = rttMs
            }
            stats.copy(
                txCount = tx,
                rxCount = rx,
                errorCount = err,
                lastRttMs = lastRtt,
                avgRttMs = avg,
                lastError = lastErr
            )
        }

        if (_isLogPaused.value) return
        val cleanEntry = PacketLogEntry(
            id = logIdCounter.getAndIncrement(),
            timestampMs = System.currentTimeMillis(),
            direction = direction,
            functionLabel = fnLabel,
            hexPayload = hexPayload,
            detail = detail,
            rttMs = rttMs
        )
        _packetLogs.update { current ->
            (listOf(cleanEntry) + current).take(maxLogEntries)
        }
    }

    private fun formatClock(seconds: Int): String {
        val safe = seconds.coerceAtLeast(0)
        return "%02d:%02d".format(safe / 60, safe % 60)
    }

    private fun createEmptyRecipe(): RoastRecipe = RoastRecipe(
        id = 0L,
        name = "新烘焙配方",
        description = "10 步自動烘焙曲線",
        steps = (1..ModbusRegisterMap.RECIPE_STEP_COUNT).map { stepNo ->
            RecipeStep(stepNumber = stepNo, sv = 0, timeSeconds = 0, airPercent = 0)
        }
    )

    override fun onCleared() {
        webServer.stop()
        pollJob?.cancel()
        super.onCleared()
    }
}
