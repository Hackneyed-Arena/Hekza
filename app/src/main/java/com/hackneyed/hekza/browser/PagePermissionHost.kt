package com.hackneyed.hekza.browser

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.webkit.GeolocationPermissions
import android.webkit.PermissionRequest
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat

/** A site asking for the device location, waiting for the user's answer. */
data class GeolocationPrompt(
    val origin: String,
    val callback: GeolocationPermissions.Callback,
)

/**
 * Bridges WebView page permission requests (camera/microphone and
 * geolocation) to Android runtime permissions and a Compose prompt.
 */
@Stable
class PagePermissionHost {

    private enum class Pending { WEB, GEO }

    var geolocationPrompt by mutableStateOf<GeolocationPrompt?>(null)
        private set

    internal var launchAndroidPermissions: ((Array<String>) -> Unit)? = null

    private var pendingWebRequest: PermissionRequest? = null
    private var pendingKind: Pending? = null

    fun handleWebPermission(context: Context, request: PermissionRequest) {
        val resources = request.resources
        val needed = buildList {
            if (resources.any { it == PermissionRequest.RESOURCE_VIDEO_CAPTURE }) {
                add(Manifest.permission.CAMERA)
            }
            if (resources.any { it == PermissionRequest.RESOURCE_AUDIO_CAPTURE }) {
                add(Manifest.permission.RECORD_AUDIO)
            }
        }
        if (needed.isEmpty()) {
            request.deny()
            return
        }

        pendingWebRequest?.deny()
        pendingWebRequest = request

        val missing = needed.filter {
            ContextCompat.checkSelfPermission(context, it) != PackageManager.PERMISSION_GRANTED
        }
        if (missing.isEmpty()) {
            pendingWebRequest = null
            request.grant(resources)
            return
        }

        val launch = launchAndroidPermissions
        if (launch == null) {
            pendingWebRequest = null
            request.deny()
        } else {
            pendingKind = Pending.WEB
            launch(missing.toTypedArray())
        }
    }

    fun handleGeolocation(origin: String?, callback: GeolocationPermissions.Callback?) {
        if (origin == null || callback == null) return
        geolocationPrompt = GeolocationPrompt(origin, callback)
    }

    fun allowGeolocation(context: Context) {
        val prompt = geolocationPrompt ?: return
        val missing = listOf(
            Manifest.permission.ACCESS_FINE_LOCATION,
            Manifest.permission.ACCESS_COARSE_LOCATION,
        ).filter {
            ContextCompat.checkSelfPermission(context, it) != PackageManager.PERMISSION_GRANTED
        }

        if (missing.isEmpty()) {
            geolocationPrompt = null
            prompt.callback.invoke(prompt.origin, true, false)
            return
        }

        val launch = launchAndroidPermissions
        if (launch == null) {
            geolocationPrompt = null
            prompt.callback.invoke(prompt.origin, false, false)
        } else {
            pendingKind = Pending.GEO
            launch(missing.toTypedArray())
        }
    }

    fun denyGeolocation() {
        val prompt = geolocationPrompt ?: return
        geolocationPrompt = null
        prompt.callback.invoke(prompt.origin, false, false)
    }

    fun onAndroidPermissionResult(granted: Boolean) {
        when (pendingKind) {
            Pending.WEB -> {
                pendingKind = null
                val request = pendingWebRequest ?: return
                pendingWebRequest = null
                if (granted) request.grant(request.resources) else request.deny()
            }

            Pending.GEO -> {
                pendingKind = null
                val prompt = geolocationPrompt
                geolocationPrompt = null
                prompt?.callback?.invoke(prompt.origin, granted, false)
            }

            null -> Unit
        }
    }

    /** The WebView is going away: resolve anything still waiting. */
    fun cancel() {
        pendingKind = null
        pendingWebRequest?.deny()
        pendingWebRequest = null
        geolocationPrompt?.let { it.callback.invoke(it.origin, false, false) }
        geolocationPrompt = null
    }
}
