package com.natan.streambynatan.features

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import com.natan.streambynatan.core.Graph
import com.natan.streambynatan.data.AppSettings
import com.natan.streambynatan.data.ProductItem
import com.natan.streambynatan.live.LiveBus
import com.natan.streambynatan.live.LiveEngine
import com.natan.streambynatan.live.LiveEvent
import com.natan.streambynatan.live.Platform
import com.natan.streambynatan.overlay.AlertItem
import com.natan.streambynatan.overlay.Brand
import com.natan.streambynatan.overlay.CardItem
import com.natan.streambynatan.overlay.CelebrationItem
import com.natan.streambynatan.overlay.GreetingCardItem
import com.natan.streambynatan.overlay.ProductCardItem
import com.natan.streambynatan.overlay.StageView
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.CopyOnWriteArrayList

/**
 * PENONTON (Update 2C):
 * bot perintah !… di komentar, bar target, animasi notifikasi, hati terbang, momen perayaan,
 * kartu ucapan & ulang tahun, papan penonton setia, kartu produk & pesanan (!beli).
 */
class Audience(private val context: Context, private val engine: LiveEngine, private val brain: LiveBrain) {
    private val g = Graph
    private val s: AppSettings get() = g.settings.current
    private val stage: StageView get() = engine.stageHost.stage
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    // ------------------------------------------------------------ bot
    private var botReplies = 0
    private var lastBotAt = 0L
    private val botUserLast = ConcurrentHashMap<String, Long>()

    // ------------------------------------------------------------ pesanan
    data class Order(val name: String, val platform: Platform, val code: String, val product: String, val note: String, val time: Long = System.currentTimeMillis())
    val orders = CopyOnWriteArrayList<Order>()
    @Volatile var shownProduct: ProductItem? = null; private set

    fun start() {
        scope.launch { alertLoop() }
        scope.launch { goalLoop() }
    }

    fun stop() { scope.cancel() }

    // ================================================================ bot perintah
    /** Komentar yang diawali "!" diproses sebagai perintah bot. true = komentar sudah dipakai. */
    fun onComment(e: LiveEvent.Comment): Boolean {
        val text = e.text.trim()
        if (!text.startsWith("!") || text.length < 2) return false
        val word = text.substringBefore(' ').lowercase()
        val arg = text.substringAfter(' ', "").trim()
        when (word) {
            "!doa" -> {
                brain.prayers += LiveBrain.Prayer(e.name, arg.ifBlank { "(tanpa keterangan)" })
                LiveBus.feed("🙏 Permohonan doa dari ${e.name}")
                LiveBus.announce("Permohonan doa dari ${e.name}")
                if (s.features.bot) reply(e, "Terima kasih {nama}, permohonan doamu sudah dicatat. Kita doakan bersama.")
                return true
            }
            "!beli", "!pesan", "!order" -> {
                val p = productByCode(arg) ?: shownProduct
                if (p == null) { if (s.features.bot) reply(e, "Maaf {nama}, kode produk belum dikenali. Tulis !beli lalu kodenya."); return true }
                val note = arg.substringAfter(' ', "").trim()
                orders += Order(e.name, e.platform, p.code, p.name, note)
                LiveBus.feed("🛒 Pesanan: ${e.name} → ${p.name}" + if (note.isNotBlank()) " ($note)" else "")
                g.tts.whisper("${e.name} pesan ${p.name}.")
                if (s.features.bot) reply(e, "Pesanan {nama} untuk ${p.name} dicatat. Admin akan menghubungi ya.")
                return true
            }
            "!salam", "!ucapan" -> {
                if (arg.isBlank()) return true
                if (s.features.greetingCards) greetingCard("Salam dari ${e.name}", arg, birthday = false)
                return true
            }
            "!ultah" -> {
                // "!ultah Budi" → kartu ulang tahun untuk Budi dari penonton
                val who = arg.ifBlank { e.name }
                if (s.features.greetingCards) birthdayCard(who, from = e.name)
                return true
            }
        }
        if (!s.features.bot) return false
        when (word) {
            "!perintah", "!help", "!bantuan" -> {
                val list = (listOf("!tanya", "!doa", "!salam") + (if (s.products.isNotEmpty()) listOf("!beli") else emptyList()) + s.botCommands.map { it.trigger })
                    .distinct().joinToString(" ")
                reply(e, "Perintah yang bisa dipakai: $list")
                return true
            }
            "!tanya" -> {
                if (arg.isBlank()) { reply(e, "Tulis !tanya lalu pertanyaanmu, {nama}."); return true }
                brain.questions += LiveBrain.Question(e.platform, e.name, arg)
                LiveBus.stats { it.copy(questions = it.questions + 1) }
                LiveBus.announce("Pertanyaan baru dari ${e.name}. ${brain.questions.size} di antrean")
                reply(e, "Pertanyaanmu masuk antrean nomor ${brain.questions.size}, {nama}.")
                return true
            }
        }
        s.botCommands.firstOrNull { it.trigger.trim().lowercase() == word }?.let { cmd ->
            reply(e, cmd.reply)
            return true
        }
        return false
    }

    /** Membalas penonton: YouTube lewat chat, TikTok dibacakan (kalau dinyalakan). */
    private fun reply(e: LiveEvent.Comment, template: String) {
        val text = TextTools.fill(template, "nama" to e.name)
        val now = System.currentTimeMillis()
        val key = e.platform.name + ":" + e.userId.ifBlank { e.name }
        if (now - (botUserLast[key] ?: 0L) < 20_000) return // satu penonton tidak bisa membanjiri bot
        botUserLast[key] = now
        LiveBus.feed("🤖 Bot → ${e.name}: $text")
        when (e.platform) {
            Platform.YOUTUBE -> {
                if (!s.features.botYouTubeReply || e.channel.isNotBlank()) return
                if (botReplies >= s.botMaxReplies) return
                if (now - lastBotAt < 4000) return
                val chat = g.ytChat.chatId ?: return
                botReplies++; lastBotAt = now
                scope.launch { runCatching { withContext(Dispatchers.IO) { g.ytApi.sendChat(chat, text) } } }
            }
            else -> if (s.features.botTikTokSpeak) brain.publicSay(text)
        }
    }

    // ================================================================ notifikasi & hati
    private data class AlertReq(val icon: String, val title: String, val name: String)
    private val alertQueue = ConcurrentLinkedQueue<AlertReq>()

    fun onEvent(e: LiveEvent) {
        val f = s.features
        when (e) {
            is LiveEvent.Like -> if (f.flyingHearts) stage.hearts.add(maxOf(1, e.count / 5))
            is LiveEvent.Follow -> if (f.alerts) queueAlert("➕", "Follow baru", e.name)
            is LiveEvent.Subscribe -> if (f.alerts) queueAlert("🔔", "Subscriber baru", e.name)
            is LiveEvent.Share -> if (f.alerts) queueAlert("📣", "Membagikan live", e.name)
            is LiveEvent.Member -> if (f.alerts) queueAlert("⭐", "Member baru", e.name)
            is LiveEvent.Gift -> if (f.alerts && e.totalCoins >= 1) queueAlert("🎁", "${e.count}× ${e.giftName}", e.name)
            is LiveEvent.SuperChat -> if (f.alerts) queueAlert("💲", "Super Chat ${e.amountText}", e.name)
            is LiveEvent.Donation -> {
                if (f.greetingCards && isBirthday(e.message)) birthdayCard(birthdayName(e.message) ?: e.name, from = e.name, amount = e.amountText)
            }
            else -> {}
        }
    }

    private fun queueAlert(icon: String, title: String, name: String) {
        if (alertQueue.size < 12) alertQueue.add(AlertReq(icon, title, name))
    }

    private suspend fun alertLoop() {
        while (scope.isActive) {
            val a = alertQueue.poll()
            if (a == null) { delay(300); continue }
            val brand = Brand.current()
            // antrean panjang → tampil lebih singkat
            val dur = if (alertQueue.size > 3) 2500L else 4500L
            stage.show("alert", AlertItem(a.icon, a.title, a.name, listOf(brand.primary, 0xFFFFF3C4.toInt()), dur, brand), dur)
            delay(dur + 200)
        }
    }

    // ================================================================ bar target
    private var goalReachedFor = ""

    private fun goalValue(metric: String): Long {
        val st = LiveBus.stats.value
        return when (metric) {
            "coins" -> st.coins
            "viewers" -> st.viewers.toLong()
            "follows" -> (st.follows + st.subscribes).toLong()
            "comments" -> st.comments.toLong()
            "donations" -> st.donations
            else -> st.likes
        }
    }

    private suspend fun goalLoop() {
        while (scope.isActive) {
            delay(1000)
            val gc = s.goal
            if (!s.features.goalBar || gc.target <= 0) { stage.goal = null; continue }
            val v = goalValue(gc.metric)
            stage.goal = Triple(gc.title, v, gc.target)
            val key = "${gc.metric}:${gc.target}"
            if (v >= gc.target && goalReachedFor != key) {
                goalReachedFor = key
                g.tts.whisper("Target ${gc.title} tercapai.")
                if (s.features.celebration) celebrate("🎉 ${gc.title} tercapai!", "Terima kasih semuanya!")
            }
        }
    }

    // ================================================================ perayaan & kartu
    /** Momen perayaan: konfeti, tulisan besar, bunyi sukses. */
    fun celebrate(title: String = "🎉 Terima kasih semuanya!", subtitle: String = "") {
        val b = Brand.current()
        stage.show("celebration", CelebrationItem(title, subtitle, listOf(b.primary, b.secondary, 0xFFFF3DA8.toInt(), 0xFFFDE047.toInt(), 0xFF22E5FF.toInt())), 7000)
        g.sounds.play("sfx_success", maxOf(0.8f, s.giftSfx.volume), s.customSounds)
        LiveBus.feed("🎉 Momen perayaan")
    }

    fun greetingCard(title: String, body: String, birthday: Boolean) {
        val clean = if (s.features.profanityFilter) TextTools.censor(body, s.profanity).first else body
        stage.show("greeting", GreetingCardItem(if (birthday) "SELAMAT ULANG TAHUN" else "KARTU UCAPAN", title, clean.take(160), birthday, Brand.current()), 9000)
        LiveBus.feed("💌 $title: ${clean.take(60)}")
    }

    fun birthdayCard(who: String, from: String = "", amount: String = "") {
        val body = buildString {
            append("Semoga panjang umur, sehat, dan diberkati selalu.")
            if (from.isNotBlank() && !from.equals(who, true)) append(" Dari $from")
            if (amount.isNotBlank()) append(" · $amount")
        }
        greetingCard("🎂 $who", body, birthday = true)
        g.sounds.play("sfx_success", maxOf(0.7f, s.giftSfx.volume), s.customSounds)
        brain.publicSay("Selamat ulang tahun $who! Semoga panjang umur dan diberkati selalu.")
    }

    private val bdayWords = listOf("ulang tahun", "ultah", "ulangtahun", "hbd", "happy birthday", "birthday", "milad")
    private fun isBirthday(msg: String) = bdayWords.any { msg.lowercase().contains(it) }

    /** "ultah untuk Budi" / "hbd Sinta" → nama yang disebut. */
    private fun birthdayName(msg: String): String? {
        val m = Regex("(?:untuk|buat|utk|hbd|ultah)\\s+([A-Za-z][A-Za-z ]{1,24})", RegexOption.IGNORE_CASE).find(msg) ?: return null
        return m.groupValues[1].trim().split(' ').take(2).joinToString(" ").replaceFirstChar { it.uppercase() }
            .takeIf { it.length > 1 && it.lowercase() !in listOf("yang", "ke", "kak", "ya") }
    }

    /** Papan penonton setia: paling sering datang. */
    fun showLoyalBoard() {
        val top = brain.loyalTop(8)
        if (top.isEmpty()) { g.tts.whisper("Belum ada penonton setia tercatat."); return }
        val lines = top.mapIndexed { i, (n, v) -> "${i + 1}. $n · $v kali hadir" }
        stage.show("full_loyal", CardItem(lines.joinToString("\n"), "Terima kasih sudah setia menemani!", s.faqCard, header = "🏅 Penonton setia"), 12_000)
        g.tts.whisper("Papan penonton setia ditampilkan. Teratas: ${top.first().first}.")
    }

    // ================================================================ produk
    private fun productByCode(arg: String): ProductItem? {
        val code = arg.substringBefore(' ').trim().lowercase()
        if (code.isBlank()) return null
        return s.products.firstOrNull { it.code.lowercase() == code }
    }

    fun productFromSpeech(spoken: String) {
        if (s.products.isEmpty()) { g.tts.whisper("Belum ada produk. Tambahkan di Pengaturan, Penonton & jualan."); return }
        val n = TextTools.normalize(spoken)
        val p = s.products.firstOrNull { it.code.isNotBlank() && n.split(' ').contains(it.code.lowercase()) }
            ?: s.products.maxByOrNull { TextTools.overlap(n, it.name) }?.takeIf { TextTools.overlap(n, it.name) > 0f }
            ?: run { if (n.isBlank()) s.products.first() else null }
        if (p == null) { g.tts.whisper("Produk $spoken tidak ditemukan. Ada: " + s.products.joinToString(", ") { it.name }); return }
        showProduct(p)
    }

    fun showProduct(p: ProductItem) {
        shownProduct = p
        scope.launch {
            val img = withContext(Dispatchers.IO) { loadImage(p.image) }
            stage.show("product", ProductCardItem(p.name, p.price, p.code, p.note, img, Brand.current()), 0)
            g.tts.whisper("Produk ${p.name} ditampilkan.")
            LiveBus.feed("🛍️ Produk: ${p.name} ${p.price}")
        }
    }

    fun hideProduct() { stage.hide("product"); shownProduct = null; g.tts.whisper("Kartu produk ditutup.") }

    fun readOrders() {
        if (orders.isEmpty()) { g.tts.whisper("Belum ada pesanan."); return }
        g.tts.whisper("${orders.size} pesanan. " + orders.takeLast(5).joinToString(". ") { "${it.name}, ${it.product}" })
    }

    private fun loadImage(uri: String): Bitmap? = runCatching {
        if (uri.isBlank()) return null
        val b = context.contentResolver.openInputStream(Uri.parse(uri))?.use { BitmapFactory.decodeStream(it) } ?: return null
        val sc = 500f / maxOf(b.width, b.height)
        if (sc < 1f) Bitmap.createScaledBitmap(b, (b.width * sc).toInt(), (b.height * sc).toInt(), true) else b
    }.getOrNull()
}
