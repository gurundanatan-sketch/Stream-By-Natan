package com.natan.streambynatan.ui

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Save
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.natan.streambynatan.ui.theme.Neon

/**
 * Tombol "Simpan" di kanan atas setiap halaman pengaturan.
 * Halaman yang punya isian belum tersimpan (mis. stream key) mendaftarkan cara menyimpannya
 * lewat [RegisterSave]; halaman yang langsung tersimpan cukup mendapat konfirmasi.
 */
class SaveRegistry {
    private val actions = LinkedHashSet<() -> Unit>()
    fun add(a: () -> Unit) { actions += a }
    fun remove(a: () -> Unit) { actions -= a }
    /** Menjalankan semua penyimpanan; mengembalikan true kalau ada yang disimpan. */
    fun saveAll(): Boolean { actions.toList().forEach { runCatching { it() } }; return actions.isNotEmpty() }
}

val LocalSaveRegistry = compositionLocalOf<SaveRegistry?> { null }

/** Mendaftarkan penyimpanan halaman ini ke tombol Simpan di kanan atas. */
@Composable
fun RegisterSave(save: () -> Unit) {
    val reg = LocalSaveRegistry.current ?: return
    val latest by rememberUpdatedState(save)
    DisposableEffect(reg) {
        val a: () -> Unit = { latest() }
        reg.add(a)
        onDispose { reg.remove(a) }
    }
}

/** Baris atas halaman: Kembali di kiri (kalau ada), Simpan di kanan. */
@Composable
fun PageTopBar(onBack: (() -> Unit)?, onSave: () -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        if (onBack != null) OutlinedButton(onClick = onBack, shape = RoundedCornerShape(16.dp), modifier = Modifier.heightIn(min = 52.dp)) {
            Icon(Icons.Filled.ArrowBack, null); Spacer(Modifier.width(6.dp)); Text("Kembali")
        }
        Spacer(Modifier.weight(1f))
        Button(onClick = onSave, shape = RoundedCornerShape(16.dp), modifier = Modifier.heightIn(min = 52.dp),
            colors = ButtonDefaults.buttonColors(containerColor = Neon.Cyan, contentColor = Neon.Void)) {
            Icon(Icons.Filled.Save, null); Spacer(Modifier.width(6.dp)); Text("Simpan")
        }
    }
}
