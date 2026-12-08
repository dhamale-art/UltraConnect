package com.ultraconnect.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val Black = Color(0xFF000000)
private val Card = Color(0xFF17181A)
private val Titanium = Color(0xFFB8BCC2)
private val Orange = Color(0xFFFF7A1A)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            HomeScreen()
        }
    }
}

@Composable
fun HomeScreen() {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Black)
            .statusBarsPadding()
            .verticalScroll(rememberScrollState())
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
            text = "Your watch, your way",
            color = Titanium,
            fontSize = 28.sp,
            fontWeight = FontWeight.Bold
        )
        Spacer(Modifier.height(24.dp))

        InfoCard(
            title = "Watch",
            status = "Not connected",
            statusColor = Titanium
        )
        InfoCard(
            title = "Bluetooth Scanner",
            status = "Coming next",
            statusColor = Orange
        )
        InfoCard(
            title = "Bluetooth Lab",
            status = "Coming next",
            statusColor = Orange
        )
        InfoCard(
            title = "Notifications",
            status = "Waiting for watch discovery",
            statusColor = Titanium
        )
        InfoCard(
            title = "Watch Face Studio",
            status = "Waiting for watch discovery",
            statusColor = Titanium
        )
        InfoCard(
            title = "Health data",
            status = "Waiting for watch discovery",
            statusColor = Titanium
        )
    }
}

@Composable
fun InfoCard(title: String, status: String, statusColor: Color) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 12.dp)
            .background(Card, RoundedCornerShape(18.dp))
            .padding(18.dp)
    ) {
        Text(
            text = title,
            color = Color.White,
            fontSize = 18.sp,
            fontWeight = FontWeight.SemiBold
        )
        Spacer(Modifier.height(4.dp))
        Text(
            text = status,
            color = statusColor,
            fontSize = 14.sp
        )
    }
}
