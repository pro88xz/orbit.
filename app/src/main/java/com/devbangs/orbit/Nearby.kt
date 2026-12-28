package com.devbangs.orbit

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Geocoder
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import android.os.Bundle
import android.os.CancellationSignal
import android.os.Looper
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Locale
import java.util.concurrent.Executors
import kotlin.coroutines.resume

private val NearbyMuted = OrbitBone.copy(alpha = 0.60f)

internal fun coarseGeohash(context: Context): String? {
    val fine = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
    if (!fine) return null
    return lastCoarseFix(context)?.let { Geohash.encode(it.first, it.second, 5) }
}

/** Last known coarse fix, or a single fresh request with an ~8s timeout. */
internal suspend fun resolveCoarseFix(context: Context): Pair<Double, Double>? {
    val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
    if (!granted) return null
    lastCoarseFix(context)?.let { return it }
    return requestFreshCoarseFix(context)
}

internal suspend fun resolveCoarseGeohash(context: Context): String? =
    resolveCoarseFix(context)?.let { Geohash.encode(it.first, it.second, 5) }

@SuppressLint("MissingPermission")
private fun lastCoarseFix(context: Context): Pair<Double, Double>? {
    val lm = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager ?: return null
    val loc = listOf(LocationManager.NETWORK_PROVIDER, LocationManager.GPS_PROVIDER, LocationManager.PASSIVE_PROVIDER)
        .mapNotNull { runCatching { lm.getLastKnownLocation(it) }.getOrNull() }
        .maxByOrNull { it.time }
    return loc?.let { it.latitude to it.longitude }
}

@SuppressLint("MissingPermission")
private suspend fun requestFreshCoarseFix(context: Context): Pair<Double, Double>? {
    val lm = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager ?: return null
    val providers = listOf(LocationManager.NETWORK_PROVIDER, LocationManager.GPS_PROVIDER)
        .filter { runCatching { lm.isProviderEnabled(it) }.getOrDefault(false) }
        .ifEmpty { listOf(LocationManager.NETWORK_PROVIDER) }
    val loc = withTimeoutOrNull(8_000) {
        for (provider in providers) {
            requestSingleFix(lm, provider)?.let { return@withTimeoutOrNull it }
        }
        null
    }
    return loc?.let { it.latitude to it.longitude } ?: lastCoarseFix(context)
}

@SuppressLint("MissingPermission")
private suspend fun requestSingleFix(lm: LocationManager, provider: String): Location? =
    suspendCancellableCoroutine { cont ->
        if (Build.VERSION.SDK_INT >= 30) {
            val signal = CancellationSignal()
            cont.invokeOnCancellation { signal.cancel() }
            runCatching {
                lm.getCurrentLocation(provider, signal, Executors.newSingleThreadExecutor()) { loc ->
                    if (cont.isActive) cont.resume(loc)
                }
            }.onFailure {
                if (cont.isActive) cont.resume(null)
            }
        } else {
            val listener = object : LocationListener {
                override fun onLocationChanged(location: Location) {
                    runCatching { lm.removeUpdates(this) }
                    if (cont.isActive) cont.resume(location)
                }
                @Deprecated("Deprecated in Java")
                override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {}
                override fun onProviderEnabled(provider: String) {}
                override fun onProviderDisabled(provider: String) {
                    if (cont.isActive) cont.resume(null)
                }
            }
            cont.invokeOnCancellation { runCatching { lm.removeUpdates(listener) } }
            runCatching {
                @Suppress("DEPRECATION")
                lm.requestSingleUpdate(provider, listener, Looper.getMainLooper())
            }.onFailure {
                if (cont.isActive) cont.resume(null)
            }
        }
    }

internal suspend fun coarseRegionName(context: Context, fix: Pair<Double, Double>? = null): String? = withContext(Dispatchers.IO) {
    val point = fix ?: lastCoarseFix(context) ?: return@withContext null
    runCatching {
        val geo = Geocoder(context, Locale.getDefault())
        @Suppress("DEPRECATION")
        val place = geo.getFromLocation(point.first, point.second, 1)?.firstOrNull()
        listOfNotNull(place?.locality, place?.subAdminArea, place?.adminArea)
            .firstOrNull { it.isNotBlank() }
    }.getOrNull()
}

internal suspend fun geohashForPlace(context: Context, query: String): Pair<String, String>? = withContext(Dispatchers.IO) {
    val q = query.trim()
    if (q.length < 2) return@withContext null
    runCatching {
        val geo = Geocoder(context, Locale.getDefault())
        @Suppress("DEPRECATION")
        val place = geo.getFromLocationName(q, 1)?.firstOrNull() ?: return@runCatching null
        val hash = Geohash.encode(place.latitude, place.longitude, 5)
        val label = listOfNotNull(place.locality, place.subAdminArea, place.adminArea, q)
            .first { it.isNotBlank() }
        hash to label
    }.getOrNull()
}

/** What was on screen stays when Orbit can't be reached, and the screen says so instead of "nothing nearby". */
private suspend fun loadNearby(context: Context, state: OrbitState, hash: String) {
    val found = try {
        SupabaseApi.fetchNearby(context, hash.take(4))
    } catch (e: kotlinx.coroutines.CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    }
    state.nearbyFailed = found == null
    if (found != null) state.nearbyPosts = found
    state.nearbyReady = true
}

/** Keeps Nearby loaded whenever the tab is open, including when the feed already has videos. */
@Composable
internal fun NearbyLoader(state: OrbitState) {
    val context = LocalContext.current
    val signedIn = Auth.email(context) != null
    val permission = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
    LaunchedEffect(state.feed, state.nearbyOptIn, signedIn, permission, state.reloadTick, state.nearbyPrefix) {
        if (state.feed != 1 || !signedIn || !state.nearbyOptIn || !permission) return@LaunchedEffect
        state.nearbyLocationMissing = false
        val hash = state.nearbyPrefix ?: resolveCoarseGeohash(context)
        if (hash == null) {
            state.nearbyPosts = emptyList()
            state.nearbyReady = true
            state.nearbyLocationMissing = true
            return@LaunchedEffect
        }
        state.nearbyPrefix = hash
        if (state.nearbyRegion.isNullOrBlank()) {
            state.nearbyRegion = coarseRegionName(context, lastCoarseFix(context) ?: resolveCoarseFix(context))
        }
        SupabaseApi.setNearbyLocation(context, hash, state.nearbyRegion)
        loadNearby(context, state, hash)
        state.nearbyLocationMissing = false
    }
}

@Composable
internal fun NearbyLocationPill(state: OrbitState, modifier: Modifier = Modifier) {
    val label = when {
        !state.nearbyOptIn -> "Nearby is off"
        state.nearbyRegion.isNullOrBlank() -> "Approximate area"
        else -> state.nearbyRegion
    }
    Row(
        modifier
            .clip(RoundedCornerShape(20.dp))
            .background(OrbitVoid.copy(alpha = .45f))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null
            ) { state.nearbyControlsOpen = true }
            .padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(Ph.MapPinBold, null, tint = OrbitBone.copy(alpha = .9f), modifier = Modifier.size(14.dp))
        Spacer(Modifier.width(6.dp))
        Text(
            label.orEmpty(),
            color = OrbitBone.copy(alpha = .92f),
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            softWrap = false
        )
        Spacer(Modifier.width(8.dp))
        Icon(Ph.SlidersHorizontalBold, "Nearby location controls", tint = OrbitBone.copy(alpha = .8f), modifier = Modifier.size(14.dp))
    }
}

@Composable
internal fun NearbyControlsSheet(state: OrbitState) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var city by remember { mutableStateOf(state.nearbyRegion.orEmpty()) }
    var busy by remember { mutableStateOf(false) }
    Box(
        Modifier.fillMaxSize().background(OrbitVoid.copy(alpha = .55f))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null
            ) { state.nearbyControlsOpen = false },
        contentAlignment = Alignment.BottomCenter
    ) {
        Column(
            Modifier.fillMaxWidth()
                .clip(RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp))
                .background(OrbitVoid)
                .border(1.dp, OrbitBone.copy(alpha = 0.14f), RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp))
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null
                ) {}
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(22.dp)
        ) {
            Text("Nearby location", color = OrbitBone, fontSize = 20.sp, fontWeight = FontWeight.Bold)
            Text(
                "Nearby uses an approximate city or area only. Exact location is never stored or shown to other people.",
                color = NearbyMuted, fontSize = 14.sp, modifier = Modifier.padding(top = 8.dp, bottom = 16.dp)
            )
            Text("City or area", color = NearbyMuted, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            BasicTextField(
                value = city,
                onValueChange = { city = it.take(80) },
                singleLine = true,
                textStyle = TextStyle(color = OrbitBone, fontSize = 16.sp),
                cursorBrush = SolidColor(OrbitBone),
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp)
                    .clip(RoundedCornerShape(12.dp)).background(OrbitVoid)
                    .border(1.dp, OrbitBone.copy(alpha = 0.14f), RoundedCornerShape(12.dp))
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                decorationBox = { inner ->
                    Box {
                        if (city.isEmpty()) Text("e.g. Manchester", color = NearbyMuted, fontSize = 16.sp)
                        inner()
                    }
                }
            )
            Spacer(Modifier.height(14.dp))
            Button(
                onClick = {
                    busy = true
                    scope.launch {
                        val found = geohashForPlace(context, city)
                        busy = false
                        if (found == null) {
                            Notice.show("Couldn't find that city or area")
                        } else {
                            if (!state.nearbyOptIn) {
                                if (SupabaseApi.updatePrivacy(context) { it.copy(nearbyOptIn = true) } == null) {
                                    Notice.show("Couldn't turn on Nearby. Try again.")
                                    return@launch
                                }
                                state.nearbyOptIn = true
                            }
                            state.nearbyPrefix = found.first
                            state.nearbyRegion = found.second
                            state.nearbyLocationMissing = false
                            SupabaseApi.setNearbyLocation(context, found.first, found.second)
                            loadNearby(context, state, found.first)
                            state.nearbyControlsOpen = false
                        }
                    }
                },
                enabled = !busy && city.isNotBlank(),
                colors = ButtonDefaults.buttonColors(containerColor = OrbitBone, contentColor = OrbitVoid),
                modifier = Modifier.fillMaxWidth()
            ) { Text(if (busy) "Looking up…" else "Use this area", fontWeight = FontWeight.Bold) }
            Spacer(Modifier.height(8.dp))
            Button(
                onClick = {
                    scope.launch {
                        val hash = resolveCoarseGeohash(context)
                        if (hash == null) {
                            Notice.show("Allow coarse location to refresh your area")
                            return@launch
                        }
                        val region = coarseRegionName(context, resolveCoarseFix(context))
                        state.nearbyPrefix = hash
                        state.nearbyRegion = region
                        state.nearbyLocationMissing = false
                        city = region.orEmpty()
                        SupabaseApi.setNearbyLocation(context, hash, region)
                        loadNearby(context, state, hash)
                        state.nearbyControlsOpen = false
                    }
                },
                colors = ButtonDefaults.buttonColors(containerColor = OrbitVoid, contentColor = OrbitBone),
                modifier = Modifier.fillMaxWidth().border(1.dp, OrbitBone.copy(alpha = 0.14f), RoundedCornerShape(20.dp))
            ) { Text("Use current approximate area", fontWeight = FontWeight.Bold) }
            Spacer(Modifier.height(8.dp))
            Text(
                if (state.nearbyOptIn) "Turn off Nearby" else "Turn on Nearby",
                color = OrbitBone,
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.align(Alignment.CenterHorizontally).noRippleClickable {
                    scope.launch {
                        val turnOn = !state.nearbyOptIn
                        val next = SupabaseApi.updatePrivacy(context) { it.copy(nearbyOptIn = turnOn) }
                        if (next != null) {
                            state.nearbyOptIn = next.nearbyOptIn
                            if (!next.nearbyOptIn) {
                                state.nearbyPosts = emptyList()
                                state.nearbyReady = false
                            }
                            state.nearbyControlsOpen = false
                        } else Notice.show("Couldn't update Nearby")
                    }
                }.padding(10.dp)
            )
        }
    }
}

@Composable
internal fun NearbyGate(
    state: OrbitState,
    optedIn: Boolean,
    onNeedSignIn: () -> Unit,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val signedIn = Auth.email(context) != null
    var permission by remember {
        mutableStateOf(ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED)
    }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { permission = it }

    Column(
        modifier.fillMaxSize().padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(Ph.PlanetBold, null, tint = OrbitBone, modifier = Modifier.size(42.dp))
        Spacer(Modifier.height(14.dp))
        when {
            !signedIn -> {
                Text("Sign in for Nearby", color = OrbitBone, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                Text("Nearby is opt-in and only uses a coarse, city-level area.", color = NearbyMuted, fontSize = 14.sp, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 6.dp, bottom = 18.dp))
                Button(onClick = onNeedSignIn, colors = ButtonDefaults.buttonColors(containerColor = OrbitBone, contentColor = OrbitVoid)) { Text("Log in") }
            }
            Ages.limited -> {
                Text("Nearby is for people $GROWN_UP and over", color = OrbitBone, fontSize = 20.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
                Text("It opens by itself when you are old enough. Your own videos never show a place.", color = NearbyMuted, fontSize = 14.sp, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 6.dp))
            }
            !optedIn -> {
                Text("Nearby is off", color = OrbitBone, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                Text("Turn on Nearby to share a coarse area and see videos from around you. Exact location is never stored.", color = NearbyMuted, fontSize = 14.sp, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 6.dp, bottom = 18.dp))
                Button(onClick = { state.nearbyControlsOpen = true }, colors = ButtonDefaults.buttonColors(containerColor = OrbitBone, contentColor = OrbitVoid)) { Text("Turn on Nearby") }
                Spacer(Modifier.height(8.dp))
                Text("Privacy settings", color = NearbyMuted, fontSize = 14.sp, modifier = Modifier.noRippleClickable(onClick = onOpenSettings).padding(8.dp))
            }
            !permission -> {
                Text("Allow coarse location", color = OrbitBone, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                Text("Orbit only uses a city-level area so Nearby can find videos around you.", color = NearbyMuted, fontSize = 14.sp, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 6.dp, bottom = 18.dp))
                Button(onClick = { ask.launch(Manifest.permission.ACCESS_COARSE_LOCATION) }, colors = ButtonDefaults.buttonColors(containerColor = OrbitBone, contentColor = OrbitVoid)) { Text("Allow location") }
            }
            state.nearbyReady && state.nearbyLocationMissing -> {
                Text("Couldn't find your area", color = OrbitBone, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                Text(
                    "Orbit couldn't get a coarse location fix. Pick a city or area to see Nearby videos around that place.",
                    color = NearbyMuted, fontSize = 14.sp, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 6.dp, bottom = 18.dp)
                )
                Button(onClick = { state.nearbyControlsOpen = true }, colors = ButtonDefaults.buttonColors(containerColor = OrbitBone, contentColor = OrbitVoid)) { Text("Choose a city") }
            }
            state.nearbyReady && state.nearbyFailed && state.nearbyPosts.isEmpty() -> {
                Text("Nearby didn't load", color = OrbitBone, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                Text("Check your connection and try again.", color = NearbyMuted, fontSize = 14.sp, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 6.dp, bottom = 18.dp))
                Button(onClick = { state.reload() }, colors = ButtonDefaults.buttonColors(containerColor = OrbitBone, contentColor = OrbitVoid)) { Text("Try again") }
            }
            state.nearbyReady && state.nearbyPosts.isEmpty() -> {
                Text("Nothing nearby yet", color = OrbitBone, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                Text(
                    "When people around ${state.nearbyRegion ?: "you"} share with Nearby on, their videos show up here. You can change the area or browse Discover.",
                    color = NearbyMuted, fontSize = 14.sp, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 6.dp, bottom = 18.dp)
                )
                Button(onClick = { state.nearbyControlsOpen = true }, colors = ButtonDefaults.buttonColors(containerColor = OrbitBone, contentColor = OrbitVoid)) { Text("Change area") }
            }
            else -> FeedLoadingState()
        }
    }
}
