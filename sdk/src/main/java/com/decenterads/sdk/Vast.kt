package com.decenterads.sdk

import org.w3c.dom.Element
import org.w3c.dom.Node
import java.io.ByteArrayInputStream
import java.net.HttpURLConnection
import java.net.URL
import javax.xml.parsers.DocumentBuilderFactory

/** What the player needs: the media of the inline ad plus the trackers of every wrapper on the way to it. */
internal data class VastAd(
    val mediaUrl: String,
    val durationSec: Double,
    val skipOffsetSec: Double?,
    val clickThrough: String?,
    val clickTrackers: List<String>,
    val impressions: List<String>,
    val errors: List<String>,
    val tracking: Map<String, List<String>>,
)

internal class VastException(val code: Int) : Exception("VAST error $code") {
    companion object {
        const val MALFORMED = 100
        const val WRAPPER_LIMIT = 302
        const val NO_AD = 303
        const val NO_MEDIA = 403
        const val PLAYBACK = 405
    }
}

/** One VAST document, inline or wrapper. */
internal class VastDocument {
    data class Media(val url: String, val bitrate: Int)

    var wrapperUri: String? = null
    var isInline = false
    val impressions = ArrayList<String>()
    val errors = ArrayList<String>()
    val tracking = LinkedHashMap<String, MutableList<String>>()
    val clickTrackers = ArrayList<String>()
    var clickThrough: String? = null
    val media = ArrayList<Media>()
    var durationSec = 0.0
    var skipOffsetSec: Double? = null

    /** The file closest to 1500 kbps from below: sharp enough, and it starts fast on mobile networks. */
    val bestMedia: String?
        get() {
            val target = 1500
            return media.sortedWith(compareBy<Media> { it.bitrate > target }.thenBy { Math.abs(it.bitrate - target) }).firstOrNull()?.url
        }

    companion object {
        private val VIDEO_TYPES = setOf("video/mp4")
        private val AUDIO_TYPES = setOf("audio/mp4", "audio/mpeg", "audio/aac", "audio/x-m4a")

        fun parse(xml: String, audio: Boolean = false): VastDocument {
            val doc = try {
                val f = DocumentBuilderFactory.newInstance()
                // no DTDs or external entities: a VAST file is untrusted input
                f.isExpandEntityReferences = false
                try {
                    f.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true)
                } catch (e: Exception) {
                }
                if (xml.contains("<!DOCTYPE", ignoreCase = true)) throw VastException(VastException.MALFORMED)
                f.newDocumentBuilder().parse(ByteArrayInputStream(xml.trim().toByteArray(Charsets.UTF_8)))
            } catch (e: VastException) {
                throw e
            } catch (e: Exception) {
                throw VastException(VastException.MALFORMED)
            }
            val types = if (audio) AUDIO_TYPES else VIDEO_TYPES
            val out = VastDocument()
            val ad = doc.documentElement.firstChild("Ad") ?: return out
            val inline = ad.firstChild("InLine")
            val wrapper = ad.firstChild("Wrapper")
            val body = inline ?: wrapper ?: return out
            out.isInline = inline != null
            body.children("Impression").forEach { out.impressions.addText(it) }
            body.children("Error").forEach { out.errors.addText(it) }
            wrapper?.firstChild("VASTAdTagURI")?.let { out.wrapperUri = it.text().ifEmpty { null } }
            // linear creatives only: companions and overlays have trackers of their own that must not fire with the video
            body.firstChild("Creatives")?.children("Creative")?.forEach { creative ->
                val linear = creative.firstChild("Linear") ?: return@forEach
                linear.firstChild("Duration")?.let { out.durationSec = seconds(it.text()) ?: 0.0 }
                linear.firstChild("TrackingEvents")?.children("Tracking")?.forEach { t ->
                    val event = t.getAttribute("event")
                    val url = t.text()
                    if (event.isNotEmpty() && url.isNotEmpty()) out.tracking.getOrPut(event) { ArrayList() }.add(url)
                }
                linear.firstChild("VideoClicks")?.let { clicks ->
                    clicks.firstChild("ClickThrough")?.let { out.clickThrough = it.text().ifEmpty { null } }
                    clicks.children("ClickTracking").forEach { out.clickTrackers.addText(it) }
                }
                linear.firstChild("MediaFiles")?.children("MediaFile")?.forEach { m ->
                    val url = m.text()
                    val playable = m.getAttribute("type") in types && m.getAttribute("delivery") != "streaming"
                    if (playable && (url.startsWith("https://") || url.startsWith("http://"))) {
                        out.media.add(Media(url, m.getAttribute("bitrate").toIntOrNull() ?: 0))
                    }
                }
                val skip = linear.getAttribute("skipoffset")
                if (skip.isNotEmpty()) out.skipOffsetSec = seconds(skip, out.durationSec)
            }
            return out
        }

        /** "00:00:05", "00:00:05.500" or a percentage of the duration. */
        fun seconds(text: String, durationSec: Double = 0.0): Double? {
            val v = text.trim()
            if (v.endsWith("%")) return v.dropLast(1).toDoubleOrNull()?.let { durationSec * it / 100 }
            val parts = v.split(":").map { it.toDoubleOrNull() ?: return null }
            if (parts.size != 3) return null
            return parts[0] * 3600 + parts[1] * 60 + parts[2]
        }

        private fun Node.firstChild(name: String): Element? {
            var n = firstChild
            while (n != null) {
                if (n is Element && n.tagName == name) return n
                n = n.nextSibling
            }
            return null
        }

        private fun Node.children(name: String): List<Element> {
            val out = ArrayList<Element>()
            var n = firstChild
            while (n != null) {
                if (n is Element && n.tagName == name) out.add(n)
                n = n.nextSibling
            }
            return out
        }

        private fun Element.text(): String = textContent?.trim() ?: ""

        private fun MutableList<String>.addText(e: Element) {
            e.text().takeIf { it.isNotEmpty() }?.let { add(it) }
        }
    }
}

internal object VastLoader {
    const val MAX_WRAPPERS = 5

    /** Follows wrappers to the inline ad. Blocking: call on a background thread. */
    fun resolve(xml: String, audio: Boolean = false, fetch: (String) -> String? = ::download): VastAd {
        var doc: VastDocument
        var text = xml
        val impressions = ArrayList<String>()
        val errors = ArrayList<String>()
        val clickTrackers = ArrayList<String>()
        val tracking = LinkedHashMap<String, MutableList<String>>()
        var depth = 0
        while (true) {
            doc = VastDocument.parse(text, audio)
            impressions += doc.impressions
            errors += doc.errors
            clickTrackers += doc.clickTrackers
            doc.tracking.forEach { (k, v) -> tracking.getOrPut(k) { ArrayList() }.addAll(v) }
            if (doc.isInline) {
                val media = doc.bestMedia ?: fail(errors, VastException.NO_MEDIA)
                return VastAd(media, doc.durationSec, doc.skipOffsetSec, doc.clickThrough, clickTrackers, impressions, errors, tracking)
            }
            val next = doc.wrapperUri ?: fail(errors, VastException.NO_AD)
            if (depth >= MAX_WRAPPERS) fail(errors, VastException.WRAPPER_LIMIT)
            text = fetch(next) ?: fail(errors, VastException.NO_AD)
            depth++
        }
    }

    private fun fail(errors: List<String>, code: Int): Nothing {
        fireErrors(errors, code)
        throw VastException(code)
    }

    fun fireErrors(urls: List<String>, code: Int) {
        AdClient.fire(urls.map { it.replace("[ERRORCODE]", code.toString()) }, "vast error")
    }

    private fun download(url: String): String? = try {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 3000
        c.readTimeout = 3000
        val text = if (c.responseCode == 200) c.inputStream.bufferedReader().use { it.readText() } else null
        c.disconnect()
        text
    } catch (e: Exception) {
        null
    }

    /** Fills the VAST macros that matter to the receivers. */
    fun expand(url: String): String = url
        .replace("[CACHEBUSTING]", (10_000_000..99_999_999).random().toString())
        .replace("[TIMESTAMP]", java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSSXXX", java.util.Locale.US).format(java.util.Date()))
}
