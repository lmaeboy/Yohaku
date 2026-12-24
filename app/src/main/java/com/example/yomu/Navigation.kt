package com.example.yomu

import androidx.compose.foundation.layout.padding
import androidx.compose.ui.draw.alpha
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bookmarks as FilledBookmarks
import androidx.compose.material.icons.filled.Explore as FilledExplore
import androidx.compose.material.icons.filled.Home as FilledHome
import androidx.compose.material.icons.filled.Tune as FilledTune
import androidx.compose.material.icons.outlined.Bookmarks as OutlinedBookmarks
import androidx.compose.material.icons.outlined.Explore as OutlinedExplore
import androidx.compose.material.icons.outlined.Home as OutlinedHome
import androidx.compose.material.icons.outlined.Tune as OutlinedTune
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.navigation3.ui.NavDisplay
import com.example.yomu.data.ThemePreferences
import com.example.yomu.data.network.NetworkMonitor
import com.example.yomu.ui.browse.BrowseScreen
import com.example.yomu.ui.detail.DetailScreen
import com.example.yomu.ui.home.HomeScreen
import com.example.yomu.ui.library.LibraryScreen
import com.example.yomu.ui.settings.SettingsScreen
import com.example.yomu.ui.viewer.ViewerScreen
import kotlinx.coroutines.launch

@Composable
fun MainNavigation(themePreferences: ThemePreferences) {
    val context = LocalContext.current
    val initialOnline = remember(context) { NetworkMonitor.isOnline(context) }
    val backStack = rememberNavBackStack(Home)
    var selectedTab by remember { mutableStateOf(0) }
    var isOnline by remember { mutableStateOf(initialOnline) }
    var downloadedOnly by rememberSaveable { mutableStateOf(!initialOnline) }
    val snackbarHostState = remember { SnackbarHostState() }
    val coroutineScope = rememberCoroutineScope()

    LaunchedEffect(context) {
        NetworkMonitor.observe(context).collect { online ->
            if (!online) downloadedOnly = true
            isOnline = online
        }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        bottomBar = {
            val currentRoute = backStack.lastOrNull()
            if (currentRoute is Home || currentRoute is Library || currentRoute is Browse || currentRoute is Settings) {
                NavigationBar {
                    NavigationBarItem(
                        selected = selectedTab == 0,
                        onClick = {
                            selectedTab = 0
                            backStack.clear()
                            backStack.add(Home)
                        },
                        icon = {
                            Icon(
                                if (selectedTab == 0) Icons.Filled.FilledHome else Icons.Outlined.OutlinedHome,
                                contentDescription = "Home"
                            )
                        },
                        label = { Text("Home") }
                    )
                    NavigationBarItem(
                        selected = selectedTab == 1,
                        onClick = {
                            selectedTab = 1
                            backStack.clear()
                            backStack.add(Library)
                        },
                        icon = {
                            Icon(
                                if (selectedTab == 1) Icons.Filled.FilledBookmarks else Icons.Outlined.OutlinedBookmarks,
                                contentDescription = "Library"
                            )
                        },
                        label = { Text("Library") }
                    )
                    NavigationBarItem(
                        selected = selectedTab == 2,
                        onClick = {
                            val onlineNow = NetworkMonitor.isOnline(context)
                            isOnline = onlineNow
                            if (onlineNow) {
                                selectedTab = 2
                                backStack.clear()
                                backStack.add(Browse)
                            } else {
                                downloadedOnly = true
                                coroutineScope.launch {
                                    snackbarHostState.showSnackbar("No internet connection. Tap Browse to retry.")
                                }
                            }
                        },
                        icon = {
                            Icon(
                                if (selectedTab == 2) Icons.Filled.FilledExplore else Icons.Outlined.OutlinedExplore,
                                contentDescription = "Browse",
                                modifier = Modifier.alpha(if (isOnline) 1f else 0.35f)
                            )
                        },
                        label = {
                            Text(
                                "Browse",
                                modifier = Modifier.alpha(if (isOnline) 1f else 0.35f)
                            )
                        }
                    )
                    NavigationBarItem(
                        selected = selectedTab == 3,
                        onClick = {
                            selectedTab = 3
                            backStack.clear()
                            backStack.add(Settings)
                        },
                        icon = {
                            Icon(
                                if (selectedTab == 3) Icons.Filled.FilledTune else Icons.Outlined.OutlinedTune,
                                contentDescription = "Settings"
                            )
                        },
                        label = { Text("Settings") }
                    )
                }
            }
        }
    ) { innerPadding ->
        NavDisplay(
            backStack = backStack,
            onBack = { backStack.removeLastOrNull() },
            modifier = Modifier.padding(innerPadding),
            entryProvider = entryProvider {
                entry<Home> {
                    HomeScreen(
                        downloadedOnly = downloadedOnly,
                        onMangaClick = { url -> backStack.add(Detail(url)) },
                        onContinueClick = { mangaUrl, chapterUrl -> backStack.add(Viewer(mangaUrl, chapterUrl)) }
                    )
                }
                entry<Library> {
                    LibraryScreen(
                        downloadedOnly = downloadedOnly,
                        onDownloadedOnlyChange = { downloadedOnly = it },
                        onMangaClick = { url -> backStack.add(Detail(url)) }
                    )
                }
                entry<Browse> {
                    BrowseScreen(
                        onMangaClick = { url -> backStack.add(Detail(url)) }
                    )
                }
                entry<Settings> {
                    SettingsScreen(themePreferences = themePreferences)
                }
                entry<Detail> {
                    DetailScreen(
                        mangaUrl = it.mangaUrl,
                        downloadedOnly = downloadedOnly,
                        isOnline = isOnline,
                        onBackClick = { backStack.removeLast() },
                        onChapterClick = { chapterUrl -> backStack.add(Viewer(it.mangaUrl, chapterUrl)) },
                        onMangaClick = { manga -> backStack.add(Detail(manga.url)) }
                    )
                }
                entry<Viewer> {
                    ViewerScreen(
                        mangaUrl = it.mangaUrl,
                        chapterUrl = it.chapterUrl,
                        downloadedOnly = downloadedOnly,
                        onBackClick = { backStack.removeLast() }
                    )
                }
            }
        )
    }
}
