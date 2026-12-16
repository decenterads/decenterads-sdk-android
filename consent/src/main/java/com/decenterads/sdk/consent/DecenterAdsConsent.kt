package com.decenterads.sdk.consent

import android.app.Activity
import android.content.Context
import com.decenterads.sdk.DecenterAds
import com.google.android.ump.ConsentDebugSettings
import com.google.android.ump.ConsentInformation
import com.google.android.ump.ConsentRequestParameters
import com.google.android.ump.UserMessagingPlatform

/** GDPR / US-states consent form via Google UMP. Call gather() before the first ad request. */
object DecenterAdsConsent {
    /** Debug only: pretend the device is in this region. Works on test devices ([Options.testDeviceIds]). */
    enum class DebugGeography { DISABLED, EEA, REGULATED_US_STATE, OTHER }

    class Options @JvmOverloads constructor(
        /** Hashed device ids UMP prints to Logcat ("addTestDeviceHashedId"); emulators are test devices already. */
        @JvmField val testDeviceIds: List<String> = emptyList(),
        @JvmField val debugGeography: DebugGeography = DebugGeography.DISABLED,
        /** The user is under the age of consent: no personalised ads. */
        @JvmField val underAgeOfConsent: Boolean = false,
    )

    class Result internal constructor(
        /** Ads may be requested: consent given, or not needed in this region. */
        @JvmField val canRequestAds: Boolean,
        /** Show a "Privacy settings" entry in the app's menu that calls [showPrivacyOptions] (required by GDPR). */
        @JvmField val privacyOptionsRequired: Boolean,
        /** What went wrong, or null. On an error the last known consent still applies. */
        @JvmField val error: String?,
    ) {
        override fun toString() = "canRequestAds=$canRequestAds, privacyOptionsRequired=$privacyOptionsRequired" +
            (error?.let { ", error=$it" } ?: "")
    }

    fun interface Callback {
        fun onComplete(result: Result)
    }

    /** Updates the consent status and shows the form if this user still has to answer it. */
    @JvmStatic
    @JvmOverloads
    fun gather(activity: Activity, options: Options = Options(), callback: Callback) {
        val info = UserMessagingPlatform.getConsentInformation(activity)
        val params = ConsentRequestParameters.Builder()
            .setTagForUnderAgeOfConsent(options.underAgeOfConsent)
            .apply { debugSettings(activity, options)?.let { setConsentDebugSettings(it) } }
            .build()
        log("consent: requesting the status")
        info.requestConsentInfoUpdate(activity, params, {
            UserMessagingPlatform.loadAndShowConsentFormIfRequired(activity) { formError ->
                finish(activity, info, formError?.message, callback)
            }
        }, { requestError ->
            finish(activity, info, requestError.message, callback)
        })
    }

    /** True once the user answered, or when no consent is needed. Safe to call at any time. */
    @JvmStatic
    fun canRequestAds(context: Context): Boolean = UserMessagingPlatform.getConsentInformation(context).canRequestAds()

    /** The app must offer a way to change the choice: show it when this is true. */
    @JvmStatic
    fun isPrivacyOptionsRequired(context: Context): Boolean =
        UserMessagingPlatform.getConsentInformation(context).privacyOptionsRequirementStatus ==
            ConsentInformation.PrivacyOptionsRequirementStatus.REQUIRED

    /** Opens the form again so the user can change the choice (the app's "Privacy settings" menu item). */
    @JvmStatic
    fun showPrivacyOptions(activity: Activity, callback: Callback) {
        val info = UserMessagingPlatform.getConsentInformation(activity)
        UserMessagingPlatform.showPrivacyOptionsForm(activity) { formError ->
            finish(activity, info, formError?.message, callback)
        }
    }

    /** Testing only: forgets the user's answer, so the form shows again. */
    @JvmStatic
    fun reset(context: Context) = UserMessagingPlatform.getConsentInformation(context).reset()

    private fun finish(activity: Activity, info: ConsentInformation, error: String?, callback: Callback) {
        val result = Result(
            canRequestAds = info.canRequestAds(),
            privacyOptionsRequired = info.privacyOptionsRequirementStatus == ConsentInformation.PrivacyOptionsRequirementStatus.REQUIRED,
            error = error,
        )
        log("consent: $result")
        activity.runOnUiThread { callback.onComplete(result) }
    }

    private fun debugSettings(context: Context, options: Options): ConsentDebugSettings? {
        if (options.debugGeography == DebugGeography.DISABLED && options.testDeviceIds.isEmpty()) return null
        return ConsentDebugSettings.Builder(context).apply {
            when (options.debugGeography) {
                DebugGeography.EEA -> setDebugGeography(ConsentDebugSettings.DebugGeography.DEBUG_GEOGRAPHY_EEA)
                DebugGeography.REGULATED_US_STATE -> setDebugGeography(ConsentDebugSettings.DebugGeography.DEBUG_GEOGRAPHY_REGULATED_US_STATE)
                DebugGeography.OTHER -> setDebugGeography(ConsentDebugSettings.DebugGeography.DEBUG_GEOGRAPHY_OTHER)
                DebugGeography.DISABLED -> {}
            }
            options.testDeviceIds.forEach { addTestDeviceHashedId(it) }
        }.build()
    }

    private fun log(message: String) {
        if (DecenterAds.debugLogging) android.util.Log.d("DecenterAds", message)
    }
}
