package com.willian.nextdownload.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.List
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import com.willian.nextdownload.MainViewModel
import com.willian.nextdownload.update.Updater

@Composable
fun Root(vm: MainViewModel, animate: Boolean) {
    var splash by rememberSaveable { mutableStateOf(animate) }
    AppTheme {
        if (splash) {
            Splash { splash = false }
        } else {
            BackHandler(enabled = vm.tab != 0) { vm.tab = if (vm.tab == 4) 3 else 0 }
            val badge = vm.release != null && Updater.hasBadge()
            Scaffold(bottomBar = {
                NavigationBar {
                    val tabs = listOf(
                        "Baixar" to Icons.Filled.Download, "Fila" to Icons.Filled.List,
                        "Biblioteca" to Icons.Filled.VideoLibrary, "Menu" to Icons.Filled.Menu,
                    )
                    tabs.forEachIndexed { i, (name, icon) ->
                        NavigationBarItem(
                            selected = vm.tab == i || (i == 3 && vm.tab == 4),
                            onClick = { vm.tab = i },
                            icon = {
                                BadgedBox(badge = { if (i == 3 && badge) Badge { Text("!") } }) { Icon(icon, null) }
                            },
                            label = { Text(name) },
                        )
                    }
                }
            }) { padding ->
                Box(Modifier.fillMaxSize().padding(padding)) {
                    when (vm.tab) {
                        0 -> HomeScreen(vm)
                        1 -> QueueScreen()
                        2 -> LibraryScreen()
                        3 -> MenuScreen(vm)
                        else -> UpdateScreen(vm)
                    }
                }
            }
        }
    }
}
