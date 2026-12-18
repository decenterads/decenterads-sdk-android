package com.decenterads.sdk

import android.app.Application
import android.content.Context
import android.content.pm.ApplicationInfo
import android.os.Build
import android.util.Log
import java.io.File
import java.net.URL

/**
 * Entry point. Call [start] once, in `Application.onCreate()`.
 *
 *     DecenterAds.start(this, appKey = "my-app")
 */
object DecenterAds {
    /** Goes to OpenRTB `imp.displaymanager` / `displaymanagerver`. */
    const val NAME = "decenterads"

    /** DecenterAds SSP base URL; [start] uses it when called without a `serverUrl`. */
    const val DEFAULT_SERVER_URL = "https://sdk.dcntr-ads.com"
    @JvmField
    val VERSION: String = BuildConfig.SDK_VERSION
    internal const val TAG = "DecenterAds"

    /** Prints requests, responses and tracker calls to Logcat (tag "DecenterAds"). The SSP admin can switch it on remotely. */
    @JvmStatic
    var debugLogging = false
    @Volatile
    internal var remoteDebugLogging = false

    /** Set before the first ad request if the app is directed at children (COPPA). Such apps get no ads: no request leaves the device. */
    @JvmStatic
    var childDirected = false

    /** Keywords, external IDs and location the app chooses to share. */
    @JvmStatic
    var targeting = Targeting()

    internal class Config(val appKey: String, val serverUrl: String, val trackingUrl: String?, val app: Application)

    @Volatile
    internal var config: Config? = null
        private set

    /** Whether [start] has run and was accepted. Ad requests fail with code 1000 until this is true. */
    @get:JvmStatic
    val isStarted: Boolean get() = config != null

    /**
     * @param appKey app key issued by the SSP
     * @param serverUrl SSP base URL, [DEFAULT_SERVER_URL] by default. Must be https; plain http works only in debuggable builds.
     * @param trackingUrl optional second hostname of the SSP; when set, ad requests (they carry the GAID) go there
     * @return false when the start was refused (http server in a release build, or not the app's main process); ads then fail with 1000
     */
    @JvmStatic
    @JvmOverloads
    fun start(context: Context, appKey: String, serverUrl: String = DEFAULT_SERVER_URL, trackingUrl: String? = null): Boolean {
        val app = context.applicationContext as Application
        // Application.onCreate runs in every process of the app; a WebView started in a second one
        // can break the app's own WebView there (one data directory per process)
        if (!isMainProcess(app)) {
            Log.i(TAG, "not started: not the main process")
            return false
        }
        val debuggable = app.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0
        if (!isAllowed(serverUrl, debuggable) || (trackingUrl != null && !isAllowed(trackingUrl, debuggable))) {
            Log.w(TAG, "not started: the server must be https ($serverUrl)")
            return false
        }
        config = Config(appKey, serverUrl.trimEnd('/'), trackingUrl?.trimEnd('/'), app)
        DeviceInfo.prepare(app)
        RemoteConfigStore.start(app, appKey, serverUrl.trimEnd('/'))
        log("started, appKey=$appKey, server=$serverUrl")
        // with debug logs on, a debug build prints the Doctor report once at start
        if (debugLogging && debuggable) runDoctor(app) { report -> log(report.toString()) }
        return true
    }

    /** Checks the integration on this device and with the SSP, then calls [callback] on the main thread. */
    @JvmStatic
    fun runDoctor(context: Context, callback: DoctorCallback) = Doctor.run(context, callback)

    private fun isMainProcess(app: Application): Boolean {
        val name = if (Build.VERSION.SDK_INT >= 28) {
            Application.getProcessName()
        } else {
            try {
                File("/proc/self/cmdline").readText().trimEnd('\u0000', ' ')
            } catch (e: Exception) {
                return true
            }
        }
        return name.isNullOrEmpty() || name == app.applicationInfo.processName
    }

    internal fun isAllowed(url: String, debuggable: Boolean): Boolean {
        val scheme = try {
            URL(url).protocol
        } catch (e: Exception) {
            return false
        }
        return scheme == "https" || (debuggable && scheme == "http")
    }

    internal val logging: Boolean get() = debugLogging || remoteDebugLogging

    internal fun log(message: String) {
        // Logcat cuts entries at ~4 KB: long ones go line by line
        if (logging) message.lineSequence().forEach { Log.d(TAG, it) }
    }

    /** A JSON body, indented, with long creative markup shortened so the log stays readable. */
    internal fun logJson(title: String, json: String) {
        if (!logging) return
        val pretty = try {
            val obj = org.json.JSONObject(json)
            // logs switched on from the SSP admin run in release builds: no user data in them
            if (!debugLogging) hidePersonal(obj)
            LogFormat.pretty(obj)
        } catch (e: Exception) {
            if (debugLogging) json else "(not shown)"
        }
        log("$title\n$pretty")
    }

    private val PERSONAL_KEYS = setOf("ifa", "eids", "location", "consent", "gpp", "userKeywords")

    private fun hidePersonal(value: Any?) {
        when (value) {
            is org.json.JSONObject -> value.keys().asSequence().toList().forEach { key ->
                if (key in PERSONAL_KEYS) value.put(key, "***") else hidePersonal(value.opt(key))
            }
            is org.json.JSONArray -> for (i in 0 until value.length()) hidePersonal(value.opt(i))
        }
    }
}

/** Why an ad did not load or show. */
sealed class AdError(@JvmField val code: Int, @JvmField val message: String) {
    object NotStarted : AdError(AdErrorCode.NOT_STARTED, "DecenterAds.start() was not called or was refused")
    object NoFill : AdError(AdErrorCode.NO_FILL, "no ad: the server had no demand for this request (HTTP 204)")
    class BadResponse(@JvmField val status: Int) : AdError(AdErrorCode.HTTP_ERROR, "bad server response, HTTP $status")
    class Network(@JvmField val cause: Throwable) : AdError(AdErrorCode.NETWORK_ERROR, "network error: ${cause.message}")
    class Decoding(@JvmField val cause: Throwable) : AdError(AdErrorCode.INVALID_RESPONSE, "cannot decode response: ${cause.message}")
    object Rendering : AdError(AdErrorCode.RENDER_ERROR, "the ad could not be rendered")
    object NotReady : AdError(AdErrorCode.NOT_READY, "no ad loaded: call load() and wait for onLoaded")
    object Expired : AdError(AdErrorCode.EXPIRED, "the loaded ad has expired, load a new one")
    /** Switched off in the SSP admin: the app, the format or the placement. */
    class Disabled(@JvmField val reason: String) : AdError(AdErrorCode.DISABLED_REMOTELY, "not requested: $reason")
    /** Interstitial or video: the frequency cap set in the SSP admin does not allow another one yet. */
    class FrequencyCapped(@JvmField val reason: String) : AdError(AdErrorCode.FREQUENCY_CAPPED, "frequency cap: $reason")

    override fun toString() = "[$code] $message"
}

/** Numeric codes of [AdError.code]. */
object AdErrorCode {
    const val NO_FILL = 204
    const val NOT_STARTED = 1000
    const val HTTP_ERROR = 1001
    const val INVALID_RESPONSE = 1002
    const val NETWORK_ERROR = 1005
    const val RENDER_ERROR = 1006
    const val NOT_READY = 1007
    const val EXPIRED = 1008
    const val DISABLED_REMOTELY = 1009
    const val FREQUENCY_CAPPED = 1010

    /** Short English label for logs. */
    @JvmStatic
    fun describe(code: Int): String = when (code) {
        NO_FILL -> "NO_FILL"
        NOT_STARTED -> "NOT_STARTED"
        HTTP_ERROR -> "HTTP_ERROR"
        INVALID_RESPONSE -> "INVALID_RESPONSE"
        NETWORK_ERROR -> "NETWORK_ERROR"
        RENDER_ERROR -> "RENDER_ERROR"
        NOT_READY -> "NOT_READY"
        EXPIRED -> "EXPIRED"
        DISABLED_REMOTELY -> "DISABLED_REMOTELY"
        FREQUENCY_CAPPED -> "FREQUENCY_CAPPED"
        else -> "UNKNOWN"
    }
}
