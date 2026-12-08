package com.ultraconnect.app

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothManager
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
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val Black = Color(0xFF000000)
private val Card = Color(0xFF17181A)
private val Titanium = Color(0xFFB8BCC2)
private val Orange = Color(0xFFFF7A1A)

data class FoundDevice(val name: String, val address: String, val rssi: Int)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            ScannerScreen()
        }
    }
}

@SuppressLint("MissingPermission")
@Composable
fun ScannerScreen() {
    val context = LocalContext.current
    var scanning by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("Tap Scan to look for nearby Bluetooth devices.") }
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
        message = "Scan finished. Found ${devices.size} device(s)."
    }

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
        Handler(Looper.getMainLooper()).postDelayed({ if (scanning) stopScan() }, 10000)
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
            text = "ULTRA CONNECT",
            color = Orange,
            fontSize = 14.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 3.sp
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = "Bluetooth Scanner",
            color = Titanium,
            fontSize = 28.sp,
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
            colors = ButtonDefaults.buttonColors(
                containerColor = Orange,
                contentColor = Color.Black
            ),
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(if (scanning) "Scanning..." else "Scan", fontWeight = FontWeight.Bold)
        }

        Spacer(Modifier.height(10.dp))
        Text(text = message, color = Titanium, fontSize = 14.sp)
        Spacer(Modifier.height(12.dp))

        val sorted = devices.values.sortedByDescending { it.rssi }
