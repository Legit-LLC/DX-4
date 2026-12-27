package com.legitllc.dx4

import android.os.Bundle
import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.location.LocationListener
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import com.legitllc.dx4.modem.StreamingA0PacketReceiver
import com.legitllc.dx4.protocol.Dx4Packet
import com.legitllc.dx4.protocol.PacketCodec
import com.legitllc.dx4.protocol.GpsFixPayload
import com.legitllc.dx4.protocol.GpsPayloadCodec
import com.legitllc.dx4.audio.AudioRecordCapture
import com.legitllc.dx4.audio.AudioTrackTransmitter
import com.legitllc.dx4.modem.A0BurstCodec
import com.legitllc.dx4.radio.TransmissionGate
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
import kotlin.math.roundToInt

private enum class Screen(val label: String) {
    HOME("Home"), MESSAGES("Messages"), LOCATION("GPS"), RADIO("Radio"), SETTINGS("Settings")
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { Dx4App() }
    }
}

@Composable
private fun Dx4App() {
    val context = LocalContext.current
    var screen by remember { mutableStateOf(Screen.HOME) }
    val messageStore = remember(context) { MessageStore(context) }
    var messages by remember(messageStore) { mutableStateOf(messageStore.load()) }
    LaunchedEffect(messages) { messageStore.save(messages) }
    var audioRoute by remember { mutableStateOf("Acoustic coupling") }
    var receiveEnabled by remember { mutableStateOf(false) }
    var cwIdEnabled by remember { mutableStateOf(false) }
    var transmitStatus by remember { mutableStateOf("No audio transmission started.") }
    val preferences = remember(context) {
        context.getSharedPreferences("dx4_radio_timing", Context.MODE_PRIVATE)
    }
    var nextSequence by remember(preferences) {
        mutableIntStateOf(preferences.getInt("tx_next_sequence", 0))
    }
    var sourceIdPersisted by remember(preferences) {
        mutableStateOf(preferences.getString("source_id", "") ?: "")
    }
    var destinationIdPersisted by remember(preferences) {
        mutableStateOf(preferences.getString("destination_id", "") ?: "")
    }
    val bootCount = remember(context) {
        Settings.Global.getInt(context.contentResolver, Settings.Global.BOOT_COUNT, -1)
    }
    val transmissionGate = remember(preferences, bootCount) {
        val savedBootCount = preferences.getInt("tx_boot_count", -2)
        val savedLastStart = preferences.getLong("tx_last_start_elapsed_ms", -1L)
        val restoredStart = when {
            savedLastStart < 0L -> null
            savedBootCount == bootCount -> savedLastStart
            else -> 0L // Fail closed for 30 seconds after a device reboot.
        }
        TransmissionGate(
            initialLastStartMs = restoredStart,
            onStart = { elapsedMs ->
                val saved = preferences.edit()
                    .putLong("tx_last_start_elapsed_ms", elapsedMs)
                    .putInt("tx_boot_count", bootCount)
                    .commit()
                check(saved) { "Unable to persist the 30-second transmission lockout." }
            }
        )
    }
    val audioTransmitter = remember(transmissionGate) {
        AudioTrackTransmitter(transmissionGate)
    }
    val mainHandler = remember { Handler(Looper.getMainLooper()) }

    fun playPacket(packet: Dx4Packet, description: String) {
        try {
            val packetBytes = PacketCodec.encode(packet)
            val burst = A0BurstCodec.encodeSelfDescribing(packetBytes)
            if (packet.type != PacketCodec.TYPE_ACK && nextSequence == packet.sequence) {
                val next = (packet.sequence + 1) and 0xFFFF
                check(preferences.edit().putInt("tx_next_sequence", next).commit()) {
                    "Unable to persist the next packet sequence number."
                }
                nextSequence = next
            }
            transmitStatus = "Preparing ${burst.durationMilliseconds.toInt()} ms audio burst."
            Thread({
                try {
                    val result = audioTransmitter.transmit(burst.pcm16)
                    mainHandler.post {
                        when {
                            result.exceededMaximum -> {
                                transmitStatus = "Transmission gate reported an overrun; do not use this build for on-air operation."
                            }
                            result.samplesWritten == burst.pcm16.size -> {
                                transmitStatus = "Audio burst played in ${result.durationMilliseconds} ms. PTT was not controlled by the app."
                                messages = messages + Message(
                                    description,
                                    "Audio played · sequence ${packet.sequence}",
                                    packet
                                )
                            }
                            else -> {
                                transmitStatus = "Audio output stopped at the one-second limit; packet may be incomplete."
                            }
                        }
                    }
                } catch (failure: Exception) {
                    mainHandler.post {
                        transmitStatus = failure.message ?: "Audio transmission failed."
                    }
                }
            }, "DX4-AudioTransmit").apply {
                isDaemon = true
                start()
            }
        } catch (failure: Exception) {
            transmitStatus = failure.message ?: "Unable to encode this packet for A0."
        }
    }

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
                        sourceId = sourceIdPersisted,
                        destinationId = destinationIdPersisted,
                        transmitStatus = transmitStatus,
                        onSourceIdChange = { value ->
                            sourceIdPersisted = value
                            preferences.edit().putString("source_id", value).apply()
                        },
                        onDestinationIdChange = { value ->
                            destinationIdPersisted = value
                            preferences.edit().putString("destination_id", value).apply()
                        },
                        onAddDraft = { body ->
                            messages = messages + Message(body)
                        },
                        onTransmit = { body, source, destination ->
                            playPacket(
                                Dx4Packet(
                                    type = PacketCodec.TYPE_TEXT,
                                    source = source,
                                    destination = destination,
                                    sequence = nextSequence,
                                    payload = body.toByteArray(Charsets.UTF_8)
                                ),
                                body
                            )
                        },
                        onSendAck = { received ->
                            val localSource = if (received.destination != 0) {
                                received.destination
                            } else sourceIdPersisted.toIntOrNull() ?: -1
                            if (localSource !in 0..65535) {
                                transmitStatus = "Enter a valid source ID before acknowledging a broadcast packet."
                            } else {
                                playPacket(
                                    Dx4Packet(
                                        type = PacketCodec.TYPE_ACK,
                                        source = localSource,
                                        destination = received.source,
                                        sequence = received.sequence,
                                        payload = byteArrayOf()
                                    ),
                                    "ACK for sequence ${received.sequence}"
                                )
                            }
                        },
                        onResend = { packet ->
                            playPacket(packet, "Manual resend · sequence ${packet.sequence}")
                        }
                    )
                    Screen.LOCATION -> LocationScreen(
                        sourceId = sourceIdPersisted,
                        destinationId = destinationIdPersisted,
                        onSourceIdChange = { value ->
                            sourceIdPersisted = value
                            preferences.edit().putString("source_id", value).apply()
                        },
                        onDestinationIdChange = { value ->
                            destinationIdPersisted = value
                            preferences.edit().putString("destination_id", value).apply()
                        },
                        onTransmitGps = { fix, source, destination ->
                            val gpsPayload = GpsPayloadCodec.encode(
                                GpsFixPayload(
                                    latitudeE7 = (fix.latitude * 10_000_000.0).roundToInt(),
                                    longitudeE7 = (fix.longitude * 10_000_000.0).roundToInt(),
                                    accuracyCentimeters = if (fix.hasAccuracy()) {
                                        (fix.accuracy * 100.0).roundToInt().coerceIn(0, 0xFFFE)
                                    } else GpsFixPayload.UNKNOWN_ACCURACY,
                                    timestampEpochMs = fix.time.coerceAtLeast(0L)
                                )
                            )
                            playPacket(
                                Dx4Packet(
                                    type = PacketCodec.TYPE_GPS,
                                    source = source,
                                    destination = destination,
                                    sequence = nextSequence,
                                    payload = gpsPayload
                                ),
                                "GPS fix ${"%.6f".format(fix.latitude)}, ${"%.6f".format(fix.longitude)}"
                            )
                        }
                    )
                    Screen.RADIO -> RadioScreen(
                        route = audioRoute,
                        onRouteChange = { audioRoute = it },
                        receiveEnabled = receiveEnabled,
                        onReceiveChange = { receiveEnabled = it },
                        onPacketReceived = { packet ->
                            val body = when (packet.type) {
                                PacketCodec.TYPE_TEXT -> String(packet.payload, Charsets.UTF_8)
                                PacketCodec.TYPE_GPS -> try {
                                    val fix = GpsPayloadCodec.decode(packet.payload)
                                    "GPS ${"%.6f".format(fix.latitude)}, ${"%.6f".format(fix.longitude)}" +
                                        (fix.accuracyMeters?.let { " ±${"%.1f".format(it)} m" } ?: "")
                                } catch (_: IllegalArgumentException) {
                                    "Unrecognized GPS payload (${packet.payload.size} bytes)"
                                }
                                PacketCodec.TYPE_ACK -> "Acknowledgement for sequence ${packet.sequence}"
                                else -> "Packet type ${packet.type} (${packet.payload.size} bytes)"
                            }
                            if (packet.type == PacketCodec.TYPE_ACK) {
                                messages = messages.map { existing ->
                                    val sentPacket = existing.packet
                                    if (sentPacket != null &&
                                        sentPacket.type != PacketCodec.TYPE_ACK &&
                                        sentPacket.sequence == packet.sequence &&
                                        sentPacket.destination == packet.source
                                    ) {
                                        existing.copy(direction = "Acknowledged by ${packet.source}")
                                    } else existing
                                } + Message(body, "Received from ${packet.source}", packet)
                            } else {
                                messages = messages + Message(body, "Received from ${packet.source}", packet)
                            }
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
            "DX-4 audio playback is available for short text packets. Radio PTT must be operated manually; this app does not key or control the radio.",
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            fontSize = 13.sp
        )
    }
}

@Composable
private fun MessagesScreen(
    messages: List<Message>,
    sourceId: String,
    destinationId: String,
    transmitStatus: String,
    onSourceIdChange: (String) -> Unit,
    onDestinationIdChange: (String) -> Unit,
    onAddDraft: (String) -> Unit,
    onTransmit: (String, Int, Int) -> Unit,
    onSendAck: (Dx4Packet) -> Unit,
    onResend: (Dx4Packet) -> Unit
) {
    var draft by remember { mutableStateOf("") }
    val source = sourceId.toIntOrNull()
    val destination = destinationId.toIntOrNull()
    val addressesValid = source != null && source in 0..65535 &&
        destination != null && destination in 0..65535
    val draftBytes = draft.toByteArray(Charsets.UTF_8).size

    PageColumn {
        PageTitle("Messages", "Compose, save, and send short text packets")
        OutlinedTextField(
            value = draft,
            onValueChange = { draft = it },
            modifier = Modifier.fillMaxWidth(),
            label = { Text("Message (up to 46 UTF-8 bytes)") },
            minLines = 3
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                value = sourceId,
                onValueChange = { onSourceIdChange(it.filter(Char::isDigit).take(5)) },
                modifier = Modifier.weight(1f),
                label = { Text("Source ID") },
                singleLine = true
            )
            OutlinedTextField(
                value = destinationId,
                onValueChange = { onDestinationIdChange(it.filter(Char::isDigit).take(5)) },
                modifier = Modifier.weight(1f),
                label = { Text("Destination ID") },
                singleLine = true
            )
        }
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
        OutlinedButton(
            onClick = { onTransmit(draft.trim(), source!!, destination!!) },
            enabled = draft.isNotBlank() && addressesValid && draftBytes <= 46,
            modifier = Modifier.fillMaxWidth()
        ) { Text("Play DX-4 transmit audio") }
        Text(
            "Hold the radio's PTT manually before playing. The app generates audio only; it does not key PTT. The output gate enforces a 1-second maximum and a 30-second minimum start interval.",
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            fontSize = 12.sp
        )
        InfoCard("TRANSMIT STATUS", "Audio output", transmitStatus)
        if (draft.isNotEmpty()) {
            Text(
                "$draftBytes / 46 UTF-8 bytes",
                color = if (draftBytes <= 46) MaterialTheme.colorScheme.onSurfaceVariant
                    else MaterialTheme.colorScheme.error,
                fontSize = 12.sp
            )
        }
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
                            val storedPacket = message.packet
                            if (storedPacket != null && storedPacket.type != PacketCodec.TYPE_ACK) {
                                when {
                                    message.direction.startsWith("Received") -> {
                                        OutlinedButton(onClick = { onSendAck(storedPacket) }) {
                                            Text("Send ACK")
                                        }
                                    }
                                    message.direction.startsWith("Audio played") -> {
                                        OutlinedButton(onClick = { onResend(storedPacket) }) {
                                            Text("Resend (30-second gate)")
                                        }
                                    }
                                }
                            }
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
    val packetReceiver = remember { StreamingA0PacketReceiver() }
    val mainHandler = remember { Handler(Looper.getMainLooper()) }
    val currentPacketHandler = rememberUpdatedState(onPacketReceived)
    val currentReceiveHandler = rememberUpdatedState(onReceiveChange)
    val capture = remember {
        AudioRecordCapture(
            onPcm = { pcm ->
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
        packetReceiver.reset()
        captureStatus = "Microphone stopped. No RF transmission occurred."
        onReceiveChange(false)
    }

    fun startCapture() {
        try {
            capture.start()
            captureStatus = "Capturing 48 kHz mono PCM16; buffered A0 packet acquisition is active."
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
                    "Captures microphone PCM in chunks, acquires buffered A0 bursts, verifies both CRC layers, and delivers decoded packets to Messages.",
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
        InfoCard("SELECTED ROUTE", route, "Android controls the actual audio output route; the app does not key PTT.")
        Text(
            "Receive currently uses a bounded audio window, integer-sample acquisition, and fixed nominal timing. Fractional timing recovery, sample-clock tracking, and noisy real-radio validation remain outstanding. This control never keys PTT or transmits.",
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
private fun LocationScreen(
    sourceId: String,
    destinationId: String,
    onSourceIdChange: (String) -> Unit,
    onDestinationIdChange: (String) -> Unit,
    onTransmitGps: (Location, Int, Int) -> Unit
) {
    val context = LocalContext.current
    val manager = remember {
        context.getSystemService(Context.LOCATION_SERVICE) as LocationManager
    }
    val mainHandler = remember { Handler(Looper.getMainLooper()) }
    var status by remember { mutableStateOf("No location fix loaded") }
    var coordinates by remember { mutableStateOf<String?>(null) }
    var fixTime by remember { mutableStateOf<String?>(null) }
    var currentFix by remember { mutableStateOf<Location?>(null) }
    var activeListener by remember { mutableStateOf<LocationListener?>(null) }
    var timeoutRunnable by remember { mutableStateOf<Runnable?>(null) }
    var requestedAction by remember { mutableStateOf("last") }

    fun showLocation(location: Location, description: String) {
        currentFix = location
        coordinates = "%.6f, %.6f".format(location.latitude, location.longitude)
        fixTime = DateFormat.getDateTimeInstance().format(Date(location.time))
        status = description
    }

    fun loadLastKnownLocation() {
        val candidates = manager.getProviders(true).mapNotNull { provider ->
            try {
                manager.getLastKnownLocation(provider)
            } catch (_: SecurityException) {
                null
            }
        }
        val best = candidates.maxByOrNull { it.time }
        if (best == null) {
            currentFix = null
            coordinates = null
            fixTime = null
            status = "No cached location is available. Request a fresh fix."
        } else {
            showLocation(best, "Last-known device location")
        }
    }

    fun requestFreshLocation() {
        val providers = manager.getProviders(true).filter {
            it == LocationManager.GPS_PROVIDER || it == LocationManager.NETWORK_PROVIDER
        }
        if (providers.isEmpty()) {
            status = "No enabled GPS or network location provider is available."
            return
        }
        activeListener?.let { manager.removeUpdates(it) }
        timeoutRunnable?.let { mainHandler.removeCallbacks(it) }
        status = "Waiting for a fresh GNSS/location fix…"
        val listener = object : LocationListener {
            override fun onLocationChanged(location: Location) {
                timeoutRunnable?.let { mainHandler.removeCallbacks(it) }
                timeoutRunnable = null
                manager.removeUpdates(this)
                activeListener = null
                showLocation(location, "Fresh location fix received")
            }

            override fun onProviderEnabled(provider: String) = Unit
            override fun onProviderDisabled(provider: String) = Unit
            override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) = Unit
        }
        activeListener = listener
        val timeout = Runnable {
            if (activeListener === listener) {
                manager.removeUpdates(listener)
                activeListener = null
                status = "No fresh fix arrived within 30 seconds. Try again outdoors."
            }
        }
        timeoutRunnable = timeout
        mainHandler.postDelayed(timeout, 30_000L)
        try {
            providers.forEach { provider ->
                manager.requestLocationUpdates(provider, 0L, 0f, listener, Looper.getMainLooper())
            }
        } catch (failure: SecurityException) {
            mainHandler.removeCallbacks(timeout)
            timeoutRunnable = null
            manager.removeUpdates(listener)
            activeListener = null
            status = "Location permission is required for a fresh fix."
        }
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { grants ->
        if (grants[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
            grants[Manifest.permission.ACCESS_COARSE_LOCATION] == true
        ) {
            if (requestedAction == "fresh") requestFreshLocation() else loadLastKnownLocation()
        } else {
            status = "Location permission was not granted."
            currentFix = null
            coordinates = null
            fixTime = null
        }
    }

    fun withLocationPermission(action: String) {
        val fine = ContextCompat.checkSelfPermission(
            context, Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        val coarse = ContextCompat.checkSelfPermission(
            context, Manifest.permission.ACCESS_COARSE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        if (fine || coarse) {
            if (action == "fresh") requestFreshLocation() else loadLastKnownLocation()
        } else {
            requestedAction = action
            permissionLauncher.launch(
                arrayOf(
                    Manifest.permission.ACCESS_FINE_LOCATION,
                    Manifest.permission.ACCESS_COARSE_LOCATION
                )
            )
        }
    }

    DisposableEffect(manager) {
        onDispose {
            activeListener?.let { manager.removeUpdates(it) }
            timeoutRunnable?.let { mainHandler.removeCallbacks(it) }
        }
    }

    val source = sourceId.toIntOrNull()
    val destination = destinationId.toIntOrNull()
    val addressesValid = source != null && source in 0..65535 &&
        destination != null && destination in 0..65535

    PageColumn {
        PageTitle("GPS / GNSS", "Acquire and send a compact position fix")
        InfoCard(
            "LOCATION STATUS",
            if (currentFix == null) "Unavailable" else "Fix available",
            status
        )
        if (coordinates != null) {
            InfoCard("COORDINATES", coordinates!!, "Latitude, longitude")
            InfoCard("FIX TIMESTAMP", fixTime ?: "Unknown", "Timestamp supplied by Android location provider")
            InfoCard(
                "HORIZONTAL ACCURACY",
                if (currentFix?.hasAccuracy() == true) "%.1f m".format(currentFix!!.accuracy) else "Unknown",
                "Provider-reported estimate"
            )
        }
        Button(
            onClick = { withLocationPermission("last") },
            modifier = Modifier.fillMaxWidth()
        ) { Text("Get last-known location") }
        OutlinedButton(
            onClick = { withLocationPermission("fresh") },
            modifier = Modifier.fillMaxWidth()
        ) { Text("Acquire fresh location fix") }
        HorizontalDivider()
        Text("Packet addressing", fontWeight = FontWeight.SemiBold)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                value = sourceId,
                onValueChange = { onSourceIdChange(it.filter(Char::isDigit).take(5)) },
                modifier = Modifier.weight(1f),
                label = { Text("Source ID") },
                singleLine = true
            )
            OutlinedTextField(
                value = destinationId,
                onValueChange = { onDestinationIdChange(it.filter(Char::isDigit).take(5)) },
                modifier = Modifier.weight(1f),
                label = { Text("Destination ID") },
                singleLine = true
            )
        }
        OutlinedButton(
            onClick = { onTransmitGps(currentFix!!, source!!, destination!!) },
            enabled = currentFix != null && addressesValid,
            modifier = Modifier.fillMaxWidth()
        ) { Text("Play DX-4 GPS packet audio") }
        Text(
            "A GPS fix is sent only when you press the button. The version-1 payload contains latitude/longitude in signed E7, accuracy in centimetres, and the fix timestamp. Hold radio PTT manually before playing.",
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            fontSize = 12.sp
        )
    }
}
