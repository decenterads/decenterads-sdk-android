package com.decenterads.sdk

import android.app.Activity
import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer

interface VideoAdListener {
    fun onLoaded(ad: VideoAd) {}
    fun onFailed(ad: VideoAd, error: AdError) {}
    /** Once per ad: in an ad pod, once for every ad of the break. */
    fun onImpression(ad: VideoAd) {}
    fun onClicked(ad: VideoAd) {}
    /** Ad pod only: ad [index] (from 0) of [count] started. */
    fun onPodAdStarted(ad: VideoAd, index: Int, count: Int) {}
    /** Rewarded only: the video (in a pod: the whole break) played to the end, give the reward. */
    fun onRewarded(ad: VideoAd) {}
    fun onDismissed(ad: VideoAd) {}
}

/** An ad break of several videos in a row (OpenRTB 2.6 ad pod), like a TV commercial break. */
class VideoPod @JvmOverloads constructor(maxAds: Int = 3, maxDurationSec: Int = 60) {
    @JvmField
    val maxAds: Int = maxAds.coerceIn(2, 6)
    @JvmField
    val maxDurationSec: Int = maxDurationSec.coerceIn(10, 180)
}

/** Full-screen video from VAST 2-4, skippable or rewarded. */
class VideoAd @JvmOverloads constructor(
    context: Context,
    val placementId: String,
    val rewarded: Boolean = false,
    val audioOnly: Boolean = false,
) {
    private val appContext = context.applicationContext
    var listener: VideoAdListener? = null

    /** Ask for an ad break instead of a single video. Set before [load]; not used for audio. */
    var pod: VideoPod? = null

    private class Item(val response: AdResponse, val vast: VastAd)

    private var items: List<Item> = emptyList()
    private var player: MediaPlayer? = null
    private var expiresAtMs = 0L
    private var ready = false
    private var isLoading = false
    private var showing = false
    private val loadTimeout = Runnable { onPrepareFailed() }

    private val placementType: String
        get() = if (audioOnly) "audio" else if (rewarded) "rewarded" else "video"

    /** Loaded, not expired, and for non-rewarded video the admin's frequency cap allows a show now. */
    val isReady: Boolean
        get() = ready && !showing && System.currentTimeMillis() < expiresAtMs && capReason() == null

    /** Number of videos loaded: 1, or the ads of the pod that can really play. */
    val adCount: Int
        get() = items.size

    /** Rewarded video is asked for by the user, so only the other kinds are capped. */
    private fun capReason(): String? =
        if (rewarded) null else RemoteConfigStore.pacing.blockReason(System.currentTimeMillis(), RemoteConfigStore.current.fullscreen)

    fun load() {
        if (isLoading || showing) return
        if (ready && System.currentTimeMillis() < expiresAtMs) {
            Net.main.post { listener?.onLoaded(this) }
            return
        }
        isLoading = true
        ready = false
        AdClient.loadAd(placementId, placementType, pod = if (audioOnly) null else pod) { result ->
            when (result) {
                is Result.Ok -> {
                    val r = result.value
                    val entries = (r.pod.ifEmpty { listOf(r) }).filter { it.ad.vast != null }
                    if (entries.isEmpty()) return@loadAd fail(AdError.BadResponse(200))
                    expiresAtMs = System.currentTimeMillis() + entries.minOf { it.ttl ?: DEFAULT_TTL_SEC } * 1000L
                    Net.io.execute {
                        // an ad of the break whose VAST cannot be resolved is left out; the others still play
                        val resolved = entries.mapNotNull { e ->
                            try {
                                Item(e, VastLoader.resolve(e.ad.vast!!, audioOnly))
                            } catch (ex: VastException) {
                                DecenterAds.log("video ${e.requestId} left out: ${ex.message}")
                                null
                            }
                        }
                        Net.main.post { if (resolved.isEmpty()) fail(AdError.Rendering) else prepare(resolved) }
                    }
                }
                is Result.Fail -> fail(result.error)
            }
        }
    }

    /** Reports the ad as loaded only once the player can really start the first video. */
    private fun prepare(loaded: List<Item>) {
        items = loaded
        if (loaded.size > 1) DecenterAds.log("ad pod: ${loaded.size} videos, ${loaded.sumOf { it.vast.durationSec }.toInt()} s")
        val p = try {
            newPlayer(loaded[0].vast.mediaUrl, audioOnly)
        } catch (e: Exception) {
            return onPrepareFailed()
        }
        player?.release()
        player = p
        try {
            p.setOnPreparedListener {
                if (!isLoading) return@setOnPreparedListener
                Net.main.removeCallbacks(loadTimeout)
                isLoading = false
                ready = true
                listener?.onLoaded(this)
            }
            p.setOnErrorListener { _, _, _ ->
                onPrepareFailed()
                true
            }
            p.prepareAsync()
            Net.main.postDelayed(loadTimeout, LOAD_TIMEOUT_MS)
        } catch (e: Exception) {
            onPrepareFailed()
        }
    }

    private fun onPrepareFailed() {
        if (!isLoading) return
        Net.main.removeCallbacks(loadTimeout)
        items.firstOrNull()?.let { VastLoader.fireErrors(it.vast.errors, VastException.PLAYBACK) }
        fail(AdError.Rendering)
    }

    private fun fail(error: AdError) {
        DecenterAds.log("video failed: $error")
        isLoading = false
        reset()
        listener?.onFailed(this, error)
    }

    fun show(activity: Activity) {
        val p = player
        val loaded = items
        if (!ready || p == null || loaded.isEmpty() || showing) return listener?.onFailed(this, AdError.NotReady) ?: Unit
        if (System.currentTimeMillis() >= expiresAtMs) {
            reset()
            return listener?.onFailed(this, AdError.Expired) ?: Unit
        }
        capReason()?.let {
            DecenterAds.log("video not shown: $it")
            return listener?.onFailed(this, AdError.FrequencyCapped(it)) ?: Unit
        }
        if (!rewarded) RemoteConfigStore.pacing.recordShow(System.currentTimeMillis())
        showing = true
        VideoActivity.show(activity, VideoActivity.Session(
            items = loaded.mapIndexed { i, item ->
                val r = item.response
                VideoActivity.Item(
                    ad = item.vast, info = r.info,
                    onImpression = {
                        AdClient.fire(r.trackers.win, "win")
                        AdClient.fire(r.trackers.billing, "billing")
                        AdClient.fire(r.trackers.impression, "impression")
                        if (loaded.size > 1) listener?.onPodAdStarted(this, i, loaded.size)
                        listener?.onImpression(this)
                    },
                    onClick = {
                        AdClient.fire(r.trackers.click, "click")
                        listener?.onClicked(this)
                    },
                )
            },
            firstPlayer = p, rewarded = rewarded, audioOnly = audioOnly, placementId = placementId,
            onReward = { listener?.onRewarded(this) },
            onClose = {
                reset()
                listener?.onDismissed(this)
            },
        ))
    }

    private fun reset() {
        Net.main.removeCallbacks(loadTimeout)
        player?.release()
        player = null
        items = emptyList()
        ready = false
        showing = false
    }

    internal companion object {
        const val LOAD_TIMEOUT_MS = 10_000L
        const val DEFAULT_TTL_SEC = 1800

        fun newPlayer(url: String, audioOnly: Boolean): MediaPlayer = MediaPlayer().apply {
            setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(if (audioOnly) AudioAttributes.CONTENT_TYPE_MUSIC else AudioAttributes.CONTENT_TYPE_MOVIE).build())
            setDataSource(url)
        }
    }
}
