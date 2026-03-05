package com.kusik.mqttclient

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.util.UUID

val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "settings")

data class MqttConfig(
    val brokerUrl: String = "ssl://f2191634956e45f2863cd12a85c9a91b.s1.eu.hivemq.cloud:8883",
    val topic: String = "",
    val clientId: String = "",
    val username: String? = "guest",
    val password: String? = "Password1",
    val sendIntervalMinutes: Int = 5,
    val minDistance: Int = 100
)

class DataStoreManager(private val context: Context) {
    companion object {
        val BROKER_URL = stringPreferencesKey("broker_url")
        val TOPIC = stringPreferencesKey("topic")
        val CLIENT_ID = stringPreferencesKey("client_id")
        val USERNAME = stringPreferencesKey("username")
        val PASSWORD = stringPreferencesKey("password")
        val SEND_INTERVAL = intPreferencesKey("send_interval")
        val MIN_DISTANCE = intPreferencesKey("min_distance")
    }

    private val defaultBrokerUrl = "ssl://f2191634956e45f2863cd12a85c9a91b.s1.eu.hivemq.cloud:8883"
    private val defaultUsername = "guest"
    private val defaultPassword = "Password1"

    val mqttConfigFlow: Flow<MqttConfig> = context.dataStore.data.map { preferences ->
        MqttConfig(
            brokerUrl = preferences[BROKER_URL]?.takeIf { it.isNotBlank() } ?: defaultBrokerUrl,
            topic = preferences[TOPIC] ?: "",
            clientId = preferences[CLIENT_ID] ?: "",
            username = preferences[USERNAME]?.takeIf { it.isNotBlank() } ?: defaultUsername,
            password = preferences[PASSWORD]?.takeIf { it.isNotBlank() } ?: defaultPassword,
            sendIntervalMinutes = preferences[SEND_INTERVAL] ?: 5,
            minDistance = preferences[MIN_DISTANCE] ?: 100
        )
    }

    suspend fun saveConfig(config: MqttConfig) {
        context.dataStore.edit { preferences ->
            preferences[BROKER_URL] = config.brokerUrl
            preferences[TOPIC] = config.topic
            preferences[CLIENT_ID] = config.clientId
            config.username?.let { preferences[USERNAME] = it }
            config.password?.let { preferences[PASSWORD] = it }
            preferences[SEND_INTERVAL] = config.sendIntervalMinutes
            preferences[MIN_DISTANCE] = config.minDistance
        }
    }

    suspend fun ensureUniqueId() {
        context.dataStore.edit { preferences ->
            if (preferences[CLIENT_ID].isNullOrBlank()) {
                val newId = "android_client_${UUID.randomUUID().toString().take(8)}"
                preferences[CLIENT_ID] = newId
                if (preferences[TOPIC].isNullOrBlank()) {
                    preferences[TOPIC] = "location/updates/$newId"
                }
            }
        }
    }
}
