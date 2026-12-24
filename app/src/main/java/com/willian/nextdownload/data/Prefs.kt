package com.willian.nextdownload.data

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlin.properties.ReadWriteProperty
import kotlin.reflect.KProperty

/** Ajustes salvos. Cada valor também é estado do Compose, então a tela se atualiza sozinha. */
object Prefs {
    private lateinit var sp: SharedPreferences

    fun init(context: Context) {
        sp = context.getSharedPreferences("ajustes", Context.MODE_PRIVATE)
    }

    private class Saved<T : Any>(val default: T) : ReadWriteProperty<Any?, T> {
        private var state by mutableStateOf<T?>(null)

        @Suppress("UNCHECKED_CAST")
        override fun getValue(thisRef: Any?, property: KProperty<*>): T =
            state ?: (sp.all[property.name] as? T ?: default)

        override fun setValue(thisRef: Any?, property: KProperty<*>, value: T) {
            state = value
            val e = sp.edit()
            when (value) {
                is String -> e.putString(property.name, value)
                is Boolean -> e.putBoolean(property.name, value)
                is Long -> e.putLong(property.name, value)
                is Int -> e.putInt(property.name, value)
            }
            e.apply()
        }
    }

    /** system | light | dark */
    var theme by Saved("system")
    /** media | downloads | custom */
    var dest by Saved("media")
    var treeUri by Saved("")
    /** Fotos: media | downloads | custom */
    var photoDest by Saved("media")
    var photoTree by Saved("")
    var kind by Saved("AUDIO")
    var videoQuality by Saved("best")
    var audioQuality by Saved("192")
    /** Páginas do Instagram salvas, uma por linha. */
    var instaPages by Saved("")

    /** Downloads ao mesmo tempo, de 1 a 5. */
    var parallel by Saved(1)
    var wifiOnly by Saved(false)
    var autoEngine by Saved(true)
    var engineChecked by Saved(0L)

    /** manual | open | daily | weekly */
    var updFreq by Saved("daily")
    var updHour by Saved(9)
    var updLast by Saved(0L)
    var updFound by Saved("")
    var updIgnored by Saved(0L)

    var history by Saved("[]")
}
