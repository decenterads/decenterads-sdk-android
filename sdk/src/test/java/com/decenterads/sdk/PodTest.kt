package com.decenterads.sdk

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PodTest {
    private fun ad(rid: String, price: Double) = JSONObject()
        .put("requestId", rid).put("ttl", 600).put("price", price)
        .put("ad", JSONObject().put("vast", "<VAST version=\"3.0\"/>").put("adomain", JSONArray().put("$rid.com")))
        .put("trackers", JSONObject().put("impression", JSONArray().put("https://ssp/imp?rid=$rid")))

    @Test
    fun podResponseKeepsEveryAdInOrder() {
        val first = ad("r", 5.0)
        val root = JSONObject(first.toString()).put("pod", JSONArray().put(first).put(ad("r-2", 4.0)).put(ad("r-3", 3.0)))
        val r = AdResponse.parse(root.toString())
        assertEquals("r", r.requestId)
        assertEquals(listOf("r", "r-2", "r-3"), r.pod.map { it.requestId })
        assertEquals(listOf("https://ssp/imp?rid=r-2"), r.pod[1].trackers.impression)
        assertEquals(4.0, r.pod[1].price!!, 0.0)
    }

    @Test
    fun singleAdHasNoPod() {
        assertTrue(AdResponse.parse(ad("r", 1.0).toString()).pod.isEmpty())
    }

    @Test
    fun podLimitsAreKept() {
        val p = VideoPod(10, 5)
        assertEquals(6, p.maxAds)
        assertEquals(10, p.maxDurationSec)
        assertEquals(3, VideoPod().maxAds)
        assertEquals(60, VideoPod().maxDurationSec)
    }
}
