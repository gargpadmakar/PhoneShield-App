package com.padmakar.phonesehield.ui.navigation

import androidx.annotation.StringRes
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Assessment
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.outlined.Assessment
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.ui.graphics.vector.ImageVector
import com.example.R
import kotlinx.serialization.Serializable

sealed interface PhoneShieldRoute {
    @Serializable
    data object HomeDashboard : PhoneShieldRoute

    @Serializable
    data object ActivityHistory : PhoneShieldRoute

    @Serializable
    data object IntruderGallery : PhoneShieldRoute

    @Serializable
    data object Reports : PhoneShieldRoute

    @Serializable
    data object Settings : PhoneShieldRoute

    @Serializable
    data object EdrCenter : PhoneShieldRoute

    @Serializable
    data object UserManual : PhoneShieldRoute

    @Serializable
    data object ScreenTimeDetail : PhoneShieldRoute

    @Serializable
    data object PermissionAudit : PhoneShieldRoute
}

enum class TopLevelDestination(
    val route: PhoneShieldRoute,
    @StringRes val labelRes: Int,
    @StringRes val subtitleRes: Int,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val testTag: String,
) {
    HOME(
        route = PhoneShieldRoute.HomeDashboard,
        labelRes = R.string.nav_dashboard,
        subtitleRes = R.string.subtitle_dashboard,
        selectedIcon = Icons.Filled.Shield,
        unselectedIcon = Icons.Outlined.Shield,
        testTag = "nav_tab_dashboard",
    ),
    HISTORY(
        route = PhoneShieldRoute.ActivityHistory,
        labelRes = R.string.nav_history,
        subtitleRes = R.string.subtitle_history,
        selectedIcon = Icons.Filled.History,
        unselectedIcon = Icons.Outlined.History,
        testTag = "nav_tab_history",
    ),
    GALLERY(
        route = PhoneShieldRoute.IntruderGallery,
        labelRes = R.string.nav_gallery,
        subtitleRes = R.string.subtitle_gallery,
        selectedIcon = Icons.Filled.PhotoLibrary,
        unselectedIcon = Icons.Outlined.PhotoLibrary,
        testTag = "nav_tab_gallery",
    ),
    REPORTS(
        route = PhoneShieldRoute.Reports,
        labelRes = R.string.nav_reports,
        subtitleRes = R.string.subtitle_reports,
        selectedIcon = Icons.Filled.Assessment,
        unselectedIcon = Icons.Outlined.Assessment,
        testTag = "nav_tab_reports",
    ),
    SETTINGS(
        route = PhoneShieldRoute.Settings,
        labelRes = R.string.nav_settings,
        subtitleRes = R.string.subtitle_settings,
        selectedIcon = Icons.Filled.Settings,
        unselectedIcon = Icons.Outlined.Settings,
        testTag = "nav_tab_settings",
    ),
}
