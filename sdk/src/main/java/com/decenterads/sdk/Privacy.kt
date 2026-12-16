package com.decenterads.sdk

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONObject

/** User privacy choices. */
internal data class PrivacySignals(
    val gdpr: Int?,
    val consent: String?,
    val usPrivacy: String?,
    val gpp: String?,
    val gppSid: String?,
    val coppa: Boolean,
    /** IABTCF_PurposeConsents: "1" at index 0 = purpose 1 (store/access device data) */
    val purposeConsents: String? = null,
) {
    /** false when the GAID and App Set ID must not leave the device. */
    val mayUseIdentifiers: Boolean
        get() {
            if (coppa) return false
            // a TC string exists after "reject all" too: purpose 1 must actually be granted
            if (gdpr == 1 && (consent.isNullOrEmpty() || purposeConsents?.firstOrNull() != '1')) return false
            val optOut = usPrivacy?.getOrNull(2)
            return optOut != 'Y' && optOut != 'y'
        }

    fun toJson(): JSONObject = JSONObject().apply {
        gdpr?.let { put("gdpr", it) }
        consent?.let { put("consent", it) }
        usPrivacy?.let { put("usPrivacy", it) }
        gpp?.let { put("gpp", it) }
        gppSid?.let { put("gppSid", it) }
        put("coppa", coppa)
    }

    companion object {
        /** IAB values from a key-value source; CMPs store gdprApplies as an int (some as a string). */
        fun read(values: Map<String, *>, childDirected: Boolean): PrivacySignals {
            fun text(key: String): String? = (values[key] as? String)?.takeIf { it.isNotEmpty() }
            val gdpr = when (val v = values["IABTCF_gdprApplies"]) {
                is Number -> if (v.toInt() == 1) 1 else 0
                is String -> v.toIntOrNull()?.let { if (it == 1) 1 else 0 }
                else -> null
            }
            val sid = values["IABGPP_GppSID"]?.toString()?.takeIf { it.isNotEmpty() }
            return PrivacySignals(gdpr, text("IABTCF_TCString"), text("IABUSPrivacy_String"), text("IABGPP_HDR_GppString"), sid,
                childDirected, text("IABTCF_PurposeConsents"))
        }

        fun read(context: Context, childDirected: Boolean): PrivacySignals =
            read(defaultPreferences(context).all, childDirected)

        private fun defaultPreferences(context: Context): SharedPreferences =
            context.getSharedPreferences(context.packageName + "_preferences", Context.MODE_PRIVATE)
    }
}
