package com.decenterads.sdk

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DoctorTest {
    private val allPermissions = Doctor.REQUIRED_PERMISSIONS.toSet() + Doctor.AD_ID
    private val noPrivacy = PrivacySignals(null, null, null, null, null, false)

    private fun input(
        started: Boolean = true,
        serverUrl: String? = "https://ssp.example.com",
        permissions: Set<String> = allPermissions,
        activities: Set<String> = Doctor.ACTIVITIES.toSet(),
        privacy: PrivacySignals = noPrivacy,
        remote: JSONObject = JSONObject(),
        serverStatus: Int? = 200,
        serverError: String? = null,
        consentModule: Boolean = false,
        admobAppId: String? = null,
    ) = DoctorInput(
        started = started, appKey = if (started) "my-app" else null, serverUrl = if (started) serverUrl else null,
        trackingUrl = null, debuggable = true, permissions = permissions, activities = activities, webView = true,
        online = true, playServices = true, tv = false, consentModule = consentModule, admobAppId = admobAppId, privacy = privacy, remote = RemoteConfig(remote), remoteStatus = 200,
        serverStatus = if (started) serverStatus else null, serverError = serverError,
    )

    private fun report(i: DoctorInput) = DoctorReport(Doctor.evaluate(i))
    private fun DoctorReport.statusOf(id: String) = checks.first { it.id == id }.status

    @Test
    fun healthyIntegrationPasses() {
        val r = report(input())
        assertTrue(r.passed)
        assertTrue(r.checks.none { it.status == DoctorCheck.Status.FAIL || it.status == DoctorCheck.Status.WARN })
    }

    @Test
    fun notStartedFails() {
        val r = report(input(started = false))
        assertFalse(r.passed)
        assertEquals(DoctorCheck.Status.FAIL, r.statusOf("init"))
    }

    @Test
    fun missingPermissionOrActivityFails() {
        assertEquals(DoctorCheck.Status.FAIL, report(input(permissions = setOf(Doctor.AD_ID))).statusOf("manifest.permissions"))
        assertEquals(DoctorCheck.Status.WARN, report(input(permissions = Doctor.REQUIRED_PERMISSIONS.toSet())).statusOf("manifest.adId"))
        assertEquals(DoctorCheck.Status.FAIL, report(input(activities = emptySet())).statusOf("manifest.activities"))
    }

    @Test
    fun plainHttpWarns() {
        assertEquals(DoctorCheck.Status.WARN, report(input(serverUrl = "http://10.0.2.2:8080")).statusOf("server.https"))
    }

    @Test
    fun serverRejectionShowsTheReason() {
        val r = report(input(serverStatus = 403, serverError = "unknown appKey"))
        assertEquals(DoctorCheck.Status.FAIL, r.statusOf("server.app"))
        assertTrue(r.toString().contains("unknown appKey"))
        assertEquals(DoctorCheck.Status.FAIL, report(input(serverStatus = 0, serverError = "timeout")).statusOf("server.app"))
    }

    @Test
    fun remoteConfigFromTheAdminIsReported() {
        val remote = JSONObject("""{"enabled":false,"testMode":true,"formats":{"video":false},"placements":{"home":{"enabled":false}}}""")
        val r = report(input(remote = remote))
        assertEquals(DoctorCheck.Status.FAIL, r.statusOf("remote.enabled"))
        assertEquals(DoctorCheck.Status.WARN, r.statusOf("remote.testMode"))
        assertTrue(r.checks.first { it.id == "remote.formats" }.title.contains("video"))
        assertTrue(r.checks.first { it.id == "remote.placements" }.title.contains("home"))
    }

    @Test
    fun privacyWarnings() {
        val gdprNoConsent = PrivacySignals(1, null, null, null, null, false)
        assertEquals(DoctorCheck.Status.WARN, report(input(privacy = gdprNoConsent)).statusOf("privacy"))
        val kids = PrivacySignals(null, null, null, null, null, true)
        assertEquals(DoctorCheck.Status.WARN, report(input(privacy = kids)).statusOf("privacy"))
    }

    @Test
    fun consentModuleNeedsTheAdmobAppId() {
        assertEquals(DoctorCheck.Status.FAIL, report(input(consentModule = true)).statusOf("consent.appId"))
        assertEquals(DoctorCheck.Status.PASS, report(input(consentModule = true, admobAppId = "ca-app-pub-1~2")).statusOf("consent.appId"))
        assertTrue(report(input()).checks.none { it.id == "consent.appId" })
    }

    @Test
    fun reportAsJson() {
        val json = report(input(serverStatus = 403)).toJson()
        assertEquals("FAIL", json.getString("status"))
        assertTrue(json.getJSONArray("checks").length() > 5)
    }

    @Test
    fun errorCodesAreStable() {
        assertEquals(204, AdError.NoFill.code)
        assertEquals(1001, AdError.BadResponse(500).code)
        assertEquals(1005, AdError.Network(RuntimeException("x")).code)
        assertEquals(1009, AdError.Disabled("off").code)
        assertEquals("NO_FILL", AdErrorCode.describe(204))
        assertEquals("UNKNOWN", AdErrorCode.describe(42))
        assertTrue(AdError.NoFill.toString().startsWith("[204]"))
    }
}
