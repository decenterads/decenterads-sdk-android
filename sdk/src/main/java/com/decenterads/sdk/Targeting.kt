package com.decenterads.sdk

import org.json.JSONArray
import org.json.JSONObject

/** Optional data the app already owns. */
class Targeting {
    /** @param source canonical domain of the ID provider, e.g. "liveramp.com" */
    data class ExternalId(val source: String, val id: String)

    /** Only a location the app already has with the user's permission. */
    data class Location(val latitude: Double, val longitude: Double, val accuracy: Double? = null)

    var appKeywords: List<String> = emptyList()
    var userKeywords: List<String> = emptyList()
    var externalIds: List<ExternalId> = emptyList()
    var location: Location? = null

    internal fun toJson(allowPersonal: Boolean): JSONObject = JSONObject().apply {
        if (appKeywords.isNotEmpty()) put("appKeywords", appKeywords.joinToString(","))
        if (!allowPersonal) return@apply
        if (userKeywords.isNotEmpty()) put("userKeywords", userKeywords.joinToString(","))
        if (externalIds.isNotEmpty()) {
            put("eids", JSONArray().apply { externalIds.forEach { put(JSONObject().put("source", it.source).put("id", it.id)) } })
        }
        location?.let { l ->
            put("location", JSONObject().put("lat", l.latitude).put("lon", l.longitude).apply { l.accuracy?.let { put("accuracy", it) } })
        }
    }
}
