package com.example.dosezy.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.windowInsetsTopHeight
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.repeatOnLifecycle
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.composed
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavController
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.example.dosezy.R
import com.example.dosezy.data.model.User
import com.example.dosezy.utils.NotificationUtils
import kotlinx.coroutines.delay
import java.io.File

// Guard: Horizontally mirror directional icons (ArrowBack, ChevronRight, ArrowOutward) in RTL layouts since compose-bom 2023.10 lacks Icons.AutoMirrored
fun Modifier.mirrorInRtl(): Modifier = composed {
    if (LocalLayoutDirection.current == LayoutDirection.Rtl) {
        graphicsLayer { scaleX = -1f }
    } else {
        this
    }
}

// Guard: Pop back stack only while the current destination is RESUMED and has a previous entry so rapid double-taps cannot pop multiple destinations
fun NavController.popBackStackSafe() {
    if (currentBackStackEntry?.lifecycle?.currentState?.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED) == true &&
        previousBackStackEntry != null
    ) {
        popBackStack()
    }
}

// Guard: Navigate only while the current destination is RESUMED with launchSingleTop so rapid double-taps cannot stack duplicate screens
fun NavController.navigateSafely(route: String) {
    if (currentBackStackEntry?.lifecycle?.currentState?.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED) == true) {
        navigate(route) {
            launchSingleTop = true
        }
    }
}

internal fun shouldUseSingleRowMainTopBar(availableWidthDp: Float): Boolean = availableWidthDp >= 600f

@Composable
fun TopBar(
    navController: NavController,
    currentUser: User? = null,
    title: String,
    subtitle: String? = null,
    showBackButton: Boolean = false,
    showNotificationStatus: Boolean = true,
    titleColor: Color = Color.Unspecified,
    onBackClick: (() -> Unit)? = null,
    actions: @Composable () -> Unit = {}
) {
    val resolvedTitleColor = if (titleColor == Color.Unspecified) MaterialTheme.colorScheme.onSurface else titleColor
    var showProfileDialog by rememberSaveable { mutableStateOf(false) }
    var showNotificationDialog by rememberSaveable { mutableStateOf(false) }
    var notifRefreshTrigger by remember { mutableStateOf(0) }

    val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val borderColor = if (isDark) Color(0xFF303235) else Color(0xFFD1D5DB)
    val shape = RoundedCornerShape(bottomStart = 16.dp, bottomEnd = 16.dp)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(MaterialTheme.colorScheme.surface)
            .drawBehind {
                val strokeWidth = 1.dp.toPx()
                val r = 16.dp.toPx()
                val path = Path().apply {
                    moveTo(0f, size.height - r)
                    arcTo(Rect(0f, size.height - r * 2, r * 2, size.height), startAngleDegrees = 180f, sweepAngleDegrees = -90f, forceMoveTo = false)
                    lineTo(size.width - r, size.height)
                    arcTo(Rect(size.width - r * 2, size.height - r * 2, size.width, size.height), startAngleDegrees = 90f, sweepAngleDegrees = -90f, forceMoveTo = false)
                    lineTo(size.width, size.height - r)
                }
                drawPath(path = path, color = borderColor, style = Stroke(width = strokeWidth))
            }
    ) {
        Spacer(
            modifier = Modifier
                .fillMaxWidth()
                .windowInsetsTopHeight(WindowInsets.statusBars)
        )
        // Guard: Inset interactive header content from landscape horizontal navigation bars and punch-hole cutouts while keeping TopBar surface edge-to-edge
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))
        ) {
        if (showBackButton) {
            // Single-row sleek header for subscreens (Preferences, Emergency, Analytics, Backup, etc.)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(
                    onClick = { onBackClick?.invoke() ?: navController.popBackStackSafe() },
                    modifier = Modifier.size(48.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.ArrowBack,
                        contentDescription = stringResource(R.string.btn_back),
                        tint = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier
                            .size(24.dp)
                            .mirrorInRtl()
                    )
                }

                Spacer(modifier = Modifier.width(4.dp))

                Column(
                    modifier = Modifier.weight(1f)
                ) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        color = resolvedTitleColor,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    subtitle?.let {
                        Text(
                            text = it,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                // Screen-specific actions placed cleanly to the left of the notification status shield
                actions()

                // Persistent notification status shield button on the right
                if (showNotificationStatus) {
                    NotificationStatusButton(
                        refreshTrigger = notifRefreshTrigger,
                        onClick = { showNotificationDialog = true }
                    )
                }
            }
        } else {
            // Responsive header for Main Screens (Home, Schedule, Medicines, Menu):
            // Single row in wide/landscape layouts (>= 600dp), two rows in portrait
            BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                val availableWidth = this.maxWidth
                val useSingleRow = shouldUseSingleRowMainTopBar(availableWidth.value)
                if (useSingleRow) {
                    val innerWidth = (availableWidth - 32.dp).coerceAtLeast(320.dp)
                    val centerMaxWidth = innerWidth * 0.32f
                    val sideMaxWidth = ((innerWidth - centerMaxWidth) / 2f - 12.dp).coerceAtLeast(120.dp)
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 12.dp)
                    ) {
                        MainTopBarGreetingCluster(
                            currentUser = currentUser,
                            onProfileClick = { showProfileDialog = true },
                            modifier = Modifier
                                .align(Alignment.CenterStart)
                                .widthIn(max = sideMaxWidth)
                        )

                        Column(
                            modifier = Modifier
                                .align(Alignment.Center)
                                .widthIn(max = centerMaxWidth),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text(
                                text = title,
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold,
                                color = resolvedTitleColor,
                                textAlign = TextAlign.Center,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            subtitle?.let {
                                Text(
                                    text = it,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    textAlign = TextAlign.Center,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }

                        // Guard: Render screen actions alongside NotificationStatusButton on wide/landscape main screens
                        Row(
                            modifier = Modifier.align(Alignment.CenterEnd),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            actions()
                            if (showNotificationStatus) {
                                NotificationStatusButton(
                                    refreshTrigger = notifRefreshTrigger,
                                    onClick = { showNotificationDialog = true }
                                )
                            }
                        }
                    }
                } else {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        // First Row: Profile info, screen actions, and Notification button
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(16.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            MainTopBarGreetingCluster(
                                currentUser = currentUser,
                                onProfileClick = { showProfileDialog = true },
                                modifier = Modifier.weight(1f)
                            )

                            Spacer(modifier = Modifier.width(8.dp))

                            Row(verticalAlignment = Alignment.CenterVertically) {
                                actions()
                                if (showNotificationStatus) {
                                    NotificationStatusButton(
                                        refreshTrigger = notifRefreshTrigger,
                                        onClick = { showNotificationDialog = true }
                                    )
                                }
                            }
                        }

                        // Second Row: Screen Title
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(bottom = 16.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text(
                                text = title,
                                style = MaterialTheme.typography.headlineMedium,
                                fontWeight = FontWeight.Bold,
                                color = resolvedTitleColor,
                                textAlign = TextAlign.Center
                            )
                            subtitle?.let {
                                Text(
                                    text = it,
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    textAlign = TextAlign.Center
                                )
                            }
                        }
                    }
                }
            }
        }
        }

        // Dialogs
        if (showProfileDialog) {
            ProfileDialog(
                onDismiss = { showProfileDialog = false },
                navController = navController
            )
        }

        if (showNotificationDialog) {
            NotificationStatusDialog(
                onDismiss = {
                    showNotificationDialog = false
                    notifRefreshTrigger++
                }
            )
        }
    }
}

@Composable
private fun MainTopBarGreetingCluster(
    currentUser: User?,
    onProfileClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically
    ) {
        ProfilePicture(
            currentUser = currentUser,
            onClick = onProfileClick,
            modifier = Modifier.size(48.dp)
        )

        Spacer(modifier = Modifier.width(12.dp))

        val currentHour = java.time.LocalTime.now().hour
        val greetingRes = when (currentHour) {
            in 5..11 -> R.string.greeting_morning
            in 12..16 -> R.string.greeting_afternoon
            in 17..21 -> R.string.greeting_evening
            else -> R.string.greeting_night
        }
        val greetingText = androidx.compose.ui.res.stringResource(greetingRes)
        // Guard: Trim leading/whitespace-only names and localize default fallback (#32)
        val userName = currentUser?.fullName?.trim()?.split(Regex("\\s+"))?.firstOrNull()?.takeIf { it.isNotBlank() }
            ?: androidx.compose.ui.res.stringResource(R.string.greeting_default_user)

        Column(
            modifier = Modifier.weight(1f, fill = false)
        ) {
            Text(
                text = "$greetingText $userName!",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = androidx.compose.ui.res.stringResource(R.string.health_quote),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun ProfilePicture(
    currentUser: User?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
    ) {
        ProfileAvatar(
            profilePicPath = currentUser?.profilePicPath,
            avatarIcon = currentUser?.avatarIcon,
            avatarColor = currentUser?.avatarColor,
            fullName = currentUser?.fullName.orEmpty(),
            size = 48.dp,
            cornerRadius = 16.dp,
            contentDescription = stringResource(R.string.cd_profile_picture)
        )
    }
}

@Composable
private fun NotificationStatusButton(
    onClick: () -> Unit,
    refreshTrigger: Int = 0,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var refreshCounter by remember { mutableStateOf(0) }

    // Guard: Refresh immediately when returning from System Settings and suspend 5s polling when backgrounded to avoid wasted Binder IPC
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                refreshCounter++
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(lifecycleOwner) {
        lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) {
                delay(5000)
                refreshCounter++
            }
        }
    }

    val pendingCount = remember(refreshCounter, refreshTrigger) {
        NotificationUtils.getPendingNotificationIssuesCount(context)
    }
    val allPassed = pendingCount == 0

    // Guard: Meet WCAG 2.2 AA contrast against white icon and white surface badge (#5)
    val buttonColor = if (allPassed) {
        com.example.dosezy.ui.theme.DosezySemanticColors.shieldGreenContainer
    } else {
        com.example.dosezy.ui.theme.DosezySemanticColors.shieldRedContainer
    }
    val iconColor = Color.White

    Box(modifier = modifier) {

        // Main button (background + bell icon)
        Box(
            modifier = Modifier
                .size(48.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(buttonColor)
                .clickable(onClick = onClick),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Default.Notifications,
                contentDescription = if (allPassed) {
                    stringResource(R.string.notif_status_group_all_good)
                } else {
                    stringResource(R.string.notif_status_group_needs_fixing) + ": $pendingCount"
                },
                tint = iconColor,
                modifier = Modifier.size(24.dp)
            )
        }

        // Status indicator ABOVE, overlayed on top-right: Shows checkmark if all good, or count of pending issues (2, 3...) instead of ambiguous "x" (#F08)
        Box(
            modifier = Modifier
                .height(20.dp)
                .defaultMinSize(minWidth = 20.dp)
                .align(Alignment.TopEnd)           // Position relative to parent Box
                .offset(x = 4.dp, y = (-4).dp)
                .clip(RoundedCornerShape(8.dp))
                .background(MaterialTheme.colorScheme.surface)
                .padding(horizontal = 4.dp),
            contentAlignment = Alignment.Center
        ) {
            if (allPassed) {
                Icon(
                    imageVector = Icons.Default.Check,
                    contentDescription = stringResource(R.string.notif_status_group_all_good),
                    tint = buttonColor,
                    modifier = Modifier.size(12.dp)
                )
            } else {
                Text(
                    text = pendingCount.toString(),
                    color = buttonColor,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.ExtraBold,
                    textAlign = TextAlign.Center
                )
            }
        }
    }
}