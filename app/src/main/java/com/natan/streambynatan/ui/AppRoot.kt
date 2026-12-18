package com.natan.streambynatan.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Sensors
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.SmartToy
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.collectAsState
import kotlinx.coroutines.launch
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import com.natan.streambynatan.core.Graph
import com.natan.streambynatan.data.SecureStore
import com.natan.streambynatan.ui.theme.AuroraBackground
import com.natan.streambynatan.ui.theme.Neon

@Composable
fun AppRoot(activity: MainActivity) {
    var tab by rememberSaveable { mutableStateOf(0) }
    var settingsPage by rememberSaveable { mutableStateOf<String?>(null) }
    var accountPage by rememberSaveable { mutableStateOf<String?>(null) }
    val appSettings by Graph.settings.state.collectAsState()
    var permsDone by rememberSaveable { mutableStateOf(activity.basicPermissionsGranted()) }
    var loggedIn by rememberSaveable { mutableStateOf(Graph.firebase.uid != null) }
    val snack = remember { SnackbarHostState() }
    val msg by activity.message
    LaunchedEffect(msg) { msg?.let { snack.showSnackbar(it); activity.message.value = null } }

    // Kunci Aplikasi (bawaan mati): sidik jari / PIN / kata sandi
    if (activity.locked.value) {
        AuroraBackground { Box(Modifier.fillMaxSize().statusBarsPadding()) { LockScreen(activity) } }
        return
    }

    // Tamu dari link undangan: langsung ke layar tamu (gratis, tanpa akun)
    activity.guestInvite.value?.let { inv ->
        AuroraBackground { Box(Modifier.statusBarsPadding()) { GuestJoinScreen(activity, inv) { activity.guestInvite.value = null } } }
        return
    }

    // 0) tutorial singkat & pilihan mode pembaca layar (hanya saat pertama kali)
    if (!appSettings.onboardingDone) {
        AuroraBackground { Box(Modifier.statusBarsPadding()) { TutorialScreen { Graph.settings.update { it.copy(onboardingDone = true) } } } }
        return
    }
    if (!appSettings.a11y.chosen) {
        AuroraBackground { Box(Modifier.statusBarsPadding()) { A11yChoiceScreen { } } }
        return
    }

    // 1) izin dulu, 2) login email/Google, 3) baru tampilan utama
    if (!permsDone) { AuroraBackground { androidx.compose.foundation.layout.Box(Modifier.statusBarsPadding()) { PermissionScreen(activity) { permsDone = true } } }; return }
    if (!loggedIn) { AuroraBackground { androidx.compose.foundation.layout.Box(Modifier.statusBarsPadding()) { LoginScreen(activity) { loggedIn = true; Graph.social.onSignedIn() } } }; return }

    // Di tab selain Live, tombol kembali pindah ke tab Live dulu (bukan keluar aplikasi)
    BackHandler(enabled = tab != 0 && settingsPage == null && accountPage == null) { tab = 0; settingsPage = null }
    BackHandler(enabled = settingsPage != null || accountPage != null) {
        if (accountPage != null) accountPage = if (accountPage == "menu") null else "menu" else settingsPage = null
    }

    // Menu akun (ikon kanan atas halaman utama)
    accountPage?.let { page ->
        AuroraBackground { Box(Modifier.fillMaxSize().statusBarsPadding()) {
            AccountScreen(activity, page, go = { accountPage = it }, onClose = { accountPage = null }, onSignedOut = { accountPage = null; loggedIn = false })
        } }
        return
    }

    // Pindah tab atas permintaan halaman lain (mis. tombol "Buka tab Kunci API")
    val wantTab by activity.requestTab
    LaunchedEffect(wantTab) { wantTab?.let { tab = it; settingsPage = null; activity.requestTab.value = null } }

    // Pintasan ikon aplikasi: Panduan / Pengaturan
    val shortcut by activity.shortcutPage
    LaunchedEffect(shortcut) {
        when (shortcut) {
            "guides" -> accountPage = "about"
            "settings" -> { tab = 4; settingsPage = null }
        }
        activity.shortcutPage.value = null
    }

    // Undangan moderator dari link
    val profileLink by activity.profileLink
    LaunchedEffect(profileLink, loggedIn) { if (profileLink != null && loggedIn) accountPage = "following" }
    activity.modInvite.value?.let { (hostUid, code) ->
        val scope = androidx.compose.runtime.rememberCoroutineScope()
        AlertDialog(
            onDismissRequest = { activity.modInvite.value = null },
            title = { Text("Undangan moderator") },
            text = { Text("Kamu diundang menjadi moderator live. Moderator bisa mengelola tamu, membisukan penonton, dan mengatur antrean pertanyaan. Terima?") },
            confirmButton = { TextButton(onClick = {
                activity.modInvite.value = null
                scope.launch { activity.message.value = Graph.social.acceptModeratorInvite(hostUid, code) ?: "Kamu sekarang moderator. Buka Akun, Panel moderator saat host live." }
            }) { Text("Terima") } },
            dismissButton = { TextButton(onClick = { activity.modInvite.value = null }) { Text("Tolak") } },
        )
    }

    Scaffold(
        containerColor = Neon.Void,
        snackbarHost = { SnackbarHost(snack) },
        bottomBar = {
            val liveNow by com.natan.streambynatan.live.LiveBus.stats.collectAsState()
            if (!(liveNow.isLive && tab == 0)) NavigationBar(containerColor = Neon.Deep) {
                val str by com.natan.streambynatan.features.I18n.strings.collectAsState()
                listOf(
                    Triple(str["nav_live"] ?: "Live", Icons.Filled.Sensors, 0),
                    Triple(str["nav_studio"] ?: "Studio AI", Icons.Filled.AutoFixHigh, 1),
                    Triple(str["nav_keys"] ?: "Kunci API", Icons.Filled.Key, 2),
                    Triple(str["nav_assistant"] ?: "Asisten AI", Icons.Filled.SmartToy, 3),
                    Triple(str["nav_settings"] ?: "Pengaturan", Icons.Filled.Settings, 4),
                ).forEach { (label, icon, i) ->
                    NavigationBarItem(
                        selected = tab == i, onClick = { tab = i; if (i != 4) settingsPage = null },
                        icon = { Icon(icon, null) }, label = { Text(label, maxLines = 1, style = androidx.compose.material3.MaterialTheme.typography.labelSmall) },
                        colors = NavigationBarItemDefaults.colors(selectedIconColor = Neon.Void, indicatorColor = Neon.Cyan,
                            selectedTextColor = Neon.Cyan, unselectedIconColor = Neon.Muted, unselectedTextColor = Neon.Muted),
                    )
                }
            }
        },
    ) { pad ->
        AuroraBackground(Modifier.padding(pad)) {
            Box(Modifier.fillMaxSize().statusBarsPadding()) {
                when (tab) {
                    0 -> LiveScreen(activity, openAccount = { accountPage = it }, openSettings = { p ->
                        when (p) { "gemini" -> tab = 3; "studio_ai" -> tab = 1; else -> { tab = 4; settingsPage = p } }
                    })
                    1 -> StudioAiTab(activity)
                    2 -> KeyMakerScreen(activity)
                    3 -> AssistantTab(activity)
                    else -> if (settingsPage == null) SettingsHome { p ->
                        when (p) { "gemini" -> tab = 3; "studio_ai" -> tab = 1; else -> settingsPage = p }
                    } else SettingsPage(activity, settingsPage!!) { settingsPage = null }
                }
            }
        }
    }

    // Deteksi key TikTok di clipboard: tanya Ya/Tidak
    activity.clipboardKey.value?.let { key ->
        AlertDialog(
            onDismissRequest = { activity.clipboardKey.value = null },
            title = { Text("Key TikTok terdeteksi") },
            text = { Text("Ada teks di clipboard yang mirip stream key TikTok. Pakai sebagai key TikTok untuk live ini?") },
            confirmButton = { TextButton(onClick = {
                Graph.secure.put(SecureStore.TIKTOK_KEY, key); activity.clipboardKey.value = null
                activity.message.value = "Key TikTok disimpan."
            }) { Text("Ya") } },
            dismissButton = { TextButton(onClick = { activity.clipboardKey.value = null }) { Text("Tidak") } },
        )
    }

    // Kunci Gemini / Groq terdeteksi di papan klip
    activity.aiClipboardKey.value?.let { (kind, key) ->
        val scope2 = androidx.compose.runtime.rememberCoroutineScope()
        val label = when (kind) { "groq" -> "Groq (cadangan)"; "euler" -> "Euler Stream (komentar TikTok)"; else -> "Gemini" }
        AlertDialog(
            onDismissRequest = { activity.aiClipboardKey.value = null },
            title = { Text("Kunci $label terdeteksi") },
            text = { Text("Ada kunci $label yang baru disalin. Simpan sebagai kunci $label di HP ini lalu uji?") },
            confirmButton = { TextButton(onClick = {
                activity.aiClipboardKey.value = null
                Graph.secure.put(when (kind) { "groq" -> SecureStore.GROQ_API_KEY; "euler" -> SecureStore.EULER_API_KEY; else -> SecureStore.GEMINI_API_KEY }, key)
                if (kind == "euler") { activity.expectEulerUntil = 0L; Graph.secure.put("euler_from_creator", "") }
                activity.keySaved.value++
                activity.message.value = "Kunci $label disimpan. Menguji…"
                scope2.launch {
                    activity.message.value = if (kind == "euler") com.natan.streambynatan.features.EulerKey.message(com.natan.streambynatan.features.EulerKey.test(key))
                    else runCatching {
                        if (kind == "groq") com.natan.streambynatan.features.Groq.test() else com.natan.streambynatan.features.Gemini.test()
                        "Kunci $label berhasil dan siap dipakai."
                    }.getOrElse { if (kind == "groq") "Kunci Groq tersimpan, tapi uji gagal. Periksa kuncinya." else com.natan.streambynatan.features.Gemini.friendly(it) }
                }
            }) { Text("Ya, simpan") } },
            dismissButton = { TextButton(onClick = { activity.aiClipboardKey.value = null }) { Text("Tidak") } },
        )
    }

    activity.updateAvailable.value?.let { rel ->
        AlertDialog(
            onDismissRequest = { activity.updateAvailable.value = null },
            title = { Text("Ada versi baru") },
            text = { Text("${rel.name} sudah tersedia. Mau dipasang?") },
            confirmButton = { TextButton(onClick = { activity.updateAvailable.value = null; activity.installUpdate(rel) }) { Text("Ya") } },
            dismissButton = { TextButton(onClick = { activity.updateAvailable.value = null }) { Text("Nanti") } },
        )
    }
}

@Composable
fun ScreenColumn(content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit) {
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 18.dp, vertical = 12.dp),
        verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(14.dp),
        content = content,
    )
}
