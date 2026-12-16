package com.decenterads.sdk

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class PrivacyTest {
    @Test
    fun identifiersFollowConsent() {
        assertTrue(PrivacySignals.read(emptyMap<String, Any>(), false).mayUseIdentifiers)
        assertFalse("COPPA", PrivacySignals.read(emptyMap<String, Any>(), true).mayUseIdentifiers)
        assertFalse("GDPR without consent", PrivacySignals.read(mapOf("IABTCF_gdprApplies" to 1), false).mayUseIdentifiers)
        assertTrue(PrivacySignals.read(mapOf("IABTCF_gdprApplies" to 1, "IABTCF_TCString" to "CP", "IABTCF_PurposeConsents" to "1111111111"), false).mayUseIdentifiers)
        // "reject all" still leaves a TC string: purpose 1 decides
        assertFalse("GDPR, consent declined", PrivacySignals.read(mapOf("IABTCF_gdprApplies" to 1, "IABTCF_TCString" to "CP", "IABTCF_PurposeConsents" to "0000000000"), false).mayUseIdentifiers)
        assertFalse("GDPR, no purpose string", PrivacySignals.read(mapOf("IABTCF_gdprApplies" to 1, "IABTCF_TCString" to "CP"), false).mayUseIdentifiers)
        assertFalse("CCPA opt-out", PrivacySignals.read(mapOf("IABUSPrivacy_String" to "1YYN"), false).mayUseIdentifiers)
        assertTrue(PrivacySignals.read(mapOf("IABUSPrivacy_String" to "1YNN"), false).mayUseIdentifiers)
    }

    @Test
    fun readsWhatCmpsWrite() {
        val p = PrivacySignals.read(mapOf("IABTCF_gdprApplies" to "1", "IABTCF_TCString" to "TC", "IABGPP_HDR_GppString" to "DB", "IABGPP_GppSID" to 2), false)
        assertEquals(1, p.gdpr)
        val json = p.toJson()
        assertEquals("TC", json.getString("consent"))
        assertEquals("2", json.getString("gppSid"))
        assertFalse(json.getBoolean("coppa"))
        assertFalse(json.has("usPrivacy"))
    }
}

class RemoteConfigTest {
    @Test
    fun blocksWhatTheAdminSwitchedOff() {
        val c = RemoteConfig(JSONObject("""{"formats":{"video":false},"placements":{"p1":{"enabled":false,"refreshSec":45}},"banner":{"refreshSec":60}}"""))
        assertNull(c.blockReason("p2", "banner"))
        assertNotNull(c.blockReason("p2", "video"))
        assertNotNull(c.blockReason("p1", "banner"))
        assertEquals(45, c.bannerRefreshSec("p1"))
        assertEquals(60, c.bannerRefreshSec("p2"))
        assertNotNull(RemoteConfig(JSONObject("""{"enabled":false}""")).blockReason("x", "banner"))
    }

    @Test
    fun ttlAndTimeoutBounds() {
        assertEquals(60_000L, RemoteConfig(JSONObject("""{"ttlSec":5}""")).ttlMs)
        assertEquals(900_000L, RemoteConfig().ttlMs)
        assertEquals(10_000, RemoteConfig(JSONObject("""{"requestTimeoutSec":30}""")).requestTimeoutMs)
        assertNull(RemoteConfig(JSONObject("""{"requestTimeoutSec":0.5}""")).requestTimeoutMs)
    }

    @Test
    fun pacingCapsFullscreenAds() {
        val rules = RemoteConfig.Fullscreen(minIntervalSec = 60, maxPerSession = 2, closeDelaySec = null)
        val p = FullscreenPacing()
        assertNull(p.blockReason(0, rules))
        p.recordShow(0)
        assertNotNull("interval", p.blockReason(30_000, rules))
        assertNull(p.blockReason(61_000, rules))
        p.recordShow(61_000)
        assertNotNull("per session", p.blockReason(500_000, rules))
        assertNull(FullscreenPacing().blockReason(0, null))
    }
}

class VisibleClockTest {
    @Test
    fun gapsRestartTheClock() {
        val c = VisibleClock()
        assertEquals(0, c.tick(1000))
        assertEquals(250, c.tick(1250))
        assertEquals(750, c.tick(1750))
        assertEquals(1000, c.tick(2000))
        assertEquals("a gap > 750 ms restarts", 0, c.tick(3000))
    }
}

class ModelsTest {
    @Test
    fun parsesTheSspResponse() {
        val r = AdResponse.parse("""{"requestId":"r1","ttl":600,"ad":{"html":"<b>ad</b>","w":320,"h":50,"adomain":["a.com"]},
            "trackers":{"win":["https://t/w"],"billing":["https://t/b"],"impression":["https://t/i"],"click":["https://t/c"]},
            "info":{"requestId":"r1","advertiser":"a.com","creativeId":"c1","test":true,"targeting":[{"id":"os","value":"Android 15"},{"id":"advertising_id","value":"no"}]}}""")
        assertEquals("r1", r.requestId)
        assertEquals(600, r.ttl)
        assertEquals("<b>ad</b>", r.ad.html)
        assertNull(r.ad.vast)
        assertEquals(listOf("https://t/c"), r.trackers.click)
        assertEquals("a.com", r.info!!.advertiser)
        assertEquals("Android 15", r.info!!.targeting[0].second)
    }

    @Test
    fun parsesNative() {
        val r = AdResponse.parse("""{"requestId":"r","ad":{"native":{"title":"T","imageUrl":"https://i","link":"https://l","impressionTrackers":["https://n"]},"w":0,"h":0}}""")
        assertEquals("T", r.ad.native!!.title)
        assertNull(r.ad.native!!.body)
        assertEquals(listOf("https://n"), r.ad.native!!.impressionTrackers)
        assertTrue(r.trackers.win.isEmpty())
        assertNull(r.ttl)
    }

    @Test
    fun targetingDropsPersonalData() {
        val t = Targeting().apply {
            appKeywords = listOf("game")
            userKeywords = listOf("sport")
            location = Targeting.Location(1.0, 2.0)
        }
        assertFalse(t.toJson(false).has("userKeywords"))
        assertFalse(t.toJson(false).has("location"))
        assertEquals("game", t.toJson(false).getString("appKeywords"))
        assertTrue(t.toJson(true).has("location"))
    }
}

class CreativePageTest {
    @Test
    fun bridgeComesFirst() {
        val fragment = AdWebView.page("<script src=\"mraid.js\"></script><div>ad</div>", 320, 50, "inline")
        assertTrue(fragment.startsWith("<!DOCTYPE html>"))
        assertTrue(fragment.indexOf("window.mraid") < fragment.indexOf("mraid.js"))
        assertTrue(fragment.contains("width=320"))
        val full = AdWebView.page("<html><head><title>x</title></head><body>ad</body></html>", 320, 50, "interstitial")
        assertTrue(full.indexOf("window.mraid") < full.indexOf("<title>"))
        assertTrue(full.contains("'interstitial'"))
        assertTrue(Mraid.script("inline").contains("window.decenteradsBridge.post"))
    }
}

class VastTest {
    private val inline = """<?xml version="1.0"?><VAST version="3.0"><Ad id="1"><InLine>
        <Impression><![CDATA[https://t/imp]]></Impression><Error>https://t/err?c=[ERRORCODE]</Error>
        <Creatives><Creative><Linear skipoffset="00:00:05"><Duration>00:00:15.500</Duration>
        <TrackingEvents><Tracking event="start">https://t/start</Tracking><Tracking event="complete">https://t/complete</Tracking></TrackingEvents>
        <VideoClicks><ClickThrough>https://brand</ClickThrough><ClickTracking>https://t/click</ClickTracking></VideoClicks>
        <MediaFiles>
          <MediaFile type="video/mp4" bitrate="3000" delivery="progressive">https://m/high.mp4</MediaFile>
          <MediaFile type="video/mp4" bitrate="1200" delivery="progressive">https://m/mid.mp4</MediaFile>
          <MediaFile type="video/webm" bitrate="1400">https://m/x.webm</MediaFile>
          <MediaFile type="video/mp4" delivery="streaming">https://m/stream.m3u8</MediaFile>
        </MediaFiles></Linear></Creative>
        <Creative><CompanionAds><Companion><TrackingEvents><Tracking event="creativeView">https://t/companion</Tracking></TrackingEvents></Companion></CompanionAds></Creative>
        </Creatives></InLine></Ad></VAST>"""

    @Test
    fun parsesInline() {
        val d = VastDocument.parse(inline)
        assertTrue(d.isInline)
        assertEquals("https://m/mid.mp4", d.bestMedia)
        assertEquals(15.5, d.durationSec, 0.001)
        assertEquals(5.0, d.skipOffsetSec!!, 0.001)
        assertEquals("https://brand", d.clickThrough)
        assertEquals(listOf("https://t/imp"), d.impressions)
        assertFalse("companion trackers stay out", d.tracking.containsKey("creativeView"))
    }

    @Test
    fun followsWrappersAndMergesTrackers() {
        val wrapper = """<VAST version="3.0"><Ad><Wrapper><Impression>https://w/imp</Impression><VASTAdTagURI>https://next</VASTAdTagURI>
            <Creatives><Creative><Linear><TrackingEvents><Tracking event="start">https://w/start</Tracking></TrackingEvents></Linear></Creative></Creatives>
            </Wrapper></Ad></VAST>"""
        val ad = VastLoader.resolve(wrapper, fetch = { if (it == "https://next") inline else null })
        assertEquals("https://m/mid.mp4", ad.mediaUrl)
        assertEquals(listOf("https://w/imp", "https://t/imp"), ad.impressions)
        assertEquals(listOf("https://w/start", "https://t/start"), ad.tracking["start"])
    }

    @Test
    fun refusesLoopsAndBadInput() {
        val loop = """<VAST><Ad><Wrapper><VASTAdTagURI>https://loop</VASTAdTagURI></Wrapper></Ad></VAST>"""
        try {
            VastLoader.resolve(loop, fetch = { loop })
            fail()
        } catch (e: VastException) {
            assertEquals(VastException.WRAPPER_LIMIT, e.code)
        }
        try {
            VastDocument.parse("<!DOCTYPE x [<!ENTITY e SYSTEM \"file:///etc/passwd\">]><VAST>&e;</VAST>")
            fail()
        } catch (e: VastException) {
            assertEquals(VastException.MALFORMED, e.code)
        }
        assertEquals(7.5, VastDocument.seconds("25%", 30.0)!!, 0.001)
        assertNull(VastDocument.seconds("abc"))
    }

    @Test
    fun audioPicksAudioFiles() {
        val xml = """<VAST><Ad><InLine><Creatives><Creative><Linear><Duration>00:00:10</Duration><MediaFiles>
            <MediaFile type="video/mp4">https://m/v.mp4</MediaFile><MediaFile type="audio/mpeg" bitrate="128">https://m/a.mp3</MediaFile>
            </MediaFiles></Linear></Creative></Creatives></InLine></Ad></VAST>"""
        assertEquals("https://m/a.mp3", VastDocument.parse(xml, audio = true).bestMedia)
        assertEquals("https://m/v.mp4", VastDocument.parse(xml).bestMedia)
    }
}

class StartRulesTest {
    @Test
    fun httpOnlyInDebugBuilds() {
        assertTrue(DecenterAds.isAllowed("https://ssp.decenterads.com", false))
        assertFalse(DecenterAds.isAllowed("http://10.0.2.2:8080", false))
        assertTrue(DecenterAds.isAllowed("http://10.0.2.2:8080", true))
        assertFalse(DecenterAds.isAllowed("ftp://x", true))
        assertFalse(DecenterAds.isAllowed("not a url", true))
    }
}
