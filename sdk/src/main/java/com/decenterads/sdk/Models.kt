package com.decenterads.sdk

import org.json.JSONArray
import org.json.JSONObject

internal class NativeData(
    val title: String,
    val imageUrl: String,
    val iconUrl: String?,
    val body: String?,
    val callToAction: String?,
    val sponsoredBy: String?,
    val privacyUrl: String?,
    val link: String,
    val linkTrackers: List<String>,
    val impressionTrackers: List<String>,
)

internal class AdPayload(
    val html: String?,
    val vast: String?,
    val native: NativeData?,
    val w: Int,
    val h: Int,
    val adomain: List<String>,
)

internal class Trackers(
    val win: List<String>,
    val billing: List<String>,
    val impression: List<String>,
    val click: List<String>,
)

internal class AdResponse(
    val requestId: String,
    /** seconds the ad may wait before it is shown */
    val ttl: Int?,
    val ad: AdPayload,
    val trackers: Trackers,
    val info: AdInfo?,
    /** clearing CPM in [currency], when the SSP reports it */
    val price: Double? = null,
    val currency: String? = null,
    /** Ad pod: every ad of the break in playing order, this one first. Empty for a single ad. */
    val pod: List<AdResponse> = emptyList(),
) {
    companion object {
        fun parse(text: String): AdResponse = parse(JSONObject(text))

        fun parse(root: JSONObject): AdResponse {
            val ad = root.getJSONObject("ad")
            val native = ad.optJSONObject("native")?.let { n ->
                NativeData(
                    title = n.getString("title"),
                    imageUrl = n.getString("imageUrl"),
                    iconUrl = n.optStringOrNull("iconUrl"),
                    body = n.optStringOrNull("body"),
                    callToAction = n.optStringOrNull("callToAction"),
                    sponsoredBy = n.optStringOrNull("sponsoredBy"),
                    privacyUrl = n.optStringOrNull("privacyUrl"),
                    link = n.getString("link"),
                    linkTrackers = n.optJSONArray("linkTrackers").strings(),
                    impressionTrackers = n.optJSONArray("impressionTrackers").strings(),
                )
            }
            val t = root.optJSONObject("trackers")
            return AdResponse(
                requestId = root.getString("requestId"),
                ttl = if (root.has("ttl") && !root.isNull("ttl")) root.getInt("ttl") else null,
                ad = AdPayload(
                    html = ad.optStringOrNull("html"),
                    vast = ad.optStringOrNull("vast"),
                    native = native,
                    w = ad.optInt("w"),
                    h = ad.optInt("h"),
                    adomain = ad.optJSONArray("adomain").strings(),
                ),
                trackers = Trackers(
                    win = t?.optJSONArray("win").strings(),
                    billing = t?.optJSONArray("billing").strings(),
                    impression = t?.optJSONArray("impression").strings(),
                    click = t?.optJSONArray("click").strings(),
                ),
                info = root.optJSONObject("info")?.let { AdInfo.parse(it) },
                price = if (root.has("price") && !root.isNull("price")) root.optDouble("price") else null,
                currency = root.optStringOrNull("currency"),
                pod = root.optJSONArray("pod")?.let { list ->
                    (0 until list.length()).mapNotNull { i -> list.optJSONObject(i)?.let { item -> runCatching { parse(item) }.getOrNull() } }
                } ?: emptyList(),
            )
        }
    }
}

/** "Why this ad?": who advertises and what was sent to the buyers. */
class AdInfo internal constructor(
    val requestId: String,
    val advertiser: String,
    val creativeId: String,
    val test: Boolean,
    val targeting: List<Pair<String, String>>,
) {
    internal companion object {
        fun parse(o: JSONObject): AdInfo {
            val items = o.optJSONArray("targeting")
            val list = ArrayList<Pair<String, String>>()
            if (items != null) {
                for (i in 0 until items.length()) {
                    val item = items.optJSONObject(i) ?: continue
                    list.add(item.optString("id") to item.optString("value"))
                }
            }
            return AdInfo(o.optString("requestId"), o.optString("advertiser"), o.optString("creativeId"), o.optBoolean("test"), list)
        }
    }
}

/** Reasons the SSP accepts in POST /v1/report. */
enum class ReportReason(val code: String) {
    OFFENSIVE("offensive"), SEXUAL("sexual"), AGE_INAPPROPRIATE("age_inappropriate"), MISLEADING("misleading"),
    MALWARE("malware"), TOO_LOUD("too_loud"), OTHER("other"),
}

internal fun JSONObject.optStringOrNull(key: String): String? =
    if (has(key) && !isNull(key)) optString(key).takeIf { it.isNotEmpty() } else null

internal fun JSONArray?.strings(): List<String> {
    if (this == null) return emptyList()
    val out = ArrayList<String>(length())
    for (i in 0 until length()) optString(i).takeIf { it.isNotEmpty() }?.let { out.add(it) }
    return out
}
