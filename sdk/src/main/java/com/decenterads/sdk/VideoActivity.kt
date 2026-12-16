package com.decenterads.sdk

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.graphics.Color
import android.graphics.SurfaceTexture
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.media.MediaPlayer
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.Surface
import android.view.TextureView
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.window.OnBackInvokedDispatcher

/** Full-screen VAST player for one video or an ad pod (several videos in a row). */
class VideoActivity : Activity(), TextureView.SurfaceTextureListener {
    internal class Item(
        val ad: VastAd,
        val info: AdInfo?,
        val onImpression: () -> Unit,
        val onClick: () -> Unit,
    )

    internal class Session(
        val items: List<Item>,
        /** prepared player of the first video; the next ones are prepared here, one ahead */
        val firstPlayer: MediaPlayer,
        val rewarded: Boolean,
        val audioOnly: Boolean,
        val placementId: String,
        val onReward: () -> Unit,
        val onClose: () -> Unit,
    )

    private var session: Session? = null
    private lateinit var texture: TextureView
    private lateinit var closeButton: TextView
    private lateinit var muteButton: TextView
    private lateinit var countdown: TextView
    private lateinit var podLabel: TextView
    private lateinit var learnMore: TextView
    private var infoButton: View? = null
    private var surface: Surface? = null
    private var tv = false

    private var index = 0
    private var player: MediaPlayer? = null
    private var playerReady = false
    private val fired = HashSet<String>()
    private var started = false
    private var clicked = false
    private var lastPositionMs = -1
    private var stalledMs = 0L

    private var nextPlayer: MediaPlayer? = null
    private var nextReady = false

    private var allDone = false
    private var muted = false
    private var closing = false
    private val progress = object : Runnable {
        override fun run() {
            onProgress()
            Net.main.postDelayed(this, TICK_MS)
        }
    }

    private val item: Item? get() = session?.items?.getOrNull(index)
    private val isLast: Boolean get() = session?.let { index >= it.items.size - 1 } ?: true

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val s = pending
        pending = null
        if (s == null || s.items.isEmpty()) {
            finish()
            return
        }
        session = s
        tv = Tv.isTv(this)
        val root = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }
        texture = TextureView(this).apply { surfaceTextureListener = this@VideoActivity }
        root.addView(texture, FrameLayout.LayoutParams(-1, -1, Gravity.CENTER))
        if (s.audioOnly) {
            root.addView(TextView(this).apply {
                text = "♪"
                textSize = 72f
                setTextColor(Color.argb(160, 255, 255, 255))
            }, FrameLayout.LayoutParams(-2, -2, Gravity.CENTER))
        }

        muteButton = roundButton(this, "🔊").apply { setOnClickListener { toggleMute() } }
        podLabel = TextView(this).apply {
            setTextColor(Color.WHITE)
            textSize = 12f
            visibility = if (s.items.size > 1) View.VISIBLE else View.GONE
        }
        val left = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(muteButton, LinearLayout.LayoutParams(dp(44), dp(44)))
            addView(adLabel(this@VideoActivity), LinearLayout.LayoutParams(-2, -2).apply { leftMargin = dp(10) })
            addView(podLabel, LinearLayout.LayoutParams(-2, -2).apply { leftMargin = dp(8) })
        }
        root.addView(left, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.START).apply { setMargins(dp(12), dp(12), 0, 0) })

        countdown = TextView(this).apply {
            setTextColor(Color.WHITE)
            textSize = 14f
            typeface = Typeface.DEFAULT_BOLD
        }
        closeButton = roundButton(this, "✕").apply {
            contentDescription = SdkText.t("close")
            setOnClickListener { closeTapped() }
        }
        val right = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(countdown, LinearLayout.LayoutParams(-2, -2).apply { rightMargin = dp(12) })
            addView(closeButton, LinearLayout.LayoutParams(dp(44), dp(44)))
        }
        root.addView(right, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.END).apply { setMargins(0, dp(12), dp(12), 0) })

        learnMore = TextView(this).apply {
            text = SdkText.t("learn_more")
            setTextColor(Color.WHITE)
            textSize = 15f
            typeface = Typeface.DEFAULT_BOLD
            setPadding(dp(16), dp(9), dp(16), dp(9))
            background = focusable(this@VideoActivity,
                GradientDrawable().apply {
                    cornerRadius = dp(18).toFloat()
                    setColor(Color.argb(153, 0, 0, 0))
                },
                GradientDrawable().apply {
                    cornerRadius = dp(18).toFloat()
                    setColor(Color.argb(200, 0, 0, 0))
                    setStroke(dp(3), Color.WHITE)
                })
            isFocusable = true
            setOnClickListener { learnMoreTapped() }
        }
        root.addView(learnMore, FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM or Gravity.END).apply { setMargins(0, 0, dp(16), dp(20)) })
        setContentView(root)

        player = s.firstPlayer
        playerReady = true
        bindPlayer(s.firstPlayer)
        showItemUi()
        if (Build.VERSION.SDK_INT >= 33) {
            onBackInvokedDispatcher.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT) { onBack() }
        }
    }

    /** Buttons and labels for the video at [index]. */
    private fun showItemUi() {
        val s = session ?: return
        val it = item ?: return
        if (s.items.size > 1) podLabel.text = String.format(SdkText.t("pod_counter"), index + 1, s.items.size)
        learnMore.visibility = if (it.ad.clickThrough != null && (!tv || Tv.canOpenLinks(this))) View.VISIBLE else View.GONE
        (infoButton?.parent as? LinearLayout)?.removeView(infoButton)
        infoButton = null
        if (it.info != null) {
            val b = AdInfoButton(this).apply { setOnClickListener { showInfo() } }
            (podLabel.parent as LinearLayout).addView(b, LinearLayout.LayoutParams(dp(40), dp(40)).apply { leftMargin = dp(6) })
            infoButton = b
        }
        closeButton.visibility = if (s.rewarded) View.VISIBLE else View.GONE
        closeButton.text = if (!s.rewarded && !isLast) "»" else "✕"
        closeButton.contentDescription = SdkText.t("close")
    }

    private fun bindPlayer(p: MediaPlayer) {
        p.setOnCompletionListener { onVideoEnded() }
        p.setOnErrorListener { _, _, _ ->
            item?.let { VastLoader.fireErrors(it.ad.errors, VastException.PLAYBACK) }
            if (!isLast) next() else showClose()
            true
        }
        p.setOnVideoSizeChangedListener { _, w, h -> fitVideo(w, h) }
    }

    private fun fitVideo(vw: Int, vh: Int) {
        val root = texture.parent as View
        if (vw <= 0 || vh <= 0 || root.width <= 0) return
        val scale = minOf(root.width.toFloat() / vw, root.height.toFloat() / vh)
        texture.layoutParams = FrameLayout.LayoutParams((vw * scale).toInt(), (vh * scale).toInt(), Gravity.CENTER)
    }

    override fun onSurfaceTextureAvailable(st: SurfaceTexture, width: Int, height: Int) {
        surface = Surface(st)
        val p = player ?: return
        if (!playerReady) return
        p.setSurface(surface)
        fitVideo(p.videoWidth, p.videoHeight)
        if (!allDone) play()
    }

    override fun onSurfaceTextureSizeChanged(st: SurfaceTexture, width: Int, height: Int) {}

    override fun onSurfaceTextureDestroyed(st: SurfaceTexture): Boolean {
        player?.let { p ->
            try {
                if (p.isPlaying) p.pause()
                p.setSurface(null)
            } catch (e: IllegalStateException) {
            }
        }
        surface?.release()
        surface = null
        return true
    }

    override fun onSurfaceTextureUpdated(st: SurfaceTexture) {}

    private fun play() {
        try {
            player?.start()
        } catch (e: IllegalStateException) {
            showClose()
        }
        Net.main.removeCallbacks(progress)
        Net.main.post(progress)
    }

    /** Prepares the video after this one while this one plays. */
    private fun preloadNext() {
        val s = session ?: return
        val nextItem = s.items.getOrNull(index + 1) ?: return
        if (nextPlayer != null) return
        nextReady = false
        val p = try {
            VideoAd.newPlayer(nextItem.ad.mediaUrl, s.audioOnly)
        } catch (e: Exception) {
            return
        }
        nextPlayer = p
        p.setOnPreparedListener { if (nextPlayer === p) nextReady = true else attachPrepared(p) }
        p.setOnErrorListener { _, _, _ ->
            if (nextPlayer === p) nextPlayer = null
            true
        }
        try {
            p.prepareAsync()
        } catch (e: IllegalStateException) {
            nextPlayer = null
        }
    }

    /** Moves on to the next video of the pod. */
    private fun next() {
        val s = session ?: return
        if (isLast) return onAllEnded()
        Net.main.removeCallbacks(progress)
        player?.release()
        index += 1
        fired.clear()
        started = false
        clicked = false
        lastPositionMs = -1
        stalledMs = 0
        countdown.text = ""
        showItemUi()
        val p = nextPlayer
        val wasReady = nextReady
        nextPlayer = null
        nextReady = false
        if (p != null && wasReady) {
            attachPrepared(p)
        } else if (p != null) {
            player = p
            playerReady = false
            p.setOnPreparedListener { attachPrepared(p) }
            p.setOnErrorListener { _, _, _ ->
                if (!isLast) next() else showClose()
                true
            }
        } else {
            val fresh = try {
                VideoAd.newPlayer(s.items[index].ad.mediaUrl, s.audioOnly)
            } catch (e: Exception) {
                return next()
            }
            player = fresh
            playerReady = false
            fresh.setOnPreparedListener { attachPrepared(fresh) }
            fresh.setOnErrorListener { _, _, _ ->
                if (!isLast) next() else showClose()
                true
            }
            fresh.prepareAsync()
        }
    }

    private fun attachPrepared(p: MediaPlayer) {
        player = p
        playerReady = true
        bindPlayer(p)
        if (muted) p.setVolume(0f, 0f)
        surface?.let {
            p.setSurface(it)
            fitVideo(p.videoWidth, p.videoHeight)
            play()
        }
    }

    override fun onPause() {
        super.onPause()
        Net.main.removeCallbacks(progress)
        val p = player ?: return
        try {
            if (playerReady && p.isPlaying) {
                p.pause()
                track("pause")
            }
        } catch (e: IllegalStateException) {
        }
    }

    override fun onResume() {
        super.onResume()
        if (started && !allDone && surface != null && !closing && playerReady) {
            fired.remove("resume")
            track("resume")
            play()
        }
    }

    private fun onProgress() {
        val s = session ?: return
        val it = item ?: return
        val p = player ?: return
        if (allDone || !playerReady) return
        val pos = try {
            p.currentPosition
        } catch (e: IllegalStateException) {
            return
        }
        if (pos == lastPositionMs) {
            stalledMs += TICK_MS
            if (stalledMs >= STALL_TIMEOUT_MS) showClose()
        } else {
            stalledMs = 0
        }
        lastPositionMs = pos
        val time = pos / 1000.0
        if (time <= 0) return
        if (!started) {
            started = true
            AdClient.fire(it.ad.impressions.map(VastLoader::expand), "vast impression")
            track("creativeView")
            track("start")
            it.onImpression()
            preloadNext()
        }
        val duration = effectiveDuration(it, p)
        if (duration > 0) {
            if (time >= duration * 0.25) track("firstQuartile")
            if (time >= duration * 0.5) track("midpoint")
            if (time >= duration * 0.75) track("thirdQuartile")
        }
        if (!s.rewarded) {
            // VAST skip offset, but never more than 5 s; non-skippable video gets the same limit
            val skip = minOf(it.ad.skipOffsetSec ?: MAX_SKIP_DELAY_SEC, MAX_SKIP_DELAY_SEC)
            val left = Math.ceil(skip - time).toInt()
            countdown.text = if (left > 0) String.format(SdkText.t("skip_in"), left) else ""
            if (left <= 0) showClose()
        } else {
            val rest = s.items.drop(index + 1).sumOf { item -> item.ad.durationSec }
            val left = Math.ceil(duration - time + rest).toInt()
            countdown.text = if (left > 0) left.toString() else ""
        }
    }

    private fun effectiveDuration(it: Item, p: MediaPlayer): Double {
        val real = try {
            p.duration
        } catch (e: IllegalStateException) {
            -1
        }
        return if (real > 0) real / 1000.0 else it.ad.durationSec
    }

    private fun onVideoEnded() {
        track("complete")
        if (!isLast) next() else onAllEnded()
    }

    private fun onAllEnded() {
        val s = session ?: return
        if (allDone) return
        allDone = true
        Net.main.removeCallbacks(progress)
        countdown.text = ""
        closeButton.text = "✕"
        showClose()
        if (s.rewarded) s.onReward()
    }

    private fun showClose() {
        if (closeButton.visibility == View.VISIBLE) return
        closeButton.visibility = View.VISIBLE
        if (tv) closeButton.requestFocus()
    }

    private fun track(event: String) {
        if (!fired.add(event)) return
        val urls = item?.ad?.tracking?.get(event) ?: return
        AdClient.fire(urls.map(VastLoader::expand), "vast $event")
    }

    private fun toggleMute() {
        val p = player ?: return
        muted = !muted
        val v = if (muted) 0f else 1f
        try {
            p.setVolume(v, v)
        } catch (e: IllegalStateException) {
        }
        muteButton.text = if (muted) "🔇" else "🔊"
        fired.remove(if (muted) "unmute" else "mute")
        track(if (muted) "mute" else "unmute")
    }

    private fun learnMoreTapped() {
        val it = item ?: return
        val url = it.ad.clickThrough ?: return
        if (!clicked) {
            clicked = true
            AdClient.fire(it.ad.clickTrackers.map(VastLoader::expand), "vast click")
            it.onClick()
        }
        ClickRouter.open(this, url)
    }

    private fun showInfo() {
        val s = session ?: return
        try {
            player?.pause()
        } catch (e: IllegalStateException) {
            return
        }
        AdInfoDialog.show(this, item?.info, s.placementId) { if (!isLast) next() else closeNow() }
    }

    private fun onBack() {
        if (closeButton.visibility == View.VISIBLE) closeTapped()
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        onBack()
    }

    private fun closeTapped() {
        val s = session ?: return
        if (allDone) return closeNow()
        if (!s.rewarded) {
            track("skip")
            return if (!isLast) next() else closeNow()
        }
        try {
            player?.pause()
        } catch (e: IllegalStateException) {
            return closeNow()
        }
        AlertDialog.Builder(this)
            .setTitle(SdkText.t("reward_close_title"))
            .setMessage(SdkText.t("reward_close_text"))
            .setPositiveButton(SdkText.t("keep_watching")) { _, _ -> play() }
            .setNegativeButton(SdkText.t("close_anyway")) { _, _ -> closeNow() }
            .setOnCancelListener { play() }
            .show()
            .getButton(AlertDialog.BUTTON_POSITIVE)?.requestFocus()
    }

    private fun closeNow() {
        if (closing) return
        closing = true
        if (!allDone) track("skip")
        Net.main.removeCallbacks(progress)
        finish()
    }

    override fun onDestroy() {
        super.onDestroy()
        Net.main.removeCallbacks(progress)
        val s = session ?: return
        session = null
        if (player !== s.firstPlayer) player?.release()
        nextPlayer?.release()
        player = null
        nextPlayer = null
        s.onClose()
    }

    internal companion object {
        private const val TICK_MS = 250L
        private const val STALL_TIMEOUT_MS = 8000L
        private const val MAX_SKIP_DELAY_SEC = 5.0
        private var pending: Session? = null

        fun show(from: Activity, session: Session) {
            pending = session
            from.startActivity(Intent(from, VideoActivity::class.java))
        }
    }
}
