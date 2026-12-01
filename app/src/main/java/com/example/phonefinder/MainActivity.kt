package com.example.phonefinder

import android.Manifest
import android.annotation.SuppressLint
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat

class MainActivity : ComponentActivity() {

    private val permissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { granted ->
            if (granted[Manifest.permission.RECORD_AUDIO] == true) ListenerService.start(this)
            else ListenerState.status.value = "Microphone permission is required"
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme {
                Surface(Modifier.fillMaxSize()) {
                    Screen(
                        initialPhrase = Prefs.phrase(this),
                        onSavePhrase = { p ->
                            Prefs.setPhrase(this, p)
                            ListenerService.reload(this)
                        },
                        onStart = ::startListening,
                        onStop = { ListenerService.stop(this) },
                        onTestJingle = { if (Jingle.isPlaying) Jingle.stop() else Jingle.play(this) },
                        batteryUnrestricted = ::isIgnoringBatteryOptimizations,
                        onFixBattery = ::requestBatteryExemption,
                    )
                }
            }
        }
    }

    private fun startListening() {
        val needed = buildList {
            add(Manifest.permission.RECORD_AUDIO)
            if (Build.VERSION.SDK_INT >= 33) add(Manifest.permission.POST_NOTIFICATIONS)
        }.filter { ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED }

        if (needed.isEmpty()) ListenerService.start(this)
        else permissionLauncher.launch(needed.toTypedArray())
    }

    private fun isIgnoringBatteryOptimizations(): Boolean =
        getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(packageName)

    @SuppressLint("BatteryLife") // a personal app whose whole job is to run in the background
    private fun requestBatteryExemption() {
        startActivity(
            Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$packageName"))
        )
    }
}

@Composable
private fun Screen(
    initialPhrase: String,
    onSavePhrase: (String) -> Unit,
    onStart: () -> Unit,
    onStop: () -> Unit,
    onTestJingle: () -> Unit,
    batteryUnrestricted: () -> Boolean,
    onFixBattery: () -> Unit,
) {
    val running by ListenerState.running.collectAsState()
    val status by ListenerState.status.collectAsState()
    val lastHeard by ListenerState.lastHeard.collectAsState()
    var phrase by remember { mutableStateOf(initialPhrase) }
    var saved by remember { mutableStateOf(initialPhrase) }
    val normalized = Prefs.normalize(phrase)
    val wordCount = normalized.split(" ").count { it.isNotBlank() }

    Column(
        Modifier.safeDrawingPadding().padding(20.dp).fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Text("Phone Finder", style = MaterialTheme.typography.headlineMedium)

        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(status, style = MaterialTheme.typography.titleMedium)
                Text(
                    if (lastHeard.isEmpty()) "Nothing heard yet" else "Last heard: \"$lastHeard\"",
                    style = MaterialTheme.typography.bodyMedium
                )
            }
        }

        OutlinedTextField(
            value = phrase,
            onValueChange = { phrase = it },
            label = { Text("Trigger phrase") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
            supportingText = {
                Text(
                    when {
                        normalized.isEmpty() -> "Enter a phrase"
                        wordCount < 2 -> "Tip: 2–4 unusual words trigger more reliably than one"
                        else -> "Use ordinary English words; made-up words may not be recognized"
                    }
                )
            }
        )
        Button(
            onClick = { onSavePhrase(phrase); saved = normalized },
            enabled = normalized.isNotEmpty() && normalized != saved,
        ) { Text("Save phrase") }

        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            if (running) OutlinedButton(onClick = onStop) { Text("Stop listening") }
            else Button(onClick = onStart) { Text("Start listening") }
            OutlinedButton(onClick = onTestJingle) { Text("Test jingle") }
        }

        // Re-checked on each recomposition; good enough for a prototype.
        if (!batteryUnrestricted()) {
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "Battery optimization may stop listening in the background.",
                        style = MaterialTheme.typography.bodyMedium
                    )
                    OutlinedButton(onClick = onFixBattery) { Text("Allow background use") }
                }
            }
        }
    }
}
