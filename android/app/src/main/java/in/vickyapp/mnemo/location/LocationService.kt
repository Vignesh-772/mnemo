package `in`.vickyapp.mnemo.location

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Address
import android.location.Geocoder
import android.location.Location
import android.location.LocationManager
import android.os.Build
import android.os.CancellationSignal
import androidx.core.content.ContextCompat
import com.google.android.gms.location.CurrentLocationRequest
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import `in`.vickyapp.mnemo.domain.Place
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Locale
import kotlin.coroutines.resume

/**
 * One-shot "where am I" for the editor (spec §4.3): when-in-use and coarse only, no background
 * location, nothing kept running. The reverse geocoding goes through the platform Geocoder,
 * the same OS facility every maps-aware app uses; Mnemo itself sends no coordinates anywhere.
 */
class LocationService(private val context: Context) {
    fun hasPermission(): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

    /** The current place, or null when no fix arrived in time. A failed geocode still yields the coordinates. */
    suspend fun currentPlace(): Place? {
        if (!hasPermission()) return null
        val location = withTimeoutOrNull(FIX_TIMEOUT_MS) { currentLocation() } ?: return null
        val address = withTimeoutOrNull(GEOCODE_TIMEOUT_MS) { reverseGeocode(location.latitude, location.longitude) }
        return Place(
            lat = location.latitude,
            lng = location.longitude,
            accuracyM = if (location.hasAccuracy()) location.accuracy else null,
            placeName = address?.let(::placeNameOf),
            locality = address?.let { it.locality ?: it.subAdminArea ?: it.adminArea },
            country = address?.countryName,
        )
    }

    @SuppressLint("MissingPermission") // hasPermission() was checked above
    private suspend fun currentLocation(): Location? {
        val fused = runCatching {
            val client = LocationServices.getFusedLocationProviderClient(context)
            // A diary place only needs to be roughly right, so a fix a few minutes old is as good as a new one and instant.
            val recent = client.lastLocation.await()
                ?.takeIf { System.currentTimeMillis() - it.time <= RECENT_FIX_MS }
            recent ?: client.getCurrentLocation(
                CurrentLocationRequest.Builder()
                    .setPriority(Priority.PRIORITY_BALANCED_POWER_ACCURACY)
                    .setMaxUpdateAgeMillis(RECENT_FIX_MS)
                    .setDurationMillis(FIX_TIMEOUT_MS - 1_000L)
                    .build(),
                null,
            ).await()
        }.getOrNull()
        return fused ?: platformLocation()
    }

    // Devices without Google Play services have no fused provider; the framework's network provider is enough for a coarse fix.
    @SuppressLint("MissingPermission")
    private suspend fun platformLocation(): Location? {
        val manager = context.getSystemService(LocationManager::class.java) ?: return null
        val provider = listOf(LocationManager.NETWORK_PROVIDER, LocationManager.PASSIVE_PROVIDER)
            .firstOrNull { runCatching { manager.isProviderEnabled(it) }.getOrDefault(false) }
            ?: return null
        return runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                suspendCancellableCoroutine { cont ->
                    val signal = CancellationSignal()
                    cont.invokeOnCancellation { signal.cancel() }
                    manager.getCurrentLocation(provider, signal, ContextCompat.getMainExecutor(context)) { cont.resume(it) }
                }
            } else {
                manager.getLastKnownLocation(provider)
            }
        }.getOrNull()
    }

    private suspend fun reverseGeocode(lat: Double, lng: Double): Address? {
        if (!Geocoder.isPresent()) return null
        val geocoder = Geocoder(context, Locale.getDefault())
        return runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                suspendCancellableCoroutine<Address?> { cont ->
                    geocoder.getFromLocation(
                        lat, lng, 1,
                        object : Geocoder.GeocodeListener {
                            override fun onGeocode(addresses: MutableList<Address>) = cont.resume(addresses.firstOrNull())
                            override fun onError(errorMessage: String?) = cont.resume(null)
                        },
                    )
                }
            } else {
                withContext(Dispatchers.IO) {
                    @Suppress("DEPRECATION")
                    geocoder.getFromLocation(lat, lng, 1)?.firstOrNull()
                }
            }
        }.getOrNull()
    }

    /** A feature name that is just a house number says nothing; prefer the street or neighbourhood then. */
    private fun placeNameOf(address: Address): String? {
        val candidates = listOf(address.featureName, address.thoroughfare, address.subLocality)
        // Two letters in a row rules out "15/7" and "12A", which are house numbers, not names.
        val word = Regex("\\p{L}{2,}")
        return candidates.firstOrNull { !it.isNullOrBlank() && word.containsMatchIn(it) && it != address.locality }
    }

    private companion object {
        const val FIX_TIMEOUT_MS = 9_000L
        const val GEOCODE_TIMEOUT_MS = 5_000L
        const val RECENT_FIX_MS = 5 * 60_000L
    }
}
