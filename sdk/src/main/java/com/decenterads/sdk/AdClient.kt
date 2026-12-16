package com.decenterads.sdk

import android.os.Handler
import android.os.Looper
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.ThreadFactory

internal object Net {
    val main = Handler(Looper.getMainLooper())
    val io: ExecutorService = Executors.newCachedThreadPool(ThreadFactory { r -> Thread(r, "decenterads-io").apply { isDaemon = true } })
}

internal sealed class Result<out T> {
    class Ok<T>(val value: T) : Result<T>()
    class Fail(val error: AdError) : Result<Nothing>()
}

/** SDK <-> SSP: POST /v1/ad, POST /v1/report, tracker GETs. Callbacks run on the main thread. */
internal object AdClient {
    private const val DEFAULT_TIMEOUT_MS = 3000
    private const val TRACKER_TIMEOUT_MS = 5000

    fun loadAd(placementId: String, type: String, w: Int = 0, h: Int = 0, pod: VideoPod? = null, callback: (Result<AdResponse>) -> Unit) {
        val config = DecenterAds.config ?: return callback(Result.Fail(AdError.NotStarted))
        val remote = RemoteConfigStore.current
        RemoteConfigStore.refreshIfStale()
        remote.blockReason(placementId, type)?.let { reason ->
            DecenterAds.log("not requested: $reason")
            return callback(Result.Fail(AdError.Disabled(reason)))
        }
        if (DecenterAds.childDirected) {
            DecenterAds.log("not requested: child-directed app (COPPA)")
            return callback(Result.Fail(AdError.Disabled("child-directed app (COPPA)")))
        }
        val privacy = PrivacySignals.read(config.app, DecenterAds.childDirected)
        val targeting = DecenterAds.targeting.toJson(privacy.mayUseIdentifiers)
        val timeout = remote.requestTimeoutMs ?: DEFAULT_TIMEOUT_MS
        Net.io.execute {
            val result = try {
                val base = config.trackingUrl ?: config.serverUrl
                val body = JSONObject().apply {
                    put("appKey", config.appKey)
                    put("bundle", config.app.packageName)
                    appVersion(config)?.let { put("appVersion", it) }
                    put("sdk", JSONObject().put("name", DecenterAds.NAME).put("version", DecenterAds.VERSION))
                    put("placement", JSONObject().put("id", placementId).put("type", type).put("w", w).put("h", h).apply {
                        pod?.let { put("pod", JSONObject().put("maxAds", it.maxAds).put("maxDurationSec", it.maxDurationSec)) }
                    })
                    put("device", DeviceInfo.snapshot(privacy.mayUseIdentifiers))
                    put("privacy", privacy.toJson())
                    put("targeting", targeting)
                }.toString()
                DecenterAds.logJson("SDK → SSP  ad request: POST $base/v1/ad  [$placementId · $type]", body)
                post("$base/v1/ad", body, timeout, placementId)
            } catch (e: Exception) {
                Result.Fail(AdError.Network(e))
            }
            Net.main.post { callback(result) }
        }
    }

    private fun post(url: String, body: String, timeoutMs: Int, placementId: String): Result<AdResponse> {
        val c = URL(url).openConnection() as HttpURLConnection
        val started = System.currentTimeMillis()
        val ms = { System.currentTimeMillis() - started }
        return try {
            c.requestMethod = "POST"
            c.connectTimeout = timeoutMs
            c.readTimeout = timeoutMs
            c.doOutput = true
            c.useCaches = false
            c.setRequestProperty("Content-Type", "application/json")
            c.outputStream.use { it.write(body.toByteArray()) }
            when (val status = c.responseCode) {
                204 -> {
                    DecenterAds.log("SSP → SDK  ad response: 204 No Content (${ms()} ms) = no fill for $placementId, no buyer bid")
                    Result.Fail(AdError.NoFill)
                }
                200 -> {
                    val text = c.inputStream.bufferedReader().use { it.readText() }
                    try {
                        val r = AdResponse.parse(text)
                        DecenterAds.logJson("SSP → SDK  ad response: 200 OK (${ms()} ms): ${LogFormat.summary(r)}", text)
                        Result.Ok(r)
                    } catch (e: Exception) {
                        DecenterAds.log("SSP → SDK  ad response: 200 OK (${ms()} ms), cannot decode: ${e.message}")
                        Result.Fail(AdError.Decoding(e))
                    }
                }
                else -> {
                    DecenterAds.log("SSP → SDK  ad response: HTTP $status (${ms()} ms)")
                    Result.Fail(AdError.BadResponse(status))
                }
            }
        } catch (e: IOException) {
            DecenterAds.log("SDK → SSP  ad request failed, network error (${ms()} ms): ${e.message}")
            Result.Fail(AdError.Network(e))
        } finally {
            c.disconnect()
        }
    }

    private fun appVersion(config: DecenterAds.Config): String? = try {
        config.app.packageManager.getPackageInfo(config.app.packageName, 0).versionName
    } catch (e: Exception) {
        null
    }

    /** POST /v1/report: the user reports an ad from "Why this ad?". */
    fun report(info: AdInfo, placementId: String, reason: ReportReason, callback: (Boolean) -> Unit) {
        val config = DecenterAds.config ?: return callback(false)
        Net.io.execute {
            val ok = try {
                val c = URL("${config.serverUrl}/v1/report").openConnection() as HttpURLConnection
                c.requestMethod = "POST"
                c.connectTimeout = 10000
                c.readTimeout = 10000
                c.doOutput = true
                c.setRequestProperty("Content-Type", "application/json")
                val body = JSONObject().put("appKey", config.appKey).put("requestId", info.requestId).put("placementId", placementId)
                    .put("reason", reason.code).put("creativeId", info.creativeId).put("advertiser", info.advertiser)
                c.outputStream.use { it.write(body.toString().toByteArray()) }
                val code = c.responseCode
                c.disconnect()
                code == 200
            } catch (e: Exception) {
                false
            }
            Net.main.post { callback(ok) }
        }
    }

    /** Fire-and-forget GET for trackers. One retry: these calls are what the impression is paid for. */
    fun fire(urls: List<String>?, label: String) {
        val name = LogFormat.trackerName(label)
        val to = LogFormat.trackerTarget(label)
        urls?.forEach { url ->
            DecenterAds.log("SDK → $to  $name: GET $url")
            Net.io.execute { send(url, "$to → SDK  $name", retries = 1) }
        }
    }

    private fun send(url: String, label: String, retries: Int) {
        try {
            val c = URL(url).openConnection() as HttpURLConnection
            c.connectTimeout = TRACKER_TIMEOUT_MS
            c.readTimeout = TRACKER_TIMEOUT_MS
            c.instanceFollowRedirects = true
            val code = c.responseCode
            c.disconnect()
            DecenterAds.log("$label: HTTP $code")
        } catch (e: Exception) {
            DecenterAds.log("$label failed: ${e.message}")
            if (retries > 0) Net.main.postDelayed({ Net.io.execute { send(url, label, retries - 1) } }, 2000)
        }
    }
}
