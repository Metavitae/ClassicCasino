package com.metavitae.classiccasino

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import com.kithe.link.KitheLink
import com.kithe.link.LinkKind
import com.kithe.link.Role
import com.kithe.link.Seal
import com.metavitae.classiccasino.engine.Sync

/**
 * One table played on several phones (founder, Nov 23), on Kithe Link (copied from Link Lab, Wi-Fi + Wi-Fi Direct).
 *
 * The safety the founder was promised, and where each one lives:
 *  - only game moves travel: Sync's few message kinds, each checked, everything else dropped (engine/Sync.java)
 *  - nobody joins by accident: the host's QR code carries the table's room AND its key; nothing else lets a phone in
 *  - moves are sealed with that key (Kithe Link's Seal, AES-GCM): other phones can neither read nor forge them
 *  - same Wi-Fi only, no internet; the link stops when the table's screen closes ([close])
 *
 * Everything here runs on the screen's thread: the link's messages are handed over to it.
 */
class TableLink private constructor(
    ctx: Context, val host: Boolean, val game: String, val room: Int, private val key: ByteArray,
    name: String, private val makeSync: (Sync.Out) -> Sync,
) {
    private val ui = Handler(Looper.getMainLooper())
    @Volatile private var hostPeer = 0L
    var onChange: (() -> Unit)? = null
    var onNote: ((String) -> Unit)? = null
    private var closed = false

    private val link: KitheLink = KitheLink(ctx, if (host) Role.HOST else Role.GUEST, Sync.clean(name, 14).ifEmpty { "Player" },
        setOf(LinkKind.VENUE_WIFI, LinkKind.WIFI_DIRECT), LinkKind.DEFAULT_ORDER,
        object : KitheLink.Listener {
            override fun onMessage(from: Long, via: LinkKind, payload: ByteArray) {
                ui.post {
                    if (closed) return@post
                    if (!host && hostPeer == 0L && payload.isNotEmpty() && (payload[0] == 'W'.code.toByte() || payload[0] == 'E'.code.toByte())) hostPeer = from
                    if (!host && hostPeer != 0L && from != hostPeer) return@post   // a guest only listens to its host
                    val before = sync.log().size; val seat = sync.seat(); val wait = sync.waiting()
                    sync.onMessage(from, payload, SystemClock.elapsedRealtime())
                    if (sync.log().size != before || sync.seat() != seat || sync.waiting() != wait || sync.refused()) onChange?.invoke()
                }
            }
            override fun onPeerVia(peer: Long, name: String, old: LinkKind?, new: LinkKind?) {
                ui.post { if (!closed) onNote?.invoke("$name: ${old?.title ?: "-"} -> ${new?.title ?: "lost"}") }
            }
            override fun onEvent(kind: LinkKind?, text: String) { ui.post { if (!closed) onNote?.invoke("${kind?.code ?: "-"} $text") } }
        }, joinRoom = room, seal = Seal(key))

    val sync: Sync = makeSync(Sync.Out { to, msg ->
        try { if (to == 0L) link.send(msg, if (hostPeer != 0L) hostPeer else null) else link.send(msg, to) } catch (_: Exception) {}
    })

    private val tick = object : Runnable { override fun run() {
        if (closed) return
        sync.tick(SystemClock.elapsedRealtime())
        ui.postDelayed(this, 300)
    } }

    fun start() { link.start(); ui.postDelayed(tick, 300) }
    fun close() { if (closed) return; closed = true; ui.removeCallbacks(tick); try { link.stop() } catch (_: Exception) {} }

    /** what the host's QR code says: the game, the room and the key (the key never travels any other way) */
    fun qrText() = "$PREFIX$game:${Integer.toHexString(room)}:${hex(key)}"
    fun linkWarnings() = link.warnings()
    fun peers() = link.peers()

    companion object {
        const val PREFIX = "kithe-cc:1:"
        val GAMES = setOf("blackjack", "holdem", "roulette", "chess", "backgammon", "domino")

        fun host(ctx: Context, game: String, name: String, makeSync: (Sync.Out) -> Sync): TableLink {
            var room = 0; while (room == 0) room = java.security.SecureRandom().nextInt() or 1
            return TableLink(ctx, true, game, room, Seal.newKey(), name, makeSync)
        }

        /** a friend's phone, from the QR code it scanned; null if the code is not a Classic Casino table */
        fun guest(ctx: Context, qr: String, name: String, makeSync: (Sync.Out) -> Sync): TableLink? {
            val j = read(qr) ?: return null
            return TableLink(ctx, false, j.game, j.room, j.key, name, makeSync)
        }

        class Join(val game: String, val room: Int, val key: ByteArray)
        /** reads a scanned code: exactly our form, a known game, a 16-byte key; anything else is not a table */
        fun read(qr: String?): Join? {
            if (qr == null || qr.length > 120 || !qr.startsWith(PREFIX)) return null
            val p = qr.removePrefix(PREFIX).split(':')
            if (p.size != 3 || p[0] !in GAMES || !p[2].matches(Regex("[0-9a-f]{32}"))) return null
            val room = p[1].toLongOrNull(16)?.toInt() ?: return null
            if (room == 0) return null
            return Join(p[0], room, ByteArray(16) { p[2].substring(it * 2, it * 2 + 2).toInt(16).toByte() })
        }
        private fun hex(b: ByteArray) = b.joinToString("") { "%02x".format(it) }

        fun qrBitmap(text: String, size: Int): android.graphics.Bitmap? = try {
            val m = com.google.zxing.qrcode.QRCodeWriter().encode(text, com.google.zxing.BarcodeFormat.QR_CODE, size, size,
                mapOf(com.google.zxing.EncodeHintType.MARGIN to 1))
            val px = IntArray(size * size) { i -> if (m[i % size, i / size]) 0xFF0B0E17.toInt() else 0xFFF6F1E6.toInt() }
            android.graphics.Bitmap.createBitmap(px, size, size, android.graphics.Bitmap.Config.ARGB_8888)
        } catch (_: Exception) { null }
    }
}
