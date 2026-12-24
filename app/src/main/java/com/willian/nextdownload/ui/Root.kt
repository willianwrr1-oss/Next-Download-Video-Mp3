package com.willian.nextdownload.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.List
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.PhotoLibrary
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
import com.willian.nextdownload.Tab
import com.willian.nextdownload.update.Updater

@Composable
fun Root(vm: MainViewModel, animate: Boolean) {
    var splash by rememberSaveable { mutableStateOf(animate) }
    AppTheme {
        if (splash) {
            Splash { splash = false }
        } else {
            BackHandler(enabled = vm.tab != Tab.HOME) { vm.tab = if (vm.tab == Tab.UPDATE) Tab.MENU else Tab.HOME }
            val badge = vm.release != null && Updater.hasBadge()
            Scaffold(bottomBar = {
                if (vm.tab != Tab.BROWSER) NavigationBar {
                    val tabs = listOf(
                        Triple(Tab.HOME, "Baixar", Icons.Filled.Download),
                        Triple(Tab.PHOTOS, "Fotos", Icons.Filled.PhotoLibrary),
                        Triple(Tab.QUEUE, "Fila", Icons.Filled.List),
                        Triple(Tab.LIBRARY, "Biblioteca", Icons.Filled.VideoLibrary),
                        Triple(Tab.MENU, "Menu", Icons.Filled.Menu),
                    )
                    tabs.forEach { (id, name, icon) ->
                        NavigationBarItem(
                            selected = vm.tab == id || (id == Tab.MENU && vm.tab == Tab.UPDATE),
                            onClick = { vm.tab = id },
                            icon = {
                                BadgedBox(badge = { if (id == Tab.MENU && badge) Badge { Text("!") } }) { Icon(icon, null) }
                            },
                            label = { Text(name, maxLines = 1, softWrap = false) },
                        )
                    }
                }
            }) { padding ->
                Box(Modifier.fillMaxSize().padding(padding)) {
                    when (vm.tab) {
                        Tab.HOME -> HomeScreen(vm)
                        Tab.PHOTOS -> PhotosScreen(vm)
                        Tab.QUEUE -> QueueScreen()
                        Tab.LIBRARY -> LibraryScreen()
                        Tab.MENU -> MenuScreen(vm)
                        Tab.INSTA -> InstaScreen(vm)
                        Tab.BROWSER -> BrowserScreen(vm)
                        else -> UpdateScreen(vm)
                    }
                }
            }
        }
    }
}
