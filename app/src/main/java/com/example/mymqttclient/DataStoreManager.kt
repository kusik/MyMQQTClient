package com.example.mymqttclient

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "settings")

data class MqttConfig(
    val brokerUrl: String = "ssl://f2191634956e45f2863cd12a85c9a91b.s1.eu.hivemq.cloud:8883",
    val topic: String = "location/updates",
    val clientId: String = "android_client_${(0..1000).random()}",
    val username: String? = "kusinczky",
    val password: String? = "Matekarcsi1",
    val sendIntervalMinutes: Int = 5
)

class DataStoreManager(private val context: Context) {
    companion object {
        val BROKER_URL = stringPreferencesKey("broker_url")
        val TOPIC = stringPreferencesKey("topic")
        val CLIENT_ID = stringPreferencesKey("client_id")
        val USERNAME = stringPreferencesKey("username")
        val PASSWORD = stringPreferencesKey("password")
        val SEND_INTERVAL = intPreferencesKey("send_interval")
    }

    val mqttConfigFlow: Flow<MqttConfig> = context.dataStore.data.map { preferences ->
        MqttConfig(
            brokerUrl = preferences[BROKER_URL] ?: "test.mqqtbroker.com:8883",
            topic = preferences[TOPIC] ?: "location/updates",
            clientId = preferences[CLIENT_ID] ?: "android_client_${(0..1000).random()}",
            username = preferences[USERNAME] ?: "user",
            password = preferences[PASSWORD] ?: "password",
            sendIntervalMinutes = preferences[SEND_INTERVAL] ?: 5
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
        }
    }
}
