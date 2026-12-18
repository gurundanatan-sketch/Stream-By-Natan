package com.natan.streambynatan.ui

/**
 * Isi panduan di "Tentang aplikasi". Setiap panduan dipecah per langkah dengan judul,
 * supaya pembaca layar bisa melompat antar-langkah, dan dibuka satu per satu dari daftar menu.
 * Tulisan dibuat selengkap mungkin: tombol mana yang ditekan, di mana letaknya, dan apa yang terjadi sesudahnya.
 */
data class Guide(val id: String, val title: String, val group: String, val steps: List<Pair<String, String>>)

object Guides {
    const val APP_NAME = "Natara Studio Live"

    /** Enam bagian tutorial yang muncul saat aplikasi pertama kali dibuka (juga ada di Tentang aplikasi). */
    val tutorial: List<Guide> = listOf(
        Guide("welcome", "Selamat datang", "Tutorial awal", listOf(
            "Apa itu Natara Studio Live" to "Natara Studio Live adalah aplikasi untuk siaran langsung (live) dari HP ke YouTube, TikTok, Facebook, Instagram, dan server RTMP lain, bisa satu platform atau beberapa sekaligus. Fiturnya dibuat selengkap live dari laptop, tapi cukup memakai HP.",
            "Bagian-bagian aplikasi" to "Di bagian bawah layar ada empat menu utama:\n1. Live: tempat menyiapkan dan memulai siaran.\n2. Rekaman: hasil rekaman setiap live dan potongan videonya.\n3. Progres: perkembangan dari live ke live, misalnya hari dan jam terbaik.\n4. Pengaturan: semua pengaturan lengkap.\nDi kanan atas halaman Live ada ikon Akun (lingkaran orang) untuk profil, panduan, bahasa, tampilan, dan akun.",
            "Yang bisa kamu lakukan" to "Live memakai kamera HP, berbagi layar, suara saja, atau webcam USB. Komentar bisa dibacakan, tamu bisa ikut tampil, ada filter, overlay, efek suara, musik latar, kuis, giveaway, polling, dan rekaman yang dipotong otomatis.",
            "Gratis" to "Semua fitur gratis selama masa promosi. Tamu yang ikut tampil selalu gratis dan tidak perlu membuat akun.",
            "Membuka tutorial lagi" to "Tutorial ini bisa dibuka kapan saja: tekan ikon Akun di kanan atas halaman Live, lalu Tentang aplikasi. Semua panduan fitur juga ada di sana.",
        )),
        Guide("stream_keys", "Cara mendapatkan stream key", "Tutorial awal", listOf(
            "Apa itu stream key" to "Stream key adalah kode rahasia dari platform (YouTube, TikTok, dan lainnya) supaya siaran dari aplikasi ini masuk ke akunmu. Jangan bagikan stream key ke siapa pun, karena orang yang memegangnya bisa siaran atas namamu.",
            "YouTube: cara paling mudah" to "Kamu tidak perlu menyalin stream key YouTube kalau akun YouTube dihubungkan:\n1. Buka tab Pengaturan, lalu Stream key & server.\n2. Di bagian YouTube, tekan Hubungkan YouTube (login Google).\n3. Pilih akun Google yang punya kanal YouTube-mu, lalu izinkan.\nSetelah itu aplikasi bisa membuat siaran dan mengambil stream key sendiri.",
            "YouTube: cara manual" to "1. Buka YouTube Studio (studio.youtube.com atau aplikasi YT Studio).\n2. Tekan Buat, lalu Mulai live.\n3. Pilih Streaming, lalu salin Kunci streaming.\nKanal yang baru pertama kali live harus verifikasi nomor HP dan menunggu sekitar 24 jam sampai fitur live aktif.",
            "TikTok" to "1. Buka browser (Chrome) dan masuk ke tiktok.com/live/producer, lalu login dengan akun TikTok-mu.\n2. Salin URL server dan Kunci streaming.\n3. Kunci streaming TikTok berganti setiap kali live, jadi ulangi langkah ini setiap mau live.\nTidak semua akun TikTok mendapat akses kunci streaming. Biasanya butuh jumlah pengikut tertentu dan usia minimal 18 tahun.",
            "Facebook" to "1. Buka facebook.com/live/producer di browser.\n2. Pilih Gunakan kunci streaming.\n3. Salin URL server dan Kunci streaming.",
            "Instagram dan server lain" to "Instagram hanya memberi kunci streaming kepada sebagian akun, lewat menu Live di instagram.com. Platform lain yang memberi alamat RTMP/RTMPS dan stream key bisa dipakai lewat Server lain 1 atau Server lain 2.",
        )),
        Guide("fill_keys", "Cara mengisi stream key", "Tutorial awal", listOf(
            "Buka halaman stream key" to "1. Tekan tab Pengaturan di bawah.\n2. Tekan Stream key & server.",
            "YouTube" to "Nyalakan Live ke YouTube. Kalau sudah menghubungkan YouTube, kolom stream key bisa dibiarkan, karena diisi otomatis. Kalau tidak, tempel Kunci streaming dari YouTube Studio ke kolom Stream key YouTube. Server YouTube sudah terisi, jangan diubah kecuali kamu tahu alamatnya.",
            "TikTok" to "1. Nyalakan Live ke TikTok.\n2. Tempel URL server ke kolom Server TikTok.\n3. Tempel Kunci streaming ke kolom Stream key TikTok, atau salin dulu kuncinya lalu tekan Tempel key TikTok.\n4. Di bagian Komentar & kejadian, isi Username TikTok tanpa tanda @ supaya komentar, hadiah, dan penonton TikTok bisa dibaca.\nTips: kalau kamu menyalin kunci TikTok lalu membuka aplikasi ini, aplikasi akan bertanya apakah kunci itu mau dipakai. Tekan Ya.",
            "Platform tambahan" to "Gulir ke bagian Platform tambahan. Untuk Facebook, Instagram, Server lain 1, atau Server lain 2:\n1. Nyalakan saklar Live ke nama platform.\n2. Periksa alamat server (Facebook dan Instagram sudah terisi).\n3. Tempel stream key, atau tekan Tempel key.",
            "Simpan" to "Tekan Simpan di bawah. Muncul pesan Tersimpan. Semua stream key disimpan terenkripsi hanya di HP-mu dan tidak dikirim ke mana pun selain ke platform tujuan saat live.",
        )),
        Guide("start_live", "Cara mulai live dan mode latihan", "Tutorial awal", listOf(
            "Buka halaman Live" to "Tekan tab Live di bawah. Dari atas ke bawah ada: Platform tujuan, Tampilan siaran, Sumber video, Profil live, tombol besar MULAI LIVE, dan Opsi lainnya.",
            "Pilih platform tujuan" to "Di Platform tujuan, ketuk YouTube, TikTok, atau platform lain sampai menyala. Bisa satu atau beberapa sekaligus. Kalau di belakang namanya tertulis belum ada key, isi stream key dulu (lihat panduan Cara mengisi stream key). Live ke 3 platform atau lebih butuh internet unggah yang lebih kencang.",
            "Pilih tampilan siaran" to "Di Tampilan siaran pilih Tegak 9:16 (paling cocok untuk TikTok dan YouTube Shorts) atau Mendatar 16:9 (cocok untuk YouTube biasa). Kalau memilih Mendatar, putar HP ke posisi mendatar. Layar aplikasi ikut mendatar selama live.",
            "Pilih sumber video" to "Kamera HP: memakai kamera depan atau belakang.\nLayar: menyiarkan apa pun yang ada di layar HP, misalnya main game atau presentasi.\nSuara saja: hanya suara, dengan gambar diam yang bisa kamu pilih.\nWebcam USB: kamera yang dicolok ke HP lewat kabel OTG.",
            "Pilih profil live" to "Profil adalah kumpulan pengaturan siap pakai: Ngobrol santai, Presentasi, Catatan live, dan Live music. Pilih yang sesuai acaramu. Profil bisa diubah atau ditambah di Pengaturan, Profil live.",
            "Opsi lainnya" to "Tekan Opsi lainnya untuk membuka:\n- Mode latihan: mencoba live tanpa disiarkan, hanya direkam untuk didengar ulang.\n- Audio internal selalu ikut tersiar: suara aplikasi lain, tamu, dan Saweria.\n- Kualitas video.\n- Ruang tamu.\n- Periksa sebelum live: mengecek internet, stream key, mikrofon, baterai, dan suhu HP, lalu dibacakan TTS.\n- Siaran YouTube: judul, thumbnail, visibilitas, dan lainnya.\n- Cek monetisasi di YouTube Studio.\n- Tempel key TikTok dari clipboard.",
            "Mulai" to "Tekan tombol besar MULAI LIVE. Izinkan kamera dan mikrofon kalau diminta. Android meminta izin merekam layar supaya audio internal ikut tersiar. Tekan Mulai sekarang. Kalau ditolak, live tetap jalan hanya dengan mikrofon.",
            "Siaga dulu, lalu Mulai live sekarang" to "Setelah menekan MULAI LIVE, kamu masuk keadaan SIAGA: layar live sudah terbuka, kamera, tamu, musik, dan latar sudah bisa diatur, tapi BELUM tersiar ke platform mana pun. Status di atas bertuliskan SIAGA.\nKalau sudah siap, buka menu Alat, lalu tekan Mulai live sekarang paling atas. Satu tombol itu menyambungkan semua platform yang dinyalakan sekaligus: YouTube, TikTok, kanal YouTube tambahan, dan platform lain. Bisa juga dengan mengucapkan mulai live sekarang.\nUntuk menghentikan siaran ke YouTube, TikTok, dan platform lain TANPA mematikan live di aplikasi, ucapkan hentikan siaran sosial media dua kali dalam 10 detik. Kamera, rekaman, dan perintah suara tetap jalan. Ucapkan lanjutkan live untuk menyiarkan lagi.\nUntuk berhenti lewat suara, ucapkan akhiri live sekarang, lalu ucapkan sekali lagi dalam 10 detik sebagai konfirmasi (supaya live tidak berhenti tanpa sengaja).\nSaat berbagi layar, tombol Mulai live sekarang ada di tengah paling atas layar, di atas jendela mengambang.\nDalam beberapa detik status menunjukkan setiap platform tersambung. Waktu live dan rekaman dihitung mulai dari sini.\nKalau ingin langsung tersiar tanpa siaga, matikan Siaga dulu sebelum tersiar di Opsi lainnya. Mode latihan selalu langsung dimulai.",
            "Selama live" to "Kamera tampil penuh layar. Di atas ada status (durasi, penonton, kondisi internet). Komentar mengambang di layar. Di bawah ada lima tombol: Tamu, Alat, Bagikan, Sempurnakan, dan Lainnya. Untuk berhenti, tekan tombol berhenti lalu konfirmasi.",
        )),
        Guide("invite_guests", "Cara mengundang tamu", "Tutorial awal", listOf(
            "Buka ruang tamu" to "Ruang tamu bisa dibuka sebelum atau saat live.\nSebelum live: halaman Live, Opsi lainnya, bagian Tamu live, lalu Buka ruang tamu.\nSaat live: tekan Tamu di bawah, lalu Buka ruang tamu.",
            "Bagikan undangan" to "Tekan Bagikan link undangan, lalu pilih WhatsApp atau aplikasi lain. Ada juga kode QR yang bisa dipindai, dan Bagikan link download aplikasi untuk tamu yang belum punya aplikasinya.",
            "Link tamu tetap" to "Setiap host punya link tamu sendiri yang TIDAK berubah. Cukup bagikan sekali, misalnya ke grup WhatsApp, lalu link yang sama bisa dipakai di setiap live. Link bisa diambil kapan saja, bahkan sebelum live: menu Tamu, Link & kode QR undangan, atau Pengaturan, Tamu & kamera tambahan, Link tamu (tetap).\nTamu yang membuka link saat kamu belum live tetap bisa masuk ruang tunggu, dan diberi tahu bahwa host belum mulai. Saat live selesai, tamu yang masih antre diberi tahu live sudah selesai, jadi antrean selalu bersih di live berikutnya.\nKalau link tersebar ke orang yang tidak diinginkan, tekan Buat link baru, lalu Ya, buat link baru. Link lama langsung tidak bisa dipakai, dan kamu perlu membagikan link baru.",
            "Yang dilakukan tamu" to "1. Tamu membuka link undangan.\n2. Kalau aplikasi Natara Studio Live sudah terpasang, link langsung membuka aplikasi. Kalau belum, tamu bisa mengunduh aplikasinya atau masuk lewat browser.\n3. Tamu mengisi nama (wajib), lalu tekan Masuk ruang tunggu.\n4. Tamu bisa mengirim pesan ke host, memilih filter, dan mengganti kamera depan atau belakang sambil menunggu.",
            "Memasukkan tamu" to "Di panel Tamu, tamu tampil berurutan sesuai siapa yang datang duluan, dengan keterangan lewat aplikasi atau lewat browser. Pilihannya:\n- Masukkan berikutnya: memasukkan tamu paling awal.\n- Centang beberapa tamu, lalu Masukkan terpilih.\n- Masukkan semua.\n- Tolak terpilih.",
            "Saat tamu tampil" to "Kalau tidak ada yang bicara atau beberapa orang bicara bersamaan, semua layar sama besar. Kalau hanya satu orang yang bicara, layarnya otomatis penuh. Kamu bisa menekan Bisukan mic (tamu bisa menyalakannya lagi sendiri), Keluarkan, atau Balas pesan tamu.",
            "Rekaman per tamu" to "Setelah live, rekaman otomatis dipotong untuk setiap tamu, dari saat tamu masuk sampai keluar. Moderator yang ikut masuk tidak dihitung sebagai tamu, jadi tidak dibuatkan potongan. Rekaman lengkap seluruh live tetap ada. Semua hasilnya ada di tab Rekaman.",
        )),
        Guide("live_notes", "Cara memakai Catatan live", "Tutorial awal", listOf(
            "Apa itu Catatan live" to "Catatan live adalah naskah atau poin-poin yang kamu siapkan sebelum live, misalnya untuk renungan, presentasi, atau materi kelas. Saat live, catatan muncul sebagai teleprompter di layarmu atau dibisikkan pelan, dan poin-poin pentingnya bisa tampil di siaran.",
            "Tulis catatan" to "1. Buka tab Pengaturan, lalu Catatan live & lirik.\n2. Tambah catatan baru dan beri judul.\n3. Baris yang diawali tanda pagar lalu spasi (# ) menjadi judul poin.\n4. Tulis poin atau kutipan yang ingin tampil di siaran dengan format [Judul] isi.",
            "Saat live" to "Pilih profil Catatan live sebelum mulai. Saat kamu mengucapkan judul sebuah poin, isinya tampil penuh layar di siaran. Ucapkan poin berikutnya untuk lanjut, atau tutup tampilan untuk menutupnya.",
            "Teleprompter atau bisikan" to "Kalau mode pembaca layar mati, catatan tampil di layarmu dengan huruf besar seperti teleprompter dan tidak terlihat penonton. Kalau mode pembaca layar menyala, catatan dibisikkan pelan dan hanya kamu yang mendengar.",
            "Latihan" to "Buka Pengaturan, Alat live, lalu nyalakan Laporan latihan Catatan live. Mulai live dengan Mode latihan. Setelah selesai, kamu mendapat laporan berapa lama setiap poin dibawakan.",
        )),
    )

    val features: List<Guide> = listOf(
        // ---------------------------------------------------------------- AI
        Guide("gemini_key", "Cara membuat Gemini API key (gratis)", "Asisten AI", listOf(
            "Untuk apa" to "Gemini API key adalah kunci pribadimu untuk memakai kecerdasan buatan Google Gemini. Di Natara Studio Live kunci ini dipakai untuk asisten Hallo Natara, judul dan deskripsi YouTube, perintah edit thumbnail, dan saran B-roll dari Gemini. Pembuat latar thumbnail tidak butuh kunci ini. Setiap pengguna memakai kuncinya sendiri. Kunci disimpan terenkripsi hanya di HP ini, tidak dikirim ke server Natara dan tidak ikut cadangan Firebase.",
            "Yang perlu disiapkan" to "1. Akun Google (Gmail) yang sudah login di Chrome HP.\n2. Internet.\nTidak perlu kartu kredit. Kunci gratis punya batas pemakaian harian; kalau habis, tunggu besok atau coba beberapa menit lagi.",
            "Langkah 1: buka halaman kunci" to "Buka Chrome, ketuk kolom alamat di bagian atas, ketik aistudio.google.com/apikey lalu tekan Enter atau tombol Buka di keyboard. Kalau diminta login, pilih akun Google-mu. Kalau pertama kali, akan muncul halaman persetujuan: geser ke bawah, centang kotak persetujuan Ketentuan Layanan, lalu ketuk tombol Continue atau Lanjutkan.",
            "Langkah 2: buat kunci" to "Di halaman API Keys, cari tombol bertuliskan Create API key atau Buat kunci API (dengan TalkBack: geser ke kanan sampai terdengar Create API key, tombol, lalu ketuk dua kali). Kalau muncul pilihan proyek, pilih proyek yang ada atau pilih Create API key in new project. Tunggu beberapa detik sampai kunci muncul.",
            "Langkah 3: salin kunci" to "Kunci berupa tulisan panjang yang biasanya diawali AIza. Ketuk tombol Copy atau Salin di sebelah kunci itu (dengan TalkBack: geser sampai terdengar Copy, tombol, lalu ketuk dua kali). Kalau tidak ada tombol salin, tekan lama tulisan kuncinya lalu pilih Salin. Jangan membagikan kunci ini ke siapa pun.",
            "Langkah 4: tempel di aplikasi" to "Buka Natara Studio Live, halaman Kunci API (tab ketiga di bawah). Ketuk kolom Gemini API key, tekan lama di dalam kolom lalu pilih Tempel (dengan TalkBack: ketuk dua kali kolomnya, lalu buka menu TalkBack dan pilih Tempel). Tekan tombol Simpan dan uji kunci. Kalau terdengar Kunci Gemini berhasil, semuanya siap.",
            "Kalau gagal" to "Kunci salah: ulangi Langkah 3, pastikan seluruh tulisan tersalin tanpa spasi. Kuota habis: tunggu beberapa menit atau besok. Kunci bocor: kembali ke aistudio.google.com/apikey, hapus kunci lama, buat yang baru, lalu tempel lagi.",
        )),
        Guide("assistant", "Asisten Hallo Natara saat live", "Asisten AI", listOf(
            "Menyalakan" to "Isi Gemini API key di tab Kunci API, lalu buka tab Asisten AI dan nyalakan Asisten Hallo Natara saat live. Supaya bisa mengetuk dan membuka apa pun di layar, tekan Aktifkan Natara Kontrol layar, setujui penjelasannya, pilih Natara Kontrol layar saat live di pengaturan Aksesibilitas, lalu nyalakan.",
            "Hanya saat live" to "Asisten hanya mendengar dan bekerja saat kamu sedang live. Sebelum dan sesudah live, asisten tidak merespons walau dipanggil, dan kontrol layar tidak melakukan apa pun.",
            "Membangunkan" to "Ucapkan Hallo Natara untuk membangunkan asisten, boleh langsung dengan perintahnya: Hallo Natara, buka YouTube. Selama bangun, perintah berikutnya tidak perlu diawali Hallo Natara, misalnya: ketuk tombol cari, ketik halo semuanya, geser ke bawah, kembali. Asisten tidur lagi otomatis setelah beberapa saat tanpa perintah (bisa diatur), atau ucapkan Natara tidur atau diam dulu.",
            "Langsung dikerjakan" to "Perintah layar seperti ketuk, buka, geser, dan ketik langsung dikerjakan tanpa kalimat basa-basi. Asisten hanya bersuara kalau gagal atau kalau kamu bertanya. Ucapanmu ke penonton saat asisten bangun diabaikan oleh asisten.",
            "Suara asisten" to "Mikrofon siaran tetap menyala. Suara asisten bawaannya hanya ke headsetmu dan tidak ikut siaran, termasuk saat berbagi layar. Ucapkan tembus supaya penonton ikut mendengar, dan pribadi supaya kembali hanya ke headset. Pakai headset supaya suara asisten tidak tertangkap mikrofon.",
            "Menyela" to "Jawaban asisten bisa kamu sela kapan saja: cukup bicara, atau ucapkan stop.",
            "Membacakan layar" to "Ucapkan bacakan layar. Bisa juga mulai dari bagian tertentu: bacakan layar mulai dari lalu kata-katanya, mulai dari paragraf ketiga, mulai dari bagian bawah, atau mulai dari judul lalu judulnya.",
            "Ikut membaca dan bernarasi" to "Kalau kamu ikut membaca, bacaan jalan terus dan tidak berhenti. Kalau kamu bercerita sendiri di tengah bacaan, bacaan langsung berhenti sejenak dan menunggu. Ucapkan lanjut baca: kalimat yang terpotong diulang utuh lalu bacaan diteruskan, jadi kamu tidak tertinggal.",
            "Perintah saat membaca" to "Tanpa perlu menyebut Hallo Natara: jeda, lanjut baca, ulangi, ulangi paragraf, ulangi dari lalu kata-katanya, mundur, mundur tiga kalimat, lewati, baca dari awal, lompat ke paragraf kelima, baca ulang layar (setelah menggeser layar), dan berhenti baca.",
        )),
        Guide("studio_ai", "Studio AI: thumbnail bergaya Canva, judul, deskripsi", "Asisten AI", listOf(
            "Membuka" to "Pengaturan, Studio AI thumbnail dan judul. Halaman ini terpisah dari pengaturan siaran YouTube.",
            "Membuat desain" to "Pilih gaya (atau dipilihkan AI), ukuran (16 banding 9 untuk YouTube, 9 banding 16 untuk TikTok, atau bebas), tulis suasana latar dan judul. Boleh menambahkan foto orang dan satu komentar review. Tekan Buat desain. Latar dibuat AI milik Natara: tidak perlu kunci apa pun, ada jatah harian per pengguna. Orang di foto dipotong di HP, wajahnya tetap asli.",
            "Lapisan" to "Desain terdiri dari lapisan: foto orang, judul, subjudul, komentar, logo. Pilih lapisan, lalu atur posisinya (kiri atas sampai kanan bawah), geser sedikit, perbesar atau perkecil, ganti huruf, warna, garis tepi, cahaya, kotak di belakang tulisan, bayangan, atau sembunyikan dan hapus.",
            "Perintah kalimat" to "Ketik atau dikte perintah seperti: pindahkan judul ke kanan atas; fotonya perbesar sedikit; judul warna kuning garis hitam; tambah tulisan PART 2 di kiri bawah. Dengan kunci Gemini semua kalimat bebas dipahami; tanpa kunci, perintah sederhana tetap bisa.",
            "Memeriksa tanpa melihat" to "Tekan Bacakan desain untuk mendengar isi setiap lapisan. Aplikasi memberi peringatan kalau tulisan menutupi wajah, keluar bingkai, atau terlalu kecil.",
            "Draf dan episode baru" to "Setiap perubahan tersimpan otomatis sebagai draf. Tekan Salin untuk episode baru, lalu cukup ganti judulnya. Ini tidak memakai jatah latar AI.",
            "Menyimpan" to "Simpan ke Galeri, Pakai untuk YouTube (siaran berikutnya), atau Pasang ke siaran yang sedang live. Ukuran bisa diganti, posisi disusun ulang otomatis.",
            "Judul dan deskripsi" to "Tulis topik live-mu, lalu tekan Buat judul dan deskripsi (butuh kunci Gemini). Judul selalu paling banyak 100 karakter.",
        )),
        // ---------------------------------------------------------------- Live
        Guide("platforms", "Live ke banyak platform", "Live", listOf(
            "Pilih tujuan" to "Di halaman Live, ketuk nama platform di Platform tujuan sampai menyala: YouTube, TikTok, Facebook, Instagram, Server lain 1, Server lain 2. Ketuk lagi untuk mematikan.",
            "Internet" to "Setiap platform dikirim terpisah. Kira-kira butuh internet unggah 3 Mbps per platform. Tekan Periksa sebelum live di Opsi lainnya untuk melihat apakah internetmu cukup.",
            "Kalau satu platform gagal" to "Platform lain tetap jalan. Status masing-masing platform terlihat di bagian atas layar live. Aplikasi mencoba menyambung ulang secara otomatis.",
        )),
        Guide("orientation", "Tampilan tegak atau mendatar", "Live", listOf(
            "Memilih" to "Di halaman Live, bagian Tampilan siaran, pilih Tegak 9:16 atau Mendatar 16:9 sebelum menekan MULAI LIVE. Pilihan ini tidak bisa diubah saat live sedang berjalan.",
            "Tegak 9:16" to "Cocok untuk TikTok, YouTube Shorts, dan penonton HP. Pegang HP tegak seperti biasa.",
            "Mendatar 16:9" to "Cocok untuk YouTube biasa dan penonton laptop atau TV. Setelah menekan MULAI LIVE, putar HP ke posisi mendatar. Layar aplikasi ikut mendatar selama live dan kembali tegak setelah live selesai.",
            "Gambar otomatis menyesuaikan" to "Gambar yang muncul otomatis (gambar TEMA, gambar dari galeri, overlay ukuran penuh, jawaban FAQ, gambar jeda) mengikuti bentuk layar live:\n- Live tegak + gambar tegak: gambar penuh layar.\n- Live tegak + gambar mendatar: gambar tampil kecil di tengah, utuh tanpa terpotong.\n- Live mendatar + gambar mendatar: gambar penuh layar.\n- Live mendatar + gambar tegak: gambar tampil setinggi layar di sisi kiri atau kanan, utuh tanpa terpotong. Sisinya dipilih di halaman Live, bagian Tampilan siaran (Kiri atau Kanan).\nBagian layar yang tidak tertutup gambar tetap menampilkan siaranmu. Supaya gambar tampil penuh, siapkan gambar yang bentuknya sama dengan tampilan live.",
            "TikTok saat mendatar" to "Kalau memilih Mendatar dan TikTok menyala, ada dua pilihan Tampilan di TikTok:\n- Mendatar asli (seperti TikTok Live Studio): penonton TikTok melihat video mendatar di tengah dan bisa memutar HP untuk menonton layar penuh.\n- Bingkai tegak: video mendatar di tengah, judul di atas, latar video diburamkan, dan ruang kosong di bawah untuk komentar TikTok.\nKarena satu siaran dikirim ke semua platform, YouTube juga ikut menerima bingkai tegak. Bingkai tegak paling cocok kalau kamu live ke TikTok saja, dan hanya berlaku untuk sumber Kamera HP.",
            "Judul bingkai" to "Judul di atas video diisi di kolom Judul di atas video. Kalau dikosongkan, aplikasi memakai judul siaran YouTube. Saat live, judul bisa diganti di Lainnya, bagian Bingkai TikTok.",
        )),
        Guide("youtube_connect", "Menghubungkan YouTube", "YouTube", listOf(
            "Kenapa perlu" to "Kalau YouTube dihubungkan, aplikasi bisa membuat siaran lengkap dengan judul dan thumbnail, mengambil stream key otomatis, dan membaca komentar YouTube dari kanal utama.",
            "Caranya" to "1. Buka tab Pengaturan, lalu Stream key & server.\n2. Tekan Hubungkan YouTube (login Google).\n3. Pilih akun Google yang punya kanal YouTube-mu.\n4. Kalau muncul tulisan Google belum memverifikasi aplikasi ini, tekan Lanjutan, lalu Buka Natara Studio Live.\n5. Centang semua izin, lalu tekan Lanjutkan.\nTombolnya berubah menjadi YouTube terhubung.",
            "Kalau gagal" to "Pastikan akun Google itu memang punya kanal YouTube dan fitur live sudah aktif (sudah verifikasi nomor HP). Coba lagi setelah beberapa menit.",
        )),
        Guide("youtube_channels", "Live ke beberapa kanal YouTube", "YouTube", listOf(
            "Kegunaan" to "Kamu bisa live ke kanal YouTube milik beberapa akun Google sekaligus, misalnya kanal pribadi dan kanal komunitas. Jumlah kanal tidak dibatasi, dan kamu bebas memilih mana yang ikut live.",
            "Akun YouTube 1 dikunci" to "YouTube 1 (kanal utama) dikunci ke satu akun Google. Saat pertama menghubungkan YouTube atau menambah kanal, aplikasi meminta kamu memilih akun Google untuk YouTube 1 dulu. Dengan begitu kanal utama tidak tertukar dengan akun kanal tambahan. Untuk menggantinya, buka Siaran YouTube lalu tekan Ganti akun YouTube 1. Keterangan setiap langkah tampil di bawah tombol Tambah kanal YouTube dan dibacakan TalkBack.",
            "Menambah lewat login Google" to "1. Buka tab Pengaturan, lalu Stream key & server.\n2. Di bagian Kanal YouTube tambahan, tekan Tambah kanal lewat login Google.\n3. Pilih akun Google yang punya kanal itu (atau tambahkan akunnya ke HP).\n4. Izinkan akses YouTube.\nNama kanal muncul di daftar sebagai YouTube 2, YouTube 3, dan seterusnya. Bisa juga lewat Opsi lainnya, Siaran YouTube, Tambah kanal YouTube.",
            "Menambah manual" to "Untuk kanal Brand Account atau kanal yang tidak bisa login di HP ini: tekan Tambah kanal manual (stream key), isi nama kanal, lalu tempel stream key dari YouTube Studio kanal itu. Tekan Simpan. Kanal manual hanya menerima siaran: judul dan thumbnail diatur sendiri di YouTube Studio, dan komentarnya tidak masuk ke aplikasi.",
            "Memilih kanal yang ikut live" to "Di halaman Live, bagian Platform tujuan, ada tombol YouTube 1, YouTube 2, YouTube 3, dan seterusnya. Nyalakan kanal yang mau dipakai: satu saja, dua, atau semuanya. Pilihan yang sama juga ada di halaman Siaran YouTube.",
            "Sekali atur untuk semua" to "Judul, deskripsi, thumbnail, visibilitas, audiens, kategori, tag, bahasa, lokasi, dan jeda iklan di halaman Siaran YouTube dipakai untuk semua kanal yang dipilih. Tekan Buat siaran YouTube sekarang sekali, aplikasi membuat siaran di setiap kanal dan mengambil stream key masing-masing.",
            "Komentar dan monetisasi" to "Komentar dari semua kanal yang login digabung di layar. Cek monetisasi tersedia untuk setiap kanal di Lainnya saat live, dan Jeda iklan sekarang dikirim ke semua kanal yang dipilih.",
            "Internet" to "Setiap kanal butuh internet unggah sekitar 3 Mbps. Tiga kanal YouTube ditambah TikTok butuh sekitar 12 Mbps, dan HP akan lebih panas.",
        )),
        Guide("youtube_broadcast", "Pengaturan siaran YouTube", "YouTube", listOf(
            "Membuka" to "Di halaman Live, tekan Opsi lainnya, lalu Siaran YouTube. Halaman ini butuh YouTube yang sudah dihubungkan.",
            "Detail" to "Judul: wajib, maksimal 100 huruf.\nDeskripsi: penjelasan siaran, boleh berisi link.\nThumbnail: tekan Pilih thumbnail dari galeri. Ukuran disarankan 1280 x 720, maksimal 2 MB. Kanal harus sudah verifikasi nomor HP supaya thumbnail bisa dipasang.",
            "Visibilitas dan audiens" to "Visibilitas: Publik (semua orang bisa menemukan), Tidak publik (hanya yang punya link), atau Pribadi (hanya kamu).\nAudiens: pilih Bukan untuk anak-anak, kecuali siaranmu memang dibuat khusus untuk anak. Siaran untuk anak-anak tidak punya komentar live dan iklannya dibatasi.",
            "Monetisasi" to "Nyalakan Jeda iklan otomatis selama live kalau kanalmu sudah dimonetisasi, lalu atur setiap berapa menit iklan muncul (minimal 5 menit). Tombol Cek monetisasi di YouTube Studio membuka YouTube Studio untuk memastikan monetisasi siaran menyala. Lihat panduan Cek monetisasi YouTube.",
            "Kategori, tag, bahasa, lokasi" to "Kategori: jenis konten, misalnya Orang & blog atau Pendidikan.\nTag: kata kunci supaya siaran mudah dicari, satu per baris.\nBahasa: bahasa yang dipakai di siaran.\nLokasi: ketik nama kota atau tempat, misalnya Manado. Kalau YouTube menolak lokasinya, siaran tetap dibuat.",
            "Siaran" to "Latensi: Normal (kualitas terbaik), Rendah, atau Sangat rendah (paling cepat untuk ngobrol dengan penonton).\nPenonton bisa memutar mundur (DVR).\nJadwalkan: isi berapa menit lagi siaran dimulai, atau 0 untuk langsung.\nBuat siaran baru otomatis setiap Mulai live: kalau dinyalakan, setiap kali menekan MULAI LIVE aplikasi membuat siaran baru memakai isian ini.",
            "Membuat siaran" to "Tekan Buat siaran YouTube sekarang. Aplikasi membuat siaran, memasang thumbnail, lalu mengambil stream key sendiri. Setelah itu kembali ke halaman Live dan tekan MULAI LIVE. Semua isian disimpan untuk live berikutnya.",
        )),
        Guide("monetization", "Cek monetisasi YouTube", "YouTube", listOf(
            "Kenapa perlu dicek" to "Monetisasi (iklan) live YouTube tidak bisa dinyalakan atau dimatikan dari aplikasi lain, termasuk aplikasi ini, karena YouTube hanya mengizinkannya lewat YouTube Studio. Kadang siaran yang dibuat dari aplikasi luar mulai dengan monetisasi mati, padahal setelan kanal sudah menyala. Karena itu sebaiknya dicek sebelum atau di awal live.",
            "Syarat" to "1. Kanal sudah masuk Program Partner YouTube (sudah dimonetisasi).\n2. Siaran tidak ditandai Dibuat untuk anak-anak.\n3. Akun YouTube sudah dihubungkan di aplikasi, supaya tombol cek langsung membuka siaran yang benar.",
            "Letak tombol" to "Tombol Cek monetisasi di YouTube Studio ada di tiga tempat:\n1. Halaman Live, Opsi lainnya (sebelum live). Tombol ini muncul kalau YouTube menyala di Platform tujuan.\n2. Halaman Siaran YouTube, bagian Monetisasi.\n3. Saat live: tombol Lainnya di bawah, bagian YouTube.",
            "Langkah mengecek" to "1. Tekan Cek monetisasi di YouTube Studio.\n2. YouTube Studio terbuka di aplikasi YT Studio atau browser. Kalau siaran sudah dibuat dari aplikasi ini, yang terbuka langsung halaman siaran itu. Kalau belum, yang terbuka Live Control Room.\n3. Tekan Edit (ikon pensil).\n4. Pilih tab Monetisasi.\n5. Ubah menjadi Aktif.\n6. Pilih waktu iklan Otomatis (disarankan), Terjadwal, atau Manual.\n7. Tekan Simpan, lalu kembali ke aplikasi Natara Studio Live.",
            "Supaya tidak perlu cek setiap kali" to "Di YouTube Studio, buka Live Control Room, lalu Setelan (ikon roda gigi). Nyalakan Monetisasi sebagai bawaan dan pilih iklan Otomatis. Siaran berikutnya ikut memakai setelan ini. Tetap cek sesekali, karena siaran dari aplikasi luar kadang tetap mulai dengan monetisasi mati.",
            "Jeda iklan dari aplikasi" to "Setelah monetisasi aktif, kamu bisa:\n- Menyalakan Jeda iklan otomatis di halaman Siaran YouTube.\n- Saat live, menekan Lainnya, lalu Jeda iklan sekarang untuk menyisipkan iklan 30 detik.\nKedua fitur ini tidak berfungsi kalau monetisasi siaran masih mati.",
        )),
        Guide("share_live", "Membagikan link live", "Live", listOf(
            "Saat live" to "Tekan Bagikan di bawah layar live. Pilih WhatsApp, Telegram, Facebook, X, Instagram, LINE, Messenger, email, SMS, atau Aplikasi lain. Tekan Salin link untuk menyalin link YouTube dan TikTok sekaligus.",
            "Dari dalam live" to "Menu bagikan link tidak lagi muncul sendiri saat menekan Mulai live. Saat live, buka Alat lalu tekan Bagikan link live, atau ucapkan bagikan link live.",
            "Link YouTube dan TikTok" to "Supaya link benar, isi Link kanal YouTube dan Username TikTok di Pengaturan, Stream key & server.",
        )),
        Guide("quality", "Kualitas video", "Live", listOf(
            "Pilihan" to "480p hemat kuota dan cocok untuk internet lemah. 720p seimbang dan disarankan. 1080p paling tajam tapi butuh internet kencang dan membuat HP lebih panas. Otomatis menurunkan kualitas sendiri saat internet melemah.",
            "Letak" to "Sebelum live: halaman Live, Opsi lainnya, Kualitas video. Saat live: Lainnya, Kualitas video (berlaku di live berikutnya). Pengaturan lebih rinci (frame per detik, bitrate) ada di Pengaturan, Video & koneksi.",
        )),
        Guide("floating", "Berbagi layar dan jendela mengambang", "Live", listOf(
            "Berbagi layar" to "Ada dua cara. Sebelum live: pilih sumber Layar di halaman Live, lalu MULAI LIVE. Saat live dengan kamera: buka Alat, lalu tekan Bagikan layar, atau ucapkan mulai berbagi layar. Live tidak terputus. Izinkan perekaman layar, lalu suara aplikasi lain (video, musik) ikut tersiar. Saat menekan MULAI LIVE dengan kamera, izin berbagi layar tidak diminta lagi. Semua yang ada di layar HP ikut tersiar, jadi tutup notifikasi pribadi dulu. Untuk kembali ke kamera, tekan Stop di tombol mengambang atau Hentikan berbagi layar di menu Alat.",
            "Mikrofon mati, perintah suara tetap jalan" to "Kalau mikrofon dimatikan (tombol Mic di jendela mengambang, atau tombol mikrofon di layar live), penonton tidak mendengar suaramu. Tapi aplikasi tetap mendengarmu, jadi perintah suara seperti pertanyaan berikutnya atau mulai live sekarang tetap jalan, dan TTS tetap membisikimu. Subtitle, transkrip, dan ayat otomatis tidak muncul selama mikrofon mati, supaya ucapanmu tidak bocor ke layar. Musik, TTS publik, efek suara, dan suara HP tetap tersiar.",
            "Mulai live dari jendela mengambang" to "Kalau live dimulai dengan sumber Layar dalam keadaan siaga, muncul tombol merah Mulai live sekarang di tengah paling atas layar. Tekan tombol itu kalau sudah siap. Semua platform tersambung sekaligus, lalu tombolnya hilang.",
            "Jendela mengambang" to "Saat berbagi layar, muncul tombol kecil mengambang. Dari situ kamu bisa menyalakan atau mematikan mikrofon dan audio HP, memutar efek suara, dan berhenti berbagi tanpa kembali ke aplikasi. Izinkan Tampil di atas aplikasi lain kalau diminta.",
        )),

        // ---------------------------------------------------------------- Tamu & moderator
        Guide("moderators", "Cara menambah moderator", "Moderator", listOf(
            "Apa itu moderator" to "Moderator adalah orang yang kamu percaya untuk membantu mengurus live dari HP-nya sendiri: memasukkan, membisukan, mengeluarkan, dan membalas tamu, membisukan penonton, dan mengatur antrean pertanyaan.",
            "Lewat username" to "1. Tekan ikon Akun di kanan atas halaman Live.\n2. Tekan Moderator.\n3. Di Tambah lewat username, ketik username orangnya.\n4. Tekan Tambah moderator.\nOrang itu harus sudah memasang aplikasi dan membuat profil dengan username.",
            "Lewat link" to "1. Menu Akun, Moderator.\n2. Tekan Bagikan link undangan moderator, lalu kirim lewat WhatsApp atau aplikasi lain.\n3. Orang yang menerima membuka link itu, login di aplikasi, lalu menekan Terima.",
            "Cara moderator bekerja" to "Saat kamu live dan ruang tamu terbuka, moderator membuka menu Akun, Panel moderator, lalu memilih namamu. Panel moderator berisi Antrean pertanyaan, daftar Tamu, dan Penonton.",
            "Mencabut" to "Menu Akun, Moderator, lalu tekan Cabut status moderator di samping namanya.",
            "Bisikan untuk host" to "Di panel moderator ada kolom Bisikan untuk host. Pesan yang dikirim dibacakan pelan di headset host, misalnya suaranya agak pelan. Penonton tidak mendengar.",
            "Overlay & gambar" to "Di panel moderator ada bagian Overlay & gambar untuk host. Moderator bisa menampilkan atau menutup overlay dan gambar tema yang sudah kamu simpan, langsung ke siaranmu.",
            "Kirim dari galeri moderator" to "Di panel moderator, bagian Kirim dari galerimu: moderator memilih gambar atau video (maksimal 20 MB) dari HP-nya, lalu langsung tampil di siaranmu. Gambar bisa layar penuh atau di pojok. Video bisa layar penuh dengan suara, atau kecil di pojok tanpa suara.",
            "Moderator tidak diperbesar" to "Moderator yang tampil tidak diperbesar otomatis saat bicara (tamu biasa diperbesar), dan namanya diberi tanda Moderator. Bisa diubah di Pengaturan, Fitur.",
            "Moderator ikut tampil" to "Moderator boleh masuk lewat link undangan tamu supaya terlihat dan bisa ngobrol. Di layar tamu muncul tombol Buka panel moderator: dia tetap tampil di siaran sambil mengatur tamu, pertanyaan, bisikan, dan overlay. Tombol Kembali ke layar tamu untuk kembali.",
            "Hak operator jarak jauh" to "Menu Akun, Moderator, lalu nyalakan Hak operator jarak jauh di samping nama moderator atau anggota tim. Orang itu bisa mengendalikan siaranmu dari HP-nya: tampilkan atau tutup komentar, kode QR, jeda layar, musik, kamera kecil, lewati hitung mundur, dan perintah lain yang diketik seperti perintah suara, misalnya pindah ke kamera panggung atau musik 30 persen. Kamu tetap bisa mengambil alih kapan saja.",
        )),
        Guide("guest_costream", "Tamu ikut menyiarkan ke channelnya", "Moderator", listOf(
            "Fungsi" to "Tamu yang bergabung lewat aplikasi bisa ikut menyiarkan acara ini ke channel mereka sendiri (YouTube, TikTok, atau platform lain), memakai internet dan stream key milik tamu. Internetmu tidak terbebani.",
            "Di HP tamu" to "Tamu mengisi stream key channelnya di aplikasinya sendiri (Pengaturan, Stream key & server), atau membuat siaran lewat tombol Atur siaran YouTube-ku. Setelah tampil, tamu menekan Minta izin host.",
            "Di HP host" to "Muncul pemberitahuan. Buka Tamu, lalu tekan Izinkan atau Tolak di bawah nama tamu. Siaran tamu bisa dihentikan kapan saja dengan tombol Hentikan siaran.",
            "Tampilan di channel tamu" to "Host dan tamu tampil berdampingan sama besar. Suaranya suara host dan tamu. Teks, kartu, dan logo dari HP host tidak ikut.",
            "Komentar dari channel tamu" to "Kalau tamu membuat siaran YouTube lewat aplikasi, komentar dari channel tamu ikut dibacakan di HP host, diawali Komentar dari channel lalu nama tamu.",
        )),
        Guide("backstage", "Belakang panggung untuk tamu", "Moderator", listOf(
            "Fungsi" to "Tamu bisa dimasukkan ke belakang panggung dulu: sudah tersambung dan mendengar suara host, tapi belum terlihat dan terdengar penonton. Cocok untuk tamu berikutnya supaya siap tanpa menunggu menyambung.",
            "Caranya" to "Buka Tamu, lalu tekan Masukkan ke belakang panggung. Untuk menaikkan, tekan Naikkan ke panggung di bawah nama tamu, atau ucapkan naikkan tamu.",
            "Tamu tunanetra" to "Di HP tamu, setiap perubahan diumumkan pembaca layar dan diberi getar: masuk ruang tunggu, menyambung, tampil di siaran, di belakang panggung, mikrofon dibisukan host, dan pesan baru dari host.",
        )),

        // ---------------------------------------------------------------- Tampilan & brand (Update 2B)
        Guide("brand_kit", "Paket brand: logo, warna, huruf", "Tampilan siaran", listOf(
            "Letak" to "Pengaturan, Paket brand & layar pembuka. Pilih logo, warna, gaya huruf, dan nama yang tampil di kiri atas siaran.",
            "Logo" to "Pilihannya: logo aplikasi, atau logo sendiri dari galeri. Logo emas Natara Studio hanya muncul untuk akun pemilik aplikasi.",
            "Berlaku di mana" to "Nama dan logo di kiri atas, layar pembuka emas, layar Segera Dimulai, transisi berefek, thumbnail otomatis, dan hitung mundur acara.",
        )),
        Guide("epic_opening", "Layar pembuka emas & suara hitung mundur", "Tampilan siaran", listOf(
            "Menyalakan" to "Pengaturan, Paket brand & layar pembuka, nyalakan Pakai layar pembuka emas. Muncul saat siaran dimulai: logo berkilau, partikel emas, lalu hitungan 10 sampai 1, kilatan cahaya, dan masuk ke kamera.",
            "Tidak terpotong di YouTube" to "YouTube baru mulai menayangkan sekitar 10 sampai 40 detik setelah live dimulai. Karena itu, kalau live lewat Siaran YouTube di aplikasi, layar Sebentar lagi dimulai tampil dulu sampai YouTube benar-benar tayang, lalu layar pembuka diputar. Headsetmu membisikkan YouTube sudah tayang, layar pembuka dimulai. Bisa dimatikan lewat Tunggu YouTube tayang dulu.",
            "Merekam suara" to "1. Di kartu Suara hitung mundur, isi nama suaranya.\n2. Tekan Mulai rekam, tunggu bunyi bip.\n3. Ucapkan sepuluh, sembilan, sampai satu, dengan jeda kira-kira satu detik.\n4. Tekan Selesai rekam. Aplikasi memberi tahu kalau 10 hitungan terdengar rapi.",
            "Suara teman" to "Tekan Ambil dari file suara untuk memakai pesan suara WhatsApp dari teman. Simpan sebanyak yang kamu mau, lalu pilih satu suara atau Acak setiap live.",
            "Dentuman" to "Setiap angka diberi dentuman yang makin kuat, desir angin sebelum angka terakhir, dan dentuman besar saat siaran masuk. Volumenya mengikuti volume efek suara.",
        )),
        Guide("scenes", "Adegan: ganti tampilan sekaligus", "Alat", listOf(
            "Fungsi" to "Satu adegan menyimpan kamera, mikrofon, musik, teks layar, papan nama, teks berjalan, kamera kecil, dan kartu komentar. Dipanggil sekaligus dengan transisi berefek.",
            "Membuat" to "Saat live, atur tampilan seperti yang kamu mau, lalu buka Alat, isi nama adegan, dan tekan Simpan keadaan sekarang jadi adegan. Bisa juga lewat suara: simpan adegan ngobrol.",
            "Memakai" to "Ucapkan adegan lalu namanya, misalnya adegan ngobrol. Atau buka Alat, lalu tekan Pakai adegan.",
            "Ikut susunan acara" to "Di Pengaturan, Adegan, video & presentasi, pilih adegan untuk setiap acara di susunan acara. Saat kamu berkata acara berikutnya, adegannya ikut berganti.",
        )),
        Guide("pdf_reader", "PDF dibacakan ke headset", "Alat", listOf(
            "Fungsi" to "Saat presentasi PDF terbuka, tulisan halamannya dibacakan pelan ke headsetmu, penonton tidak mendengar. Cocok untuk membaca isi PDF ke penonton dengan mengikuti suara itu. PDF hasil scan juga bisa dibaca.",
            "Mulai" to "Ucapkan bacakan halaman, atau tekan Bacakan halaman ini di menu Alat, bagian Presentasi PDF.",
            "Ikuti aku" to "Cara membaca bawaan: satu kalimat dibacakan, lalu aplikasi menunggu kamu selesai mengucapkannya, baru kalimat berikutnya. Bisa diganti ke Terus membaca dengan jeda di Pengaturan, Adegan, video & presentasi.",
            "Mengulang dari bagian yang kamu mau" to "Ulangi atau ulangi kalimat: kalimat ini lagi. Kalimat sebelumnya, mundur dua kalimat, mundur tiga kalimat. Ulangi paragraf: dari awal paragraf ini. Ulangi dari lalu beberapa kata, misalnya ulangi dari kasih itu sabar: mulai dari kalimat yang memuat kata itu. Ulangi dari awal: dari awal halaman.",
            "Lainnya" to "Kalimat berikutnya, jeda baca, lanjut baca, baca lebih pelan, baca lebih cepat, kalimat berapa, berhenti baca. Saat halaman berganti, pembacaan otomatis pindah ke halaman baru.",
        )),
        Guide("review_comments", "Review komentar dari media sosial lain", "Alat", listOf(
            "Menyiapkan" to "Sebelum live, buka Pengaturan, Review komentar, lalu tekan Tambah screenshot komentar. Bisa pilih banyak gambar sekaligus. Nama akun dan isi komentar dibaca otomatis dari gambarnya. Periksa dan perbaiki kalau ada yang keliru, lalu atur urutannya dengan Naik dan Turun.",
            "Pangkas komentar otomatis" to "Screenshot layar penuh tidak perlu dipotong sendiri. Aplikasi mencari kotak komentarnya, yaitu foto profil, nama akun, dan isi komentar, lalu hanya bagian itu yang diambil. Kalau dalam satu screenshot ada beberapa komentar, muncul daftar komentar yang ditemukan, dibacakan satu per satu, lalu kamu centang yang mau dipakai. Bisa dimatikan di Pengaturan, Review komentar.",
            "Tampilan & privasi" to "Atur ukuran komentar, jarak dari tepi bawah supaya tidak tertutup tombol TikTok atau YouTube, atau Isi bawah selebar layar. Samarkan foto profil dan nama akun kalau tidak ingin identitas orang terlihat. Namanya tetap dibacakan ke headsetmu.",
            "Saat live" to "Ucapkan tampilkan review komentar. Gambar komentar muncul di tengah bawah dengan animasi, lalu nama akun dan isinya dibacakan pelan ke headsetmu. Bisa juga lewat Alat, bagian Review komentar.",
            "Perintah suara" to "Review komentar berikutnya, review komentar sebelumnya, ulangi atau bacakan lagi review, dan tutup review komentar.",
            "Potongan video" to "Setiap komentar jadi satu potongan video, dari saat ditampilkan sampai kamu bilang review komentar berikutnya atau tutup review komentar. Potongannya ada di tab Rekaman setelah live selesai. Rekam live harus menyala.",
            "Sesudahnya" to "Komentar yang sudah tampil diberi tanda. Di Pengaturan, Review komentar, tekan Hapus yang sudah tampil atau Tandai semua belum tampil.",
        )),
        Guide("broll", "Saran B-roll dari ucapan", "Alat", listOf(
            "Fungsi" to "Sama seperti di Natara Editor Pro, tapi langsung saat live. Kata yang kamu ucapkan dicocokkan dengan gambar atau video B-roll milikmu, efek suara, teks penekanan, dan musik suasana. Contoh: kamu bilang kemarin saya ke pantai, gambar pantai milikmu muncul. Kamu bilang luar biasa, terdengar tepuk tangan dan muncul tulisan LUAR BIASA.",
            "Menyiapkan" to "Pengaturan, Saran B-roll dari ucapan. Nyalakan, lalu tambahkan gambar atau video B-roll milikmu. Kata pemicunya diisi otomatis dari isi gambar dan nama filenya, dan bisa kamu ubah.",
            "Tiga mode" to "Otomatis penuh (bawaan): langsung tampil tanpa perlu memilih. Campuran: kata khusus dan B-roll milikmu langsung tampil, kamus bawaan jadi saran. Saran: semua dibisikkan dulu ke headsetmu, lalu ucapkan pasang saran atau lewati saran dalam 15 detik.",
            "Efek suara otomatis" to "Bawaannya hanya efek suara yang biasa dipakai di konten yang muncul otomatis, misalnya whoosh, impact, ba dum tss, tepuk tangan, ta-da, jumpscare, drum roll, ding, dan koin. Efek suara buatanmu sendiri, tanpa batas jumlah, juga muncul otomatis saat nama atau kata pemicunya diucapkan. Pustaka lengkapnya sekitar 190 efek suara dalam 15 kategori: transisi, lucu dan meme, reaksi penonton, notifikasi, game, alam, horor, aksi, sci-fi, kendaraan, rumah, stinger, rohani, olahraga, dan antarmuka. Efek lain tetap bisa diputar manual atau lewat kata khusus.",
            "Kata khusus" to "Buat kata sendiri, misalnya Natara Studio, lalu pilih gambar, efek suara, teks, atau musiknya. Kalau ditandai Selalu, langsung dipasang walau mode Saran.",
            "Tampilan" to "Jendela kecil dengan ukuran dan 9 posisi, tengah bawah, layar terbagi, atau layar penuh. Lama tampil dan kepadatan bisa diatur supaya siaran tidak terlalu ramai. Ada juga daftar kata yang diabaikan.",
            "Perintah suara" to "Pasang saran, lewati saran, tutup b roll, nyalakan saran b roll, matikan saran b roll. Di Alat ada tombolnya juga. Coba kalimat di halaman pengaturannya untuk mengetes tanpa live.",
        )),
        Guide("screen_read_aloud", "Layar yang dibagikan dibacakan ke headset", "Alat", listOf(
            "Fungsi" to "Saat berbagi layar, tulisan yang terlihat di layar dibacakan pelan ke headsetmu, penonton tidak mendengar. Logo brand dan subtitle tidak ikut dibaca.",
            "Membaca bagian yang kamu mau" to "Baca layar: semua tulisan dari atas. Baca bagian atas atau baca bagian bawah: setengah layar saja. Baca layar dari lalu beberapa kata: mulai dari kalimat yang memuat kata itu.",
            "Sambil menggeser" to "Setelah menggeser layar ke atas atau ke bawah, ucapkan lanjut baca layar. Hanya tulisan baru yang belum dibacakan.",
            "Mengulang" to "Sama seperti pembaca PDF: ulangi, kalimat sebelumnya, ulangi paragraf, ulangi dari lalu kata-katanya, ulangi dari awal, jeda baca, lanjut baca, baca lebih pelan, berhenti baca.",
            "Kembali ke aplikasi" to "Ucapkan hentikan berbagi layar atau tutup berbagi layar. Berbagi layar berhenti, kamera kembali, dan aplikasi Natara terbuka lagi. Supaya aplikasi bisa terbuka sendiri, izinkan sekali Tampilkan di atas aplikasi lain lewat tombol di Alat, bagian Bacakan layar.",
        )),
        Guide("videos", "Memutar video saat live", "Alat", listOf(
            "Daftar video" to "Pengaturan, Adegan, video & presentasi, lalu Tambah video dari galeri. Beri nama yang mudah diucapkan.",
            "Perintah suara" to "Putar video lalu namanya, putar video acak, putar video semua, atau hentikan video. Video tampil layar penuh dengan suara, lalu kembali ke kamera.",
            "Dari galeri saat live" to "Buka Alat, Pilih video dari galeri dan putar sekarang.",
            "Jadwal" to "Video bisa diputar otomatis setiap beberapa menit, atau satu video saat live dimulai.",
        )),
        Guide("presentation", "Mode presentasi PDF", "Alat", listOf(
            "Membuka" to "Saat live, buka Alat, Pilih file PDF dan tampilkan. File boleh dari mana saja di HP.",
            "Perintah suara" to "Halaman berikutnya, halaman sebelumnya, ke halaman 5, halaman pertama, halaman terakhir, geser ke bawah, geser ke atas, halaman berapa, dan tutup presentasi. Posisi halaman dibisikkan ke headset.",
            "Lainnya" to "Halaman bisa berganti otomatis, digerakkan dengan tombol, atau oleh operator jarak jauh. Wajahmu tampil kecil di pojok kalau ganti latar atau tamu menyala.",
        )),
        Guide("sponsor_thumb", "Sponsor, thumbnail otomatis, hitung mundur acara", "Tampilan siaran", listOf(
            "Sponsor" to "Tambahkan logo sponsor di Paket brand. Logo bisa tampil bergantian di kanan bawah. Ucapkan jeda sponsor untuk memutar video sponsor atau logo besar.",
            "Thumbnail otomatis" to "Setelah live di YouTube dimulai, aplikasi memilih wajah terbaikmu dari kamera, memisahkan latar, memberi cahaya keemasan, judul besar, logo, dan tanda LIVE, lalu memasangnya ke YouTube. Gaya warnanya mengikuti judul. Ucapkan buat thumbnail untuk membuat ulang. Thumbnail pilihanmu sendiri tetap diutamakan.",
            "Hitung mundur acara" to "Pasang jam acara di Paket brand. Kotak hitung mundur tampil di atas layar. 10 detik terakhir, angka besar muncul dengan suara hitunganmu dan dentuman.",
            "Tema musiman" to "Pilihan Tahun Baru, Imlek, Ramadan & Lebaran, Nyepi, Paskah, Waisak, Kemerdekaan, Natal, dan Ulang tahun. Semuanya opsional.",
        )),

        // ---------------------------------------------------------------- Update 2C
        Guide("bot", "Bot perintah di komentar", "Komentar", listOf(
            "Fungsi" to "Penonton YouTube dan TikTok mengetik perintah yang diawali tanda seru. Bot tidak menulis balasan di chat YouTube, supaya kuota YouTube hemat. Kalau Jawaban bot diucapkan di siaran dinyalakan, jawabannya dibacakan untuk semua penonton.",
            "Perintah bawaan" to "!perintah untuk daftar perintah, !tanya lalu pertanyaan (masuk antrean), !doa lalu permohonan (masuk daftar doa), !salam lalu pesan (kartu ucapan di layar), !ultah lalu nama (kartu ulang tahun), dan !beli lalu kode produk.",
            "Perintah buatan sendiri" to "Pengaturan, Penonton & jualan, Tambah perintah bot. Contoh: !jadwal dengan balasan Live setiap Minggu jam 7 malam. Tulis {nama} untuk menyebut nama penonton.",
            "Batas" to "Satu penonton hanya dijawab sekali dalam 20 detik, dan jawaban berjarak minimal 4 detik.",
        )),
        Guide("audience_show", "Notifikasi, hati, target, dan perayaan", "Tampilan siaran", listOf(
            "Animasi notifikasi" to "Follow, subscribe, hadiah, Super Chat, dan member baru muncul sebagai kartu berkilau di atas layar, bergantian kalau datang bersamaan.",
            "Hati beterbangan" to "Saat penonton menyukai live, hati warna-warni naik dari kanan bawah.",
            "Bar target" to "Pengaturan, Penonton & jualan, Bar target. Pilih yang dihitung (like, koin, penonton, follow, komentar, donasi) dan angkanya. Saat tercapai, muncul momen perayaan.",
            "Momen perayaan" to "Ucapkan ayo rayakan, atau tekan Rayakan di menu Alat: konfeti dari dua sisi, tulisan besar, dan bunyi meriah.",
            "Kartu ucapan & ulang tahun" to "Penonton mengetik !salam atau !ultah. Donasi yang menyebut ulang tahun juga otomatis jadi kartu ulang tahun. Kamu bisa mengucapkan: ucapkan ulang tahun untuk Budi.",
            "Penonton setia" to "Ucapkan papan penonton setia, atau tekan Penonton setia di menu Alat. Tampil penonton yang paling sering hadir.",
        )),
        Guide("selling", "Jualan live: kartu produk & pesanan", "Alat", listOf(
            "Menyiapkan" to "Pengaturan, Penonton & jualan, Tambah produk. Isi nama, harga, kode pesan (misalnya A1), dan foto.",
            "Saat live" to "Ucapkan tampilkan produk lalu nama atau kodenya, atau tekan tombolnya di menu Alat. Kartu produk muncul di bawah layar. Ucapkan tutup produk untuk menutup.",
            "Pesanan" to "Penonton mengetik !beli A1. Pesanan dibisikkan ke headsetmu dan tercatat di menu Alat. Ucapkan bacakan pesanan untuk mendengar lima pesanan terakhir.",
        )),
        Guide("smart_whisper", "Bisikan pintar & pelatih bicara", "Kendali", listOf(
            "Laporan suasana" to "Ucapkan suasana live: ramai atau sepi, komentar naik atau turun, penonton bertambah atau berkurang, dan apakah penonton senang. Bisa juga dibisikkan otomatis setiap beberapa menit.",
            "Keluhan teknis" to "Kalau penonton menulis suara kecil, patah-patah, gelap, atau bergema, kamu langsung dibisiki.",
            "Ingatan penonton" to "Kalau penonton bercerita, misalnya aku dari Medan, aplikasi mengingatnya di HP ini saja. Saat dia datang lagi, kamu dibisiki. Bisa dihapus di Pengaturan, Kecerdasan & koneksi.",
            "Penonton baru" to "Ucapkan sambut penonton baru: aplikasi membacakan ke penonton apa yang sedang dibahas. Bisa otomatis saat banyak yang baru bergabung.",
            "Pelatih bicara" to "Bawaan mati. Bisa diingatkan kalau bicara terlalu cepat, suara terlalu kecil, atau hening lebih dari 10 detik.",
            "Hasil polling & kuis" to "Semua pilihan dan jumlah suaranya dibisikkan ke headsetmu. Ucapkan hasil polling untuk mendengar lagi.",
        )),
        Guide("voice_more", "Perintah suara: beberapa sekaligus & latihan", "Kendali", listOf(
            "Beberapa sekaligus" to "Sambung perintah dengan lalu, terus, atau kemudian. Contoh: pindah ke kamera belakang lalu musik 30 persen. Perintah dijalankan berurutan.",
            "Mode latihan" to "Pengaturan, Kecerdasan & koneksi, Latihan perintah suara. Ucapkan perintah, aplikasi memberi tahu perintah apa yang terdengar tanpa menjalankannya.",
        )),
        Guide("youtube_extra", "Bab YouTube, klip sorotan, subtitle terjemahan", "Rekaman", listOf(
            "Bab YouTube" to "Setiap ganti acara, adegan, video, atau presentasi dicatat waktunya. Setelah live, daftar bab ditulis ke deskripsi video YouTube. Ucapkan bab baru lalu judulnya untuk menambah sendiri.",
            "Klip sorotan" to "Saat banyak yang tertawa, banjir like, hadiah besar, atau donasi, 30 detik sebelumnya sampai 15 detik sesudahnya dijadikan klip. Ucapkan tandai momen untuk menandai sendiri. Klip ada di tab Rekaman.",
            "Subtitle terjemahan" to "Nyalakan Subtitle, lalu Terjemahkan ucapanmu. Baris kedua berisi terjemahan bahasa pilihan.",
            "Simpan ke…" to "Di tab Rekaman, tekan Simpan ke… untuk memilih sendiri folder atau Google Drive tempat menyimpan video.",
        )),
        Guide("system_2c", "Internet putus, data seluler, kunci, pintasan", "Live", listOf(
            "Internet putus" to "Kalau internet putus lebih dari 20 detik, siaran dijeda dan masuk Siaga. Rekaman di HP tetap jalan. Saat internet kembali, kamu ditanya: lanjutkan live? Ucapkan lanjutkan live, atau tekan Lanjutkan live di menu Alat.",
            "Data seluler" to "Kalau Wi-Fi tidak ada internet, siaran pindah ke data seluler. Pemakaian dihitung, dan saat mencapai batas kualitas video diturunkan.",
            "Kunci Aplikasi" to "Pengaturan, Kunci Aplikasi. Pilih sidik jari atau wajah (dengan PIN cadangan), PIN, atau kata sandi. Bawaan mati.",
            "Pintasan ikon" to "Tekan lama ikon aplikasi di layar utama HP: Mulai live, Live latihan, Panduan, Pengaturan.",
            "Jadwal live" to "Pemberitahuan jadwal muncul 10 menit sebelumnya. Ketuk pemberitahuannya, aplikasi terbuka dan langsung masuk Siaga.",
            "Saran tema" to "Di halaman Live muncul saran tema musiman sesuai bulan. Bisa dipakai atau ditolak.",
        )),

        // ---------------------------------------------------------------- Komentar
        Guide("comments", "Komentar TikTok dan YouTube", "Komentar", listOf(
            "TikTok" to "Isi Username TikTok (tanpa @) di Pengaturan, Stream key & server, bagian Komentar & kejadian. Komentar, hadiah, follow, share, dan jumlah penonton dibaca langsung dari halaman live TikTok tanpa API key.",
            "Kalau komentar TikTok tidak muncul" to "1. Buka Pengaturan, Stream key & server.\n2. Tekan Buka halaman TikTok (login / verifikasi), lalu login atau selesaikan verifikasi.\n3. Kembali, lalu tekan Sambung ulang komentar TikTok.\n4. Izinkan Tampil di atas aplikasi lain supaya pembaca komentar tetap jalan.",
            "YouTube" to "Kalau YouTube sudah dihubungkan, komentar dibaca otomatis. Kalau belum, isi ID video YouTube live di kolom yang sama.",
            "Di layar" to "Komentar mengambang di layar live-mu. Ukurannya bisa diatur di Lainnya, Pengaturan komentar.",
        )),
        Guide("comment_settings", "Pengaturan komentar", "Komentar", listOf(
            "Letak" to "Saat live, tekan Lainnya, lalu gulir ke Pengaturan komentar. Pengaturan lebih lengkap ada di tab Pengaturan, Komentar & pertanyaan.",
            "Pilihan" to "Bacakan komentar (TTS), Filter kata kasar, Terjemahkan komentar asing, Tampilkan komentar di layar siaran (penonton ikut melihat), Ukuran komentar di layarmu, Kecepatan TTS, dan Mute penonton tertentu.",
            "Daftar kata" to "Di Pengaturan, Komentar & pertanyaan kamu bisa mengubah daftar kata tanya, singkatan yang dipanjangkan sebelum dibacakan (misalnya gmn jadi gimana), kata kasar yang disensor, dan penonton yang di-mute.",
        )),
        Guide("questions", "Antrean pertanyaan", "Komentar", listOf(
            "Otomatis" to "Komentar yang berupa pertanyaan (ada tanda tanya atau kata tanya seperti apa, gimana, kapan) masuk antrean. Komentar biasa tetap dibacakan seperti biasa.",
            "Kendali" to "Saat live tekan Alat. Di bagian Pertanyaan ada Berikutnya, Ulangi, Tahan, Lewati, dan Selesai menjawab. Selama kamu menjawab pertanyaan, TTS tidak membacakan komentar biasa (komentar tetap masuk dan tampil di layar), tapi hadiah, follow, dan pemberitahuan lain tetap dibacakan. Tekan Selesai menjawab atau Berikutnya supaya komentar dibacakan lagi. Bisa juga dengan suara: pertanyaan berikutnya, ulangi pertanyaan, tahan, lewati pertanyaan, selesai menjawab.",
            "Rekaman" to "Setiap pertanyaan yang dijawab otomatis menjadi potongan video sendiri, dengan judul sesuai pertanyaannya.",
        )),
        Guide("yt_quota", "Kuota YouTube & chat cadangan", "Komentar", listOf(
            "Kuota harian" to "Membaca komentar, memulai dan menutup siaran, dan memasang thumbnail memakai jatah harian YouTube untuk aplikasi ini. Jatahnya terisi lagi setiap pukul 16.00 WITA. Aplikasi sudah dibuat hemat, tapi live lama di banyak kanal YouTube sekaligus tetap bisa menghabiskannya.",
            "Kalau jatah habis" to "Headsetmu membisikkan Kuota YouTube hari ini habis. Komentar YouTube tidak dibacakan lagi sampai jatah terisi.",
            "Chat cadangan" to "Ucapkan buka chat youtube, atau buka Alat lalu tekan Buka chat YouTube. Halaman chat YouTube terbuka di dalam aplikasi tanpa memakai jatah. Geser dengan TalkBack untuk membaca komentar. Tekan Tutup chat YouTube untuk kembali.",
            "Hemat otomatis" to "Komentar YouTube hanya dibaca dari kanal utama, dan baru dibaca setelah siaran benar-benar tayang. Kanal YouTube tambahan hanya menyiarkan, komentarnya bisa dibaca lewat chat cadangan. Bot dan balasan tidak menulis di chat YouTube. Dengan begitu live ke banyak akun YouTube sekaligus hampir sehemat satu akun.",
        )),

        // ---------------------------------------------------------------- Sempurnakan
        Guide("enhance_layout", "Tata letak menu Sempurnakan", "Sempurnakan", listOf(
            "9 kategori" to "Saat live tekan Sempurnakan di bawah. Muncul 9 kotak kategori: 3 di atas (Filter, Kecantikan, Latar), 3 di tengah (Overlay, Tema, Layar & teks), dan 3 di bawah (Efek suara, Mikrofon, Musik). TalkBack menyebut nama kategori beserta baris dan kotak ke berapa. Ketuk satu kotak untuk membuka semua pilihannya.",
            "Kembali" to "Di dalam kategori, tombol paling atas adalah Kembali ke semua kategori.",
            "Kotak pilihan" to "Isi setiap tab berupa kotak-kotak bergambar, 4 per baris. Ketuk sekali dan pilihan langsung terpasang, tanpa jendela tambahan. Kotak yang sedang dipakai diberi bingkai merah muda dan tanda centang. TalkBack menyebut namanya dan kata dipilih, lalu mengumumkan pilihan baru, misalnya Filter Hangat dipilih.",
            "Selalu mulai dari kategori" to "Setiap kali Sempurnakan dibuka lagi, yang tampil pertama adalah 9 kotak kategori.",
        )),
        Guide("broadcast_look", "Logo, jam, dan layar Segera Dimulai", "Sempurnakan", listOf(
            "Logo & nama" to "Logo dan nama Natara Studio Live tampil di kiri atas layar siaran, terlihat penonton. Kalau TikTok menyala, logo diletakkan sedikit lebih bawah supaya tidak tertutup profil TikTok. Atur di Sempurnakan, Layar & teks.",
            "Jam & tanggal" to "Jam dan tanggal tampil di kanan atas layar siaran. Nyalakan di Sempurnakan, Layar & teks, Jam & tanggal.",
            "Segera Dimulai" to "Kalau dinyalakan, saat siaran mulai penonton melihat layar Segera Dimulai dengan hitung mundur. Setelah habis, otomatis pindah ke kamera. Ucapkan lewati hitung mundur untuk langsung mulai. Lama, judul, dan keterangannya diatur di Pengaturan, bagian Komentar.",
        )),
        Guide("comment_filter", "Saringan komentar", "Komentar", listOf(
            "Fungsi" to "Komentar berisi link, kata judi online atau promosi, komentar beruntun lebih dari 5 dalam 10 detik, atau komentar yang diulang-ulang tidak dibacakan dan tidak tampil. Kata kasar tetap disensor seperti biasa.",
            "Mengubah daftar" to "Pengaturan, bagian Komentar, Kata judi & promosi yang disaring. Satu kata per baris.",
        )),
        Guide("heat_saver", "Hemat panas & cek kesiapan", "Kendali", listOf(
            "Hemat panas" to "Kalau HP terlalu panas, kualitas video diturunkan sedikit secara otomatis dan TTS memberi tahu. Setelah suhu turun, kualitas kembali normal.",
            "Cek kesiapan" to "Saat siaga, TTS membacakan kesiapan live: internet, stream key tiap platform, mikrofon, baterai, dan suhu HP. Bisa juga diucapkan kapan saja: cek kesiapan.",
            "Preset siaran" to "Pengaturan, Profil live. Tekan Simpan juga kualitas & platform supaya profil itu ikut mengingat kualitas video dan platform tujuan. Saat profil diaktifkan, semuanya langsung terpasang.",
        )),
        Guide("filters", "Filter", "Sempurnakan", listOf(
            "Memilih filter" to "Saat live tekan Sempurnakan di bawah, lalu tab Filter. Ketuk salah satu kotak: Normal, Cerah, Hangat, Sejuk, Sinematik, Vintage, Hitam putih, Sepia, Warna cerah, Pastel, Dramatis, Pudar, Senja, Malam, Retro, Klasik, Emas, Negatif, Kartun, Tajam, Duotone. TalkBack langsung menyebut nama filter yang kamu pilih, dan filter langsung terlihat di siaran.",
            "Penyesuaian" to "Tab Kecantikan berisi Kulit halus, kecerahan, kontras, kepekatan warna, dan tombol Kembalikan ke awal.",
            "Tamu" to "Tamu memilih filternya sendiri dari layar tamu (di aplikasi maupun browser). Filter tamu terlihat di siaran.",
        )),
        Guide("background", "Latar belakang dan gambar dari galeri", "Sempurnakan", listOf(
            "Ganti latar" to "Sempurnakan, tab Latar. Di atas ada kotak Asli, Buram, Gambar galeri, dan Video galeri, lalu kotak-kotak Latar bawaan bergambar. Ada 39 latar bawaan, dengan Studio paling atas, lalu studio lain (terang, podcast, berita, neon, biru, ungu, hangat, lampu cincin, musik, gaming), ruangan (ruang kerja, rak buku, kafe, ruang tamu, panggung), alam (laut, pantai, pegunungan, hutan, taman, senja, langit malam, aurora, galaksi, kota malam), dan dinding atau warna (bata, kayu, marmer, beton, kaca patri, abstrak, gradien neon, ruang gelap, putih, layar hijau). Ada juga Buram, Gambar dari galeri, Video dari galeri, dan Asli. TalkBack menyebut nama latar yang kamu pilih.\nTubuhmu diambil langsung dari gambar kamera asli, jadi tetap tajam walaupun bergerak, dan hanya latarnya yang diganti. Latar bawaan dibuat sedikit buram dan berbutir halus supaya terasa seperti ruangan sungguhan di belakangmu. Hasil terbaik didapat dengan wajah yang cukup terang. Hanya untuk sumber Kamera HP.",
            "Impor gambar ke layar" to "Sempurnakan, tab Overlay, Tampilkan gambar dari galeri sekali. Pilih gambar dari galeri, lalu gambar tampil penuh layar di siaran selama 15 detik, mengikuti tampilan tegak atau mendatar.",
        )),
        Guide("overlay", "Overlay gambar dan video", "Sempurnakan", listOf(
            "Menambah" to "Sempurnakan, tab Overlay. Pilih ukuran (kecil, sedang, penuh) dan posisi, lalu tekan Tambah gambar atau Tambah video dan pilih dari galeri.",
            "Menampilkan" to "Ketuk nama overlay untuk menampilkan, ketuk lagi untuk menyembunyikan. Tekan Hapus untuk membuangnya dari daftar.",
            "Catatan" to "Video diputar berulang, hanya 20 detik pertama, supaya HP tetap ringan. Overlay ukuran penuh mengikuti tampilan tegak atau mendatar.",
        )),
        Guide("themes", "TEMA otomatis", "Sempurnakan", listOf(
            "Menyiapkan tema" to "Sempurnakan, Tema. Ketik judul tema (misalnya Persahabatan), lalu tekan Pilih gambar tema dari galeri. Ulangi untuk tema lain. Buat sebanyak yang kamu mau.",
            "Menyalakan" to "Nyalakan Tema otomatis lewat suara di bagian yang sama.",
            "Memanggil dengan suara" to "Saat live, ucapkan kalimat yang ada kata tema, misalnya tema kita hari ini adalah persahabatan. Gambar tema yang judulnya paling cocok langsung tampil penuh layar, mengikuti tampilan tegak atau mendatar.",
            "Manual dan lama tampil" to "Tekan Tampilkan: nama tema untuk memunculkannya tanpa suara. Lama tampil diatur di Pengaturan, Alat live, bagian TEMA. Ucapkan tutup tampilan untuk menutupnya lebih cepat.",
        )),
        Guide("screen_text", "Teks layar", "Sempurnakan", listOf(
            "Menulis" to "Sempurnakan, Teks layar. Ketik teksnya, lalu nyalakan Tampilkan teks layar.",
            "Mengatur" to "Pilih posisi atas, tengah, atau bawah, ukuran, warna, dan Latar gelap di belakang teks supaya mudah dibaca. Teks tampil di semua platform.",
        )),
        Guide("sfx", "Efek suara", "Sempurnakan", listOf(
            "Memutar" to "Sempurnakan, Efek suara. Ketuk nama efek untuk memutarnya. Penonton ikut mendengar.",
            "Pustaka" to "Sekitar 190 efek suara seperti di CapCut, dibagi 15 kategori: Transisi, Lucu & meme, Reaksi penonton, Notifikasi, Game & 8-bit, Alam, Horor & tegang, Aksi, Sci-fi & teknologi, Kendaraan & kota, Rumah & aktivitas, Stinger & musik, Rohani, Olahraga, dan Antarmuka. Pilih kategori, atau ketik namanya di Cari efek suara.",
            "Efek untuk hadiah" to "Pengaturan, Mikrofon, musik & efek suara, bagian Efek suara otomatis untuk gift.",
            "Buat sendiri" to "Di bagian Efek suara sendiri (dari file audio atau video), pilih file, potong bagian yang diinginkan, lalu simpan dengan nama.",
        )),
        Guide("mic", "Efek mikrofon dan pengubah suara", "Sempurnakan", listOf(
            "Efek mikrofon" to "Sempurnakan, Efek mikrofon: Peredam bising AI (RNNoise), Peredam bising kuat, Penyeimbang volume, dan Gema ruangan.",
            "Pengubah suara" to "Sempurnakan, Pengubah suara: Robot, Tinggi, Cempreng, Berat, Raksasa, Gema, atau Telepon. Pilih Normal untuk kembali. Bekerja tanpa internet.",
            "Suara orang lain (formant)" to "Sempurnakan, Mikrofon, bagian Ubah jadi suara orang lain: Perempuan, Laki-laki, Anak-anak, Kakek, Nenek, Bapak, Ibu, atau Asli. Nada dan warna suara diubah terpisah sehingga terdengar seperti orang lain. Bisa juga diucapkan: ubah suara jadi perempuan, atau ubah suara jadi asli. Perintah suara tetap mengenali suara aslimu.",
            "Suara studio" to "Bagian Suara studio satu tombol: Radio (penuh dan hangat), Podcast (jelas dan rapat), Panggung (lantang dengan gema tipis), Alami (tanpa olahan). Bisa diucapkan: pakai suara radio.",
            "Dengar suara siaran" to "Nyalakan Dengar suara siaran lengkap di headset untuk mendengar persis yang didengar penonton, termasuk suaramu sendiri. Ucapkan dengar suara siaran atau berhenti dengar suara siaran.",
            "Pengatur volume" to "Bagian Pengatur volume: ketuk kategorinya (Mikrofon, Tamu & audio internal, Musik latar, Efek suara, Suara TTS), lalu pilih angka persen, atau Tambah 10% dan Kurangi 10%. Tidak perlu menggeser. Bisa juga diucapkan: musik 50 persen, kecilkan musik, keraskan tamu.",
        )),
        Guide("music", "Musik latar", "Sempurnakan", listOf(
            "Memilih musik" to "Sempurnakan, Musik latar. Pilih dari musik bawaan, atau Impor dari galeri untuk memakai lagu sendiri. Tekan Pakai musik bawaan lagi untuk kembali.",
            "Volume" to "Geser pengatur volume musik sampai suaramu tetap jelas.",
            "Mengecil saat bicara" to "Lainnya, Musik latar: nyalakan Musik mengecil saat host bicara dan atur Tingkat musik saat bicara. Musik mengecil otomatis saat kamu bicara, tidak hilang, lalu kembali normal.",
            "Hak cipta" to "Lagu milik orang lain bisa membuat siaran dibisukan atau diturunkan oleh platform. Musik bawaan aplikasi aman dipakai.",
        )),

        // ---------------------------------------------------------------- Alat
        Guide("cameras", "Pindah dan tambah kamera", "Alat", listOf(
            "Manual" to "Saat live tekan Alat, bagian Kamera. Ketuk kamera yang mau dipakai: depan, belakang, webcam USB, atau kamera tambahan.",
            "Kamera tambahan dari HP lain" to "Alat, Tambah kamera dari HP lain. Bagikan linknya ke HP lain. HP itu membuka link, memberi nama kamera (misalnya kamera mimbar), lalu menjadi kamera tambahan.",
            "Dengan suara" to "Ucapkan kamera depan, kamera belakang, atau pindah ke diikuti nama kamera, misalnya pindah ke kamera mimbar.",
            "Webcam USB" to "Colok webcam lewat kabel OTG dan izinkan akses USB. Pilih sumber Webcam USB sebelum live, atau pilih dari Alat, Kamera saat live.",
            "Banyak kamera tambahan" to "Kamera tambahan dari HP lain tidak dibatasi jumlahnya. Setiap HP diberi nama sendiri. Daftarnya ada di menu Tamu, bagian Kamera tambahan, dengan tombol Tampilkan untuk tiap kamera.",
            "Gambar dalam gambar" to "Menu Tamu, bagian Kamera tambahan, nyalakan Gambar dalam gambar. Kamera lain tampil kecil di pojok kanan bawah siaran. Ucapkan tampilkan kamera kecil atau tutup kamera kecil.",
            "Sutradara AI" to "Nyalakan Sutradara AI di bagian yang sama. Satu orang bicara di dekat sebuah kamera, kamera itu tampil besar. Dua orang bicara bersamaan, keduanya tampil sama besar. Kamera yang sedang berbagi layar diperbesar. Kamera baru berpindah setelah orangnya bicara sekitar 3 detik.\nKalau Hanya saran menyala, sutradara berbisik dulu dan menampilkan tombol Pindah dan Abaikan. Bisa juga diucapkan ya pindah atau jangan pindah.\nKalau kamu memilih kamera sendiri, sutradara diam. Ucapkan sutradara otomatis untuk menyalakannya lagi.",
            "Suara HP kamera tambahan" to "HP kamera tambahan tidak pernah mengirim suara mikrofonnya, hanya angka tingkat suara untuk sutradara AI. Saat HP kamera berbagi layar dan memutar video, suara videonya ikut tersiar. Suara pembaca layar tidak pernah ikut. HP kamera memberi peringatan suara dan getar kalau headset tidak tersambung atau terlepas.",
            "Posisi kamera dibacakan" to "Aplikasi memeriksa posisi wajahmu di kamera dan membisikkan sarannya lewat headset, misalnya wajahmu terlalu ke kiri, terlalu dekat, atau posisi sudah pas. Gambar siaran tidak diubah, jadi HP tetap ringan.",
            "Suara tamu disamakan" to "Samakan keras suara tamu (menyala bawaan): tamu yang suaranya pelan dikeraskan, yang keras dipelankan, pelan-pelan tanpa terasa.",
        )),
        Guide("giveaway", "Giveaway", "Alat", listOf(
            "Menyiapkan" to "Pengaturan, Alat live, bagian Giveaway: nyalakan, isi kata ikut (bawaannya !ikut), lama pendaftaran, dan hadiah.",
            "Memulai" to "Saat live tekan Alat, lalu Mulai giveaway. Penonton ikut dengan mengetik kata ikut di komentar.",
            "Mengundi" to "Pemenang dipilih acak saat waktu habis. Bisa juga tekan Undi sekarang atau ucapkan undi pemenang. Nama pemenang diumumkan dan tampil di layar.",
        )),
        Guide("quiz", "Kuis", "Alat", listOf(
            "Menyiapkan soal" to "Pengaturan, Alat live, bagian Kuis. Tulis satu soal per baris dengan format pertanyaan | jawaban. Contoh: Ibu kota Sulawesi Utara? | Manado.",
            "Bermain" to "Saat live tekan Alat, lalu Kuis berikutnya. Soal tampil di layar, penonton menjawab di komentar, dan yang pertama benar mendapat poin.",
            "Skor" to "Tekan Papan skor untuk menampilkan juara.",
        )),
        Guide("poll", "Polling", "Alat", listOf(
            "Memulai" to "Alat, Polling. Tulis pertanyaan dan pilihan jawaban. Penonton mengetik huruf pilihannya di komentar.",
            "Hasil" to "Hasil diumumkan otomatis saat waktu habis, atau ucapkan hasil polling. Lama polling diatur di Pengaturan, Komentar & pertanyaan.",
        )),
        Guide("songs", "Daftar lagu permintaan", "Alat", listOf(
            "Menyalakan" to "Pengaturan, Alat live, bagian Request lagu: nyalakan dan atur kata pemicunya (bawaannya !lagu).",
            "Penonton meminta" to "Penonton mengetik !lagu lalu judul lagu di komentar.",
            "Antrean" to "Alat, Lagu permintaan menampilkan antreannya. Tekan Lagu berikutnya atau ucapkan lagu berikutnya untuk menampilkan permintaan di layar.",
        )),
        Guide("rundown", "Susunan acara", "Alat", listOf(
            "Menyusun" to "Pengaturan, Alat live, bagian Rundown acara. Tulis satu bagian per baris dengan format judul | menit. Contoh: Pembukaan | 5.",
            "Menjalankan" to "Alat, Acara berikutnya, atau ucapkan acara berikutnya. Aplikasi memberi tahu saat waktu satu bagian hampir habis.",
        )),
        Guide("supporters", "Pendukung teratas, target, dan pengumuman", "Alat", listOf(
            "Pendukung teratas" to "Menampilkan tiga pengirim hadiah terbesar. Ucapkan pendukung teratas.",
            "Target live" to "Pengaturan, Target & timer: atur target like, koin, dan penonton. Saat tercapai ada ucapan dan efek suara. Nyalakan Target live di Alat.",
            "Pengumuman otomatis" to "Pengaturan, Teks di layar, bagian Pengumuman otomatis: tulis pesan dan atur setiap berapa menit diulang. Nyalakan Pengumuman otomatis di Alat.",
        )),
        Guide("saweria", "Menghubungkan Saweria", "Alat", listOf(
            "Akun Saweria" to "Buat akun di saweria.co lalu atur halaman donasimu.",
            "Link overlay" to "1. Di dasbor Saweria, buka Overlay, lalu salin link Alert.\n2. Di aplikasi, buka Pengaturan, Tampilan & transisi, bagian Saweria.\n3. Tempel di kolom Link overlay Alert Saweria.\nDonasi akan dibacakan dan diberi ucapan terima kasih otomatis.",
            "Kartu donasi" to "Setiap donasi Saweria otomatis muncul sebagai kartu putih khas Natara di layar siaran, berisi nama, jumlah donasi, dan pesannya. Bersamaan dengan itu terdengar bunyi notifikasi yang juga didengar penonton, lalu TTS membacakan nama, jumlah, dan pesannya. Bisa dimatikan di Sempurnakan, Layar & teks, Donasi Saweria otomatis tampil.",
            "Kode QR" to "Isi Link halaman Saweria di bagian yang sama. Saat live ucapkan tampilkan kode qr, dan sembunyikan kode qr untuk menutupnya.",
            "Mediashare" to "Mediashare membuat penonton bisa menyawer sambil mengirim video atau lagu.\n1. Di dasbor Saweria, buka Overlay, lalu salin link dari bagian MEDIASHARE (berisi kata mediashare).\n2. Di aplikasi: Pengaturan, Tampilan & transisi, bagian Saweria, kolom Link Mediashare Saweria.\n3. Audio internal selalu ikut tersiar. Saat mulai live, izinkan rekam layar supaya suaranya masuk.\nSaat live, buka Alat untuk Matikan atau Nyalakan Mediashare. Untuk melewati satu video, pakai tombol Skip di dasbor Saweria.\nJangan tertukar: link Alert ditempel di kolom Alert, link Mediashare di kolom Mediashare. Aplikasi memberi peringatan merah kalau tertukar. Kedua link ini rahasia, jangan dibagikan.",
        )),

        // ---------------------------------------------------------------- Kendali
        Guide("voice_commands", "Perintah suara", "Kendali", listOf(
            "Menyalakan" to "Lainnya, Perintah suara, atau Pengaturan, Semua fitur, Perintah suara.",
            "Saat siaga" to "Perintah suara sudah mendengar sejak layar live terbuka, termasuk saat Siaga sebelum tersiar. Saat siaga aplikasi memakai mikrofon sendiri, setelah tersiar pindah ke suara siaran.",
            "Pengucapan longgar" to "Kata live boleh terdengar laif, life, lip, atau diganti siaran. Mic, mik, dan mikrofon dianggap sama. Kata yang beda satu huruf tetap dikenali, dan boleh ada satu kata sisipan, misalnya mulai live-nya sekarang. Perintah satu kata seperti tahan atau ulangi harus diucapkan persis.",
            "Konfirmasi" to "Setiap perintah dijawab pelan oleh TTS di telingamu, misalnya Mikrofon dimatikan atau Kode QR ditampilkan. Penonton tidak mendengar konfirmasi ini.",
            "Status live" to "Ucapkan status live. TTS menyebut durasi live, jumlah penonton TikTok dan YouTube, kondisi sambungan tiap platform, internet, baterai, dan suhu HP.",
            "Kartu komentar" to "Ucapkan tampilkan komentar terakhir, atau tampilkan komentar dari lalu nama penontonnya, misalnya tampilkan komentar dari Budi. Komentar muncul di layar siaran sebagai kartu putih khas Natara selama 10 detik. Ucapkan tutup komentar untuk menutupnya lebih cepat.",
            "Contoh perintah" to "Mulai live sekarang, akhiri live sekarang (ucapkan dua kali), status live, cek kesiapan, tampilkan komentar terakhir, tutup komentar, lewati hitung mundur, selesai menjawab, pertanyaan berikutnya, ulangi pertanyaan, tahan, lewati, poin berikutnya, tampilkan kode qr, tutup tampilan, kamera depan, kamera belakang, pindah ke (nama kamera), matikan mikrofon, nyalakan mikrofon, jeda layar, buka layar, putar musik, hentikan musik, undi pemenang, kuis berikutnya, lagu berikutnya, acara berikutnya, hasil polling, sudah berapa lama.",
            "Mengubah kalimat" to "Pengaturan, Perintah suara. Setiap perintah bisa diberi kalimat sendiri, satu per baris.",
        )),
        Guide("pause", "Jeda layar", "Kendali", listOf(
            "Fungsi" to "Menutup layar siaran sementara dengan gambar atau tulisan Sebentar ya. Mikrofon bisa ikut dibisukan. Gambar jeda tampil penuh mengikuti tampilan tegak atau mendatar.",
            "Cara" to "Tekan tombol jeda di layar live, atau ucapkan jeda layar. Ucapkan buka layar atau tekan tombolnya lagi untuk melanjutkan.",
            "Mengatur" to "Pengaturan, Alat live, bagian Jeda layar: tulisan, gambar dari galeri, dan Matikan mikrofon saat jeda.",
        )),
        Guide("touch_lock", "Kunci sentuhan", "Kendali", listOf(
            "Fungsi" to "Mengunci layar saat live supaya tidak tersentuh tanpa sengaja, misalnya saat HP dipegang atau ditaruh di tripod.",
            "Mengunci dan membuka" to "Tekan tombol gembok di layar live. Untuk membuka, tekan lama tombol Buka kunci sekitar 2 detik.",
        )),
        Guide("cues", "Getaran dan suara penanda", "Kendali", listOf(
            "Fungsi" to "HP bergetar, berbunyi, atau mengucapkan peringatan saat ada kejadian penting: hadiah besar, tamu masuk ruang tunggu, pesan tamu, koneksi putus, pertanyaan baru, follow baru, baterai atau suhu, dan tindakan moderator. Hanya kamu yang mendengar, penonton tidak.",
            "Mengatur" to "Pengaturan, Getar, suara & TTS per kejadian. Untuk setiap kejadian atur Getar, Pola getar, Suara, dan Ucapkan dengan TTS.",
        )),
        Guide("battery", "Peringatan baterai dan suhu", "Kendali", listOf(
            "Fungsi" to "Memberi tahu saat baterai hampir habis atau HP terlalu panas, supaya live tidak putus tiba-tiba.",
            "Mengatur" to "Pengaturan, Alat live, bagian Pengingat & peringatan: batas baterai (persen) dan batas suhu (derajat Celsius).",
        )),
        Guide("reminders", "Pengingat minum dan live sepi", "Kendali", listOf(
            "Minum" to "Mengingatkan minum dan istirahat setiap beberapa menit. Atur di Pengaturan, Alat live.",
            "Live sepi" to "Kalau beberapa menit tidak ada komentar, aplikasi memberi ide topik untuk mengajak penonton ngobrol.",
        )),
        Guide("nameplate", "Papan nama", "Tampilan siaran", listOf(
            "Fungsi" to "Nama dan keterangan, misalnya Natan, Host, tampil di siaran seperti di televisi.",
            "Mengatur" to "Pengaturan, Alat live, bagian Papan nama: nama, peran, letak (kiri bawah, kiri atas, kanan atas), lama tampil di awal live (0 = terus), dan papan nama untuk tamu.",
        )),
        Guide("screen_reader", "Mode pembaca layar (tunanetra)", "Aksesibilitas", listOf(
            "Fungsi" to "Kalau dinyalakan, semua bantuan suara aktif: catatan dibisikkan, peringatan dan status diucapkan pelan dan hanya kamu yang mendengar. Kalau dimatikan, semuanya tampil sebagai tulisan di layar.",
            "Mengubah" to "Menu Akun, Tampilan, Mode pembaca layar (tunanetra). Bisa juga saat live di Lainnya, Penanda & bantuan.",
            "Komentar" to "Membacakan komentar dengan TTS adalah pilihan terpisah, karena berguna juga untuk pengguna yang bisa melihat.",
            "TalkBack dan Jieshuo" to "Aplikasi ini bisa dipakai bersama TalkBack atau Jieshuo. Di layar live, TalkBack tidak membaca apa pun secara otomatis, supaya tidak bertabrakan dengan suara TTS aplikasi. TalkBack hanya membaca saat kamu menyentuh layar, misalnya sentuh baris paling atas untuk mendengar durasi, jumlah penonton, like, koneksi, dan baterai. Suara pembaca layar tidak ikut tersiar ke penonton.",
        )),

        // ---------------------------------------------------------------- Rekaman
        Guide("recordings", "Rekaman dan potongan otomatis", "Rekaman", listOf(
            "Rekaman" to "Setiap live direkam lengkap dari awal sampai akhir dan disimpan di memori aplikasi (tidak masuk galeri). Di tab Rekaman, rekaman lengkap ditandai tulisan Rekaman lengkap, dan potongan-potongannya ada di bawahnya. Perekaman bisa dimatikan di Lainnya, Rekam siaran ke HP.",
            "Potongan otomatis" to "Setelah live, selain rekaman lengkap, aplikasi membuat potongan otomatis per pertanyaan, per poin Catatan live, dan per tamu. Moderator yang ikut masuk tidak dibuatkan potongan.",
            "Menyimpan dan membagikan" to "Buka tab Rekaman. Ketuk rekaman atau potongan untuk memutarnya. Tekan Unduh untuk menyimpannya ke folder Download, Bagikan untuk mengirimnya, atau Hapus.",
        )),

        // ---------------------------------------------------------------- Sosial
        Guide("profile", "Profil dan halaman publik", "Sosial", listOf(
            "Mengisi profil" to "Menu Akun, Edit profil: tekan Ganti foto profil, isi nama, username (huruf kecil, angka, titik, garis bawah), bio, dan tautan YouTube, TikTok, Instagram, Facebook. Tekan Simpan profil.",
            "Halaman publik" to "Profilmu punya halaman web natara-studio.my.id/@username. Saat kamu live, halaman itu menampilkan tulisan Sedang live dan tombol menonton.",
            "Membagikan" to "Menu Akun, Bagikan profil.",
        )),
        Guide("follow", "Mengikuti kreator dan jadwal live", "Sosial", listOf(
            "Mengikuti" to "Menu Akun, Mengikuti. Ketik username kreator, tekan Cari, lalu Ikuti.",
            "Notifikasi" to "Kamu mendapat notifikasi saat kreator yang diikuti mulai live. Izinkan notifikasi kalau diminta.",
            "Jadwal live" to "Menu Akun, Jadwal live. Isi judul dan waktu, lalu Tambah jadwal. Jadwal tampil di halaman profilmu.",
        )),

        // ---------------------------------------------------------------- Akun
        Guide("account", "Akun: keluar, beralih, hapus", "Akun", listOf(
            "Keluar" to "Menu Akun, Keluar, lalu konfirmasi. Pengaturan di HP tetap ada.",
            "Beralih akun" to "Menu Akun, Beralih akun. Pilih akun yang pernah dipakai lalu Pakai akun ini, atau Tambah akun untuk login dengan akun lain.",
            "Hapus akun" to "Menu Akun, Hapus akun, lalu konfirmasi. Profil, username, foto, daftar ikuti, moderator, dan cadangan pengaturan dihapus permanen dan tidak bisa dikembalikan.",
        )),
        Guide("language_display", "Bahasa dan tampilan", "Akun", listOf(
            "Bahasa" to "Menu Akun, Pilihan bahasa. Bahasa Indonesia adalah bawaan. Ada bahasa dunia dan bahasa daerah. Terjemahan bahasa dunia diunduh sekali lalu bisa dipakai tanpa internet.",
            "Tampilan" to "Menu Akun, Tampilan: tema gelap atau terang, Huruf besar, dan Kontras tinggi. Perubahan langsung terlihat.",
        )),
        Guide("restricted", "Izin setelan terbatas", "Akun", listOf(
            "Kapan perlu" to "Kalau aplikasi dipasang dari file APK (bukan Play Store), Android 13 ke atas bisa memblokir beberapa izin, misalnya akses Jangan Ganggu dan aksesibilitas.",
            "Caranya" to "1. Menu Akun, Izin setelan terbatas, lalu Buka Info aplikasi.\n2. Tekan titik tiga di kanan atas.\n3. Pilih Izinkan setelan terbatas, lalu konfirmasi dengan sidik jari atau PIN.\n4. Kembali ke aplikasi dan beri izin yang diperlukan.",
        )),
        Guide("feedback", "Kirim saran dan masukan", "Akun", listOf(
            "Caranya" to "Menu Akun, Kirim saran & masukan. Pilih jenisnya (Saran, Masalah / error, Pertanyaan, atau Lainnya), tulis pesannya sejelas mungkin, lalu Kirim. Pesanmu langsung sampai ke pembuat aplikasi.",
            "Supaya cepat ditangani" to "Kalau melaporkan masalah, tulis apa yang kamu lakukan, apa yang terjadi, dan apa yang seharusnya terjadi. Versi aplikasi dan model HP ikut terkirim otomatis.",
        )),
        Guide("updates", "Pembaruan aplikasi", "Akun", listOf(
            "Otomatis" to "Saat ada versi baru, aplikasi menawarkan pembaruan. Ikuti petunjuknya untuk mengunduh, lalu pasang. Kalau diminta, izinkan aplikasi memasang pembaruan. Versi baru menimpa yang lama tanpa menghapus data.",
            "Manual" to "Pengaturan, Sistem & pembaruan, bagian Pembaruan, lalu tekan Cek pembaruan sekarang.",
        )),
    )

    val all: List<Guide> get() = tutorial + features

    // ------------------------------------------------------------------ Tentang pembuat
    const val CREATOR_NAME = "Natanel Liaha"
    const val CREATOR_ORIGIN = "Lahir di Manado, 26 Desember 2002"

    val creatorProfile: List<Pair<String, String>> = listOf(
        "Tentang pembuat" to "Natara Studio Live dibuat oleh Natanel Liaha, lahir di Manado pada 26 Desember 2002. " +
            "Natanel adalah seorang tunanetra yang ingin mengembangkan karya yang bermanfaat bagi banyak orang di media sosial, " +
            "khususnya bagi para live streamer yang hobi live dengan kebutuhannya masing-masing.",
        "Mengapa aplikasi ini dibuat" to "Banyak streamer hanya punya HP, sementara fitur live yang lengkap biasanya membutuhkan laptop atau komputer " +
            "dan beberapa aplikasi sekaligus. Natara Studio Live menyatukan semuanya di satu aplikasi: live ke banyak platform sekaligus, " +
            "komentar yang dibacakan, tamu live, filter, overlay, musik latar, kuis, giveaway, hingga rekaman yang dipotong otomatis. " +
            "Tujuannya supaya siapa pun bisa merasakan pengalaman live seperti memakai laptop, cukup dengan HP.",
        "Dibuat dengan aksesibilitas" to "Karena dibuat oleh seorang tunanetra, aplikasi ini dirancang agar nyaman dipakai dengan pembaca layar: " +
            "setiap tombol punya keterangan, ada mode bantuan suara, catatan bisa dibisikkan, dan peringatan bisa diucapkan. " +
            "Pengguna yang bisa melihat tetap mendapat tampilan yang modern dan rapi.",
        "Pesan untuk publik" to "Melalui aplikasi ini, Natanel ingin membuktikan bahwa penyandang disabilitas juga mampu menciptakan karya " +
            "yang bermanfaat bagi banyak orang. Keterbatasan bukan penghalang untuk berkarya, berbagi, dan memberi dampak.",
        "Harapan" to "Semoga Natara Studio Live membantu para streamer tampil lebih percaya diri, lebih dekat dengan penontonnya, " +
            "dan membuka kesempatan yang sama bagi siapa saja, termasuk teman-teman penyandang disabilitas, untuk berkarya di dunia live streaming.",
    )
}
