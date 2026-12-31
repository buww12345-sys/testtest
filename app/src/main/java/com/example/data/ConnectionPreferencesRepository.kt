package com.example.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.modbus.ConnectionConfig
import com.example.modbus.ModbusRegisterMap
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.roastLinkPrefs: DataStore<Preferences> by preferencesDataStore(name = "roastlink_config")

class ConnectionPreferencesRepository(private val context: Context) {
    private object Keys {
        val IP = stringPreferencesKey("modbus_ip")
        val PORT = intPreferencesKey("modbus_port")
        val UNIT_ID = intPreferencesKey("modbus_unit_id")
        val DROP_AIR = intPreferencesKey("drop_air_percent")
        val POLL_WORDS = intPreferencesKey("poll_word_count")
        val POLL_INTERVAL_MS = longPreferencesKey("poll_interval_ms")
    }

    val configFlow: Flow<ConnectionConfig> = context.roastLinkPrefs.data.map { prefs ->
        ConnectionConfig(
            ip = prefs[Keys.IP] ?: ModbusRegisterMap.DEFAULT_IP,
            port = prefs[Keys.PORT] ?: ModbusRegisterMap.DEFAULT_PORT,
            unitId = prefs[Keys.UNIT_ID] ?: ModbusRegisterMap.DEFAULT_UNIT_ID,
            dropAirPercent = (prefs[Keys.DROP_AIR] ?: ModbusRegisterMap.DEFAULT_DROP_AIR)
                .coerceIn(ModbusRegisterMap.MIN_AIR, ModbusRegisterMap.MAX_AIR),
            pollWordCount = ModbusRegisterMap.POLL_WORDS_WITH_DROP_AIR,
            pollIntervalMs = 500L
        )
    }

    suspend fun saveConfig(config: ConnectionConfig) {
        context.roastLinkPrefs.edit { prefs ->
            prefs[Keys.IP] = config.ip.trim()
            prefs[Keys.PORT] = config.port.coerceIn(1, 65535)
            prefs[Keys.UNIT_ID] = config.unitId.coerceIn(0, 247)
            prefs[Keys.DROP_AIR] = config.dropAirPercent.coerceIn(
                ModbusRegisterMap.MIN_AIR,
                ModbusRegisterMap.MAX_AIR
            )
            prefs[Keys.POLL_WORDS] = ModbusRegisterMap.POLL_WORDS_WITH_DROP_AIR
            prefs[Keys.POLL_INTERVAL_MS] = 500L
        }
    }
}
