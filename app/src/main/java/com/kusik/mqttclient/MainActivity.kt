package com.kusik.mqttclient

import android.Manifest
import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.content.Intent
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Place
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.lifecycleScope
import com.kusik.mqttclient.ui.theme.MyMQTTClientTheme
import com.google.android.gms.maps.model.BitmapDescriptorFactory
import com.google.android.gms.maps.model.CameraPosition
import com.google.android.gms.maps.model.LatLng
import com.google.maps.android.compose.*
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        
        val dataStoreManager = DataStoreManager(this)
        lifecycleScope.launch {
            dataStoreManager.ensureUniqueId()
        }

        setContent {
            MyMQTTClientTheme {
                MainApp()
            }
        }
    }
}

sealed class Screen(val route: String, val icon: ImageVector, val label: String) {
    object Settings : Screen("settings", Icons.Default.Settings, "Settings")
    object Browser : Screen("browser", Icons.AutoMirrored.Filled.List, "Browser")
    object Map : Screen("map", Icons.Default.Place, "Map")
}

@Composable
fun MainApp() {
    var currentScreen by remember { mutableStateOf<Screen>(Screen.Settings) }

    Scaffold(
        bottomBar = {
            NavigationBar {
                listOf(Screen.Settings, Screen.Map, Screen.Browser).forEach { screen ->
                    NavigationBarItem(
                        icon = { Icon(screen.icon, contentDescription = screen.label) },
                        label = { Text(screen.label) },
                        selected = currentScreen == screen,
                        onClick = { currentScreen = screen }
                    )
                }
            }
        }
    ) { innerPadding ->
        Box(modifier = Modifier.padding(innerPadding)) {
            when (currentScreen) {
                is Screen.Settings -> MqttSetupScreen()
                is Screen.Browser -> MqttBrowserScreen()
                is Screen.Map -> MqttMapScreen()
            }
        }
    }
}

@Composable
fun MqttMapScreen() {
    val context = LocalContext.current
    val database = remember { AppDatabase.getDatabase(context) }
    val sdf = remember { SimpleDateFormat("MMM dd, HH:mm:ss", Locale.getDefault()) }
    
    var startTime by remember { mutableStateOf(System.currentTimeMillis() - 24 * 60 * 60 * 1000) } // Default last 24h
    var endTime by remember { mutableStateOf(System.currentTimeMillis()) }
    
    val history by database.locationDao().getLocationsInTimerange(startTime, endTime).collectAsState(initial = emptyList())
    val liveHistory by MqttService.locationHistory.collectAsState()
    
    // Create MapPoint data class to hold LatLng and Timestamp
    data class MapPoint(val latLng: LatLng, val timestamp: Long)

    val mapPoints = remember(history, liveHistory) {
        val historyPoints = history.map { MapPoint(LatLng(it.latitude, it.longitude), it.timestamp) }
        val livePoints = liveHistory.map { MapPoint(it, System.currentTimeMillis()) }
        (historyPoints + livePoints).sortedBy { it.timestamp }
    }

    val cameraPositionState = rememberCameraPositionState {
        position = CameraPosition.fromLatLngZoom(
            mapPoints.lastOrNull()?.latLng ?: LatLng(47.4979, 19.0402),
            if (mapPoints.isEmpty()) 10f else 15f
        )
    }

    Column(modifier = Modifier.fillMaxSize()) {
        // Time Range Pickers
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(8.dp),
            horizontalArrangement = Arrangement.SpaceEvenly
        ) {
            TimeRangeButton("From", startTime) { startTime = it }
            TimeRangeButton("To", endTime) { endTime = it }
        }

        Box(modifier = Modifier.weight(1f)) {
            GoogleMap(
                modifier = Modifier.fillMaxSize(),
                cameraPositionState = cameraPositionState,
                properties = MapProperties(isMyLocationEnabled = true),
                uiSettings = MapUiSettings(zoomControlsEnabled = true)
            ) {
                if (mapPoints.size >= 2) {
                    Polyline(
                        points = mapPoints.map { it.latLng },
                        color = Color.Blue,
                        width = 10f
                    )
                }
                
                mapPoints.forEachIndexed { index, point ->
                    val isLast = index == mapPoints.size - 1
                    Marker(
                        state = MarkerState(position = point.latLng),
                        title = if (isLast) "Current Position" else "Recorded Point",
                        snippet = "Time: ${sdf.format(Date(point.timestamp))}",
                        icon = if (isLast) BitmapDescriptorFactory.defaultMarker(BitmapDescriptorFactory.HUE_RED) 
                               else BitmapDescriptorFactory.defaultMarker(BitmapDescriptorFactory.HUE_AZURE)
                    )
                }
            }

            if (mapPoints.isEmpty()) {
                Card(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .padding(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.8f))
                ) {
                    Text(
                        "No data for this time range.",
                        modifier = Modifier.padding(16.dp),
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
            }
        }
    }
}

@Composable
fun TimeRangeButton(label: String, timestamp: Long, onTimeSelected: (Long) -> Unit) {
    val context = LocalContext.current
    val calendar = remember(timestamp) { Calendar.getInstance().apply { timeInMillis = timestamp } }
    val sdf = SimpleDateFormat("MMM dd, HH:mm", Locale.getDefault())

    OutlinedButton(
        onClick = {
            DatePickerDialog(context, { _, year, month, day ->
                TimePickerDialog(context, { _, hour, minute ->
                    val result = Calendar.getInstance().apply {
                        set(year, month, day, hour, minute)
                    }.timeInMillis
                    onTimeSelected(result)
                }, calendar.get(Calendar.HOUR_OF_DAY), calendar.get(Calendar.MINUTE), true).show()
            }, calendar.get(Calendar.YEAR), calendar.get(Calendar.MONTH), calendar.get(Calendar.DAY_OF_MONTH)).show()
        },
        modifier = Modifier.padding(4.dp)
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(label, style = MaterialTheme.typography.labelSmall)
            Text(sdf.format(Date(timestamp)), style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
fun MqttSetupScreen() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val dataStoreManager = remember { DataStoreManager(context) }
    val config by dataStoreManager.mqttConfigFlow.collectAsState(initial = MqttConfig())
    val connectionStatus by MqttService.connectionStatus.collectAsState()
    val errorMessage by MqttService.errorMessage.collectAsState()

    var brokerUrl by remember { mutableStateOf("") }
    var topic by remember { mutableStateOf("") }
    var clientId by remember { mutableStateOf("") }
    var username by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var sendInterval by remember { mutableStateOf(5) }

    var isConnectionSettingsExpanded by remember { mutableStateOf(false) }

    LaunchedEffect(config) {
        brokerUrl = config.brokerUrl
        topic = config.topic
        clientId = config.clientId
        username = config.username ?: ""
        password = config.password ?: ""
        sendInterval = config.sendIntervalMinutes
    }

    val permissionsToRequest = mutableListOf(
        Manifest.permission.ACCESS_FINE_LOCATION,
        Manifest.permission.ACCESS_COARSE_LOCATION
    ).apply {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            add(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    val launcher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { permissions ->
        if (permissions.values.all { it }) {
            context.startForegroundService(Intent(context, MqttService::class.java))
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp)
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
            modifier = Modifier.fillMaxWidth()
        ) {
            Text("MQTT Setup", style = MaterialTheme.typography.headlineMedium)
            ConnectionIndicator(status = connectionStatus)
        }

        errorMessage?.let { error ->
            Card(
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.errorContainer,
                    contentColor = MaterialTheme.colorScheme.error
                ),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = error,
                    modifier = Modifier.padding(12.dp),
                    style = MaterialTheme.typography.bodySmall
                )
            }
        }

        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(8.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
        ) {
            Column {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { isConnectionSettingsExpanded = !isConnectionSettingsExpanded }
                        .padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = if (isConnectionSettingsExpanded) Icons.Default.KeyboardArrowDown else Icons.AutoMirrored.Filled.KeyboardArrowRight,
                            contentDescription = null
                        )
                        Spacer(Modifier.width(8.dp))
                        Text("Connection Details", fontWeight = FontWeight.Bold)
                    }
                    if (!isConnectionSettingsExpanded) {
                        Text(brokerUrl.split("//").last().take(20) + "...", style = MaterialTheme.typography.labelSmall, color = Color.Gray)
                    }
                }

                AnimatedVisibility(visible = isConnectionSettingsExpanded) {
                    Column(
                        modifier = Modifier.padding(start = 12.dp, end = 12.dp, bottom = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedTextField(
                            value = brokerUrl,
                            onValueChange = { brokerUrl = it },
                            label = { Text("Broker URL (ssl://...)") },
                            modifier = Modifier.fillMaxWidth()
                        )

                        OutlinedTextField(
                            value = username,
                            onValueChange = { username = it },
                            label = { Text("Username") },
                            modifier = Modifier.fillMaxWidth()
                        )

                        OutlinedTextField(
                            value = password,
                            onValueChange = { password = it },
                            label = { Text("Password") },
                            visualTransformation = PasswordVisualTransformation(),
                            modifier = Modifier.fillMaxWidth()
                        )

                        OutlinedTextField(
                            value = clientId,
                            onValueChange = { clientId = it },
                            label = { Text("Client ID") },
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }
        }

        OutlinedTextField(
            value = topic,
            onValueChange = { topic = it },
            label = { Text("Topic") },
            modifier = Modifier.fillMaxWidth()
        )

        Text("Update Interval: $sendInterval minutes", style = MaterialTheme.typography.labelLarge)
        Slider(
            value = sendInterval.toFloat(),
            onValueChange = { sendInterval = it.toInt() },
            valueRange = 1f..60f,
            steps = 59
        )

        Button(
            onClick = {
                scope.launch {
                    dataStoreManager.saveConfig(
                        MqttConfig(brokerUrl, topic, clientId, username, password, sendInterval)
                    )
                    launcher.launch(permissionsToRequest.toTypedArray())
                }
            },
            modifier = Modifier.fillMaxWidth()
        ) {
            Text("Save & Start Service")
        }

        if (connectionStatus == MqttConnectionStatus.CONNECTED) {
            Button(
                onClick = {
                    val intent = Intent(context, MqttService::class.java).apply {
                        action = MqttService.ACTION_SEND_DATA_NOW
                    }
                    context.startService(intent)
                },
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.secondary)
            ) {
                Icon(Icons.AutoMirrored.Filled.Send, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text("Send Location Now")
            }
        }

        Button(
            onClick = {
                context.stopService(Intent(context, MqttService::class.java))
            },
            modifier = Modifier.fillMaxWidth(),
            colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
        ) {
            Text("Stop Service")
        }
    }
}

@Composable
fun MqttBrowserScreen() {
    val context = LocalContext.current
    val logs by MqttService.messageLogs.collectAsState()
    val connectionStatus by MqttService.connectionStatus.collectAsState()
    
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically) {
            Text("MQTT Browser", style = MaterialTheme.typography.headlineMedium)
            Row {
                if (connectionStatus == MqttConnectionStatus.CONNECTED) {
                    IconButton(onClick = {
                        val intent = Intent(context, MqttService::class.java).apply {
                            action = MqttService.ACTION_SEND_DATA_NOW
                        }
                        context.startService(intent)
                    }) {
                        Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "Send now", tint = MaterialTheme.colorScheme.primary)
                    }
                }
                IconButton(onClick = { MqttService.clearLogs() }) {
                    Icon(Icons.Default.Clear, contentDescription = "Clear logs")
                }
            }
        }

        Spacer(modifier = Modifier.height(16.dp))

        if (logs.isEmpty()) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text("No data flow detected yet...", color = Color.Gray)
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(logs) { log ->
                    LogItem(log)
                }
            }
        }
    }
}

@Composable
fun LogItem(log: MqttLogEntry) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(8.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (log.isSent) 
                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.3f) 
            else 
                MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.3f)
        )
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = if (log.isSent) "⬆ SENT" else "⬇ RECEIVED",
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    color = if (log.isSent) Color(0xFF1B5E20) else Color(0xFF0D47A1)
                )
                Text(
                    text = log.timestamp,
                    style = MaterialTheme.typography.labelSmall,
                    color = Color.Gray
                )
            }
            Text(
                text = "Topic: ${log.topic}",
                style = MaterialTheme.typography.bodySmall,
                fontWeight = FontWeight.Medium,
                modifier = Modifier.padding(vertical = 4.dp)
            )
            Text(
                text = log.message,
                style = MaterialTheme.typography.bodyMedium,
                fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace,
                fontSize = 12.sp
            )
        }
    }
}

@Composable
fun ConnectionIndicator(status: MqttConnectionStatus) {
    val color = when (status) {
        MqttConnectionStatus.CONNECTED -> Color.Green
        MqttConnectionStatus.CONNECTING -> Color.Yellow
        MqttConnectionStatus.ERROR -> Color.Red
        MqttConnectionStatus.DISCONNECTED -> Color.Gray
    }

    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            modifier = Modifier
                .size(12.dp)
                .background(color, shape = CircleShape)
        )
        Spacer(modifier = Modifier.width(8.dp))
        Text(
            text = status.name,
            style = MaterialTheme.typography.bodySmall,
            color = color
        )
    }
}
