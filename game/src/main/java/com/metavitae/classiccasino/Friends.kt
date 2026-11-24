package com.metavitae.classiccasino

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.view.Gravity
import android.view.View
import android.view.animation.PathInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts

/**
 * The friends card on every table played on several phones: the host shows its QR code (the only way in), everyone
 * sees who sits at the table. A small "Friends" button at the top opens it again.
 */
class Friends(private val a: ComponentActivity, private val root: FrameLayout, private val link: TableLink, private val title: String) {
    private fun dp(v: Float) = Look.dpi(a, v)
    private var card: View? = null
    private var who: TextView? = null
    private val button: TextView = Look.button(a, "👥", Look.Kind.GLASS, 17f) { show() }.apply { setPadding(0, 0, 0, 0) }

    init {
        val m = dp(14f)
        root.addView(button, FrameLayout.LayoutParams(dp(48f), dp(48f), Gravity.TOP or Gravity.END).apply { setMargins(m, m, m + dp(58f), m) })
    }

    fun show() {
        if (card != null) return
        val dim = FrameLayout(a).apply { setBackgroundColor(0x88000000.toInt()); isClickable = true; setOnClickListener { hide() } }
        val c = LinearLayout(a).apply {
            orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL; isClickable = true
            background = Look.glass(a, 24f, Look.PANEL, 0x8CD9B46A.toInt()); setPadding(dp(22f), dp(20f), dp(22f), dp(18f))
        }
        c.addView(Look.text(a, title.uppercase() + " · " + a.say("FRIENDS", "AMIGOS"), 11f, true, Look.MUTED).apply { letterSpacing = 0.18f })
        if (link.host) {
            c.addView(Look.text(a, a.say("Your table", "Tu mesa"), 30f, false, Look.GOLD).apply { typeface = Look.SERIF; setPadding(0, dp(4f), 0, dp(10f)) })
            val qr = TableLink.qrBitmap(link.qrText(), 600)
            c.addView(ImageView(a).apply { setImageBitmap(qr); background = Look.glass(a, 18f, 0xFFF6F1E6.toInt()); setPadding(dp(10f), dp(10f), dp(10f), dp(10f)) },
                LinearLayout.LayoutParams(dp(230f), dp(230f)))
            c.addView(Look.text(a, a.say("On a friend's phone: Classic Casino → Join a table → scan this.\nSame Wi-Fi, no internet. Only phones that scan it can sit.",
                "En el teléfono de tu amigo: Classic Casino → Unirse a una mesa → escanea esto.\nMisma Wi-Fi, sin internet. Solo se sienta quien lo escanea."), 13f, false, Look.MUTED).apply {
                gravity = Gravity.CENTER; setPadding(0, dp(12f), 0, 0) })
        } else {
            c.addView(Look.text(a, a.say("At the table", "En la mesa"), 30f, false, Look.GOLD).apply { typeface = Look.SERIF; setPadding(0, dp(4f), 0, dp(6f)) })
        }
        who = Look.text(a, "", 15f, true).apply { gravity = Gravity.CENTER; setPadding(0, dp(12f), 0, dp(14f)) }
        c.addView(who)
        c.addView(Look.button(a, a.say("Back to the table", "Volver a la mesa"), Look.Kind.GOLD) { hide() }, LinearLayout.LayoutParams(-1, -2))
        dim.addView(c, FrameLayout.LayoutParams(-1, -2, Gravity.CENTER).apply { setMargins(dp(22f), 0, dp(22f), 0) })
        root.addView(dim, FrameLayout.LayoutParams(-1, -1))
        card = dim
        refresh()
        // entrance: from 95% and transparent, strong ease-out (the result card's motion)
        c.alpha = 0f; c.scaleX = .95f; c.scaleY = .95f
        c.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(if (android.animation.ValueAnimator.areAnimatorsEnabled()) 220 else 0).setInterpolator(PathInterpolator(.23f, 1f, .32f, 1f)).start()
    }

    fun hide() { card?.let { root.removeView(it) }; card = null; who = null }

    /** who sits, in plain words */
    fun refresh() {
        val names = link.sync.guestSeats().values.toList()
        val t = who ?: return
        t.text = if (link.host) {
            if (names.isEmpty()) a.say("Nobody has joined yet", "Aún no se une nadie") else a.say("Sitting: ", "Sentados: ") + names.joinToString(", ")
        } else a.say("You are at seat ${link.sync.seat() + 1}", "Estás en el asiento ${link.sync.seat() + 1}")
    }

    companion object {
        /**
         * Wi-Fi Direct (the fastest link between two phones) needs Android's "Nearby devices" on newer phones. If the
         * player says no, the table still works over the room's Wi-Fi. Must be called while the screen is being made.
         */
        fun askNearby(a: ComponentActivity, then: () -> Unit) {
            val perm = if (Build.VERSION.SDK_INT >= 33) Manifest.permission.NEARBY_WIFI_DEVICES else Manifest.permission.ACCESS_FINE_LOCATION
            if (a.checkSelfPermission(perm) == PackageManager.PERMISSION_GRANTED) { then(); return }
            a.registerForActivityResult(ActivityResultContracts.RequestPermission()) { then() }.launch(perm)
        }
    }
}
