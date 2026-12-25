package com.orbit.social

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.LocationManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat

private val NearbyMuted = Color(0xFF9A9CA6)

internal fun coarseGeohash(context: Context): String? {
    val fine = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
    if (!fine) return null
    return lastCoarseFix(context)?.let { Geohash.encode(it.first, it.second, 5) }
}

@SuppressLint("MissingPermission")
private fun lastCoarseFix(context: Context): Pair<Double, Double>? {
    val lm = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager ?: return null
    val loc = listOf(LocationManager.NETWORK_PROVIDER, LocationManager.GPS_PROVIDER, LocationManager.PASSIVE_PROVIDER)
        .mapNotNull { runCatching { lm.getLastKnownLocation(it) }.getOrNull() }
        .maxByOrNull { it.time }
    return loc?.let { it.latitude to it.longitude }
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

    LaunchedEffect(permission, optedIn, signedIn) {
        if (!signedIn || !optedIn || !permission) return@LaunchedEffect
        val hash = coarseGeohash(context) ?: return@LaunchedEffect
        state.nearbyPrefix = hash
        SupabaseApi.setNearbyLocation(context, hash, null)
        state.nearbyPosts = runCatching { SupabaseApi.fetchNearby(context, hash.take(4)) }.getOrDefault(emptyList())
        state.nearbyReady = true
    }

    Column(
        modifier.fillMaxSize().padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(Ph.PlanetBold, null, tint = Color.White, modifier = Modifier.size(42.dp))
        Spacer(Modifier.height(14.dp))
        when {
            !signedIn -> {
                Text("Sign in for Nearby", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                Text("Nearby is opt-in and only uses a coarse, city-level area.", color = NearbyMuted, fontSize = 14.sp, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 6.dp, bottom = 18.dp))
                Button(onClick = onNeedSignIn, colors = ButtonDefaults.buttonColors(containerColor = Color.White, contentColor = Color.Black)) { Text("Log in") }
            }
            !optedIn -> {
                Text("Nearby is off", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                Text("Turn on Nearby in Settings to share a coarse area and see videos from around you. Exact location is never stored.", color = NearbyMuted, fontSize = 14.sp, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 6.dp, bottom = 18.dp))
                Button(onClick = onOpenSettings, colors = ButtonDefaults.buttonColors(containerColor = Color.White, contentColor = Color.Black)) { Text("Open Settings") }
            }
            !permission -> {
                Text("Allow coarse location", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                Text("Orbit only uses a city-level area so Nearby can find videos around you.", color = NearbyMuted, fontSize = 14.sp, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 6.dp, bottom = 18.dp))
                Button(onClick = { ask.launch(Manifest.permission.ACCESS_COARSE_LOCATION) }, colors = ButtonDefaults.buttonColors(containerColor = Color.White, contentColor = Color.Black)) { Text("Allow location") }
            }
            state.nearbyReady && state.nearbyPosts.isEmpty() -> {
                Text("Nothing nearby yet", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                Text("When people around you share with Nearby on, their videos show up here.", color = NearbyMuted, fontSize = 14.sp, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 6.dp))
            }
            else -> OrbitLoader(diameter = 64.dp)
        }
    }
}
