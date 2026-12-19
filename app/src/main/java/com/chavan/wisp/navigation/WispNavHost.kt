package com.chavan.wisp.navigation

import androidx.annotation.StringRes
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import com.chavan.wisp.R
import com.chavan.wisp.core.designsystem.theme.LocalGroupedColors
import com.chavan.wisp.feature.activity.presentation.ActivityScreen
import com.chavan.wisp.feature.home.presentation.HomeScreen
import com.chavan.wisp.feature.settings.presentation.SettingsScreen
import kotlinx.serialization.Serializable
import kotlin.reflect.KClass

@Serializable data object HomeRoute
@Serializable data class ActivityRoute(val openTaskId: Long? = null)
@Serializable data class SettingsRoute(val openKey: Boolean = false)

private enum class Tab(@StringRes val label: Int, val selected: ImageVector, val unselected: ImageVector, val route: Any, val type: KClass<*>) {
    HOME(R.string.tab_home, Icons.Rounded.Home, Icons.Outlined.Home, HomeRoute, HomeRoute::class),
    ACTIVITY(R.string.tab_activity, Icons.Rounded.History, Icons.Outlined.History, ActivityRoute(), ActivityRoute::class),
    SETTINGS(R.string.tab_settings, Icons.Rounded.Settings, Icons.Outlined.Settings, SettingsRoute(), SettingsRoute::class),
}

/** Each tab keeps its own back stack; never navigate() straight to a tab route. */
private fun NavHostController.navigateToTab(route: Any) = navigate(route) {
    popUpTo(graph.findStartDestination().id) { saveState = true }
    launchSingleTop = true
    restoreState = true
}

@Composable
fun WispNavHost(openSettings: Boolean = false) {
    val nav = rememberNavController()
    val entry by nav.currentBackStackEntryAsState()
    val haptic = LocalHapticFeedback.current

    Scaffold(
        containerColor = LocalGroupedColors.current.screen,
        bottomBar = {
            Column {
                HorizontalDivider(thickness = 0.5.dp, color = MaterialTheme.colorScheme.outlineVariant)
                NavigationBar(containerColor = LocalGroupedColors.current.card, tonalElevation = 0.dp) {
                    Tab.entries.forEach { tab ->
                        val selected = entry?.destination?.hasRoute(tab.type) == true
                        NavigationBarItem(
                            selected = selected,
                            onClick = {
                                haptic.performHapticFeedback(HapticFeedbackType.SegmentTick)
                                nav.navigateToTab(tab.route)
                            },
                            icon = { Icon(if (selected) tab.selected else tab.unselected, contentDescription = null) },
                            label = { Text(stringResource(tab.label)) },
                            colors = NavigationBarItemDefaults.colors(
                                selectedIconColor = MaterialTheme.colorScheme.primary,
                                selectedTextColor = MaterialTheme.colorScheme.primary,
                                indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                            ),
                        )
                    }
                }
            }
        },
    ) { padding ->
        NavHost(
            nav,
            startDestination = if (openSettings) SettingsRoute() else HomeRoute,
            enterTransition = { fadeIn(tween(220)) },
            exitTransition = { fadeOut(tween(220)) },
            modifier = Modifier.fillMaxSize().padding(bottom = padding.calculateBottomPadding()),
        ) {
            composable<HomeRoute> {
                HomeScreen(
                    onAddKey = { nav.navigateToTab(SettingsRoute(openKey = true)) },
                    onSeeAll = { nav.navigateToTab(ActivityRoute()) },
                    onOpenTask = { nav.navigateToTab(ActivityRoute(openTaskId = it.id)) },
                )
            }
            composable<ActivityRoute> { ActivityScreen(it.toRoute<ActivityRoute>().openTaskId) }
            composable<SettingsRoute> { SettingsScreen(it.toRoute<SettingsRoute>().openKey) }
        }
    }
}
