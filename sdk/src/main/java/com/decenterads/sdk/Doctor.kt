package com.decenterads.sdk

import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/** SDK Doctor. */
fun interface DoctorCallback {
    fun onReport(report: DoctorReport)
}

class DoctorCheck(
    @JvmField val id: String,
    @JvmField val status: Status,
    @JvmField val title: String,
    /** What to do about it; empty when nothing. */
    @JvmField val fix: String = "",
) {
    enum class Status { PASS, INFO, WARN, FAIL }

    fun toJson(): JSONObject = JSONObject().put("id", id).put("status", status.name).put("title", title).apply {
        if (fix.isNotEmpty()) put("fix", fix)
    }
}

class DoctorReport(@JvmField val checks: List<DoctorCheck>) {
    /** The worst status: FAIL means ads will not work. */
    val status: DoctorCheck.Status get() = checks.maxOfOrNull { it.status } ?: DoctorCheck.Status.PASS
    val passed: Boolean get() = status != DoctorCheck.Status.FAIL

    fun toJson(): JSONObject = JSONObject()
        .put("sdk", DecenterAds.NAME).put("version", DecenterAds.VERSION).put("status", status.name)
        .put("checks", JSONArray().apply { checks.forEach { put(it.toJson()) } })

    override fun toString(): String = buildString {
        append("${DecenterAds.NAME} SDK ${DecenterAds.VERSION} Doctor: $status\n")
        for (c in checks) {
            append("[${c.status}] ${c.title}\n")
            if (c.fix.isNotEmpty()) append("       → ${c.fix}\n")
        }
    }.trimEnd()
}

/** Everything the Doctor looks at, gathered first so the rules can be tested on the JVM. */
internal class DoctorInput(
    val started: Boolean,
    val appKey: String?,
    val serverUrl: String?,
    val trackingUrl: String?,
    val debuggable: Boolean,
    val permissions: Set<String>,
    val activities: Set<String>,
    val webView: Boolean,
    val online: Boolean?,
    val playServices: Boolean,
    val tv: Boolean,
    /** the optional consent module (Google UMP) is in the app */
    val consentModule: Boolean,
    /** com.google.android.gms.ads.APPLICATION_ID from the app manifest; UMP needs it */
    val admobAppId: String?,
    val privacy: PrivacySignals,
    val remote: RemoteConfig,
    val remoteStatus: Int,
    /** GET /v1/config from the Doctor itself: HTTP status, 0 = not reachable, null = not tried. */
    val serverStatus: Int?,
    val serverError: String?,
)

internal object Doctor {
    private const val P = "android.permission."
    val REQUIRED_PERMISSIONS = listOf(P + "INTERNET", P + "ACCESS_NETWORK_STATE")
    const val AD_ID = "com.google.android.gms.permission.AD_ID"
    const val ADMOB_APP_ID = "com.google.android.gms.ads.APPLICATION_ID"
    val ACTIVITIES = listOf(AdActivity::class.java.name, VideoActivity::class.java.name)

    fun evaluate(i: DoctorInput): List<DoctorCheck> {
        val out = ArrayList<DoctorCheck>()
        fun add(id: String, s: DoctorCheck.Status, title: String, fix: String = "") = out.add(DoctorCheck(id, s, title, fix))
        val pass = DoctorCheck.Status.PASS
        val info = DoctorCheck.Status.INFO
        val warn = DoctorCheck.Status.WARN
        val fail = DoctorCheck.Status.FAIL

        if (i.started) add("init", pass, "SDK started, appKey=${i.appKey}")
        else add("init", fail, "SDK is not started",
            "call ${DecenterAds.TAG}.start(context, appKey, serverUrl) in Application.onCreate(); release builds refuse a plain http server")

        when {
            i.serverUrl == null -> {}
            i.serverUrl.startsWith("https://") -> add("server.https", pass, "server uses https: ${i.serverUrl}")
            else -> add("server.https", warn, "server uses plain http: ${i.serverUrl}", "works in debug builds only; use https before release")
        }
        if (i.started && i.trackingUrl == null) {
            add("server.tracking", info, "no trackingUrl: requests with the advertising ID go to serverUrl")
        }

        val missing = REQUIRED_PERMISSIONS.filter { it !in i.permissions }
        if (missing.isEmpty()) add("manifest.permissions", pass, "INTERNET and ACCESS_NETWORK_STATE declared")
        else add("manifest.permissions", fail, "missing permissions: ${missing.joinToString { it.removePrefix(P) }}",
            "the SDK manifest declares them; check that the manifest merger does not remove them (tools:node=\"remove\")")
        if (AD_ID in i.permissions) add("manifest.adId", pass, "AD_ID declared: the advertising ID can be used")
        else add("manifest.adId", warn, "AD_ID permission removed: no advertising ID, lower bids",
            "remove tools:node=\"remove\" for com.google.android.gms.permission.AD_ID unless the app must not use it")

        val noActivities = ACTIVITIES.filter { it !in i.activities }
        if (noActivities.isEmpty()) add("manifest.activities", pass, "full-screen ad activities declared")
        else add("manifest.activities", fail, "not declared: ${noActivities.joinToString { it.substringAfterLast('.') }}",
            "full-screen ads cannot open; do not strip the SDK manifest")

        if (i.webView) add("webview", pass, "WebView is available")
        else add("webview", fail, "no WebView on this device", "banners, interstitials and native HTML cannot render")

        when (i.online) {
            true -> add("network", pass, "device is online")
            false -> add("network", warn, "device is offline", "ads load only with a connection")
            null -> {}
        }

        if (i.tv) add("device.tv", info, "TV device (Android TV / Google TV / Fire TV): sent as Connected TV, ads are driven by the remote")

        if (i.playServices) add("adId.provider", pass, "Google Play services present: advertising ID available")
        else add("adId.provider", info, "no Google Play services: no advertising ID (Huawei, Fire OS, emulators without Play)")

        val p = i.privacy
        when {
            p.coppa -> add("privacy", warn, "childDirected = true: no ad requests are sent", "set it only for apps directed at children")
            p.gdpr == 1 && p.consent.isNullOrEmpty() ->
                add("privacy", warn, "GDPR applies but there is no TCF consent string: identifiers are not sent",
                    "show the consent form of your CMP before loading ads")
            !p.mayUseIdentifiers -> add("privacy", info, "the user declined consent or opted out: identifiers are not sent")
            else -> add("privacy", pass, "privacy signals allow personalised ads" + if (p.gdpr == null) " (no CMP data found)" else "")
        }

        if (i.consentModule) {
            if (i.admobAppId.isNullOrBlank()) add("consent.appId", fail, "consent module without the AdMob app ID: the consent form cannot load",
                "add <meta-data android:name=\"com.google.android.gms.ads.APPLICATION_ID\" android:value=\"ca-app-pub-…~…\"/> to the app manifest")
            else add("consent.appId", pass, "consent module ready (AdMob app ID ${i.admobAppId})")
        }

        val r = i.remote
        when {
            i.remoteStatus == 200 || i.remoteStatus == 304 -> add("remote.config", pass, "settings from the SSP admin loaded")
            i.started -> add("remote.config", info, "settings from the SSP admin not loaded yet (HTTP ${i.remoteStatus}): SDK defaults apply")
        }
        if (r.enabled == false) add("remote.enabled", fail, "ads are switched off for this app in the SSP admin", "switch them on in the admin, no new build needed")
        if (r.testMode == true) add("remote.testMode", warn, "test mode is on in the SSP admin: test ads only, no revenue", "switch it off in the admin before going live")
        r.json.optJSONObject("formats")?.let { f ->
            val off = f.keys().asSequence().filter { f.optBool(it) == false }.toList()
            if (off.isNotEmpty()) add("remote.formats", info, "formats switched off in the admin: ${off.joinToString()}")
        }
        r.json.optJSONObject("placements")?.let { pl ->
            val off = pl.keys().asSequence().filter { pl.optJSONObject(it)?.optBool("enabled") == false }.toList()
            if (off.isNotEmpty()) add("remote.placements", info, "placements switched off in the admin: ${off.joinToString()}")
        }

        when (val s = i.serverStatus) {
            null -> {}
            200, 304 -> add("server.app", pass, "the SSP knows this app (appKey and package name match)")
            403 -> add("server.app", fail, "the SSP rejects this app: ${i.serverError ?: "HTTP 403"}",
                "create the app in the SSP admin with this appKey and package name")
            0 -> add("server.app", fail, "SSP not reachable: ${i.serverError ?: "no connection"}",
                "check serverUrl, DNS and that the device can reach it")
            else -> add("server.app", fail, "SSP answered HTTP $s", "check serverUrl")
        }
        return out
    }

    fun run(context: Context, callback: DoctorCallback) {
        val app = context.applicationContext
        val config = DecenterAds.config
        Net.io.execute {
            var status: Int? = null
            var error: String? = null
            if (config != null) {
                status = 0
                try {
                    val q = "appKey=${enc(config.appKey)}&bundle=${enc(app.packageName)}&sdkVersion=${enc(DecenterAds.VERSION)}&platform=android"
                    val c = URL("${config.serverUrl}/v1/config?$q").openConnection() as HttpURLConnection
                    c.connectTimeout = 5000
                    c.readTimeout = 5000
                    c.useCaches = false
                    status = c.responseCode
                    if (status >= 400) {
                        error = try {
                            JSONObject(c.errorStream?.bufferedReader()?.use { it.readText() } ?: "").optString("error").ifEmpty { null }
                        } catch (e: Exception) {
                            null
                        }
                    }
                    c.disconnect()
                } catch (e: Exception) {
                    error = e.message ?: e.javaClass.simpleName
                }
            }
            val input = gather(app, status, error)
            Net.main.post { callback.onReport(DoctorReport(evaluate(input))) }
        }
    }

    private fun gather(context: Context, serverStatus: Int?, serverError: String?): DoctorInput {
        val pm = context.packageManager
        val config = DecenterAds.config
        val permissions = try {
            pm.getPackageInfo(context.packageName, PackageManager.GET_PERMISSIONS).requestedPermissions?.toSet() ?: emptySet()
        } catch (e: Exception) {
            emptySet()
        }
        val activities = try {
            pm.getPackageInfo(context.packageName, PackageManager.GET_ACTIVITIES).activities?.map { it.name }?.toSet() ?: emptySet()
        } catch (e: Exception) {
            emptySet()
        }
        val webView = pm.hasSystemFeature(PackageManager.FEATURE_WEBVIEW) &&
            (Build.VERSION.SDK_INT < 26 || android.webkit.WebView.getCurrentWebViewPackage() != null)
        val online = try {
            val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
            cm.getNetworkCapabilities(cm.activeNetwork)?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true
        } catch (e: Exception) {
            null
        }
        val playServices = try {
            pm.getPackageInfo("com.google.android.gms", 0)
            true
        } catch (e: Exception) {
            false
        }
        return DoctorInput(
            started = config != null,
            appKey = config?.appKey,
            serverUrl = config?.serverUrl,
            trackingUrl = config?.trackingUrl,
            debuggable = context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0,
            permissions = permissions,
            activities = activities,
            webView = webView,
            online = online,
            playServices = playServices,
            tv = Tv.isTv(context),
            consentModule = try {
                Class.forName("com.google.android.ump.UserMessagingPlatform")
                true
            } catch (e: Throwable) {
                false
            },
            admobAppId = try {
                pm.getApplicationInfo(context.packageName, PackageManager.GET_META_DATA).metaData?.getString(ADMOB_APP_ID)
            } catch (e: Exception) {
                null
            },
            privacy = PrivacySignals.read(context, DecenterAds.childDirected),
            remote = RemoteConfigStore.current,
            remoteStatus = RemoteConfigStore.lastStatus,
            serverStatus = serverStatus,
            serverError = serverError,
        )
    }

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")
}
