package com.example.portalscanner

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicBoolean

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme {
                ScannerScreen()
            }
        }
    }
}

@Composable
fun ScannerScreen() {
    var portal by remember { mutableStateOf("http://mgntv.top/c/") }
    var prefix by remember { mutableStateOf("00:1A:79") }
    var startHex by remember { mutableStateOf("000000") }
    var endHex by remember { mutableStateOf("0000FF") }
    var concurrency by remember { mutableStateOf("4") }
    var delayMs by remember { mutableStateOf("400") }

    var scanning by remember { mutableStateOf(false) }
    var stat by remember { mutableStateOf("Idle") }
    var results by remember { mutableStateOf(listOf<ScanResult>()) }

    val scanner = remember { StalkerScanner() }
    val scope = rememberCoroutineScope()
    val cancelled = remember { AtomicBoolean(false) }

    fun startScan() {
        if (scanning) return
        val start = startHex.toIntOrNull(16) ?: 0
        val end = endHex.toIntOrNull(16) ?: 255
        if (start > end) { stat = "Invalid range"; return }

        scanning = true
        cancelled.set(false)
        stat = "Scanning..."

        scope.launch {
            scanner.scanRange(
                portal = portal,
                prefix = prefix,
                startHex = start,
                endHex = end,
                concurrency = concurrency.toIntOrNull()?.coerceIn(1, 20) ?: 4,
                delayMs = delayMs.toLongOrNull() ?: 400L,
                onProgress = { tested, total, mac ->
                    stat = "Tested $tested/$total | $mac"
                },
                onValidFound = { r ->
                    results = listOf(r) + results
                },
                isCancelled = { cancelled.get() }
            )
            scanning = false
            stat = "Done — Found ${results.size}"
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp)
            .verticalScroll(rememberScrollState())
    ) {
        Text("Stalker MAC Scanner", fontSize = 22.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(8.dp))

        OutlinedTextField(portal, { portal = it }, label = { Text("Portal URL") }, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(prefix, { prefix = it }, label = { Text("MAC Prefix") }, modifier = Modifier.fillMaxWidth())
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(startHex, { startHex = it }, label = { Text("Start hex") }, modifier = Modifier.weight(1f))
            OutlinedTextField(endHex, { endHex = it }, label = { Text("End hex") }, modifier = Modifier.weight(1f))
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(concurrency, { concurrency = it }, label = { Text("Concurrency") }, modifier = Modifier.weight(1f))
            OutlinedTextField(delayMs, { delayMs = it }, label = { Text("Delay ms") }, modifier = Modifier.weight(1f))
        }

        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { startScan() }, enabled = !scanning) { Text("Start Scan") }
            Button(
                onClick = { cancelled.set(true) },
                enabled = scanning,
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFB42318))
            ) { Text("Stop") }
        }

        Spacer(Modifier.height(8.dp))
        Text(stat, fontSize = 13.sp, color = Color.Gray)

        Spacer(Modifier.height(12.dp))

        results.forEach { r ->
            Card(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                Column(Modifier.padding(10.dp)) {
                    Text(r.mac, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold)
                    Text(if (r.valid) "ACTIVE" else "INACTIVE", color = if (r.valid) Color(0xFF0A7A2F) else Color(0xFFB42318))
                    if (r.expires.isNotEmpty()) Text("Expires: ${r.expires}", fontSize = 12.sp)
                    if (r.info.isNotEmpty()) Text("Info: ${r.info}", fontSize = 12.sp, color = Color.Gray)
                }
            }
        }
    }
}
