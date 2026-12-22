package com.spotlock.app

import android.Manifest
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.spotlock.app.data.Spot
import com.spotlock.app.data.SpotStore
import com.spotlock.app.mock.ActiveState
import com.spotlock.app.mock.MockLocationService
import com.spotlock.app.mock.MockStatus
import com.spotlock.app.remote.Remote
import kotlinx.coroutines.delay

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Remote.maybeStart(this)
        setContent {
            MaterialTheme {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background
                ) {
                    AppRoot()
                }
            }
        }
    }
}

private enum class Tab(val title: String) {
    SPOTS("Favorites"),
    MAP("Add spot"),
    SETUP("Setup")
}

@Composable
fun AppRoot() {
    val context = LocalContext.current
    val store = remember { SpotStore(context) }
    val spots = remember { mutableStateListOf<Spot>().also { it.addAll(store.load()) } }

    var tab by remember { mutableStateOf(Tab.SPOTS) }
    var pending by remember { mutableStateOf<PendingSpot?>(null) }
    var selected by remember { mutableStateOf<Spot?>(null) }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { }

    LaunchedEffect(Unit) {
        val wanted = mutableListOf(
            Manifest.permission.ACCESS_FINE_LOCATION,
            Manifest.permission.ACCESS_COARSE_LOCATION
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            wanted.add(Manifest.permission.POST_NOTIFICATIONS)
        }
        permissionLauncher.launch(wanted.toTypedArray())
    }

    fun persist() = store.save(spots.toList())

    fun activate(spot: Spot) {
        if (!MockStatus.isSelected(context)) {
            ActiveState.message = "Select SpotLock as the mock location app first. Open Setup."
            tab = Tab.SETUP
            return
        }
        MockLocationService.start(context, spot.lat, spot.lon)
        ActiveState.activeSpotId = spot.id
        selected = spot
    }

    Column(Modifier.fillMaxSize()) {
        Header(tab)
        Box(Modifier.weight(1f)) {
            when (tab) {
                Tab.SPOTS -> SpotsScreen(
                    spots = spots,
                    activeId = ActiveState.activeSpotId,
                    running = ActiveState.running,
                    message = ActiveState.message,
                    onOpen = { activate(it) },
                    onDelete = { spot ->
                        spots.remove(spot)
                        persist()
                        if (ActiveState.activeSpotId == spot.id) {
                            MockLocationService.stop(context)
                            ActiveState.activeSpotId = null
                        }
                    },
                    onStop = {
                        MockLocationService.stop(context)
                        ActiveState.activeSpotId = null
                    },
                    onAdd = { tab = Tab.MAP }
                )

                Tab.MAP -> MapPicker(
                    modifier = Modifier.fillMaxSize()
                ) { lat, lon, address ->
                    pending = PendingSpot(lat, lon, address)
                }

                Tab.SETUP -> SetupScreen()
            }
        }
        TabBar(current = tab, onSelect = { tab = it })
    }

    val toSave = pending
    if (toSave != null) {
        NameDialog(
            defaultName = toSave.defaultName(spots.size + 1),
            coords = Spot.formatCoords(toSave.lat, toSave.lon),
            onCancel = { pending = null },
            onSave = { name ->
                val spot = Spot.create(name.ifBlank { "Spot" }, toSave.lat, toSave.lon, toSave.address)
                spots.add(spot)
                persist()
                pending = null
                tab = Tab.SPOTS
            }
        )
    }

    // Clear the active row when the service is not running any more.
    LaunchedEffect(ActiveState.running, selected) {
        if (!ActiveState.running) {
            ActiveState.activeSpotId = null
        }
    }
}

@Composable
private fun Header(tab: Tab) {
    val context = LocalContext.current
    val version = remember {
        try {
            context.packageManager.getPackageInfo(context.packageName, 0).versionName.orEmpty()
        } catch (e: Exception) {
            ""
        }
    }
    Column(
        Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surface)
            .padding(start = 20.dp, end = 20.dp, top = 24.dp, bottom = 12.dp)
    ) {
        Text(
            if (version.isNotBlank()) "SpotLock $version" else "SpotLock",
            fontSize = 26.sp,
            fontWeight = FontWeight.Bold
        )
        Text(
            tab.title,
            fontSize = 14.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun TabBar(current: Tab, onSelect: (Tab) -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surface)
            .padding(8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Tab.entries.forEach { t ->
            val isCurrent = t == current
            Box(
                Modifier
                    .weight(1f)
                    .height(44.dp)
                    .background(
                        if (isCurrent) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.surfaceVariant,
                        RoundedCornerShape(12.dp)
                    )
                    .clickable { onSelect(t) },
                contentAlignment = Alignment.Center
            ) {
                Text(
                    t.title,
                    fontSize = 13.sp,
                    fontWeight = if (isCurrent) FontWeight.SemiBold else FontWeight.Normal,
                    color = if (isCurrent) MaterialTheme.colorScheme.onPrimary
                    else MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun SpotsScreen(
    spots: List<Spot>,
    activeId: String?,
    running: Boolean,
    message: String?,
    onOpen: (Spot) -> Unit,
    onDelete: (Spot) -> Unit,
    onStop: () -> Unit,
    onAdd: () -> Unit
) {
    Column(Modifier.fillMaxSize().padding(16.dp)) {

        if (message != null) {
            Card(
                colors = CardDefaults.cardColors(containerColor = Color(0xFFFEF3C7)),
                modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp)
            ) {
                Text(
                    message,
                    Modifier.padding(14.dp),
                    fontSize = 13.sp,
                    color = Color(0xFF78350F)
                )
            }
        }

        if (running) {
            Card(
                colors = CardDefaults.cardColors(containerColor = Color(0xFFDCFCE7)),
                modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp)
            ) {
                Row(
                    Modifier.padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        "Holding a location",
                        Modifier.weight(1f),
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = Color(0xFF166534)
                    )
                    OutlinedButton(onClick = onStop) { Text("Stop") }
                }
            }
        }

        if (spots.isEmpty()) {
            Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("No saved spots yet.", fontSize = 15.sp)
                    Spacer(Modifier.height(12.dp))
                    Button(onClick = onAdd) { Text("Add your first spot") }
                }
            }
        } else {
            LazyColumn(
                Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(spots, key = { it.id }) { spot ->
                    val isActive = spot.id == activeId && running
                    Card(
                        Modifier.fillMaxWidth().clickable { onOpen(spot) },
                        colors = CardDefaults.cardColors(
                            containerColor = if (isActive) Color(0xFFDCFCE7)
                            else MaterialTheme.colorScheme.surfaceVariant
                        )
                    ) {
                        Row(
                            Modifier.padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(
                                    spot.name,
                                    fontWeight = FontWeight.SemiBold,
                                    fontSize = 16.sp
                                )
                                Text(
                                    spot.label,
                                    fontSize = 12.sp,
                                    fontFamily = FontFamily.Monospace,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                if (spot.address.isNotBlank()) {
                                    Text(
                                        spot.address,
                                        fontSize = 12.sp,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                if (isActive) {
                                    Text(
                                        "ACTIVE",
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = Color(0xFF166534)
                                    )
                                }
                            }
                            TextButton(onClick = { onDelete(spot) }) { Text("Delete") }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SetupScreen() {
    val context = LocalContext.current
    var isSelected by remember { mutableStateOf(MockStatus.isSelected(context)) }
    var batteryOk by remember { mutableStateOf(isBatteryExempt(context)) }
    var remoteOn by remember { mutableStateOf(Remote.isEnabled(context)) }
    var remoteCode by remember { mutableStateOf(Remote.code(context)) }

    LaunchedEffect(Unit) {
        while (true) {
            isSelected = MockStatus.isSelected(context)
            batteryOk = isBatteryExempt(context)
            delay(1500)
        }
    }

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp)
    ) {
        Card(
            colors = CardDefaults.cardColors(
                containerColor = if (isSelected) Color(0xFFDCFCE7) else Color(0xFFFEE2E2)
            ),
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(
                if (isSelected) "Ready. SpotLock is the mock location app."
                else "Not ready. SpotLock is not the mock location app.",
                Modifier.padding(14.dp),
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                color = if (isSelected) Color(0xFF166534) else Color(0xFF991B1B)
            )
        }

        Spacer(Modifier.height(16.dp))
        Text("One time setup", fontWeight = FontWeight.Bold, fontSize = 16.sp)
        Spacer(Modifier.height(8.dp))
        Step("1", "Turn on Developer options. On most phones: Settings → About phone → tap Build number seven times.")
        Step("2", "Open Settings → System → Developer options.")
        Step("3", "Find \"Select mock location app\" and pick SpotLock.")
        Step("4", "Come back here. The green check appears within two seconds.")

        Spacer(Modifier.height(16.dp))
        Button(
            onClick = {
                val intent = Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS)
                try {
                    context.startActivity(intent)
                } catch (e: Exception) {
                    context.startActivity(Intent(Settings.ACTION_SETTINGS))
                }
            },
            modifier = Modifier.fillMaxWidth()
        ) {
            Text("Open Developer options")
        }

        Spacer(Modifier.height(24.dp))
        Text("Keep it running", fontWeight = FontWeight.Bold, fontSize = 16.sp)
        Spacer(Modifier.height(6.dp))
        Text(
            "Many phones stop a background app after some minutes, and then the location stops. " +
                "Allow SpotLock to ignore battery limits.",
            fontSize = 13.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(10.dp))
        Card(
            colors = CardDefaults.cardColors(
                containerColor = if (batteryOk) Color(0xFFDCFCE7) else Color(0xFFFEF3C7)
            ),
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(
                if (batteryOk) "Battery limits are off for SpotLock."
                else "Battery limits are still on for SpotLock.",
                Modifier.padding(14.dp),
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                color = if (batteryOk) Color(0xFF166534) else Color(0xFF78350F)
            )
        }
        Spacer(Modifier.height(10.dp))
        Button(
            onClick = {
                val direct = Intent(
                    Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                    Uri.parse("package:${context.packageName}")
                )
                try {
                    context.startActivity(direct)
                } catch (e: Exception) {
                    try {
                        context.startActivity(
                            Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
                        )
                    } catch (e2: Exception) {
                        context.startActivity(Intent(Settings.ACTION_SETTINGS))
                    }
                }
            },
            enabled = !batteryOk,
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(if (batteryOk) "Battery limits are off" else "Allow background running")
        }

        Spacer(Modifier.height(24.dp))
        Text("Control from another phone", fontWeight = FontWeight.Bold, fontSize = 16.sp)
        Spacer(Modifier.height(6.dp))
        Text(
            "Turn this on to control SpotLock from a browser on another phone, for example an " +
                "iPhone. Open the control page and enter the code below.",
            fontSize = 13.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(10.dp))
        Card(
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.surfaceVariant
            ),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(Modifier.padding(14.dp)) {
                Text(
                    remoteCode ?: "No code yet",
                    fontFamily = FontFamily.Monospace,
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    if (remoteOn && remoteCode != null) "Remote control is on. The phone checks for orders every three seconds."
                    else "Remote control is off.",
                    fontSize = 13.sp
                )
            }
        }
        Spacer(Modifier.height(10.dp))
        if (remoteCode == null) {
            Button(
                onClick = { remoteCode = Remote.newCode(context) },
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Create a code")
            }
        } else {
            Button(
                onClick = {
                    val next = !remoteOn
                    Remote.setEnabled(context, next)
                    remoteOn = next
                },
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(if (remoteOn) "Turn off remote control" else "Turn on remote control")
            }
        }

        Spacer(Modifier.height(24.dp))
        Text("Limits", fontWeight = FontWeight.Bold, fontSize = 16.sp)
        Spacer(Modifier.height(6.dp))
        Text(
            "Every location SpotLock sends is marked as a mock location. Apps can detect that " +
                "and refuse it. Banks, delivery apps and games often do. SpotLock stops if you " +
                "force-stop it or restart the phone.",
            fontSize = 13.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(24.dp))
    }
}

private fun isBatteryExempt(context: Context): Boolean {
    val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return false
    return pm.isIgnoringBatteryOptimizations(context.packageName)
}

@Composable
private fun Step(number: String, text: String) {
    Row(Modifier.padding(vertical = 5.dp)) {
        Text(
            "$number.",
            Modifier.weight(0.08f),
            fontWeight = FontWeight.Bold,
            fontSize = 14.sp
        )
        Text(text, Modifier.weight(0.92f), fontSize = 14.sp)
    }
}

private data class PendingSpot(
    val lat: Double,
    val lon: Double,
    val address: String
) {
    /** Use the street and city from the map as the first name idea. */
    fun defaultName(number: Int): String {
        if (address.isBlank()) return "Spot $number"
        val parts = address.split(",").map { it.trim() }.filter { it.isNotEmpty() }
        val short = parts.take(2).joinToString(", ")
        val name = (if (short.isNotEmpty()) short else address).take(60)
        return name.ifBlank { "Spot $number" }
    }
}

@Composable
private fun NameDialog(
    defaultName: String,
    coords: String,
    onCancel: () -> Unit,
    onSave: (String) -> Unit
) {
    var name by remember { mutableStateOf(defaultName) }

    AlertDialog(
        onDismissRequest = onCancel,
        title = { Text("Save this spot") },
        text = {
            Column {
                Text(coords, fontSize = 12.sp, fontFamily = FontFamily.Monospace)
                Spacer(Modifier.height(12.dp))
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Name") },
                    singleLine = true
                )
            }
        },
        confirmButton = {
            Button(onClick = { onSave(name.trim()) }) { Text("Save") }
        },
        dismissButton = {
            TextButton(onClick = onCancel) { Text("Cancel") }
        }
    )
}
