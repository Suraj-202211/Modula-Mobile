package com.movtery.zalithlauncher.ui.navigation

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.compose.currentBackStackEntryAsState
import com.modulamobile.ui.theme.*

sealed class ModulaScreen(val route: String, val title: String, val icon: ImageVector) {
    object Home : ModulaScreen("home", "Home", Icons.Rounded.Home)
    object Versions : ModulaScreen("versions", "Versions", Icons.Rounded.Inventory2)
    object Library : ModulaScreen("library", "Library", Icons.Rounded.Extension)
    object More : ModulaScreen("more", "More", Icons.Rounded.Menu)
}

val bottomNavItems = listOf(
    ModulaScreen.Home,
    ModulaScreen.Versions,
    ModulaScreen.Library,
    ModulaScreen.More
)

@Composable
fun ModulaBottomNavigation(navController: NavHostController) {
    val navBackStackEntry by navController.currentBackStackEntryAsState()
    val currentDestination = navBackStackEntry?.destination

    Column(modifier = Modifier.fillMaxWidth()) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(1.dp)
                .background(AuroraBorderSubtle)
        )

        NavigationBar(
            containerColor = AuroraBg1,
            tonalElevation = 0.dp,
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .height(68.dp)
        ) {
            bottomNavItems.forEach { screen ->
                val selected = currentDestination?.hierarchy?.any { dest ->
                    val r = dest.route ?: return@any false
                    when (screen) {
                        ModulaScreen.Home -> r == "home"
                        ModulaScreen.Versions -> r == "versions"
                        ModulaScreen.Library -> r == "library" || r.startsWith("library/") || r == "mods" || r == "modpacks"
                        ModulaScreen.More -> r == "more" || r.startsWith("more/") || r == "profile" || r == "settings"
                    }
                } == true

                NavigationBarItem(
                    icon = {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center,
                            modifier = Modifier.size(width = 48.dp, height = 40.dp)
                        ) {
                            if (selected) {
                                Box(
                                    modifier = Modifier
                                        .width(28.dp)
                                        .height(2.dp)
                                        .background(com.modulamobile.ui.theme.ModulaGreen)
                                )
                                Spacer(modifier = Modifier.height(6.dp))
                            } else {
                                Spacer(modifier = Modifier.height(8.dp))
                            }
                            Icon(
                                imageVector = screen.icon,
                                contentDescription = screen.title,
                                modifier = Modifier.size(24.dp)
                            )
                        }
                    },
                    label = {
                        Text(
                            text = screen.title,
                            style = ModulaTypography.labelSmall.copy(
                                fontSize = 12.sp,
                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium
                            ),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    selected = selected,
                    colors = NavigationBarItemDefaults.colors(
                        selectedIconColor = com.modulamobile.ui.theme.ModulaGreen,
                        unselectedIconColor = AuroraTextMuted,
                        selectedTextColor = com.modulamobile.ui.theme.ModulaGreen,
                        unselectedTextColor = AuroraTextMuted,
                        indicatorColor = androidx.compose.ui.graphics.Color.Transparent
                    ),
                    onClick = {
                        navController.navigate(screen.route) {
                            popUpTo(navController.graph.findStartDestination().id) {
                                saveState = true
                            }
                            launchSingleTop = true
                            restoreState = true
                        }
                    }
                )
            }
        }
    }
}
