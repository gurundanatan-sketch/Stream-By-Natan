package com.natan.streambynatan.data

/** Nilai bawaan yang bisa diubah pengguna. */
object Defaults {

    /** Singkatan yang dipanjangkan sebelum dibacakan TTS (bisa ditambah sendiri). */
    val abbreviations: Map<String, String> = linkedMapOf(
        "gmn" to "gimana", "gmna" to "gimana", "gimna" to "gimana", "bgmn" to "bagaimana",
        "knp" to "kenapa", "knpa" to "kenapa", "ngpn" to "ngapain", "ngp" to "ngapain",
        "kpn" to "kapan", "dmn" to "di mana", "dmna" to "di mana", "kmn" to "ke mana",
        "brp" to "berapa", "brpa" to "berapa", "sp" to "siapa", "sapa" to "siapa",
        "ap" to "apa", "apaan" to "apa", "tny" to "tanya", "nny" to "nanya",
        "emg" to "emang", "emng" to "emang", "bs" to "bisa", "gk" to "nggak", "ga" to "nggak",
        "gak" to "nggak", "ngga" to "nggak", "tdk" to "tidak", "blh" to "boleh", "yg" to "yang",
        "dgn" to "dengan", "utk" to "untuk", "krn" to "karena", "sm" to "sama", "jg" to "juga",
        "udh" to "udah", "sdh" to "sudah", "blm" to "belum", "lg" to "lagi", "aja" to "saja",
        "bgt" to "banget", "kak" to "kakak", "bang" to "abang", "trs" to "terus", "tp" to "tapi",
        "klo" to "kalau", "kl" to "kalau", "kalo" to "kalau", "dr" to "dari", "dpt" to "dapat",
        "org" to "orang", "sy" to "saya", "aq" to "aku", "gw" to "gue", "lu" to "lo", "pls" to "tolong",
        "mksh" to "makasih", "makasi" to "makasih", "trims" to "terima kasih", "thx" to "thanks",
        "wkwk" to "haha", "wkwkwk" to "haha", "btw" to "ngomong-ngomong", "otw" to "lagi jalan",
        "slmt" to "selamat", "tq" to "terima kasih", "ttg" to "tentang", "msh" to "masih",
        "bkn" to "bukan", "spt" to "seperti", "kyk" to "kayak", "kyak" to "kayak", "sblm" to "sebelum",
        "stlh" to "setelah", "skrg" to "sekarang", "skrang" to "sekarang", "bsk" to "besok",
        "kmrn" to "kemarin", "hr" to "hari", "mlm" to "malam", "pgi" to "pagi", "sore" to "sore",
        "tuhan" to "Tuhan", "yesus" to "Yesus", "gbu" to "Tuhan memberkati", "amin" to "amin",
    )

    /** Kata tanya baku dan tidak baku, plus pemicu "mau tanya". */
    val questionWords: List<String> = listOf(
        "apa", "apakah", "siapa", "siapakah", "kapan", "kapankah", "di mana", "dimana", "ke mana", "kemana",
        "dari mana", "darimana", "mengapa", "kenapa", "bagaimana", "gimana", "berapa", "berapakah", "yang mana",
        "manakah", "bolehkah", "bisakah", "apa iya", "masa sih", "emang", "emangnya", "ngapain", "kok",
        "tanya", "nanya", "mau tanya", "boleh tanya", "izin tanya", "pertanyaan", "bisa gak", "bisa nggak",
        "boleh gak", "boleh nggak", "gak sih", "kan ya", "ya kak", "gmn", "knp", "kpn", "dmn", "brp", "sp",
        "ap", "tny", "emg", "ngpn", "bs gk", "blh gk", "bs ga", "blh ga", "gmna", "knpa", "brpa",
    )

    val profanity: List<String> = listOf(
        "anjing", "anjir", "anjay", "bangsat", "babi", "bajingan", "kontol", "memek", "ngentot", "jancok",
        "jancuk", "goblok", "tolol", "bego", "kampret", "asu", "tai", "taik", "brengsek", "keparat",
        "sialan", "monyet", "pantek", "pukimak", "fuck", "shit", "bitch",
    )

    val announcements: List<Announcement> = listOf(
        Announcement("Jangan lupa follow dan subscribe ya!", 15, "both", true),
    )

    val faq: List<FaqItem> = listOf(
        FaqItem(listOf("kapan live", "jadwal live", "live lagi"), "Live rutin setiap hari Minggu malam, ditunggu ya!"),
    )

    val faqCommands: List<String> = listOf(
        "tampilkan jawaban", "munculkan jawaban", "tunjukkan jawabannya", "kasih lihat jawaban",
    )

    /** Aksi -> kalimat pemicu perintah suara (semua bisa diubah). */
    val voiceCommands: Map<String, List<String>> = linkedMapOf(
        "next_question" to listOf("pertanyaan berikutnya", "lanjut pertanyaan"),
        "repeat_question" to listOf("ulangi pertanyaan", "ulangi"),
        "hold_question" to listOf("tahan pertanyaan", "tahan"),
        "skip_question" to listOf("lewati pertanyaan", "lewati"),
        "finish_question" to listOf("selesai menjawab", "sudah dijawab"),
        "go_live" to listOf("mulai live sekarang", "mulai siaran sekarang"),
        "end_live" to listOf("akhiri live sekarang", "akhiri siaran sekarang"),
        "missed_summary" to listOf("ringkasan komentar", "komentar yang terlewat"),
        "top_supporters" to listOf("siapa pendukung teratas", "pendukung teratas"),
        "read_prayers" to listOf("bacakan doa", "daftar doa"),
        "show_qr" to listOf("tampilkan kode qr", "munculkan kode qr"),
        "hide_qr" to listOf("sembunyikan kode qr", "tutup kode qr"),
        "show_offering" to listOf("tampilkan persembahan", "info persembahan"),
        "hide_offering" to listOf("sembunyikan persembahan"),
        "show_answer" to listOf("tampilkan jawaban"),
        "hide_overlay" to listOf("tutup tampilan", "kembali normal"),
        "next_point" to listOf("poin berikutnya", "lanjut poin"),
        "camera_front" to listOf("kamera depan"),
        "camera_back" to listOf("kamera belakang"),
        "switch_camera" to listOf("pindah ke"),
        "mic_off" to listOf("matikan mikrofon"),
        "mic_on" to listOf("nyalakan mikrofon"),
        "poll_result" to listOf("hasil polling", "umumkan hasil polling"),
        "live_time" to listOf("sudah berapa lama", "durasi live"),
        "music_toggle" to listOf("putar musik", "hentikan musik"),
        "pause_screen" to listOf("jeda layar", "tutup layar sebentar"),
        "resume_screen" to listOf("buka layar", "lanjutkan layar"),
        "giveaway_draw" to listOf("undi pemenang", "pilih pemenang"),
        "quiz_next" to listOf("kuis berikutnya", "pertanyaan kuis"),
        "next_song" to listOf("lagu berikutnya", "permintaan lagu"),
        "rundown_next" to listOf("acara berikutnya", "lanjut acara"),
        "live_status" to listOf("status live", "laporan live", "kondisi live"),
        "show_last_comment" to listOf("tampilkan komentar terakhir", "tampilkan komentar"),
        "show_comment_from" to listOf("tampilkan komentar dari"),
        "hide_comment" to listOf("tutup komentar"),
        "skip_countdown" to listOf("lewati hitung mundur", "tutup segera dimulai"),
        "readiness" to listOf("cek kesiapan", "periksa kesiapan"),
        "director_on" to listOf("sutradara otomatis", "nyalakan sutradara"),
        "director_off" to listOf("matikan sutradara"),
        "director_accept" to listOf("ya pindah", "setuju pindah"),
        "director_reject" to listOf("jangan pindah", "abaikan saran"),
        "pip_on" to listOf("tampilkan kamera kecil", "gambar dalam gambar"),
        "pip_off" to listOf("tutup kamera kecil"),
        "face_on" to listOf("ikuti wajahku", "ikuti wajah"),
        "face_off" to listOf("berhenti ikuti wajah"),
        "voice_change" to listOf("ubah suara jadi", "ganti suara jadi"),
        "studio_voice" to listOf("pakai suara"),
        "monitor_on" to listOf("dengar suara siaran"),
        "monitor_off" to listOf("berhenti dengar suara siaran"),
        "guest_onstage" to listOf("naikkan tamu", "tamu naik panggung"),
        // ---------------- Update 2B
        "scene" to listOf("adegan", "pakai adegan", "ganti adegan"),
        "scene_save" to listOf("simpan adegan"),
        "sponsor_break" to listOf("jeda sponsor"),
        "video_play" to listOf("putar video"),
        "video_stop" to listOf("hentikan video", "stop video"),
        "pres_next" to listOf("halaman berikutnya", "halaman selanjutnya", "slide berikutnya"),
        "pres_prev" to listOf("halaman sebelumnya", "slide sebelumnya"),
        "pres_goto" to listOf("ke halaman", "buka halaman"),
        "pres_first" to listOf("halaman pertama"),
        "pres_last" to listOf("halaman terakhir"),
        "pres_down" to listOf("geser ke bawah"),
        "pres_up" to listOf("geser ke atas"),
        "pres_where" to listOf("halaman berapa", "posisi halaman"),
        "pres_close" to listOf("tutup presentasi"),
        "thumbnail_now" to listOf("buat thumbnail", "ganti thumbnail"),
        // ---------------- Update 2C
        "celebrate" to listOf("ayo rayakan", "momen perayaan"),
        "loyal_board" to listOf("papan penonton setia"),
        "birthday" to listOf("ucapkan ulang tahun", "selamat ulang tahun"),
        "show_product" to listOf("tampilkan produk"),
        "hide_product" to listOf("tutup produk", "sembunyikan produk"),
        "read_orders" to listOf("bacakan pesanan", "daftar pesanan"),
        "new_viewer_summary" to listOf("sambut penonton baru", "ringkasan penonton baru"),
        "mood_report" to listOf("suasana live", "laporan suasana"),
        "highlight" to listOf("tandai momen", "tandai sorotan"),
        "chapter" to listOf("bab baru"),
        "poll_results" to listOf("hasil polling", "hasil voting"),
        "resume_live" to listOf("lanjutkan live", "lanjut live"),
        // ---------------- pembaca PDF (dibacakan ke headset)
        "pdf_read" to listOf("bacakan halaman", "baca halaman ini", "bacakan pdf"),
        "pdf_repeat" to listOf("ulangi kalimat", "ulang kalimat", "baca ulang"),
        "pdf_back" to listOf("kalimat sebelumnya", "mundur satu kalimat"),
        "pdf_back2" to listOf("mundur dua kalimat"),
        "pdf_back3" to listOf("mundur tiga kalimat"),
        "pdf_back5" to listOf("mundur lima kalimat"),
        "pdf_next" to listOf("kalimat berikutnya", "lewati kalimat"),
        "pdf_paragraph" to listOf("ulangi paragraf", "ulang paragraf"),
        "pdf_from" to listOf("ulangi dari", "ulang dari", "baca dari"),
        "pdf_top" to listOf("ulangi dari awal", "baca dari awal", "ulangi dari awal halaman"),
        "pdf_pause" to listOf("jeda baca", "jeda bacaan"),
        "pdf_resume" to listOf("lanjut baca", "lanjutkan baca", "lanjutkan bacaan"),
        "pdf_stop" to listOf("berhenti baca", "berhenti membaca", "stop baca"),
        "pdf_slower" to listOf("baca lebih pelan"),
        "pdf_faster" to listOf("baca lebih cepat"),
        "pdf_where" to listOf("kalimat berapa"),
        // ---------------- review komentar (beda dengan komentar biasa saat live)
        "review_show" to listOf("tampilkan review komentar", "review komentar", "buka review komentar"),
        "review_next" to listOf("review komentar berikutnya", "tampilkan review komentar berikutnya", "review berikutnya"),
        "review_prev" to listOf("review komentar sebelumnya", "review sebelumnya"),
        "review_close" to listOf("tutup review komentar", "selesai review komentar", "tutup review"),
        "review_repeat" to listOf("bacakan lagi review", "ulangi review komentar"),
        // ---------------- pembaca layar & berbagi layar
        "screen_read" to listOf("baca layar", "bacakan layar"),
        "screen_read_top" to listOf("baca bagian atas", "baca layar bagian atas"),
        "screen_read_bottom" to listOf("baca bagian bawah", "baca layar bagian bawah"),
        "screen_read_more" to listOf("lanjut baca layar", "baca lanjutan layar", "baca layar berikutnya"),
        "screen_read_from" to listOf("baca layar dari"),
        "screen_start" to listOf("mulai berbagi layar", "bagikan layar sekarang", "buka berbagi layar"),
        "yt_webchat" to listOf("buka chat youtube", "buka komentar youtube", "lihat chat youtube"),
        "share_link" to listOf("bagikan link live", "kirim link live"),
        "stop_platforms" to listOf("hentikan siaran sosial media", "matikan siaran sosial media", "hentikan siaran ke semua platform", "putuskan siaran sosial media"),
        "screen_stop" to listOf("hentikan berbagi layar", "tutup berbagi layar", "berhenti berbagi layar", "stop berbagi layar"),
        // ---------------- saran B-roll dari ucapan
        "broll_accept" to listOf("pasang saran", "terima saran", "pakai saran"),
        "broll_skip" to listOf("lewati saran", "buang saran", "tolak saran"),
        "broll_on" to listOf("nyalakan saran b roll", "saran b roll nyala", "nyalakan saran otomatis", "nyalakan saran biroll"),
        "broll_off" to listOf("matikan saran b roll", "saran b roll mati", "matikan saran otomatis", "matikan saran biroll"),
        "broll_hide" to listOf("tutup b roll", "tutup gambar b roll", "tutup gambar saran", "tutup biroll"),
    )

    /** Saringan komentar: kata judi online & promosi (bisa diubah di Pengaturan). */
    val blockedWords: List<String> = listOf(
        "slot", "gacor", "maxwin", "judi", "togel", "toto", "casino", "kasino", "zeus", "scatter", "deposit", "depo",
        "wd cepat", "rtp", "bonus new member", "situs", "link alternatif", "pragmatic", "olympus", "jp paus",
        "pinjol", "pinjaman cepat", "investasi pasti", "cuan pasti", "follow balik", "f4f", "sub4sub",
    )

    /** Platform tambahan. Stream key masing-masing disimpan terenkripsi dengan nama "key_<id>". */
    val extraPlatforms: List<PlatformTarget> = listOf(
        PlatformTarget("facebook", "Facebook", "rtmps://live-api-s.facebook.com:443/rtmp/"),
        PlatformTarget("instagram", "Instagram", "rtmps://edgetee-upload.instagram.com:443/rtmp/"),
        PlatformTarget("custom1", "Server lain 1", ""),
        PlatformTarget("custom2", "Server lain 2", ""),
    )

    /** Penanda (getar / suara / ucapan) per kejadian. */
    val cues: Map<String, CueConfig> = linkedMapOf(
        "gift_big" to CueConfig(true, "double", "sfx_success", false),
        "guest_waiting" to CueConfig(true, "short", "sfx_notif", true),
        "guest_message" to CueConfig(true, "short", "", true),
        "connection_lost" to CueConfig(true, "long", "", true),
        "question_new" to CueConfig(false, "short", "", false),
        "follow" to CueConfig(false, "short", "", false),
        "battery_low" to CueConfig(true, "triple", "", true),
        "moderator" to CueConfig(true, "short", "", true),
    )

    val cueLabels: Map<String, String> = linkedMapOf(
        "gift_big" to "Hadiah besar", "guest_waiting" to "Tamu masuk ruang tunggu", "guest_message" to "Pesan dari tamu",
        "connection_lost" to "Koneksi putus", "question_new" to "Pertanyaan baru", "follow" to "Follow baru",
        "battery_low" to "Baterai / suhu HP", "moderator" to "Tindakan moderator",
    )

    private val allOn = FeatureToggles()

    val profiles: List<LiveProfile> = listOf(
        LiveProfile("santai", "Ngobrol santai", allOn.copy(notesWhisper = false, verseFromScript = false, lyrics = false)),
        LiveProfile("presentasi", "Presentasi", allOn.copy(readComments = false, newViewerGreeting = false, subtitles = true)),
        LiveProfile(
            "khotbah", "Catatan live",
            allOn.copy(notesWhisper = true, verseFromScript = true, prayerList = true, offering = true,
                subtitles = true, readComments = false, newViewerGreeting = false, intro = true, outro = true),
        ),
        LiveProfile("pujian", "Live music", allOn.copy(lyrics = true, readComments = false, music = false)),
    )
}
