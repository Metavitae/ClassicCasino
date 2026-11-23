package com.metavitae.classiccasino

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.SoundPool
import android.os.Handler
import android.os.Looper

/**
 * Table sounds: real recordings (Kenney Casino Audio, CC0) for cards and chips, and a short run on a real harp
 * (VSCO-2-CE, CC0) when you win. Sound off on Home, or the phone on silent/vibrate = no sound.
 */
object Sfx {
    const val DEAL = 0; const val FLIP = 1; const val SHUFFLE = 2; const val FOLD = 3
    const val CHIP = 4; const val COLLECT = 5; const val CHECK = 6
    const val LAUNCH = 0; const val BOUNCE = 1; const val LAND = 2

    private var pool: SoundPool? = null
    private var app: Context? = null
    private val ids = HashMap<String, Int>()
    private val main = Handler(Looper.getMainLooper())
    private var lastDeal = -1

    fun init(c: Context) {
        if (pool != null) return
        val ctx = c.applicationContext; app = ctx
        val p = SoundPool.Builder().setMaxStreams(10).setAudioAttributes(
            AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_GAME).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()).build()
        pool = p
        for (n in listOf("sfx_card_slide_1", "sfx_card_slide_2", "sfx_card_slide_3", "sfx_card_slide_4", "sfx_card_place_1", "sfx_card_place_2",
            "sfx_card_shuffle", "sfx_card_shove_1", "sfx_chip_lay_1", "sfx_chip_lay_2", "sfx_chip_lay_3", "sfx_chips_stack_1", "sfx_chips_collide_1",
            "sfx_card_fan_1", "m_harp_g3", "m_harp_g4", "m_harp_g5", "clink_c7")) {
            val res = ctx.resources.getIdentifier(n, "raw", ctx.packageName)
            if (res != 0) ids[n] = p.load(ctx, res, 1)
        }
    }

    private fun on(): Boolean {
        val c = app ?: return false
        if (!Prefs.sound(c)) return false
        return c.getSystemService(AudioManager::class.java).ringerMode == AudioManager.RINGER_MODE_NORMAL
    }

    private fun play(name: String, vol: Float = 0.8f, rate: Float = 1f) {
        val id = ids[name] ?: return
        pool?.play(id, vol, vol, 1, 0, rate.coerceIn(0.5f, 2f))
    }

    fun card(kind: Int) {
        if (!on()) return
        when (kind) {
            DEAL -> { var k: Int; do { k = (1..4).random() } while (k == lastDeal); lastDeal = k; play("sfx_card_slide_$k", 0.7f, 0.95f + Math.random().toFloat() * 0.1f) }
            FLIP -> play("sfx_card_place_${(1..2).random()}", 0.75f)
            SHUFFLE -> play("sfx_card_shuffle", 0.6f)
            FOLD -> play("sfx_card_shove_1", 0.6f)
            CHIP -> play("sfx_chip_lay_${(1..3).random()}", 0.75f, 0.96f + Math.random().toFloat() * 0.08f)
            COLLECT -> play("sfx_chips_stack_1", 0.8f)
            CHECK -> play("sfx_chips_collide_1", 0.35f, 1.2f)
        }
    }

    /**
     * The roulette ball. No real roulette recording yet: stand-ins from the same CC0 table pack (a card fan for the
     * throw, small chip clicks played high and quiet for the hops and the drop).
     */
    fun ball(kind: Int) {
        if (!on()) return
        when (kind) {
            LAUNCH -> play("sfx_card_fan_1", 0.45f, 1.25f)
            BOUNCE -> play("sfx_chips_collide_1", 0.3f, 1.8f + Math.random().toFloat() * 0.15f)
            LAND -> play("sfx_chips_collide_1", 0.45f, 1.45f)
        }
    }

    /** A win: chips come in, then a harp runs up G-B-D-G (a big win adds a high glockenspiel). */
    fun win(big: Boolean) {
        if (!on()) return
        play("sfx_chips_stack_1", 0.8f)
        // G3 G4 G5 recordings, bent to the notes: G, B, D, G, (B)
        val run = listOf("m_harp_g4" to 1f, "m_harp_g4" to 1.2599f, "m_harp_g4" to 1.4983f, "m_harp_g5" to 1f) + if (big) listOf("m_harp_g5" to 1.2599f) else emptyList()
        run.forEachIndexed { i, (n, r) -> main.postDelayed({ play(n, 0.55f, r) }, 120L + i * 85L) }
        if (big) main.postDelayed({ play("clink_c7", 0.4f, 0.7492f) }, 120L + run.size * 85L)
    }
}
