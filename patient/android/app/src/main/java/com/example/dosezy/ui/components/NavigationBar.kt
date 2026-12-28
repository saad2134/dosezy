/*
 * Copyright (c) 2026 Saad <reach.saad@outlook.com> (@saad2134)
 * Licensed under the MIT License. See LICENSE in the project root for license information.
 */

package com.example.dosezy.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsBottomHeight
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Medication
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.navigation.NavController
import androidx.navigation.NavDestination
import androidx.navigation.NavGraph.Companion.findStartDestination

data class BottomNavItem(
    val title: String,
    val icon: ImageVector,
    val route: String
)

@Composable
fun CustomNavigationBar(
    navController: NavController,
    currentDestination: NavDestination?,
    modifier: Modifier = Modifier,
    hideAddButton: Boolean = false
) {
    val navItems = listOf(
        BottomNavItem(androidx.compose.ui.res.stringResource(com.example.dosezy.R.string.nav_home), Icons.Default.Home, "home"),
        BottomNavItem(androidx.compose.ui.res.stringResource(com.example.dosezy.R.string.nav_schedule), Icons.Default.CalendarMonth, "schedule"),
        BottomNavItem(androidx.compose.ui.res.stringResource(com.example.dosezy.R.string.nav_add), Icons.Default.Add, "add_med"),
        BottomNavItem(androidx.compose.ui.res.stringResource(com.example.dosezy.R.string.nav_medicines), Icons.Default.Medication, "medicines"),
        BottomNavItem(androidx.compose.ui.res.stringResource(com.example.dosezy.R.string.nav_menu), Icons.Default.Menu, "menu")
    )

    val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val borderColor = if (isDark) Color(0xFF303235) else Color(0xFFD1D5DB)

    val shape = RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp)
    // Guard: Reuse cached Path to eliminate per-frame heap allocations during drawing on older GPUs
    val borderPath = remember { Path() }

    androidx.compose.material3.Surface(
        modifier = modifier.fillMaxWidth(),
        color = Color.Transparent,
        tonalElevation = 0.dp
    ) {
        Column(
            modifier = Modifier.fillMaxWidth()
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(70.dp)
            ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .clip(shape)
                .background(MaterialTheme.colorScheme.surface)
                .drawBehind {
                    val strokeWidth = 1.dp.toPx()
                    val r = 16.dp.toPx()
                    borderPath.reset()
                    borderPath.apply {
                        moveTo(0f, r)
                        arcTo(Rect(0f, 0f, r * 2, r * 2), startAngleDegrees = 180f, sweepAngleDegrees = 90f, forceMoveTo = false)
                        lineTo(size.width - r, 0f)
                        arcTo(Rect(size.width - r * 2, 0f, size.width, r * 2), startAngleDegrees = 270f, sweepAngleDegrees = 90f, forceMoveTo = false)
                        lineTo(size.width, r)
                    }
                    drawPath(path = borderPath, color = borderColor, style = Stroke(width = strokeWidth))
                }
                // Guard: Clear landscape side navigation bars and display cutouts for tab hit targets while keeping bar surface edge-to-edge
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))
                .padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
        // Home
        CustomNavItem(
            item = navItems[0],
            isSelected = currentDestination?.route == navItems[0].route,
            onClick = {
                navController.navigate(navItems[0].route) {
                    popUpTo(navController.graph.findStartDestination().id) {
                        saveState = true
                    }
                    launchSingleTop = true
                    restoreState = true
                }
            },
            modifier = Modifier.weight(1f)
        )

        // Schedule
        CustomNavItem(
            item = navItems[1],
            isSelected = currentDestination?.route == navItems[1].route,
            onClick = {
                navController.navigate(navItems[1].route) {
                    popUpTo(navController.graph.findStartDestination().id) {
                        saveState = true
                    }
                    launchSingleTop = true
                    restoreState = true
                }
            },
            modifier = Modifier.weight(1f)
        )

        // Center Add Button with Squircle Shape (conditionally displayed)
        if (!hideAddButton) {
            Box(
                modifier = Modifier.weight(1f),
                contentAlignment = Alignment.Center
            ) {
                IconButton(
                    onClick = {
                        // Guard: Navigate to add_med as a transient destination without saveState/restoreState so Back always returns to active tab
                        navController.navigate(navItems[2].route) {
                            launchSingleTop = true
                        }
                    },
                    modifier = Modifier
                        .size(56.dp)
                        .then(
                            if (isDark) {
                                Modifier.shadow(
                                    elevation = 8.dp,
                                    shape = RoundedCornerShape(16.dp), // Squircle shape
                                    clip = false
                                )
                            } else {
                                Modifier
                            }
                        )
                        .background(
                            color = MaterialTheme.colorScheme.primary,
                            shape = RoundedCornerShape(16.dp) // Squircle shape
                        )
                ) {
                    Icon(
                        imageVector = Icons.Default.Add,
                        contentDescription = "Add New Medicine",
                        modifier = Modifier.size(28.dp),
                        tint = MaterialTheme.colorScheme.onPrimary
                    )
                }
            }
        }

        // Medicines
        CustomNavItem(
            item = navItems[3],
            isSelected = currentDestination?.route == navItems[3].route,
            onClick = {
                navController.navigate(navItems[3].route) {
                    popUpTo(navController.graph.findStartDestination().id) {
                        saveState = true
                    }
                    launchSingleTop = true
                    restoreState = true
                }
            },
            modifier = Modifier.weight(1f)
        )

        // Menu
        CustomNavItem(
            item = navItems[4],
            isSelected = currentDestination?.route == navItems[4].route,
            onClick = {
                navController.navigate(navItems[4].route) {
                    popUpTo(navController.graph.findStartDestination().id) {
                        saveState = true
                    }
                    launchSingleTop = true
                    restoreState = true
                }
            },
            modifier = Modifier.weight(1f)
        )
        }
        }
        Spacer(
            modifier = Modifier
                .fillMaxWidth()
                .windowInsetsBottomHeight(WindowInsets.navigationBars)
                .background(MaterialTheme.colorScheme.surface)
        )
    }
    }
}

@Composable
fun CustomNavItem(
    item: BottomNavItem,
    isSelected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    // Guard: Use theme-aware onSurfaceVariant (>= 4.5:1 WCAG contrast on both Light #FFFFFF and Dark #1E1E1E surfaces) and expose full-width tab hit target/semantics
    val textColor = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
    val iconColor = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant

    Box(
        modifier = modifier
            .height(70.dp)
            .semantics { selected = isSelected }
            .clickable(
                onClick = onClick,
                role = Role.Tab,
                indication = null,
                interactionSource = remember { MutableInteractionSource() }
            )
            .padding(horizontal = 4.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.padding(vertical = 8.dp)
        ) {
            Icon(
                imageVector = item.icon,
                contentDescription = null,
                modifier = Modifier.size(24.dp),
                tint = iconColor
            )
            Text(
                text = item.title,
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
                color = textColor,
                textAlign = TextAlign.Center,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

// Simple preview without complex navigation mocking
@Preview(showBackground = true, widthDp = 360, heightDp = 80)
@Composable
fun CustomNavigationBarPreview() {
    MaterialTheme {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(80.dp)
                .background(Color.LightGray),
            contentAlignment = Alignment.BottomCenter
        ) {
            // Create a simple preview that simulates the navigation bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(70.dp)
                    .background(MaterialTheme.colorScheme.surface)
                    .border(
                        width = 1.dp,
                        color = MaterialTheme.colorScheme.outline,
                        shape = RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp)
                    )
                    .padding(horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Home - selected
                PreviewNavItem(
                    item = BottomNavItem("Home", Icons.Default.Home, "home"),
                    isSelected = true,
                    modifier = Modifier.weight(1f)
                )

                // Schedule - not selected
                PreviewNavItem(
                    item = BottomNavItem("Schedule", Icons.Default.CalendarMonth, "schedule"),
                    isSelected = false,
                    modifier = Modifier.weight(1f)
                )

                // Center Add Button with Squircle
                Box(
                    modifier = Modifier.weight(1f),
                    contentAlignment = Alignment.Center
                ) {
                    IconButton(
                        onClick = { },
                        modifier = Modifier
                            .size(56.dp)
                            .shadow(
                                elevation = 8.dp,
                                shape = RoundedCornerShape(16.dp),
                                clip = false
                            )
                            .background(
                                color = MaterialTheme.colorScheme.primary,
                                shape = RoundedCornerShape(16.dp)
                            )
                    ) {
                        Icon(
                            imageVector = Icons.Default.Add,
                            contentDescription = "Add New Medicine",
                            modifier = Modifier.size(36.dp),
                            tint = Color.White
                        )
                    }
                }

                // Medicines - not selected
                PreviewNavItem(
                    item = BottomNavItem("Medicines", Icons.Default.Medication, "medicines"),
                    isSelected = false,
                    modifier = Modifier.weight(1f)
                )

                // Menu - not selected
                PreviewNavItem(
                    item = BottomNavItem("Menu", Icons.Default.Menu, "menu"),
                    isSelected = false,
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}

// Preview with all items unselected
@Preview(showBackground = true, widthDp = 360, heightDp = 80)
@Composable
fun CustomNavigationBarAllUnselectedPreview() {
    MaterialTheme {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(80.dp)
                .background(Color.LightGray),
            contentAlignment = Alignment.BottomCenter
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(70.dp)
                    .background(MaterialTheme.colorScheme.surface)
                    .border(
                        width = 1.dp,
                        color = MaterialTheme.colorScheme.outline,
                        shape = RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp)
                    )
                    .padding(horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                // All items unselected
                PreviewNavItem(
                    item = BottomNavItem("Home", Icons.Default.Home, "home"),
                    isSelected = false,
                    modifier = Modifier.weight(1f)
                )

                PreviewNavItem(
                    item = BottomNavItem("Schedule", Icons.Default.CalendarMonth, "schedule"),
                    isSelected = false,
                    modifier = Modifier.weight(1f)
                )

                // Center Add Button with Squircle
                Box(
                    modifier = Modifier.weight(1f),
                    contentAlignment = Alignment.Center
                ) {
                    IconButton(
                        onClick = { },
                        modifier = Modifier
                            .size(56.dp)
                            .shadow(
                                elevation = 8.dp,
                                shape = RoundedCornerShape(16.dp),
                                clip = false
                            )
                            .background(
                                color = MaterialTheme.colorScheme.primary,
                                shape = RoundedCornerShape(16.dp)
                            )
                    ) {
                        Icon(
                            imageVector = Icons.Default.Add,
                            contentDescription = "Add New Medicine",
                            modifier = Modifier.size(36.dp),
                            tint = Color.White
                        )
                    }
                }

                PreviewNavItem(
                    item = BottomNavItem("Medicines", Icons.Default.Medication, "medicines"),
                    isSelected = false,
                    modifier = Modifier.weight(1f)
                )

                PreviewNavItem(
                    item = BottomNavItem("Menu", Icons.Default.Menu, "menu"),
                    isSelected = false,
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}

// Helper composable for simple preview
@Composable
fun PreviewNavItem(
    item: BottomNavItem,
    isSelected: Boolean,
    modifier: Modifier = Modifier
) {
    val textColor = if (isSelected) MaterialTheme.colorScheme.primary else Color(0xFF9CA3AF)
    val iconColor = if (isSelected) MaterialTheme.colorScheme.primary else Color(0xFF9CA3AF)

    Box(
        modifier = modifier
            .height(70.dp) // Fixed height to match navigation bar
            .padding(horizontal = 4.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier
                .clickable(
                    onClick = { },
                    indication = null,
                    interactionSource = remember { MutableInteractionSource() }
                )
                .padding(vertical = 8.dp)
        ) {
            Icon(
                imageVector = item.icon,
                contentDescription = item.title,
                modifier = Modifier.size(24.dp),
                tint = iconColor
            )
            Text(
                text = item.title,
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
                color = textColor,
                textAlign = TextAlign.Center,
                maxLines = 1
            )
        }
    }
}