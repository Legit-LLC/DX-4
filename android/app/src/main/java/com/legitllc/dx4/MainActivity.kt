package com.legitllc.dx4

import android.os.Bundle
import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.os.Handler
import android.os.Looper
import com.legitllc.dx4.modem.StreamingA0PacketReceiver
import com.legitllc.dx4.protocol.Dx4Packet
import com.legitllc.dx4.protocol.PacketCodec
import com.legitllc.dx4.audio.AudioRecordCapture
import com.legitllc.dx4.modem.StreamingAudioDspPipeline
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import java.text.DateFormat
import java.util.Date

private enum class Screen(val label: String) {
    HOME("Home"), MESSAGES("Messages"), LOCATION("GPS"), RADIO("Radio"), SETTINGS("Settings")
}

private data class Message(val body: String, val direction: String = "Draft")

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { Dx4App() }
    }
}

@Composable
private fun Dx4App() {
    var screen by remember { mutableStateOf(Screen.HOME) }
    var messages by remember { mutableStateOf(listOf<Message>()) }
    var audioRoute by remember { mutableStateOf("Acoustic coupling") }
    var receiveEnabled by remember { mutableStateOf(false) }
    var cwIdEnabled by remember { mutableStateOf(false) }

    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = androidx.compose.ui.graphics.Color(0xFF8FB7FF),
            secondary = androidx.compose.ui.graphics.Color(0xFF80CBC4),
            background = androidx.compose.ui.graphics.Color(0xFF101318),
            surface = androidx.compose.ui.graphics.Color(0xFF191F27)
        )
    ) {
        Scaffold(
            bottomBar = {
                NavigationBar {
                    Screen.entries.forEach { item ->
                        NavigationBarItem(
                            selected = screen == item,
                            onClick = { screen = item },
                            icon = { Text(item.label.take(1)) },
                            label = { Text(item.label) }
                        )
                    }
                }
            }
        ) { padding ->
            Surface(
                modifier = Modifier.fillMaxSize().padding(padding),
                color = MaterialTheme.colorScheme.background
            ) {
                when (screen) {
                    Screen.HOME -> HomeScreen(
                        messageCount = messages.size,
                        receiveEnabled = receiveEnabled,
                        onOpenMessages = { screen = Screen.MESSAGES },
                        onOpenRadio = { screen = Screen.RADIO }
                    )
                    Screen.MESSAGES -> MessagesScreen(
                        messages = messages,
                        onAddDraft = { body ->
                            messages = messages + Message(body)
                        }
                    )
                    Screen.LOCATION -> LocationScreen()
                    Screen.RADIO -> RadioScreen(
                        route = audioRoute,
                        onRouteChange = { audioRoute = it },
                        receiveEnabled = receiveEnabled,
                        onReceiveChange = { receiveEnabled = it },
                        onPacketReceived = { packet ->
                            val body = when (packet.type) {
                                PacketCodec.TYPE_TEXT -> String(packet.payload, Charsets.UTF_8)
                                PacketCodec.TYPE_GPS -> "GPS packet (${packet.payload.size} bytes): " +
                                    packet.payload.joinToString(" ") { "%02X".format(it.toInt() and 0xFF) }
                                PacketCodec.TYPE_ACK -> "Acknowledgement for sequence ${packet.sequence}"
                                else -> "Packet type ${packet.type} (${packet.payload.size} bytes)"
                            }
                            messages = messages + Message(body, "Received from ${packet.source}")
                        }
                    )
                    Screen.SETTINGS -> SettingsScreen(
                        cwIdEnabled = cwIdEnabled,
                        onCwIdChange = { cwIdEnabled = it }
                    )
                }
            }
        }
    }
}

@Composable
private fun PageColumn(content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier = Modifier.fillMaxSize().padding(horizontal = 20.dp, vertical = 24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
        content = content
    )
}

@Composable
private fun PageTitle(title: String, subtitle: String) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(title, fontSize = 28.sp, fontWeight = FontWeight.Bold)
        Text(subtitle, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun InfoCard(title: String, value: String, detail: String) {
    Card(shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(title, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.sp)
            Text(value, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
            Text(detail, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.sp)
        }
    }
}

@Composable
private fun HomeScreen(
    messageCount: Int,
    receiveEnabled: Boolean,
    onOpenMessages: () -> Unit,
    onOpenRadio: () -> Unit
) {
    PageColumn {
        PageTitle("DX-4", "Digital communications")
        InfoCard("MODEM", "Research build 0.1", "CP4FSK waveform laboratory connected to this app roadmap")
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(Modifier.weight(1f)) { InfoCard("MESSAGES", messageCount.toString(), "Local drafts") }
            Box(Modifier.weight(1f)) {
                InfoCard("RECEIVER", if (receiveEnabled) "Enabled" else "Standby", "Audio receive state")
            }
        }
        Button(onClick = onOpenMessages, modifier = Modifier.fillMaxWidth()) {
            Text("Open messages")
        }
        OutlinedButton(onClick = onOpenRadio, modifier = Modifier.fillMaxWidth()) {
            Text("Configure radio audio")
        }
        Text(
            "Transmit is not connected in this build. Messages remain local drafts until a validated modem and radio transport are implemented.",
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            fontSize = 13.sp
        )
    }
}

@Composable
private fun MessagesScreen(messages: List<Message>, onAddDraft: (String) -> Unit) {
    var draft by remember { mutableStateOf("") }
    PageColumn {
        PageTitle("Messages", "Compose and manage outgoing text")
        OutlinedTextField(
            value = draft,
            onValueChange = { draft = it },
            modifier = Modifier.fillMaxWidth(),
            label = { Text("Message") },
            minLines = 3
        )
        Button(
            onClick = {
                val value = draft.trim()
                if (value.isNotEmpty()) {
                    onAddDraft(value)
                    draft = ""
                }
            },
            enabled = draft.isNotBlank(),
            modifier = Modifier.fillMaxWidth()
        ) { Text("Save as draft") }
        Text("OUTBOX", fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (messages.isEmpty()) {
            Text("No messages yet. New messages are saved locally as drafts.")
        } else {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(messages) { message ->
                    Card(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(14.dp)) {
                            Text(message.body)
                            Text(message.direction, color = MaterialTheme.colorScheme.secondary, fontSize = 12.sp)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun RadioScreen(
    route: String,
    onRouteChange: (String) -> Unit,
    receiveEnabled: Boolean,
    onReceiveChange: (Boolean) -> Unit,
    onPacketReceived: (Dx4Packet) -> Unit
) {
    val context = LocalContext.current
    var captureStatus by remember { mutableStateOf("Microphone is off.") }
    var pipeline by remember { mutableStateOf(StreamingAudioDspPipeline()) }
    val packetReceiver = remember { StreamingA0PacketReceiver() }
    val mainHandler = remember { Handler(Looper.getMainLooper()) }
    val currentPacketHandler = rememberUpdatedState(onPacketReceived)
    val currentReceiveHandler = rememberUpdatedState(onReceiveChange)
    val capture = remember {
        AudioRecordCapture(
            onPcm = { pcm ->
                pipeline.feed(pcm)
                val decodedPayload = packetReceiver.feed(pcm)
                if (decodedPayload != null) {
                    try {
                        val packet = PacketCodec.decode(decodedPayload)
                        mainHandler.post {
                            currentPacketHandler.value(packet)
                            captureStatus = "A complete A0 packet passed both link and application CRC checks."
                        }
                    } catch (failure: IllegalArgumentException) {
                        mainHandler.post {
                            captureStatus = failure.message ?: "Decoded burst did not contain a valid DX-4 packet."
                        }
                    }
                }
            },
            onFailure = { message ->
                mainHandler.post {
                    captureStatus = message
                    currentReceiveHandler.value(false)
                }
            }
        )
    }

    fun stopCapture() {
        capture.stop()
        if (!pipeline.isFinished) pipeline.finish()
        packetReceiver.reset()
        captureStatus = "Microphone stopped. No RF transmission occurred."
        onReceiveChange(false)
    }

    fun startCapture() {
        try {
            pipeline = StreamingAudioDspPipeline()
            capture.start()
            captureStatus = "Capturing 48 kHz mono PCM16; streaming DSP is active."
            onReceiveChange(true)
        } catch (failure: Exception) {
            captureStatus = failure.message ?: "Unable to start microphone capture."
            onReceiveChange(false)
        }
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) startCapture()
        else {
            captureStatus = "Microphone permission was not granted."
            onReceiveChange(false)
        }
    }

    DisposableEffect(capture) {
        onDispose {
            capture.stop()
            if (!pipeline.isFinished) pipeline.finish()
            packetReceiver.reset()
            currentReceiveHandler.value(false)
        }
    }

    PageColumn {
        PageTitle("Radio interface", "Audio routing and modem controls")
        Text("Connection method", fontWeight = FontWeight.SemiBold)
        listOf("Acoustic coupling", "Wired audio").forEach { option ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                RadioButton(selected = route == option, onClick = { onRouteChange(option) })
                Text(option)
            }
        }
        HorizontalDivider()
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Receive audio", fontWeight = FontWeight.SemiBold)
                Text(
                    "Captures microphone PCM, acquires A0 bursts, verifies link and packet CRCs, and delivers decoded packets to Messages.",
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Switch(
                checked = receiveEnabled,
                onCheckedChange = { enabled ->
                    if (!enabled) {
                        stopCapture()
                    } else {
                        val granted = ContextCompat.checkSelfPermission(
                            context, Manifest.permission.RECORD_AUDIO
                        ) == PackageManager.PERMISSION_GRANTED
                        if (granted) startCapture()
                        else permissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                    }
                }
            )
        }
        InfoCard("CAPTURE STATUS", if (receiveEnabled) "Active" else "Standby", captureStatus)
        InfoCard("SELECTED ROUTE", route, "Audio capture is local; no network or RF transmit path is connected.")
        Text(
            "Receive currently uses integer-sample acquisition and fixed nominal timing. Fractional timing recovery, sample-clock tracking, and noisy real-radio validation remain outstanding. This control never keys PTT or transmits.",
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            fontSize = 13.sp
        )
    }
}

@Composable
private fun SettingsScreen(cwIdEnabled: Boolean, onCwIdChange: (Boolean) -> Unit) {
    PageColumn {
        PageTitle("Settings", "Application preferences")
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Audible Morse ID option", fontWeight = FontWeight.SemiBold)
                Text("Preference only; tone generation is not implemented.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp)
            }
            Switch(checked = cwIdEnabled, onCheckedChange = onCwIdChange)
        }
        HorizontalDivider()
        InfoCard("BUILD", "0.1.0", "Early application shell")
        InfoCard("PRIVACY", "Local only", "This build does not upload messages or location.")
    }
}


@Composable
private fun LocationScreen() {
    val context = LocalContext.current
    var status by remember { mutableStateOf("No location fix loaded") }
    var coordinates by remember { mutableStateOf<String?>(null) }
    var fixTime by remember { mutableStateOf<String?>(null) }

    fun loadLastKnownLocation() {
        val manager = context.getSystemService(Context.LOCATION_SERVICE) as LocationManager
        val candidates = manager.getProviders(true).mapNotNull { provider ->
            try {
                manager.getLastKnownLocation(provider)
            } catch (_: SecurityException) {
                null
            }
        }
        val best = candidates.maxByOrNull { it.time }
        if (best == null) {
            coordinates = null
            fixTime = null
            status = "No cached location is available. Enable device location and try again."
        } else {
            coordinates = "%.6f, %.6f".format(best.latitude, best.longitude)
            fixTime = DateFormat.getDateTimeInstance().format(Date(best.time))
            status = "Last-known device location"
        }
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { grants ->
        if (grants[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
            grants[Manifest.permission.ACCESS_COARSE_LOCATION] == true
        ) {
            loadLastKnownLocation()
        } else {
            status = "Location permission was not granted."
            coordinates = null
            fixTime = null
        }
    }

    PageColumn {
        PageTitle("GPS / GNSS", "Position information for DX-4 messages")
        InfoCard(
            "LOCATION STATUS",
            if (coordinates == null) "Unavailable" else "Fix available",
            status
        )
        if (coordinates != null) {
            InfoCard("COORDINATES", coordinates!!, "Latitude, longitude")
            InfoCard("FIX TIMESTAMP", fixTime ?: "Unknown", "Timestamp supplied by Android location provider")
        }
        Button(
            onClick = {
                val fine = ContextCompat.checkSelfPermission(
                    context, Manifest.permission.ACCESS_FINE_LOCATION
                ) == PackageManager.PERMISSION_GRANTED
                val coarse = ContextCompat.checkSelfPermission(
                    context, Manifest.permission.ACCESS_COARSE_LOCATION
                ) == PackageManager.PERMISSION_GRANTED
                if (fine || coarse) loadLastKnownLocation()
                else permissionLauncher.launch(
                    arrayOf(
                        Manifest.permission.ACCESS_FINE_LOCATION,
                        Manifest.permission.ACCESS_COARSE_LOCATION
                    )
                )
            },
            modifier = Modifier.fillMaxWidth()
        ) { Text("Get last-known location") }
        Text(
            "This reads Android's cached location only; it does not continuously track you or transmit coordinates. Fresh-fix acquisition and packet sharing are not yet implemented.",
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            fontSize = 13.sp
        )
    }
}
