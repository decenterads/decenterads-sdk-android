package com.decenterads.sdk

import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

/** How debug logs show ads: one summary line, then the JSON with creative markup shortened. */
internal object LogFormat {
    private const val MAX_MARKUP = 160
    private val MARKUP_KEYS = setOf("html", "vast", "adm")

    fun summary(r: AdResponse): String {
        val format = when {
            r.ad.vast != null -> "VAST video"
            r.ad.native != null -> "native"
            else -> "HTML ${r.ad.w}x${r.ad.h}"
        }
        val price = r.price?.let { String.format(Locale.US, "%s %.2f CPM", r.currency ?: "USD", it) } ?: "price not reported"
        val who = r.info?.advertiser?.takeIf { it.isNotEmpty() } ?: r.ad.adomain.firstOrNull() ?: "?"
        val crid = r.info?.creativeId?.takeIf { it.isNotEmpty() } ?: "?"
        return "WIN $price · $format · advertiser $who · crid $crid · nurl ${r.trackers.win.size}, burl ${r.trackers.billing.size}"
    }

    fun trackerName(label: String) = when (label) {
        "win" -> "nurl (win notice)"
        "billing" -> "burl (billing notice)"
        "impression" -> "impression tracker"
        "click" -> "click tracker"
        else -> label
    }

    /** Who gets the tracker: the DSP's own URLs (nurl, burl, VAST events) or the SSP's. */
    fun trackerTarget(label: String) = when (label) {
        "impression", "click" -> "SSP"
        else -> "DSP"
    }

    fun pretty(o: JSONObject): String = (shorten(o) as JSONObject).toString(2)

    private fun shorten(value: Any?): Any? = when (value) {
        is JSONObject -> JSONObject().also { out ->
            value.keys().forEach { key ->
                val v = value.opt(key)
                out.put(key, if (key in MARKUP_KEYS && v is String && v.length > MAX_MARKUP) "${v.take(MAX_MARKUP)}… (${v.length} chars)" else shorten(v))
            }
        }
        is JSONArray -> JSONArray().also { out -> for (i in 0 until value.length()) out.put(shorten(value.opt(i))) }
        else -> value
    }
}
