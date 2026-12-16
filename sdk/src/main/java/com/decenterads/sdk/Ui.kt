package com.decenterads.sdk

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.app.UiModeManager
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.drawable.StateListDrawable
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast

internal fun Context.dp(value: Number): Int =
    TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, value.toFloat(), resources.displayMetrics).toInt()

internal fun Context.activity(): Activity? {
    var c: Context? = this
    while (c is ContextWrapper) {
        if (c is Activity) return c
        c = c.baseContext
    }
    return null
}

/** Android TV, Google TV and Fire TV. */
internal object Tv {
    @Volatile
    private var cached: Boolean? = null

    fun isTv(context: Context): Boolean = cached ?: detect(context).also { cached = it }

    private fun detect(context: Context): Boolean {
        val ui = context.getSystemService(Context.UI_MODE_SERVICE) as? UiModeManager
        val pm = context.packageManager
        return ui?.currentModeType == Configuration.UI_MODE_TYPE_TELEVISION ||
            pm.hasSystemFeature(PackageManager.FEATURE_LEANBACK) ||
            pm.hasSystemFeature("amazon.hardware.fire_tv")
    }

    /** Many TVs have no browser: a "Learn more" button there would do nothing. */
    fun canOpenLinks(context: Context): Boolean = try {
        Intent(Intent.ACTION_VIEW, Uri.parse("https://example.com")).resolveActivity(context.packageManager) != null
    } catch (e: Exception) {
        false
    }
}

/** Background that shows a thick white outline while the view has the D-pad focus. */
internal fun focusable(context: Context, normal: GradientDrawable, focused: GradientDrawable): StateListDrawable =
    StateListDrawable().apply {
        addState(intArrayOf(android.R.attr.state_focused), focused)
        addState(intArrayOf(), normal)
    }

/** Opens a click-through outside the app: the browser, or Google Play for store links. */
internal object ClickRouter {
    private val schemes = setOf("http", "https", "market")

    fun open(context: Context, url: String): Boolean {
        val uri = Uri.parse(url)
        if (uri.scheme?.lowercase() !in schemes) {
            DecenterAds.log("blocked click to $url")
            return false
        }
        return try {
            val intent = Intent(Intent.ACTION_VIEW, uri)
            if (context !is Activity) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
            true
        } catch (e: Exception) {
            DecenterAds.log("cannot open $url: ${e.message}")
            false
        }
    }
}

/** Small "Ad" label for full-screen ads: they must clearly say they are ads. */
internal fun adLabel(context: Context): TextView = TextView(context).apply {
    text = SdkText.t("ad")
    setTextColor(Color.WHITE)
    textSize = 12f
    typeface = Typeface.DEFAULT_BOLD
    setPadding(context.dp(6), context.dp(2), context.dp(6), context.dp(2))
    background = GradientDrawable().apply {
        cornerRadius = context.dp(6).toFloat()
        setColor(Color.argb(140, 0, 0, 0))
    }
}

/** The "i" every ad carries. */
internal class AdInfoButton(context: Context) : FrameLayout(context) {
    init {
        val mark = TextView(context).apply {
            text = "i"
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            textSize = 11f
            typeface = Typeface.DEFAULT_BOLD
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.argb(115, 0, 0, 0))
                setStroke(context.dp(1), Color.argb(180, 255, 255, 255))
            }
        }
        addView(mark, LayoutParams(context.dp(18), context.dp(18), Gravity.TOP or Gravity.END).apply {
            topMargin = context.dp(3)
            rightMargin = context.dp(3)
        })
        contentDescription = SdkText.t("why_title")
        isClickable = true
        isFocusable = true
        foreground = focusable(context, GradientDrawable(), GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setStroke(context.dp(2), Color.WHITE)
        })
    }

    /** Adds itself to the top-right corner of [container]. */
    fun pin(container: FrameLayout) {
        (parent as? FrameLayout)?.removeView(this)
        container.addView(this, FrameLayout.LayoutParams(context.dp(40), context.dp(40), Gravity.TOP or Gravity.END))
    }
}

/** "Why this ad?" with the targeting data and the report action (Google Play and Apple require both). */
internal object AdInfoDialog {
    fun show(activity: Activity?, info: AdInfo?, placementId: String, onReported: (() -> Unit)? = null) {
        if (activity == null || info == null || activity.isFinishing) return
        val c = activity
        val list = LinearLayout(c).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(c.dp(20), c.dp(8), c.dp(20), c.dp(8))
        }
        fun note(text: String) = list.addView(TextView(c).apply {
            this.text = text
            textSize = 13f
            alpha = 0.7f
            setPadding(0, c.dp(8), 0, c.dp(8))
        })
        fun row(label: String, value: String) = list.addView(LinearLayout(c).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, c.dp(6), 0, c.dp(6))
            addView(TextView(c).apply { text = label; textSize = 14f }, LinearLayout.LayoutParams(0, -2, 1f))
            addView(TextView(c).apply { text = value; textSize = 14f; alpha = 0.7f; gravity = Gravity.END },
                LinearLayout.LayoutParams(0, -2, 1f))
        })
        note(SdkText.t("why_intro"))
        row(SdkText.t("advertiser"), info.advertiser.ifEmpty { "—" })
        if (info.test) row(SdkText.t("test_ad"), SdkText.t("yes"))
        list.addView(TextView(c).apply {
            text = SdkText.t("data")
            typeface = Typeface.DEFAULT_BOLD
            setPadding(0, c.dp(14), 0, c.dp(4))
        })
        info.targeting.forEach { (id, value) -> row(SdkText.t("t.$id"), SdkText.value(value)) }
        val personal = info.targeting.firstOrNull { it.first == "advertising_id" }?.second == "yes"
        note(SdkText.t(if (personal) "personal_on" else "personal_off"))

        val dialog = AlertDialog.Builder(c)
            .setTitle(SdkText.t("why_title"))
            .setView(ScrollView(c).apply { addView(list) })
            .setPositiveButton(SdkText.t("done"), null)
            .setNegativeButton(SdkText.t("report"), null)
            .create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_NEGATIVE).apply {
                setTextColor(Color.rgb(220, 38, 38))
                setOnClickListener { askReason(c, info, placementId) { dialog.dismiss(); onReported?.invoke() } }
            }
        }
        dialog.show()
    }

    private fun askReason(c: Activity, info: AdInfo, placementId: String, done: () -> Unit) {
        val reasons = ReportReason.values()
        AlertDialog.Builder(c)
            .setTitle(SdkText.t("report_title"))
            .setItems(reasons.map { SdkText.t("r.${it.code}") }.toTypedArray()) { _, which ->
                AdClient.report(info, placementId, reasons[which]) { ok ->
                    Toast.makeText(c, SdkText.t(if (ok) "report_thanks" else "report_failed"), Toast.LENGTH_LONG).show()
                    if (ok) done()
                }
            }
            .setNegativeButton(SdkText.t("cancel"), null)
            .show()
    }
}

/** A round dark button for full-screen ads (close, mute). */
internal fun roundButton(context: Context, label: String): TextView = TextView(context).apply {
    text = label
    gravity = Gravity.CENTER
    setTextColor(Color.WHITE)
    textSize = 16f
    typeface = Typeface.DEFAULT_BOLD
    background = focusable(context,
        GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(Color.argb(153, 0, 0, 0))
            setStroke(context.dp(1), Color.argb(128, 255, 255, 255))
        },
        GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(Color.argb(200, 0, 0, 0))
            setStroke(context.dp(3), Color.WHITE)
        })
    isClickable = true
    isFocusable = true
    importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_YES
}
