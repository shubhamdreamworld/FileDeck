package com.biofield.filemanager.ui.nav

import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.PieChart
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.PieChart
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.toRoute
import com.biofield.filemanager.R
import com.biofield.filemanager.ui.archive.ArchiveScreen
import com.biofield.filemanager.ui.browse.BrowseScreen
import com.biofield.filemanager.ui.category.CategoryScreen
import com.biofield.filemanager.ui.home.HomeScreen
import com.biofield.filemanager.ui.onboarding.OnboardingScreen
import com.biofield.filemanager.ui.operations.OperationsScreen
import com.biofield.filemanager.ui.search.SearchScreen
import com.biofield.filemanager.ui.settings.SettingsScreen
import com.biofield.filemanager.ui.storage.DuplicatesScreen
import com.biofield.filemanager.ui.storage.EmptyFoldersScreen
import com.biofield.filemanager.ui.storage.LargeFilesScreen
import com.biofield.filemanager.ui.storage.StorageScreen
import com.biofield.filemanager.ui.trash.TrashScreen
import com.biofield.filemanager.ui.viewer.ImageViewerScreen
import com.biofield.filemanager.ui.viewer.TextViewerScreen
import kotlin.reflect.KClass

private data class TopDest(val route: Any, val cls: KClass<*>, val label: Int, val selected: ImageVector, val unselected: ImageVector)

private val topDestinations = listOf(
    TopDest(HomeRoute, HomeRoute::class, R.string.nav_home, Icons.Filled.Home, Icons.Outlined.Home),
    TopDest(BrowseRoute(), BrowseRoute::class, R.string.nav_browse, Icons.Filled.Folder, Icons.Outlined.Folder),
    TopDest(SearchRoute, SearchRoute::class, R.string.nav_search, Icons.Filled.Search, Icons.Outlined.Search),
    TopDest(StorageRoute, StorageRoute::class, R.string.nav_storage, Icons.Filled.PieChart, Icons.Outlined.PieChart),
)

@Composable
fun AppNavHost(navController: NavHostController, startAtOnboarding: Boolean, onRequestAccess: () -> Unit) {
    val backStack by navController.currentBackStackEntryAsState()
    val dest = backStack?.destination
    val isTop = topDestinations.any { d -> dest?.hasRoute(d.cls) == true }

    fun navigateTop(route: Any) {
        navController.navigate(route) {
            popUpTo(navController.graph.findStartDestination().id) { saveState = true }
            launchSingleTop = true
            restoreState = true
        }
    }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val wide = maxWidth >= 600.dp
        Row(Modifier.fillMaxSize()) {
            if (isTop && wide) {
                NavigationRail {
                    topDestinations.forEach { d ->
                        val selected = dest?.hasRoute(d.cls) == true
                        NavigationRailItem(
                            selected = selected,
                            onClick = { navigateTop(d.route) },
                            icon = { Icon(if (selected) d.selected else d.unselected, contentDescription = null) },
                            label = { Text(stringResource(d.label)) },
                        )
                    }
                }
            }
            Scaffold(
                bottomBar = {
                    if (isTop && !wide) {
                        NavigationBar {
                            topDestinations.forEach { d ->
                                val selected = dest?.hasRoute(d.cls) == true
                                NavigationBarItem(
                                    selected = selected,
                                    onClick = { navigateTop(d.route) },
                                    icon = { Icon(if (selected) d.selected else d.unselected, contentDescription = null) },
                                    label = { Text(stringResource(d.label)) },
                                )
                            }
                        }
                    }
                },
                contentWindowInsets = androidx.compose.foundation.layout.WindowInsets(0, 0, 0, 0),
            ) { padding ->
                NavHost(
                    navController = navController,
                    startDestination = if (startAtOnboarding) OnboardingRoute else HomeRoute,
                    modifier = Modifier.padding(padding).consumeWindowInsets(padding),
                ) {
                    composable<OnboardingRoute> {
                        OnboardingScreen(onDone = { navController.navigate(HomeRoute) { popUpTo<OnboardingRoute> { inclusive = true } } })
                    }
                    composable<HomeRoute> {
                        HomeScreen(
                            onCategory = { c -> if (c == HomeCategory.BROWSE) navigateTop(BrowseRoute()) else navController.navigate(CategoryRoute(c.name)) },
                            onBrowse = { path -> navController.navigate(BrowseRoute(path)) },
                            onOpenFile = { e -> navController.navigate(BrowseRoute(e.parentPath)) },
                            onSearch = { navigateTop(SearchRoute) },
                            onTrash = { navController.navigate(TrashRoute) },
                            onSettings = { navController.navigate(SettingsRoute) },
                            onGrantAccess = onRequestAccess,
                        )
                    }
                    composable<BrowseRoute> { entry ->
                        val route = entry.toRoute<BrowseRoute>()
                        BrowseScreen(navController, initialPath = route.path, onOpenSettings = { navController.navigate(SettingsRoute) })
                    }
                    composable<SearchRoute> { SearchScreen(navController) }
                    composable<StorageRoute> {
                        StorageScreen(
                            navController,
                            onLargeFiles = { navController.navigate(LargeFilesRoute) },
                            onDuplicates = { navController.navigate(DuplicatesRoute) },
                            onEmptyFolders = { navController.navigate(EmptyFoldersRoute) },
                            onTrash = { navController.navigate(TrashRoute) },
                            onSettings = { navController.navigate(SettingsRoute) },
                        )
                    }
                    composable<CategoryRoute> { CategoryScreen(navController) }
                    composable<LargeFilesRoute> { LargeFilesScreen(navController) }
                    composable<DuplicatesRoute> { DuplicatesScreen(navController) }
                    composable<EmptyFoldersRoute> { EmptyFoldersScreen(navController) }
                    composable<TrashRoute> { TrashScreen(navController) }
                    composable<OperationsRoute> { OperationsScreen(navController) }
                    composable<SettingsRoute> { SettingsScreen(navController) }
                    composable<ImageViewerRoute> { entry -> ImageViewerScreen(navController, entry.toRoute<ImageViewerRoute>().path) }
                    composable<TextViewerRoute> { entry -> TextViewerScreen(navController, entry.toRoute<TextViewerRoute>().path) }
                    composable<ArchiveRoute> { ArchiveScreen(navController) }
                }
            }
        }
    }
}
