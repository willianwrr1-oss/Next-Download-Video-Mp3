package com.willian.nextdownload.data

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.io.File

/**
 * Páginas do Instagram que o usuário salvou.
 *
 * A lista é gravada em três lugares ao mesmo tempo (arquivo próprio, preferências "paginas" e o
 * campo antigo `Prefs.instaPages`) e lida pela união dos três. Assim, se um deles for perdido,
 * as páginas voltam dos outros. Toda gravação é imediata (`commit`) e conferida depois.
 */
object SavedPages {
    private const val FILE = "paginas_instagram.txt"
    private lateinit var dir: File
    private lateinit var sp: SharedPreferences

    /** Nomes sem "@", em minúsculas e em ordem alfabética. Também é estado do Compose. */
    var list by mutableStateOf<List<String>>(emptyList())
        private set

    fun init(context: Context) {
        dir = context.filesDir
        sp = context.getSharedPreferences("paginas", Context.MODE_PRIVATE)
        val fromFile = runCatching { File(dir, FILE).readText() }.getOrDefault("")
        val fromPrefs = sp.getString("lista", "").orEmpty()
        list = listOf(fromFile, fromPrefs, Prefs.instaPages)
            .flatMap { it.split('\n') }
            .map { clean(it) }
            .filter { it.isNotEmpty() }
            .distinct()
            .sorted()
        if (list.isNotEmpty()) persist(list)
    }

    private fun clean(name: String) = name.trim().removePrefix("@").lowercase()

    fun has(user: String): Boolean = clean(user) in list

    /** Salva a página ou, se já estava salva, remove. Devolve false se não conseguiu gravar. */
    fun toggle(user: String): Boolean {
        val name = clean(user)
        if (name.isEmpty()) return false
        val next = if (name in list) list - name else (list + name).sorted()
        list = next
        return persist(next)
    }

    private fun persist(items: List<String>): Boolean {
        val text = items.joinToString("\n")
        Prefs.instaPages = text
        sp.edit().putString("lista", text).commit()
        runCatching { File(dir, FILE).writeText(text) }
        val inFile = runCatching { File(dir, FILE).readText() == text }.getOrDefault(false)
        val inPrefs = sp.getString("lista", "").orEmpty() == text
        return inFile || inPrefs
    }
}
