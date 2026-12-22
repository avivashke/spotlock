package com.spotlock.app

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.BitmapFactory
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import android.os.Bundle
import android.os.Looper
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.spotlock.app.mock.ActiveState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.PI
import kotlin.math.atan
import kotlin.math.floor
import kotlin.math.sinh
import kotlin.math.roundToInt

// The map is drawn by the app itself, with no web page inside a WebView.
// The search box is a normal app field, so it always shows on screen.
// Map pictures come from OpenStreetMap, and address search comes from Nominatim.

private const val START_LAT = 31.46
private const val START_LON = 34.99
private const val START_ZOOM = 8
private const val MIN_ZOOM = 3
private const val MAX_ZOOM = 20
private const val USER_AGENT = "SpotLock/1.2.3 (Android)"
private const val MAX_TILES_IN_MEMORY = 150
private const val TILE_PARALLELISM = 6

private data class Place(val name: String, val lat: Double, val lon: Double)

@Composable
fun MapPicker(
    modifier: Modifier = Modifier,
    onPick: (lat: Double, lon: Double, address: String) -> Unit
) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val tileSize = 256f * density.density
    val scope = rememberCoroutineScope()
    var locating by remember { mutableStateOf(false) }

    var centerLat by remember { mutableDoubleStateOf(START_LAT) }
    var centerLon by remember { mutableDoubleStateOf(START_LON) }
    var zoom by remember { mutableIntStateOf(START_ZOOM) }
    var pin by remember { mutableStateOf<Pair<Double, Double>?>(null) }
    var address by remember { mutableStateOf("") }
    var finding by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("") }

    var query by remember { mutableStateOf("") }
    var results by remember { mutableStateOf<List<Place>>(emptyList()) }
    var searching by remember { mutableStateOf(false) }
    var suggesting by remember { mutableStateOf(false) }
    var autocomplete by remember { mutableStateOf(true) }

    val tiles = remember { mutableStateMapOf<String, ImageBitmap>() }
    val attempted = remember { mutableSetOf<String>() }
    var mapSize by remember { mutableStateOf(IntSize.Zero) }
    val tileSemaphore = remember { Semaphore(TILE_PARALLELISM) }

    // Suggestions while the user types. A small wait and a limit of six tiles
    // at a time keep the map smooth and stay inside the Nominatim usage rules.
    LaunchedEffect(query, autocomplete) {
        val q = query.trim()
        if (!autocomplete) return@LaunchedEffect
        if (q.length < 2) {
            results = emptyList()
            suggesting = false
            return@LaunchedEffect
        }
        delay(450)
        suggesting = true
        val rows = withContext(Dispatchers.IO) {
            try {
                searchPlaces(q)
            } catch (e: Exception) {
                null
            }
        }
        suggesting = false
        if (rows != null) {
            results = rows
            if (rows.isEmpty()) status = ""
        }
    }

    // Load the map pictures that are now on screen.
    LaunchedEffect(zoom, centerLat, centerLon, mapSize) {
        if (mapSize.width == 0 || mapSize.height == 0) return@LaunchedEffect
        val n = 1 shl zoom
        val cx = lonToX(centerLon, zoom, tileSize)
        val cy = latToY(centerLat, zoom, tileSize)
        val left = cx - mapSize.width / 2f
        val top = cy - mapSize.height / 2f
        val x0 = floor(left / tileSize).toInt()
        val x1 = floor((left + mapSize.width) / tileSize).toInt()
        val y0 = floor(top / tileSize).toInt()
        val y1 = floor((top + mapSize.height) / tileSize).toInt()
        val visible = mutableSetOf<String>()
        for (tx in x0..x1) {
            for (ty in y0..y1) {
                if (ty < 0 || ty >= n) continue
                val realX = ((tx % n) + n) % n
                val key = "$zoom/$realX/$ty"
                visible.add(key)
                if (tiles.containsKey(key) || !attempted.add(key)) continue
                scope.launch {
                    val bmp = tileSemaphore.withPermit {
                        withContext(Dispatchers.IO) { fetchTile(zoom, realX, ty) }
                    }
                    if (bmp != null) {
                        tiles[key] = bmp
                    } else {
                        attempted.remove(key)
                        if (status.isEmpty()) {
                            status = "Map pictures need internet. Searching and saving still work."
                        }
                    }
                }
            }
        }
        // Drop pictures that are no longer on screen when the cache gets big.
        if (tiles.size > MAX_TILES_IN_MEMORY) {
            tiles.keys.toList().forEach { key ->
                if (key !in visible) tiles.remove(key)
            }
            attempted.retainAll(visible + attempted.filter { it.startsWith("$zoom/") && tiles.containsKey(it) })
        }
    }

    fun lookUpAddress(lat: Double, lon: Double) {
        address = ""
        finding = true
        scope.launch {
            val label = withContext(Dispatchers.IO) { reverseLabel(lat, lon) }
            val current = pin
            if (current != null && current.first == lat && current.second == lon) {
                address = label
                finding = false
            }
        }
    }

    fun pickPoint(lat: Double, lon: Double) {
        pin = lat to lon
        status = ""
        lookUpAddress(lat, lon)
    }

    fun choose(place: Place) {
        centerLat = place.lat
        centerLon = place.lon
        zoom = 17
        pin = place.lat to place.lon
        address = place.name
        finding = false
        status = ""
        autocomplete = false
        query = place.name
        results = emptyList()
    }

    fun useCurrentLocation() {
        if (locating) return
        if (ActiveState.running) {
            status = "SpotLock is active. Press Stop first, then try again for the real location."
            return
        }
        locating = true
        status = ""
        scope.launch {
            val found = withContext(Dispatchers.IO) {
                try {
                    currentLocation(context)
                } catch (e: Exception) {
                    null
                }
            }
            locating = false
            if (found == null) {
                status = "No location yet. Check that Location is on, then try again."
                return@launch
            }
            centerLat = found.first
            centerLon = found.second
            zoom = 17
            pin = found
            status = ""
            lookUpAddress(found.first, found.second)
        }
    }

    fun runSearch() {
        val q = query.trim()
        if (q.isEmpty() || searching) return
        autocomplete = false
        searching = true
        status = ""
        results = emptyList()
        scope.launch {
            val rows = withContext(Dispatchers.IO) {
                try {
                    searchPlaces(q)
                } catch (e: Exception) {
                    null
                }
            }
            searching = false
            if (rows == null) {
                status = "Search needs an internet connection."
            } else if (rows.isEmpty()) {
                status = "No place in Israel matches that name."
            } else if (rows.size == 1) {
                choose(rows[0])
            } else {
                results = rows
            }
        }
    }

    Column(modifier.fillMaxSize()) {
        Column(Modifier.fillMaxWidth().padding(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = query,
                    onValueChange = {
                        query = it
                        autocomplete = true
                        status = ""
                    },
                    modifier = Modifier.weight(1f),
                    singleLine = true,
                    placeholder = { Text("Type an address or place", fontSize = 14.sp) },
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { runSearch() })
                )
                Spacer(Modifier.width(6.dp))
                Button(onClick = { runSearch() }) { Text("Find") }
            }
            OutlinedButton(
                onClick = { useCurrentLocation() },
                enabled = !locating,
                modifier = Modifier.fillMaxWidth().padding(top = 6.dp)
            ) {
                Text(
                    if (locating) "Finding your location..." else "Use my current location",
                    fontSize = 14.sp
                )
            }
            if ((searching || suggesting) && results.isEmpty()) {
                Text(
                    "Searching...",
                    Modifier.padding(top = 4.dp),
                    fontSize = 12.sp,
                    color = Color(0xFF52525B)
                )
            }
            if (results.isNotEmpty() && !searching) {
                Text(
                    "Pick a suggestion to set it as the address",
                    Modifier.padding(top = 4.dp),
                    fontSize = 12.sp,
                    color = Color(0xFF52525B)
                )
            }
            if (status.isNotEmpty()) {
                Text(
                    status,
                    Modifier.padding(top = 4.dp),
                    fontSize = 12.sp,
                    color = Color(0xFFB91C1C)
                )
            }
            if (results.isNotEmpty()) {
                Card(
                    modifier = Modifier.fillMaxWidth().padding(top = 6.dp)
                ) {
                    LazyColumn(Modifier.heightIn(max = 240.dp)) {
                        items(results) { place ->
                            Text(
                                place.name,
                                Modifier
                                    .fillMaxWidth()
                                    .clickable { choose(place) }
                                    .padding(12.dp),
                                fontSize = 14.sp
                            )
                            HorizontalDivider()
                        }
                    }
                }
            }
        }

        Box(
            Modifier
                .weight(1f)
                .fillMaxWidth()
                .background(Color(0xFFE5E7EB))
        ) {
            Canvas(
                Modifier
                    .fillMaxSize()
                    .onSizeChanged { mapSize = it }
                    .pointerInput(zoom, tileSize, mapSize) {
                        detectTapGestures { off ->
                            if (mapSize.width == 0) return@detectTapGestures
                            val wx = lonToX(centerLon, zoom, tileSize) - mapSize.width / 2f + off.x
                            val wy = latToY(centerLat, zoom, tileSize) - mapSize.height / 2f + off.y
                            pickPoint(yToLat(wy, zoom, tileSize), xToLon(wx, zoom, tileSize))
                        }
                    }
                    .pointerInput(zoom, tileSize) {
                        detectDragGestures { change, drag ->
                            change.consume()
                            val world = tileSize * (1 shl zoom)
                            val wx = lonToX(centerLon, zoom, tileSize) - drag.x
                            val wy = latToY(centerLat, zoom, tileSize) - drag.y
                            var lon = (wx / world) * 360.0 - 180.0
                            lon = ((lon + 180.0) % 360.0 + 360.0) % 360.0 - 180.0
                            centerLon = lon
                            centerLat = yToLat(wy, zoom, tileSize).coerceIn(-85.0, 85.0)
                        }
                    }
            ) {
                val n = 1 shl zoom
                val cx = lonToX(centerLon, zoom, tileSize)
                val cy = latToY(centerLat, zoom, tileSize)
                val left = cx - size.width / 2f
                val top = cy - size.height / 2f
                val x0 = floor(left / tileSize).toInt()
                val x1 = floor((left + size.width) / tileSize).toInt()
                val y0 = floor(top / tileSize).toInt()
                val y1 = floor((top + size.height) / tileSize).toInt()
                val tilePx = tileSize.roundToInt()
                for (tx in x0..x1) {
                    for (ty in y0..y1) {
                        if (ty < 0 || ty >= n) continue
                        val realX = ((tx % n) + n) % n
                        val tile = tiles["$zoom/$realX/$ty"] ?: continue
                        drawImage(
                            image = tile,
                            dstOffset = IntOffset(
                                (tx * tileSize - left).roundToInt(),
                                (ty * tileSize - top).roundToInt()
                            ),
                            dstSize = IntSize(tilePx, tilePx),
                            filterQuality = FilterQuality.Low
                        )
                    }
                }

                val p = pin
                if (p != null) {
                    val px = (lonToX(p.second, zoom, tileSize) - left).toFloat()
                    val py = (latToY(p.first, zoom, tileSize) - top).toFloat()
                    val center = Offset(px, py)
                    drawCircle(Color(0x33000000), radius = 16.dp.toPx(), center = center + Offset(0f, 4.dp.toPx()))
                    drawCircle(Color.White, radius = 10.dp.toPx(), center = center)
                    drawCircle(Color(0xFFDC2626), radius = 7.dp.toPx(), center = center)
                    drawCircle(
                        Color.White,
                        radius = 10.dp.toPx(),
                        center = center,
                        style = Stroke(width = 2.dp.toPx())
                    )
                }
            }

            Column(
                Modifier.align(Alignment.TopEnd).padding(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Button(
                    onClick = { zoom = (zoom + 1).coerceAtMost(MAX_ZOOM) },
                    contentPadding = PaddingValues(0.dp),
                    modifier = Modifier.size(44.dp)
                ) { Text("+", fontSize = 20.sp, fontWeight = FontWeight.Bold) }
                Button(
                    onClick = { zoom = (zoom - 1).coerceAtLeast(MIN_ZOOM) },
                    contentPadding = PaddingValues(0.dp),
                    modifier = Modifier.size(44.dp)
                ) { Text("−", fontSize = 20.sp, fontWeight = FontWeight.Bold) }
            }

            Column(
                Modifier
                    .align(Alignment.BottomStart)
                    .padding(8.dp)
                    .fillMaxWidth()
                    .background(Color(0xF2FFFFFF), RoundedCornerShape(10.dp))
                    .padding(10.dp)
            ) {
                val text = when {
                    finding -> "Finding the address..."
                    address.isNotBlank() -> address
                    else -> "Tap the map, type an address, or use your location."
                }
                if (address.isNotBlank() && !finding) {
                    Text(
                        "Preferred address",
                        fontSize = 10.sp,
                        color = Color(0xFF71717A)
                    )
                }
                Text(text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = Color(0xFF18181B))
                val p = pin
                if (p != null) {
                    Text(
                        formatCoords(p.first, p.second),
                        fontSize = 11.sp,
                        fontFamily = FontFamily.Monospace,
                        color = Color(0xFF52525B)
                    )
                }
                Text(
                    "Map © OpenStreetMap contributors · © CARTO",
                    fontSize = 9.sp,
                    color = Color(0xFF71717A)
                )
            }
        }

        Row(
            Modifier.fillMaxWidth().padding(8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedButton(
                onClick = {
                    pin = null
                    address = ""
                    finding = false
                    status = ""
                    results = emptyList()
                    autocomplete = false
                },
                modifier = Modifier.weight(1f)
            ) { Text("Clear pin") }
            Button(
                onClick = {
                    val p = pin
                    if (p != null) onPick(p.first, p.second, if (finding) "" else address)
                },
                enabled = pin != null,
                modifier = Modifier.weight(2f)
            ) { Text("Save this spot") }
        }
    }
}

// Real position of the phone, from GPS or the network. Returns null if the app may
// not read the location, or if no position is known yet.
@SuppressLint("MissingPermission")
private fun currentLocation(context: Context): Pair<Double, Double>? {
    val fine = ContextCompat.checkSelfPermission(
        context, Manifest.permission.ACCESS_FINE_LOCATION
    ) == PackageManager.PERMISSION_GRANTED
    val coarse = ContextCompat.checkSelfPermission(
        context, Manifest.permission.ACCESS_COARSE_LOCATION
    ) == PackageManager.PERMISSION_GRANTED
    if (!fine && !coarse) return null
    val lm = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager ?: return null
    val providers = listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER)
    var best: Location? = null
    for (p in providers) {
        val l = try {
            lm.getLastKnownLocation(p)
        } catch (e: Exception) {
            null
        }
        if (l != null && (best == null || l.time > best!!.time)) best = l
    }
    if (best != null && System.currentTimeMillis() - best!!.time < 60_000) {
        return best!!.latitude to best!!.longitude
    }
    for (p in providers) {
        val fresh = requestFresh(lm, p, 8000)
        if (fresh != null) return fresh.latitude to fresh.longitude
    }
    return best?.let { it.latitude to it.longitude }
}

@SuppressLint("MissingPermission")
private fun requestFresh(lm: LocationManager, provider: String, timeoutMs: Long): Location? {
    val latch = CountDownLatch(1)
    val holder = AtomicReference<Location?>(null)
    val listener = object : LocationListener {
        override fun onLocationChanged(location: Location) {
            holder.set(location)
            latch.countDown()
        }

        @Deprecated("Not used")
        override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {}

        override fun onProviderEnabled(provider: String) {}

        override fun onProviderDisabled(provider: String) {}
    }
    return try {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val consumer = java.util.function.Consumer<Location?> { loc ->
                holder.set(loc)
                latch.countDown()
            }
            lm.getCurrentLocation(provider, null, Executor { it.run() }, consumer)
        } else {
            @Suppress("DEPRECATION")
            lm.requestSingleUpdate(provider, listener, Looper.getMainLooper())
        }
        if (latch.await(timeoutMs, TimeUnit.MILLISECONDS)) holder.get() else null
    } catch (e: Exception) {
        null
    }
}

private fun formatCoords(lat: Double, lon: Double): String {
    return String.format(java.util.Locale.US, "%.5f, %.5f", lat, lon)
}

// --- Map math (Web Mercator), with positions in screen pixels ---

private fun worldSize(zoom: Int, tileSize: Float): Double = tileSize * (1 shl zoom).toDouble()

private fun lonToX(lon: Double, zoom: Int, tileSize: Float): Double {
    return (lon + 180.0) / 360.0 * worldSize(zoom, tileSize)
}

private fun latToY(lat: Double, zoom: Int, tileSize: Float): Double {
    val rad = lat * PI / 180.0
    val y = 1.0 - (kotlin.math.ln(kotlin.math.tan(rad) + 1.0 / kotlin.math.cos(rad)) / PI)
    return y / 2.0 * worldSize(zoom, tileSize)
}

private fun xToLon(x: Double, zoom: Int, tileSize: Float): Double {
    return (x / worldSize(zoom, tileSize)) * 360.0 - 180.0
}

private fun yToLat(y: Double, zoom: Int, tileSize: Float): Double {
    val n = PI * (1.0 - 2.0 * y / worldSize(zoom, tileSize))
    return atan(sinh(n)) * 180.0 / PI
}

// --- Web calls ---

// CARTO Voyager: an OpenStreetMap-based street style with full street names,
// house numbers and place labels, like a consumer map app. No key needed.
private fun tileUrl(z: Int, x: Int, y: Int): String {
    val sub = "abcd"[((x + y) % 4 + 4) % 4]
    return "https://$sub.basemaps.cartocdn.com/rastertiles/voyager/$z/$x/$y.png"
}

private fun fetchTile(z: Int, x: Int, y: Int): ImageBitmap? {
    return try {
        val url = URL(tileUrl(z, x, y))
        val c = url.openConnection() as HttpURLConnection
        c.connectTimeout = 8000
        c.readTimeout = 8000
        c.setRequestProperty("User-Agent", USER_AGENT)
        c.inputStream.use { BitmapFactory.decodeStream(it)?.asImageBitmap() }
    } catch (e: Exception) {
        null
    }
}

private fun httpGet(url: String): String {
    val c = URL(url).openConnection() as HttpURLConnection
    c.connectTimeout = 10000
    c.readTimeout = 10000
    c.setRequestProperty("User-Agent", USER_AGENT)
    c.setRequestProperty("Accept", "application/json")
    return c.inputStream.bufferedReader().use { it.readText() }
}

private fun firstNonBlank(o: JSONObject, vararg keys: String): String {
    for (k in keys) {
        val v = o.optString(k)
        if (v.isNotBlank()) return v
    }
    return ""
}

// Short readable label: street and house number, then city.
private fun labelFrom(a: JSONObject?, fallback: String?): String {
    val parts = mutableListOf<String>()
    if (a != null) {
        val road = firstNonBlank(a, "road", "pedestrian", "footway", "neighbourhood", "suburb")
        val num = a.optString("house_number")
        val city = firstNonBlank(a, "city", "town", "village", "municipality", "county")
        if (road.isNotBlank()) parts.add(if (num.isNotBlank()) "$road $num" else road)
        if (city.isNotBlank()) parts.add(city)
    }
    val s = parts.joinToString(", ")
    return s.ifBlank { fallback?.trim().orEmpty() }
}

private fun searchPlaces(q: String): List<Place> {
    val url = "https://nominatim.openstreetmap.org/search?format=jsonv2&addressdetails=1" +
        "&limit=8&countrycodes=il&accept-language=he,en&q=" +
        URLEncoder.encode(q, "UTF-8")
    val arr = JSONArray(httpGet(url))
    val out = mutableListOf<Place>()
    for (i in 0 until arr.length()) {
        val o = arr.optJSONObject(i) ?: continue
        val lat = o.optString("lat").toDoubleOrNull() ?: continue
        val lon = o.optString("lon").toDoubleOrNull() ?: continue
        val fallback = o.optString("display_name").ifBlank { o.optString("name") }
        val name = labelFrom(o.optJSONObject("address"), fallback)
        out.add(Place(name.ifBlank { "Result" }, lat, lon))
    }
    return out
}

private fun reverseLabel(lat: Double, lon: Double): String {
    return try {
        val url = "https://nominatim.openstreetmap.org/reverse?format=jsonv2&zoom=18" +
            "&addressdetails=1&accept-language=he,en&lat=$lat&lon=$lon"
        val o = JSONObject(httpGet(url))
        labelFrom(o.optJSONObject("address"), o.optString("display_name"))
    } catch (e: Exception) {
        ""
    }
}
