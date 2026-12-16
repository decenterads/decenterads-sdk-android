package com.decenterads.sdk

import android.content.Context
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/** Settings from the SSP admin page (`GET /v1/config`). */
internal class RemoteConfig(val json: JSONObject = JSONObject()) {
    class Fullscreen(val minIntervalSec: Int?, val maxPerSession: Int?, val closeDelaySec: Int?)

    val enabled: Boolean? get() = json.optBool("enabled")
    val testMode: Boolean? get() = json.optBool("testMode")
    val debugLogging: Boolean get() = json.optString("logLevel") == "debug"

    val ttlMs: Long
        get() {
            val sec = json.optIntOrNull("ttlSec") ?: DEFAULT_TTL_SEC
            return maxOf(sec, MIN_TTL_SEC) * 1000L
        }

    val requestTimeoutMs: Int?
        get() {
            val sec = if (json.has("requestTimeoutSec")) json.optDouble("requestTimeoutSec") else return null
            if (sec.isNaN() || sec < 1) return null
            return (minOf(sec, 10.0) * 1000).toInt()
        }

    val fullscreen: Fullscreen?
        get() = json.optJSONObject("fullscreen")?.let {
            Fullscreen(it.optIntOrNull("minIntervalSec"), it.optIntOrNull("maxPerSession"), it.optIntOrNull("closeDelaySec"))
        }

    /** null: the request may go out. Otherwise why it may not. */
    fun blockReason(placementId: String, type: String): String? {
        if (enabled == false) return "ads are switched off for this app"
        if (json.optJSONObject("formats")?.optBool(type) == false) return "format $type is switched off"
        if (json.optJSONObject("placements")?.optJSONObject(placementId)?.optBool("enabled") == false) {
            return "placement $placementId is switched off"
        }
        return null
    }

    /** Refresh set on the server for this banner, seconds: the placement's, else the app's. null: the app decides. */
    fun bannerRefreshSec(placementId: String): Int? =
        json.optJSONObject("placements")?.optJSONObject(placementId)?.optIntOrNull("refreshSec")
            ?: json.optJSONObject("banner")?.optIntOrNull("refreshSec")

    companion object {
        const val MIN_TTL_SEC = 60
        const val DEFAULT_TTL_SEC = 900
    }
}

/** Frequency cap for interstitials and non-rewarded video. A session is one launch of the app. */
internal class FullscreenPacing {
    var shows = 0
        private set
    private var lastShowMs: Long? = null

    /** null: may show now. Otherwise why not. */
    fun blockReason(nowMs: Long, rules: RemoteConfig.Fullscreen?): String? {
        val max = rules?.maxPerSession
        if (max != null && max > 0 && shows >= max) return "$max full-screen ads already shown this session"
        val interval = rules?.minIntervalSec
        val last = lastShowMs
        if (interval != null && interval > 0 && last != null && nowMs - last < interval * 1000L) {
            return "less than $interval s since the last full-screen ad"
        }
        return null
    }

    fun recordShow(nowMs: Long) {
        shows++
        lastShowMs = nowMs
    }
}

/** Downloads the remote config, keeps the last good copy in the cache folder and refreshes it after its TTL. */
internal object RemoteConfigStore {
    @Volatile
    var current = RemoteConfig()
        private set
    val pacing = FullscreenPacing()
    private var etag: String? = null
    /** When the config was last fetched or confirmed, ms; 0 = never. For the SDK Doctor. */
    @Volatile
    var fetchedAtMs = 0L
        private set
    /** HTTP status of the last config request; 0 = none or no connection. For the SDK Doctor. */
    @Volatile
    var lastStatus = 0
        private set
    private var fetching = false
    private var appKey: String? = null
    private var serverUrl: String? = null
    private var cacheFile: File? = null
    private var packageName: String? = null

    fun start(context: Context, appKey: String, serverUrl: String) {
        this.appKey = appKey
        this.serverUrl = serverUrl
        packageName = context.packageName
        cacheFile = File(File(context.cacheDir, "decenterads"), "config-" + appKey.replace(Regex("[^A-Za-z0-9_-]"), "_") + ".json")
        // the cache is read off the main thread (start() runs in Application.onCreate)
        Net.io.execute {
            val cached = readCache()
            Net.main.post {
                if (cached != null && fetchedAtMs == 0L) {
                    val (config, tag, at) = cached
                    apply(config)
                    etag = tag
                    fetchedAtMs = at
                    DecenterAds.log("remote config from cache")
                }
                fetch()
            }
        }
    }

    /** Called before every ad request: downloads a new copy in the background once the TTL is over. */
    fun refreshIfStale(nowMs: Long = System.currentTimeMillis()) {
        if (nowMs - fetchedAtMs >= current.ttlMs) fetch()
    }

    private fun fetch() {
        val key = appKey ?: return
        val base = serverUrl ?: return
        if (fetching) return
        fetching = true
        val url = "$base/v1/config?appKey=${enc(key)}&bundle=${enc(packageName ?: "")}&sdkVersion=${enc(DecenterAds.VERSION)}&platform=android"
        val tag = etag
        DecenterAds.log("SDK → SSP  config request: GET $url")
        Net.io.execute {
            var status = 0
            var body: String? = null
            var newTag: String? = null
            try {
                val c = URL(url).openConnection() as HttpURLConnection
                c.connectTimeout = 5000
                c.readTimeout = 5000
                c.useCaches = false
                if (tag != null) c.setRequestProperty("If-None-Match", tag)
                status = c.responseCode
                newTag = c.getHeaderField("ETag")
                if (status == 200) body = c.inputStream.bufferedReader().use { it.readText() }
                c.disconnect()
            } catch (e: Exception) {
                DecenterAds.log("remote config not loaded: ${e.message}")
            }
            Net.main.post { finish(status, body, newTag) }
        }
    }

    private fun finish(status: Int, body: String?, newTag: String?) {
        fetching = false
        lastStatus = status
        val now = System.currentTimeMillis()
        when (status) {
            304 -> {
                fetchedAtMs = now
                writeCache()
                DecenterAds.log("SSP → SDK  config: 304 Not Modified, settings unchanged")
            }
            200 -> {
                val json = try {
                    JSONObject(body ?: "")
                } catch (e: Exception) {
                    fetchedAtMs = now // do not hammer a broken server; try again after the TTL
                    DecenterAds.log("remote config: cannot decode, keeping the current one")
                    return
                }
                apply(RemoteConfig(json))
                etag = newTag
                fetchedAtMs = now
                writeCache()
                DecenterAds.logJson("SSP → SDK  config: 200 OK, settings from the SSP admin", body ?: "{}")
            }
            else -> fetchedAtMs = now + RemoteConfig.MIN_TTL_SEC * 1000L - current.ttlMs
        }
    }

    private fun apply(config: RemoteConfig) {
        current = config
        DecenterAds.remoteDebugLogging = config.debugLogging
    }

    private fun readCache(): Triple<RemoteConfig, String?, Long>? = try {
        val o = JSONObject(cacheFile!!.readText())
        Triple(RemoteConfig(o.getJSONObject("config")), o.optStringOrNull("etag"), o.optLong("fetchedAt"))
    } catch (e: Exception) {
        null
    }

    private fun writeCache() {
        val file = cacheFile ?: return
        val text = JSONObject().put("config", current.json).put("etag", etag).put("fetchedAt", fetchedAtMs).toString()
        Net.io.execute {
            try {
                file.parentFile?.mkdirs()
                val tmp = File(file.path + ".tmp")
                tmp.writeText(text)
                tmp.renameTo(file)
            } catch (e: Exception) {
            }
        }
    }

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")
}

internal fun JSONObject.optBool(key: String): Boolean? = if (has(key) && !isNull(key)) optBoolean(key) else null
internal fun JSONObject.optIntOrNull(key: String): Int? = if (has(key) && !isNull(key)) optInt(key) else null
