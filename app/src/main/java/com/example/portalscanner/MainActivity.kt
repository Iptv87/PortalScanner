package com.example.portalscanner

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= 33) {
            requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 1)
        }
        ScanBus.loadCache(this)
        setContent {
            MaterialTheme {
                ScannerScreen()
            }
        }
    }
}

private fun serverName(portal: String): String {
    return try {
        val uri = Uri.parse(portal.trim())
        val host = uri.host ?: portal.trim()
        val port = uri.port
        if (port != -1) "$host:$port" else host
    } catch (e: Exception) {
        portal.trim()
    }
}

private fun buildExportText(): String {
    val portalRaw = ScanBus.currentPortal.trim()
    val srv = serverName(portalRaw)

    val sb = StringBuilder()
    sb.appendLine("Server: $srv")
    sb.appendLine("Portal URL: $portalRaw")
    sb.appendLine("Start MAC: ${ScanBus.startMac}")
    sb.appendLine("End MAC: ${ScanBus.endMac}")
    sb.appendLine("Last Scanned MAC: ${ScanBus.lastScannedMac.ifEmpty { "n/a" }}")
    sb.appendLine("Found: ${ScanBus.results.size}")
    sb.appendLine()

    if (ScanBus.results.isEmpty()) {
        sb.appendLine("No active MACs found")
    } else {
        ScanBus.results.forEach { r ->
            val expiry = r.expires.ifEmpty { "n/a" }
            sb.appendLine("${r.mac} | $expiry")
        }
    }
    return sb.toString()
}

private fun macFromHex(prefix: String, n: Int): String {
    val s = n.toString(16).padStart(6, '0').uppercase()
    return "$prefix:${s.substring(0, 2)}:${s.substring(2, 4)}:${s.substring(4, 6)}"
}

@Composable
fun ScannerScreen() {
    var portal by remember { mutableStateOf("http://mgntv.top/c/") }
    var prefix by remember { mutableStateOf("00:1A:79") }
    var startHex by remember { mutableStateOf("000000") }
    var endHex by remember { mutableStateOf("0000FF") }
    var countStr by remember { mutableStateOf("256") }
    var countMode by remember { mutableStateOf(false) }
    var fastScan by remember { mutableStateOf(false) }
    var concurrency by remember { mutableStateOf("4") }
    var delayMs by remember { mutableStateOf("400") }

    // auto-calculate End in Count mode
    val computedEndHex: String = remember(startHex, countStr, countMode) {
        if (!countMode) return@remember endHex
        val start = startHex.toIntOrNull(16) ?: 0
        val count = countStr.toIntOrNull() ?: 0
        if (count <= 0) "000000"
        else {
            val rawEnd = start.toLong() + count.toLong() - 1L
            val clamped = rawEnd.coerceAtMost(0xFFFFFFL)
            clamped.toInt().toString(16).padStart(6, '0').uppercase()
        }
    }

    var refresh by remember { mutableStateOf(0) }
    DisposableEffect(Unit) {
        ScanBus.onUpdate = { refresh++ }
        onDispose { ScanBus.onUpdate = null }
    }
    @Suppress("UNUSED_VARIABLE") val r = refresh

    val ctx = LocalContext.current
    val scrollState = rememberScrollState()
    val scope = rememberCoroutineScope()

    val createDoc = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("text/plain")
    ) { uri: Uri? ->
        if (uri != null) {
            scope.launch {
                try {
                    withContext(Dispatchers.IO) {
                        ctx.contentResolver.openOutputStream(uri)?.use { out ->
                            out.write(buildExportText().toByteArray())
                        }
                    }
                    Toast.makeText(ctx, "Exported to selected location", Toast.LENGTH_LONG).show()
                } catch (e: Exception) {
                    Toast.makeText(ctx, "Export failed: ${e.message}", Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    Box(Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(10.dp)
                .verticalScroll(scrollState)
                .padding(bottom = 72.dp)
        ) {
            Text("Stalker MAC Scanner", fontSize = 18.sp, fontWeight = FontWeight.Bold)

            OutlinedTextField(portal, { portal = it }, label = { Text("Portal URL") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(prefix, { prefix = it }, label = { Text("Prefix") }, singleLine = true, modifier = Modifier.fillMaxWidth())

            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Count mode (decimal number of MACs)", fontSize = 12.sp)
                Spacer(Modifier.width(8.dp))
                Switch(checked = countMode, onCheckedChange = { countMode = it })
            }

            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedTextField(startHex, { startHex = it }, label = { Text("Start suffix (hex)") }, singleLine = true, modifier = Modifier.weight(1f))
                if (countMode) {
                    OutlinedTextField(countStr, { countStr = it }, label = { Text("Count (decimal)") }, singleLine = true, modifier = Modifier.weight(1f))
                } else {
                    OutlinedTextField(endHex, { endHex = it }, label = { Text("End suffix (hex)") }, singleLine = true, modifier = Modifier.weight(1f))
                }
            }

            if (countMode) {
                OutlinedTextField(
                    computedEndHex,
                    {},
                    label = { Text("End suffix (auto-calculated)") },
                    singleLine = true,
                    readOnly = true,
                    enabled = false,
                    modifier = Modifier.fillMaxWidth()
                )
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Fast Scan", fontSize = 13.sp)
                Spacer(Modifier.width(8.dp))
                Switch(checked = fastScan, onCheckedChange = { fastScan = it })
            }

            if (!fastScan) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedTextField(concurrency, { concurrency = it }, label = { Text("Conc") }, singleLine = true, modifier = Modifier.weight(1f))
                    OutlinedTextField(delayMs, { delayMs = it }, label = { Text("Delay") }, singleLine = true, modifier = Modifier.weight(1f))
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Button(onClick = {
                    val start = startHex.toIntOrNull(16) ?: 0
                    val end = if (countMode) {
                        val count = countStr.toIntOrNull() ?: 0
                        if (count <= 0) {
                            Toast.makeText(ctx, "Enter a valid count (> 0)", Toast.LENGTH_SHORT).show()
                            return@Button
                        }
                        (start.toLong() + count.toLong() - 1L).coerceAtMost(0xFFFFFFL).toInt()
                    } else {
                        endHex.toIntOrNull(16) ?: 255
                    }
                    if (start > end) {
                        Toast.makeText(ctx, "Start suffix must be <= End suffix", Toast.LENGTH_SHORT).show()
                        return@Button
                    }
                    val conc = if (fastScan) 12 else (concurrency.toIntOrNull()?.coerceIn(1, 30) ?: 4)
                    val delay = if (fastScan) 50L else (delayMs.toLongOrNull() ?: 400L)
                    val startMac = macFromHex(prefix, start)
                    val endMac = macFromHex(prefix, end)

                    val i = Intent(ctx, ScanService::class.java).apply {
                        putExtra("portal", portal)
                        putExtra("prefix", prefix)
                        putExtra("startHex", start)
                        putExtra("endHex", end)
                        putExtra("concurrency", conc)
                        putExtra("delayMs", delay)
                        putExtra("startMac", startMac)
                        putExtra("endMac", endMac)
                    }
                    if (Build.VERSION.SDK_INT >= 26) ctx.startForegroundService(i) else ctx.startService(i)
                }, enabled = !ScanBus.scanning) { Text("Start") }

                Button(onClick = {
                    ScanBus.paused = !ScanBus.paused
                    ScanBus.emit()
                }, enabled = ScanBus.scanning) {
                    Text(if (ScanBus.paused) "Resume" else "Pause")
                }

                Button(
                    onClick = { ScanBus.cancelled.set(true) },
                    enabled = ScanBus.scanning,
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFB42318))
                ) { Text("Stop") }

                OutlinedButton(onClick = {
                    if (ScanBus.startMac.isEmpty() && ScanBus.results.isEmpty()) {
                        Toast.makeText(ctx, "Nothing to export yet", Toast.LENGTH_SHORT).show()
                    } else {
                        createDoc.launch("PortalScanner_results.txt")
                    }
                }) { Text("Export") }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedButton(onClick = {
                    ScanBus.clearAll(ctx)
                    Toast.makeText(ctx, "Cleared — new session ready", Toast.LENGTH_SHORT).show()
                }, enabled = !ScanBus.scanning) { Text("Clear") }
            }

            LinearProgressIndicator(progress = { ScanBus.percent / 100f }, modifier = Modifier.fillMaxWidth().padding(top = 6.dp))
            Text("${ScanBus.progressText}", fontSize = 12.sp, color = Color.Gray)

            Text(
                "Found MACs: ${ScanBus.foundCount}",
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                color = Color(0xFF1F6FEB)
            )

            if (ScanBus.startMac.isNotEmpty() || ScanBus.endMac.isNotEmpty()) {
                Spacer(Modifier.height(4.dp))
                Text("Start MAC: ${ScanBus.startMac}", fontSize = 11.sp, fontFamily = FontFamily.Monospace)
                Text("End MAC: ${ScanBus.endMac}", fontSize = 11.sp, fontFamily = FontFamily.Monospace)
                Text("Last Scanned MAC: ${ScanBus.lastScannedMac.ifEmpty { "n/a" }}", fontSize = 11.sp, fontFamily = FontFamily.Monospace)
            }

            Spacer(Modifier.height(8.dp))

            ScanBus.results.forEach { item ->
                Card(Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
                    Column(Modifier.padding(horizontal = 8.dp, vertical = 4.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(item.mac, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                            Spacer(Modifier.width(8.dp))
                            Text(if (item.valid) "ACTIVE" else "INACTIVE",
                                color = if (item.valid) Color(0xFF0A7A2F) else Color(0xFFB42318), fontSize = 11.sp)
                        }
                        Row {
                            if (item.expires.isNotEmpty()) Text("Exp: ${item.expires}", fontSize = 11.sp)
                            if (item.info.isNotEmpty()) { Spacer(Modifier.width(8.dp)); Text(item.info, fontSize = 11.sp, color = Color.Gray) }
                        }
                    }
                }
            }
        }

        Column(
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            FloatingActionButton(onClick = {
                scope.launch { scrollState.animateScrollTo(0) }
            }) { Text("▲", fontSize = 18.sp) }

            FloatingActionButton(onClick = {
                scope.launch { scrollState.animateScrollTo(scrollState.maxValue) }
            }) { Text("▼", fontSize = 18.sp) }
        }
    }
}
