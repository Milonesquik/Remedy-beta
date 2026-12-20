package com.projectdeathwish.remedy.ui.navigation

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Explore
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.Search
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.navigation3.runtime.NavKey
import kotlinx.serialization.Serializable

/** Destinos de Navigation 3. */
@Serializable data object ExploreKey : NavKey
@Serializable data object LibraryKey : NavKey
@Serializable data object SearchKey : NavKey
@Serializable data object SettingsKey : NavKey

/** Pestañas de la barra inferior flotante. */
enum class TopTab(val key: NavKey, val label: String, val icon: ImageVector) {
    Explore(ExploreKey, "Explorar", Icons.Rounded.Explore),
    Library(LibraryKey, "Biblioteca", Icons.Rounded.LibraryMusic),
    Search(SearchKey, "Buscar", Icons.Rounded.Search),
}
