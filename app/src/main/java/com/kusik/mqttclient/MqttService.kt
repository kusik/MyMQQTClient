package com.kusik.mqttclient

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.location.Location
import android.os.Build
import android.os.IBinder
import android.os.Looper
import android.util.Log
import androidx.core.app.NotificationCompat
import com.google.android.gms.location.*
import com.google.android.gms.maps.model.LatLng
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import org.eclipse.paho.client.mqttv3.*
import org.eclipse.paho.client.mqttv3.persist.MemoryPersistence
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import javax.net.ssl.SSLSocketFactory

enum class MqttConnectionStatus {
    DISCONNECTED, CONNECTING, CONNECTED, ERROR
}

data class MqttLogEntry(
    val timestamp: String,
    val topic: String,
    val message: String,
    val isSent: Boolean
)

class MqttService : Service() {

    private var mqttClient: MqttAsyncClient? = null
    private lateinit var fusedLocationClient: FusedLocationProviderClient
    private var locationCallback: LocationCallback? = null
    private val serviceScope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private lateinit var dataStoreManager: DataStoreManager
    private lateinit var database: AppDatabase
    private var currentIntervalMinutes: Int = -1
    private var lastSavedLocation: Location? = null

    companion object {
        const val ACTION_SEND_DATA_NOW = "com.kusik.mqttclient.ACTION_SEND_DATA_NOW"

        private val _connectionStatus = MutableStateFlow(MqttConnectionStatus.DISCONNECTED)
        val connectionStatus: StateFlow<MqttConnectionStatus> = _connectionStatus.asStateFlow()

        private val _errorMessage = MutableStateFlow<String?>(null)
        val errorMessage: StateFlow<String?> = _errorMessage.asStateFlow()

        private val _messageLogs = MutableStateFlow<List<MqttLogEntry>>(emptyList())
        val messageLogs: StateFlow<List<MqttLogEntry>> = _messageLogs.asStateFlow()

        private val _locationHistory = MutableStateFlow<List<LatLng>>(emptyList())
        val locationHistory: StateFlow<List<LatLng>> = _locationHistory.asStateFlow()

        fun clearLogs() {
            _messageLogs.value = emptyList()
            _locationHistory.value = emptyList()
        }
    }

    override fun onCreate() {
        super.onCreate()
        dataStoreManager = DataStoreManager(this)
        database = AppDatabase.getDatabase(this)
        fusedLocationClient = LocationServices.getFusedLocationProviderClient(this)
        
        createNotificationChannel()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(1, createNotification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION)
        } else {
            startForeground(1, createNotification())
        }

        serviceScope.launch {
            val initialConfig = dataStoreManager.mqttConfigFlow.first()
            connectMqtt(initialConfig)
            
            dataStoreManager.mqttConfigFlow
                .map { it.sendIntervalMinutes }
                .distinctUntilChanged()
                .collect { newInterval ->
                    if (newInterval != currentIntervalMinutes) {
                        currentIntervalMinutes = newInterval
                        startLocationUpdates(newInterval)
                    }
                }
        }
    }

    private fun addLogAndSave(topic: String, message: String, isSent: Boolean) {
        val timestamp = System.currentTimeMillis()
        val sdf = SimpleDateFormat("HH:mm:ss", Locale.getDefault())
        val entry = MqttLogEntry(sdf.format(Date(timestamp)), topic, message, isSent)
        
        val currentList = _messageLogs.value.toMutableList()
        currentList.add(0, entry)
        if (currentList.size > 50) currentList.removeAt(currentList.size - 1)
        _messageLogs.value = currentList

        try {
            val json = JSONObject(message)
            if (json.has("lat") && json.has("lon")) {
                val lat = json.getDouble("lat")
                val lon = json.getDouble("lon")
                
                // Update live history
                val latLng = LatLng(lat, lon)
                val currentHistory = _locationHistory.value.toMutableList()
                currentHistory.add(latLng)
                if (currentHistory.size > 100) currentHistory.removeAt(0)
                _locationHistory.value = currentHistory

                // Save to SQL Database
                serviceScope.launch {
                    database.locationDao().insert(
                        LocationEntity(
                            latitude = lat,
                            longitude = lon,
                            timestamp = timestamp,
                            topic = topic,
                            isSent = isSent
                        )
                    )
                }
            }
        } catch (e: Exception) {
            Log.e("MqttService", "Error parsing location JSON", e)
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_SEND_DATA_NOW) {
            triggerManualUpdate()
        }
        return START_STICKY
    }

    private fun triggerManualUpdate() {
        try {
            fusedLocationClient.lastLocation.addOnSuccessListener { location ->
                location?.let {
                    handleNewLocation(it)
                } ?: run {
                    val singleRequest = LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, 1000)
                        .setMaxUpdates(1)
                        .build()
                    
                    val singleCallback = object : LocationCallback() {
                        override fun onLocationResult(result: LocationResult) {
                            result.lastLocation?.let {
                                handleNewLocation(it)
                            }
                            fusedLocationClient.removeLocationUpdates(this)
                        }
                    }
                    try {
                        fusedLocationClient.requestLocationUpdates(singleRequest, singleCallback, Looper.getMainLooper())
                    } catch (e: SecurityException) {
                        Log.e("MqttService", "Security exception during manual update", e)
                    }
                }
            }
        } catch (e: SecurityException) {
            Log.e("MqttService", "Location permission missing for manual update", e)
        }
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                "mqtt_service_channel",
                "MQTT Location Service",
                NotificationManager.IMPORTANCE_LOW
            )
            val manager = getSystemService(NotificationManager::class.java)
            manager?.createNotificationChannel(channel)
        }
    }

    private fun createNotification(): Notification {
        val statusText = when (connectionStatus.value) {
            MqttConnectionStatus.CONNECTED -> "Connected"
            MqttConnectionStatus.CONNECTING -> "Connecting..."
            MqttConnectionStatus.ERROR -> "Connection Error"
            else -> "Disconnected"
        }
        
        return NotificationCompat.Builder(this, "mqtt_service_channel")
            .setContentTitle("MQTT Service - $statusText")
            .setContentText("Periodic location updates enabled")
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setOngoing(true)
            .build()
    }

    private fun updateNotification() {
        val notificationManager = getSystemService(NotificationManager::class.java)
        notificationManager?.notify(1, createNotification())
    }

    private fun connectMqtt(config: MqttConfig) {
        try {
            _connectionStatus.value = MqttConnectionStatus.CONNECTING
            _errorMessage.value = null
            updateNotification()

            mqttClient = MqttAsyncClient(config.brokerUrl, config.clientId, MemoryPersistence())
            val options = MqttConnectOptions().apply {
                isAutomaticReconnect = true
                isCleanSession = true
                
                config.username?.let { userName = it }
                config.password?.let { password = it.toCharArray() }

                if (config.brokerUrl.startsWith("ssl://")) {
                    socketFactory = SSLSocketFactory.getDefault()
                }
            }

            mqttClient?.setCallback(object : MqttCallbackExtended {
                override fun connectComplete(reconnect: Boolean, serverURI: String?) {
                    _connectionStatus.value = MqttConnectionStatus.CONNECTED
                    _errorMessage.value = null
                    updateNotification()
                    mqttClient?.subscribe(config.topic, 1)
                }

                override fun connectionLost(cause: Throwable?) {
                    _connectionStatus.value = MqttConnectionStatus.DISCONNECTED
                    _errorMessage.value = cause?.message ?: "Connection lost"
                    updateNotification()
                }

                override fun messageArrived(topic: String?, message: MqttMessage?) {
                    topic?.let { t ->
                        message?.let { m ->
                            addLogAndSave(t, m.toString(), false)
                        }
                    }
                }

                override fun deliveryComplete(token: IMqttDeliveryToken?) {}
            })

            mqttClient?.connect(options, null, object : IMqttActionListener {
                override fun onSuccess(asyncActionToken: IMqttToken?) {
                }

                override fun onFailure(asyncActionToken: IMqttToken?, exception: Throwable?) {
                    _connectionStatus.value = MqttConnectionStatus.ERROR
                    _errorMessage.value = exception?.message ?: "Failed to initiate connect"
                    updateNotification()
                }
            })
        } catch (e: Exception) {
            _connectionStatus.value = MqttConnectionStatus.ERROR
            _errorMessage.value = e.message ?: "Error connecting to MQTT"
            updateNotification()
        }
    }

    private fun startLocationUpdates(intervalMinutes: Int) {
        locationCallback?.let { fusedLocationClient.removeLocationUpdates(it) }

        val intervalMillis = intervalMinutes * 60 * 1000L
        val locationRequest = LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, intervalMillis)
            .setMinUpdateIntervalMillis(intervalMillis / 2)
            .build()

        val callback = object : LocationCallback() {
            override fun onLocationResult(locationResult: LocationResult) {
                locationResult.lastLocation?.let { location ->
                    handleNewLocation(location)
                }
            }
        }
        locationCallback = callback

        try {
            fusedLocationClient.requestLocationUpdates(
                locationRequest,
                callback,
                Looper.getMainLooper()
            )
        } catch (e: SecurityException) {
            Log.e("MqttService", "Location permission missing", e)
        }
    }

    private fun handleNewLocation(location: Location) {
        val lastLoc = lastSavedLocation
        if (lastLoc == null || location.distanceTo(lastLoc) >= 100f) {
            lastSavedLocation = location
            publishLocation(location.latitude, location.longitude)
        } else {
            Log.d("MqttService", "Location change less than 100m, skipping publish. Distance: ${location.distanceTo(lastLoc)}m")
        }
    }

    private fun publishLocation(lat: Double, lon: Double) {
        serviceScope.launch {
            val config = dataStoreManager.mqttConfigFlow.first()
            val payload = "{\"lat\": $lat, \"lon\": $lon, \"timestamp\": ${System.currentTimeMillis()}}"
            val message = MqttMessage(payload.toByteArray()).apply {
                qos = 1
            }
            try {
                if (mqttClient?.isConnected == true) {
                    mqttClient?.publish(config.topic, message)
                    addLogAndSave(config.topic, payload, true)
                }
            } catch (e: Exception) {
                Log.e("MqttService", "Error publishing location", e)
            }
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        super.onDestroy()
        _connectionStatus.value = MqttConnectionStatus.DISCONNECTED
        _errorMessage.value = null
        serviceScope.cancel()
        try {
            mqttClient?.disconnect()
            mqttClient?.close()
        } catch (e: Exception) {
        }
        locationCallback?.let { fusedLocationClient.removeLocationUpdates(it) }
    }
}
