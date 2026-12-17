package com.dragolabs.able.feature.tools.fountains

import android.annotation.SuppressLint
import android.content.Context
import android.location.Location
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.google.android.gms.tasks.CancellationTokenSource
import com.google.android.gms.tasks.Task
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

/**
 * Position for the fountains map only: the last known fix first (instant), then a fresh one.
 * No reverse geocoding (nothing is looked up or sent anywhere; it was also the slow part).
 * Callers check the location permission first.
 */
internal class FountainsLocator(context: Context) {
    private val client = LocationServices.getFusedLocationProviderClient(context.applicationContext)

    /** Last fix cached by the system, if it is recent enough to be useful; null otherwise. */
    @SuppressLint("MissingPermission")
    suspend fun lastKnown(maxAgeMs: Long = LAST_KNOWN_MAX_AGE_MS): GeoPos? =
        runCatching { client.lastLocation.await() }.getOrNull()
            ?.takeIf { System.currentTimeMillis() - it.time <= maxAgeMs }
            ?.toGeoPos()

    /** A fresh fix (high accuracy: the user walks to a point a few hundred metres away). */
    @SuppressLint("MissingPermission")
    suspend fun current(): GeoPos? {
        val cts = CancellationTokenSource()
        return try {
            runCatching { client.getCurrentLocation(Priority.PRIORITY_HIGH_ACCURACY, cts.token).await() }
                .getOrNull()?.toGeoPos()
        } finally {
            cts.cancel()
        }
    }

    private fun Location.toGeoPos() = GeoPos(latitude, longitude)

    private suspend fun <T> Task<T>.await(): T? = suspendCancellableCoroutine { cont ->
        addOnSuccessListener { cont.resume(it) }
        addOnFailureListener { cont.resume(null) }
        addOnCanceledListener { cont.resume(null) }
    }

    companion object {
        /** A last fix older than this may be in another town: centre there only as a first guess. */
        const val LAST_KNOWN_MAX_AGE_MS = 6L * 60 * 60 * 1000
    }
}
