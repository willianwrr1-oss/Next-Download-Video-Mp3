package com.willian.nextdownload.download

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * Mantém até [limit] tarefas em andamento. O limite é relido a cada passo: aumentar abre vagas na hora
 * (basta chamar [fill]) e diminuir não interrompe o que já começou.
 */
class Pool(
    private val scope: CoroutineScope,
    private val limit: () -> Int,
    private val next: (active: Set<String>) -> String?,
    private val work: (String) -> Unit,
    private val idle: () -> Unit,
) {
    private val active = LinkedHashSet<String>()

    @Synchronized
    fun fill() {
        while (active.size < limit().coerceAtLeast(1)) {
            val id = next(active) ?: break
            active += id
            scope.launch {
                try {
                    work(id)
                } finally {
                    finished(id)
                }
            }
        }
        if (active.isEmpty()) idle()
    }

    @Synchronized
    private fun finished(id: String) {
        active -= id
        fill()
    }
}
