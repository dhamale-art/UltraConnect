package com.ultraconnect.app

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.content.Context
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.util.UUID

private val Black = Color(0xFF000000)
private val Card = Color(0xFF17181A)
private val Titanium = Color(0xFFB8BCC2)
private val Orange = Color(0xFFFF7A1A)

data class FoundDevice(val name: String, val address: String, val rssi: Int)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { AppRoot() }
    }
}

@Composable
fun AppRoot() {
    var selected by remember { mutableStateOf<FoundDevice?>(null) }
    val device = selected
    if (device == null) {
        ScannerScreen(onPick = { selected = it })
    } else {
        LabScreen(device = device, onBack = { selected = null })
    }
}

// ---------------------------------------------------------------
// Helpers
// ---------------------------------------------------------------

private const val BASE_SUFFIX = "-0000-1000-8000-00805f9b34fb"

private fun shortUuid(uuid: UUID): String {
    val s = uuid.toString().lowercase()
    return if (s.endsWith(BASE_SUFFIX) && s.startsWith("0000")) s.substring(4, 8) else s
}

private fun serviceName(uuid: UUID): String = when (shortUuid(uuid)) {
    "1800" -> " (Generic Access)"
    "1801" -> " (Generic Attribute)"
    "180a" -> " (Device Information)"
    "180f" -> " (Battery)"
    "180d" -> " (Heart Rate)"
    "1812" -> " (HID)"
    "1805" -> " (Current Time)"
    "1802" -> " (Immediate Alert)"
    "1811" -> " (Alert Notification)"
    else -> ""
}

private fun propsText(p: Int): String {
    val list = mutableListOf<String>()
    if (p and BluetoothGattCharacteristic.PROPERTY_READ != 0) list.add("read")
    if (p and BluetoothGattCharacteristic.PROPERTY_WRITE != 0) list.add("write")
    if (p and BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE != 0) list.add("write-no-resp")
    if (p and BluetoothGattCharacteristic.PROPERTY_NOTIFY != 0) list.add("notify")
    if (p and BluetoothGattCharacteristic.PROPERTY_INDICATE != 0) list.add("indicate")
    return list.joinToString(",")
}

private fun hex(b: ByteArray?): String =
    if (b == null || b.isEmpty()) "(empty)" else b.joinToString(" ") { "%02X".format(it) }

private fun asciiText(b: ByteArray?): String {
    if (b == null || b.isEmpty()) return ""
    val ok = b.all { it in 32..126 }
    return if (ok) "  \"" + String(b, Charsets.US_ASCII) + "\"" else ""
}

// ---------------------------------------------------------------
// Bluetooth Lab client (only reads and listens, never sends commands)
// ---------------------------------------------------------------

@SuppressLint("MissingPermission")
@Suppress("DEPRECATION")
class LabClient(
    private val context: Context,
    private val log: (String) -> Unit,
    private val onStatus: (String) -> Unit
) {
    private var gatt: BluetoothGatt? = null
    private var wantConnected = false
    private var address = ""
    private val handler = Handler(Looper.getMainLooper())
    private val characteristics = mutableListOf<BluetoothGattCharacteristic>()
    private val ops = ArrayDeque<() -> Boolean>()
    private var busy = false

    private fun runNext() {
        busy = false
        while (ops.isNotEmpty()) {
            val op = ops.removeFirst()
            val started = try { op() } catch (e: Exception) { false }
            if (started) {
                busy = true
                return
            }
        }
    }

    private fun enqueue(op: () -> Boolean) {
        ops.addLast(op)
        if (!busy) runNext()
    }

    private val cb = object : BluetoothGattCallback() {
        override fun onConnectionStateChange(g: BluetoothGatt, status: Int, newState: Int) {
            handler.post {
                if (newState == BluetoothProfile.STATE_CONNECTED) {
                    onStatus("Connected")
                    log("Connected. Looking for services...")
                    g.discoverServices()
                } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                    onStatus("Disconnected")
                    log("Disconnected (status $status)")
                    ops.clear()
                    busy = false
                    try { g.close() } catch (e: Exception) { }
                    gatt = null
                    if (wantConnected) {
                        log("Trying to reconnect in 3 seconds...")
                        handler.postDelayed({ if (wantConnected) connect(address) }, 3000)
                    }
                }
            }
        }

        override fun onServicesDiscovered(g: BluetoothGatt, status: Int) {
            handler.post {
                if (status != BluetoothGatt.GATT_SUCCESS) {
                    log("Service discovery failed (status $status)")
                    return@post
                }
                characteristics.clear()
                log("---- WATCH SERVICES ----")
                for (s in g.services) {
                    log("SERVICE ${shortUuid(s.uuid)}${serviceName(s.uuid)}")
                    for (c in s.characteristics) {
                        characteristics.add(c)
                        log("   char ${shortUuid(c.uuid)}  [${propsText(c.properties)}]")
                    }
                }
                log("---- END (${g.services.size} services, ${characteristics.size} characteristics) ----")
            }
        }

        override fun onCharacteristicRead(
            g: BluetoothGatt, c: BluetoothGattCharacteristic, status: Int
        ) {
            val v = c.value
            handler.post {
                if (status == BluetoothGatt.GATT_SUCCESS) {
                    log("READ ${shortUuid(c.uuid)} = ${hex(v)}${asciiText(v)}")
                } else {
                    log("READ ${shortUuid(c.uuid)} failed (status $status)")
                }
                runNext()
            }
        }

        override fun onDescriptorWrite(
            g: BluetoothGatt, d: BluetoothGattDescriptor, status: Int
        ) {
            handler.post {
                val id = shortUuid(d.characteristic.uuid)
                if (status == BluetoothGatt.GATT_SUCCESS) {
                    log("LISTENING to $id")
                } else {
                    log("Could not listen to $id (status $status)")
                }
                runNext()
            }
        }

        override fun onCharacteristicChanged(g: BluetoothGatt, c: BluetoothGattCharacteristic) {
            val v = c.value
            handler.post { log("DATA from ${shortUuid(c.uuid)}: ${hex(v)}${asciiText(v)}") }
        }
    }

    fun connect(addr: String) {
        address = addr
        wantConnected = true
        val manager = context.getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager
        val adapter = manager.adapter
        if (adapter == null || !adapter.isEnabled) {
            onStatus("Bluetooth is off")
            log("Please turn Bluetooth on.")
            return
        }
        onStatus("Connecting...")
        log("Connecting to $addr ...")
        val device = adapter.getRemoteDevice(addr)
        gatt = device.connectGatt(context, false, cb, BluetoothDevice.TRANSPORT_LE)
    }

    fun disconnect() {
        wantConnected = false
        handler.removeCallbacksAndMessages(null)
        ops.clear()
        busy = false
        try { gatt?.disconnect() } catch (e: Exception) { }
        try { gatt?.close() } catch (e: Exception) { }
        gatt = null
    }

    fun readAll() {
        val g = gatt
        if (g == null || characteristics.isEmpty()) {
            log("Not ready yet. Wait until the service list appears.")
            return
        }
        val readable = characteristics.filter {
            it.properties and BluetoothGattCharacteristic.PROPERTY_READ != 0
        }
        log("Reading ${readable.size} readable items...")
        for (c in readable) {
            enqueue { g.readCharacteristic(c) }
        }
    }

    fun listenAll() {
        val g = gatt
        if (g == null || characteristics.isEmpty()) {
            log("Not ready yet. Wait until the service list appears.")
            return
        }
        val cccd = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")
        val notifiable = characteristics.filter {
            it.properties and (BluetoothGattCharacteristic.PROPERTY_NOTIFY or
                BluetoothGattCharacteristic.PROPERTY_INDICATE) != 0
        }
        log("Listening to ${notifiable.size} items. Now use the watch (move, press buttons) and watch the log.")
        for (c in notifiable) {
            enqueue {
                g.setCharacteristicNotification(c, true)
                val d = c.getDescriptor(cccd)
                if (d == null) {
                    handler.post { log("No listen switch for ${shortUuid(c.uuid)}") }
                    false
                } else {
                    d.value = if (c.properties and BluetoothGattCharacteristic.PROPERTY_NOTIFY != 0)
                        BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
                    else BluetoothGattDescriptor.ENABLE_INDICATION_VALUE
                    g.writeDescriptor(d)
                }
            }
        }
    }
}

// ---------------------------------------------------------------
// Lab screen
// ---------------------------------------------------------------

@Composable
fun LabScreen(device: FoundDevice, onBack: () -> Unit) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val lines = remember { mutableStateListOf<String>() }
    var status by remember { mutableStateOf("Starting...") }

    val client = remember {
        LabClient(
            context = context,
            log = { lines.add(it) },
            onStatus = { status = it }
        )
    }

    LaunchedEffect(Unit) { client.connect(device.address) }
    DisposableEffect(Unit) { onDispose { client.disconnect() } }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Black)
            .statusBarsPadding()
            .padding(20.dp)
    ) {
        Text(
            "ULTRA CONNECT", color = Orange, fontSize = 14.sp,
            fontWeight = FontWeight.Bold, letterSpacing = 3.sp
        )
        Spacer(Modifier.height(6.dp))
        Text(
            "Bluetooth Lab", color = Titanium, fontSize = 28.sp,
            fontWeight = FontWeight.Bold
        )
        Spacer(Modifier.height(4.dp))
        Text(device.name, color = Color.White, fontSize = 16.sp)
        Text("${device.address}   |   $status", color = Titanium, fontSize = 13.sp)
        Spacer(Modifier.height(12.dp))

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            LabButton("Read all", Modifier.weight(1f)) { client.readAll() }
            LabButton("Listen", Modifier.weight(1f)) { client.listenAll() }
        }
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            LabButton("Copy log", Modifier.weight(1f)) {
                clipboard.setText(AnnotatedString(lines.joinToString("\n")))
                lines.add("(Log copied. You can paste it into Claude now.)")
            }
            LabButton("Back", Modifier.weight(1f)) {
                client.disconnect()
                onBack()
            }
        }
        Spacer(Modifier.height(12.dp))

        LazyColumn(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .background(Card, RoundedCornerShape(16.dp))
                .padding(12.dp)
        ) {
            items(lines.toList()) { line ->
                Text(
                    line, color = Titanium, fontSize = 12.sp,
                    fontFamily = FontFamily.Monospace
                )
            }
        }
    }
}

@Composable
fun LabButton(text: String, modifier: Modifier, onClick: () -> Unit) {
    Button(
        onClick = onClick,
        colors = ButtonDefaults.buttonColors(containerColor = Orange, contentColor = Color.Black),
        modifier = modifier
    ) {
        Text(text, fontWeight = FontWeight.Bold)
    }
}

// ---------------------------------------------------------------
// Scanner screen
// ---------------------------------------------------------------

@SuppressLint("MissingPermission")
@Composable
fun ScannerScreen(onPick: (FoundDevice) -> Unit) {
    val context = LocalContext.current
    var scanning by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("Tap Scan, then tap your watch in the list.") }
    val devices = remember { mutableStateMapOf<String, FoundDevice>() }

    val callback = remember {
        object : ScanCallback() {
            override fun onScanResult(callbackType: Int, result: ScanResult) {
                val name = try {
                    result.device.name
                } catch (e: SecurityException) {
                    null
                } ?: result.scanRecord?.deviceName ?: "Unnamed device"
                devices[result.device.address] =
                    FoundDevice(name, result.device.address, result.rssi)
            }

            override fun onScanFailed(errorCode: Int) {
                message = "Scan failed (code $errorCode)."
                scanning = false
            }
        }
    }

    fun getAdapter() =
        (context.getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager).adapter

    fun stopScan() {
        try {
            getAdapter()?.bluetoothLeScanner?.stopScan(callback)
        } catch (e: Exception) {
        }
        scanning = false
    }

    DisposableEffect(Unit) { onDispose { stopScan() } }

    fun startScan() {
        val adapter = getAdapter()
        if (adapter == null || !adapter.isEnabled) {
            message = "Please turn Bluetooth on, then tap Scan again."
            return
        }
        devices.clear()
        scanning = true
        message = "Scanning for 10 seconds..."
        adapter.bluetoothLeScanner.startScan(callback)
        Handler(Looper.getMainLooper()).postDelayed({
            if (scanning) {
                stopScan()
                message = "Scan finished. Found ${devices.size} device(s). Tap your watch."
            }
        }, 10000)
    }

    val launcher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { result ->
        if (result.values.all { it }) {
            startScan()
        } else {
            message = "Bluetooth permission is needed. Please allow it and tap Scan again."
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Black)
            .statusBarsPadding()
            .padding(20.dp)
    ) {
        Text(
            text = "ULTRA CONNECT", color = Orange, fontSize = 14.sp,
            fontWeight = FontWeight.Bold, letterSpacing = 3.sp
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = "Bluetooth Scanner", color = Titanium, fontSize = 28.sp,
            fontWeight = FontWeight.Bold
        )
        Spacer(Modifier.height(16.dp))

        Button(
            onClick = {
                val perms = if (Build.VERSION.SDK_INT >= 31) {
                    arrayOf(
                        Manifest.permission.BLUETOOTH_SCAN,
                        Manifest.permission.BLUETOOTH_CONNECT
                    )
                } else {
                    arrayOf(Manifest.permission.ACCESS_FINE_LOCATION)
                }
                launcher.launch(perms)
            },
            enabled = !scanning,
            colors = ButtonDefaults.buttonColors(containerColor = Orange, contentColor = Color.Black),
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(if (scanning) "Scanning..." else "Scan", fontWeight = FontWeight.Bold)
        }

        Spacer(Modifier.height(10.dp))
        Text(text = message, color = Titanium, fontSize = 14.sp)
        Spacer(Modifier.height(12.dp))

        val sorted = devices.values.sortedByDescending { it.rssi }
        LazyColumn(modifier = Modifier.weight(1f)) {
            items(sorted, key = { it.address }) { d ->
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 10.dp)
                        .clickable {
                            stopScan()
                            onPick(d)
                        }
                        .background(Card, RoundedCornerShape(16.dp))
                        .padding(16.dp)
                ) {
                    Text(
                        text = d.name, color = Color.White, fontSize = 17.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = "${d.address}   |   signal ${d.rssi}",
                        color = Titanium, fontSize = 13.sp
                    )
                }
            }
        }
    }
}
