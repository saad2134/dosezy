/*
 * Copyright (c) 2026 Saad <reach.saad@outlook.com> (@saad2134)
 * Licensed under the MIT License. See LICENSE in the project root for license information.
 */

package com.example.dosezy.widget

import android.appwidget.AppWidgetManager
import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsTopHeight
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.example.dosezy.R
import com.example.dosezy.data.DosezyDatabase
import com.example.dosezy.data.model.User
import com.example.dosezy.data.model.getLocalizedName
import com.example.dosezy.ui.theme.DosezyTheme
import com.example.dosezy.ui.theme.LocalStrongBorders
import com.example.dosezy.ui.theme.dosezyStrongBorder
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch
import java.io.File

class DosezyWidgetConfigureActivity : ComponentActivity() {

    private var appWidgetId = AppWidgetManager.INVALID_APPWIDGET_ID


    override fun applyOverrideConfiguration(overrideConfiguration: android.content.res.Configuration?) {
        if (overrideConfiguration != null) {
            val savedLanguage = com.example.dosezy.utils.LocaleHelper.getSavedLanguage(this)
            // Guard: Skip overriding config when set to SYSTEM so OS locale applies natively across rotation/API 33+
            if (savedLanguage != com.example.dosezy.data.model.Language.SYSTEM) {
                val targetLocale = com.example.dosezy.utils.LocaleHelper.getLocale(savedLanguage, this)
                overrideConfiguration.setLocale(targetLocale)
                if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.N) {
                    overrideConfiguration.setLocales(android.os.LocaleList(targetLocale))
                }
                overrideConfiguration.setLayoutDirection(targetLocale)
            }
        }
        super.applyOverrideConfiguration(overrideConfiguration)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)

        // Set result to CANCELED so if the user backs out, the widget is not added
        setResult(RESULT_CANCELED)

        appWidgetId = intent?.extras?.getInt(
            AppWidgetManager.EXTRA_APPWIDGET_ID,
            AppWidgetManager.INVALID_APPWIDGET_ID
        ) ?: AppWidgetManager.INVALID_APPWIDGET_ID

        if (appWidgetId == AppWidgetManager.INVALID_APPWIDGET_ID) {
            finish()
            return
        }

        setContent {
            val context = LocalContext.current
            val db = remember { DosezyDatabase.getInstance(context) }
            val usersFlow = remember { db.userDao().getAllUsers() }
            val users by usersFlow.collectAsState(initial = emptyList())
            val activeUser = users.find { it.isCurrentUser } ?: users.firstOrNull()

            val prefs = remember { context.getSharedPreferences("app_prefs", Context.MODE_PRIVATE) }
            val resolvedThemeStr = activeUser?.theme?.name?.lowercase()
                ?: prefs.getString("theme", "system")
            val isDark = when (resolvedThemeStr) {
                "dark" -> true
                "light" -> false
                else -> isSystemInDarkTheme()
            }
            val strongBorders = activeUser?.thickerCalendarDayHighlight
                ?: prefs.getBoolean("strong_borders_enabled", false)

            DosezyTheme(darkTheme = isDark, strongBorders = strongBorders) {
                WidgetConfigureScreen(
                    appWidgetId = appWidgetId,
                    users = users,
                    onDismiss = { finish() },
                    onProfileConfirmed = { selectedUserId, selectedTheme, selectedStrongBorders ->
                        confirmWidgetProfile(selectedUserId, selectedTheme, selectedStrongBorders)
                    }
                )
            }
        }
    }

    private fun confirmWidgetProfile(
        selectedUserId: String,
        selectedUserTheme: String? = null,
        selectedUserStrongBorders: Boolean? = null
    ) {
        DosezyWidgetPrefs.saveWidgetProfile(this, appWidgetId, selectedUserId)

        try {
            val prefs = getSharedPreferences("app_prefs", Context.MODE_PRIVATE)
            // Guard: Resolve target user's configured theme and border preference when binding a specific profile so widget does not inherit active app settings
            val resolvedTheme = if (selectedUserId == DosezyWidgetPrefs.ACTIVE_PROFILE_ID) {
                prefs.getString("theme", "system") ?: "system"
            } else {
                selectedUserTheme ?: (prefs.getString("theme", "system") ?: "system")
            }
            val resolvedStrongBorders = if (selectedUserId == DosezyWidgetPrefs.ACTIVE_PROFILE_ID) {
                prefs.getBoolean("strong_borders_enabled", false)
            } else {
                selectedUserStrongBorders ?: prefs.getBoolean("strong_borders_enabled", false)
            }
            DosezyWidgetPrefs.saveWidgetProfileTheme(
                this,
                selectedUserId,
                resolvedTheme,
                isCurrentProfile = (selectedUserId == DosezyWidgetPrefs.ACTIVE_PROFILE_ID)
            )
            DosezyWidgetPrefs.saveWidgetProfileStrongBorders(
                this,
                selectedUserId,
                resolvedStrongBorders,
                isCurrentProfile = (selectedUserId == DosezyWidgetPrefs.ACTIVE_PROFILE_ID)
            )
        } catch (_: Exception) {}

        // Guard: Run widget update off the main thread before finishing configure activity to avoid SQLite UI stalls
        lifecycleScope.launch {
            DosezyAppWidgetProvider.updateWidgetImmediate(this@DosezyWidgetConfigureActivity, appWidgetId)
            val resultValue = Intent().apply {
                putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId)
            }
            setResult(RESULT_OK, resultValue)
            finish()
        }
    }
}

@Composable
private fun WidgetConfigureScreen(
    appWidgetId: Int,
    users: List<User>,
    onDismiss: () -> Unit,
    onProfileConfirmed: (String, String?, Boolean?) -> Unit
) {
    val context = LocalContext.current
    val strongBorders = LocalStrongBorders.current

    val savedProfile = remember(appWidgetId) {
        DosezyWidgetPrefs.getWidgetProfile(context, appWidgetId)
    }
    var selectedProfileId by androidx.compose.runtime.saveable.rememberSaveable(savedProfile) {
        mutableStateOf(savedProfile)
    }

    val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val borderColor = if (isDark) Color(0xFF303235) else Color(0xFFD1D5DB)
    val topShape = RoundedCornerShape(bottomStart = 16.dp, bottomEnd = 16.dp)
    val bottomShape = RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp)

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(topShape)
                    .drawBehind {
                        if (!strongBorders) return@drawBehind
                        val strokeWidth = 1.dp.toPx()
                        val r = 16.dp.toPx()
                        val path = Path().apply {
                            moveTo(0f, size.height - r)
                            arcTo(
                                Rect(0f, size.height - r * 2, r * 2, size.height),
                                startAngleDegrees = 180f,
                                sweepAngleDegrees = -90f,
                                forceMoveTo = false
                            )
                            lineTo(size.width - r, size.height)
                            arcTo(
                                Rect(size.width - r * 2, size.height - r * 2, size.width, size.height),
                                startAngleDegrees = 90f,
                                sweepAngleDegrees = -90f,
                                forceMoveTo = false
                            )
                            lineTo(size.width, size.height - r)
                        }
                        drawPath(path = path, color = borderColor, style = Stroke(width = strokeWidth))
                    },
                color = MaterialTheme.colorScheme.surface,
                shadowElevation = if (strongBorders) 0.dp else 4.dp
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Spacer(
                        modifier = Modifier
                            .fillMaxWidth()
                            .windowInsetsTopHeight(WindowInsets.statusBars)
                    )

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        // Squircle Icon Frame matching in-app header icons
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.primary.copy(alpha = 0.12f),
                            border = dosezyStrongBorder(
                                color = MaterialTheme.colorScheme.primary,
                                width = 1.dp,
                                alpha = 0.35f
                            ),
                            modifier = Modifier.size(40.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    painter = painterResource(id = R.drawable.ic_widget_medication),
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(22.dp)
                                )
                            }
                        }

                        Spacer(modifier = Modifier.width(12.dp))

                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.widget_configure_title),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = stringResource(R.string.widget_configure_subtitle),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        Spacer(modifier = Modifier.width(8.dp))

                        Surface(
                            onClick = onDismiss,
                            shape = RoundedCornerShape(10.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                            tonalElevation = 0.dp,
                            border = dosezyStrongBorder(width = 1.dp),
                            modifier = Modifier.size(36.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Default.Close,
                                    contentDescription = stringResource(R.string.cancel),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }
                }
            }
        },
        bottomBar = {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(bottomShape)
                    .drawBehind {
                        if (!strongBorders) return@drawBehind
                        val strokeWidth = 1.dp.toPx()
                        val r = 16.dp.toPx()
                        val path = Path().apply {
                            moveTo(0f, r)
                            arcTo(
                                Rect(0f, 0f, r * 2, r * 2),
                                startAngleDegrees = 180f,
                                sweepAngleDegrees = 90f,
                                forceMoveTo = false
                            )
                            lineTo(size.width - r, 0f)
                            arcTo(
                                Rect(size.width - r * 2, 0f, size.width, r * 2),
                                startAngleDegrees = 270f,
                                sweepAngleDegrees = 90f,
                                forceMoveTo = false
                            )
                            lineTo(size.width, r)
                        }
                        drawPath(path = path, color = borderColor, style = Stroke(width = strokeWidth))
                    },
                color = MaterialTheme.colorScheme.surface,
                shadowElevation = if (strongBorders) 0.dp else 8.dp
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .padding(horizontal = 20.dp, vertical = 14.dp)
                ) {
                    Button(
                        onClick = {
                            val selectedUser = users.find { it.userId == selectedProfileId }
                            val selectedTheme = selectedUser?.theme?.name?.lowercase()
                            val selectedStrongBorders = selectedUser?.thickerCalendarDayHighlight
                            onProfileConfirmed(selectedProfileId, selectedTheme, selectedStrongBorders)
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(52.dp),
                        shape = RoundedCornerShape(16.dp),
                        border = dosezyStrongBorder(
                            color = MaterialTheme.colorScheme.onPrimary,
                            width = 1.dp,
                            alpha = 0.25f
                        ),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary
                        )
                    ) {
                        // Guard: Use theme onPrimary so Confirm label maintains full WCAG contrast in both Light (#FFFFFF) and Dark (#003258 on #4FC3F7) modes
                        Text(
                            text = stringResource(R.string.widget_configure_confirm),
                            style = MaterialTheme.typography.bodyLarge,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onPrimary
                        )
                    }
                }
            }
        }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
                // Option 1: Dynamic "Active Profile (Follows App)"
                item {
                    val isSelected = selectedProfileId == DosezyWidgetPrefs.ACTIVE_PROFILE_ID
                    Surface(
                        onClick = { selectedProfileId = DosezyWidgetPrefs.ACTIVE_PROFILE_ID },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(16.dp),
                        color = if (isSelected) {
                            MaterialTheme.colorScheme.primaryContainer.copy(alpha = if (strongBorders) 0.45f else 0.7f)
                        } else {
                            MaterialTheme.colorScheme.surface
                        },
                        tonalElevation = 0.dp,
                        shadowElevation = if (isSelected || strongBorders) 0.dp else 2.dp,
                        border = if (strongBorders) {
                            BorderStroke(
                                width = if (isSelected) 1.5.dp else 1.dp,
                                color = if (isSelected) MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)
                            )
                        } else null
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(16.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f),
                                border = dosezyStrongBorder(
                                    color = MaterialTheme.colorScheme.primary,
                                    width = 1.dp,
                                    alpha = 0.35f
                                ),
                                modifier = Modifier.size(44.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = Icons.Default.Sync,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(24.dp)
                                    )
                                }
                            }

                            Spacer(modifier = Modifier.width(14.dp))

                            Column(modifier = Modifier.weight(1f)) {
                                @OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
                                androidx.compose.foundation.layout.FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    val isDarkTheme = MaterialTheme.colorScheme.background.luminance() < 0.5f
                                    val autoBadgeColor = com.example.dosezy.ui.theme.DosezySemanticColors.greenText(isDarkTheme)
                                    Text(
                                        text = stringResource(R.string.widget_configure_active_profile),
                                        style = MaterialTheme.typography.bodyLarge,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        modifier = Modifier.align(Alignment.CenterVertically)
                                    )
                                    Surface(
                                        shape = RoundedCornerShape(8.dp),
                                        color = autoBadgeColor.copy(alpha = 0.15f),
                                        border = dosezyStrongBorder(
                                            color = autoBadgeColor,
                                            width = 1.dp,
                                            alpha = 0.45f
                                        ),
                                        modifier = Modifier.align(Alignment.CenterVertically)
                                    ) {
                                        Text(
                                            text = stringResource(R.string.widget_configure_auto_badge),
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.Bold,
                                            color = autoBadgeColor,
                                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                        )
                                    }
                                }
                                Text(
                                    text = stringResource(R.string.widget_configure_active_profile_desc),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }

                            RadioButton(
                                selected = isSelected,
                                onClick = { selectedProfileId = DosezyWidgetPrefs.ACTIVE_PROFILE_ID },
                                colors = RadioButtonDefaults.colors(
                                    selectedColor = MaterialTheme.colorScheme.primary
                                )
                            )
                        }
                    }
                }

                if (users.isNotEmpty()) {
                    item {
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = stringResource(R.string.existing_profiles_title),
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(start = 4.dp, bottom = 4.dp)
                        )
                    }

                    items(users, key = { it.userId }) { user ->
                        val isSelected = selectedProfileId == user.userId
                        Surface(
                            onClick = { selectedProfileId = user.userId },
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(16.dp),
                            color = if (isSelected) {
                                MaterialTheme.colorScheme.primaryContainer.copy(alpha = if (strongBorders) 0.45f else 0.7f)
                            } else {
                                MaterialTheme.colorScheme.surface
                            },
                            tonalElevation = 0.dp,
                            shadowElevation = if (isSelected || strongBorders) 0.dp else 2.dp,
                            border = if (strongBorders) {
                                BorderStroke(
                                    width = if (isSelected) 1.5.dp else 1.dp,
                                    color = if (isSelected) MaterialTheme.colorScheme.primary
                                    else MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)
                                )
                            } else null
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(14.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                com.example.dosezy.ui.components.ProfileAvatar(
                                    profilePicPath = user.profilePicPath,
                                    avatarIcon = user.avatarIcon,
                                    avatarColor = user.avatarColor,
                                    fullName = user.fullName,
                                    size = 44.dp,
                                    cornerRadius = 12.dp,
                                    contentDescription = user.fullName
                                )

                                Spacer(modifier = Modifier.width(14.dp))

                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = user.fullName,
                                        style = MaterialTheme.typography.bodyLarge,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = "${stringResource(R.string.years_format, user.age)} • ${user.gender.getLocalizedName()}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    if (user.isCurrentUser) {
                                        Text(
                                            text = stringResource(R.string.current_profile),
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.SemiBold,
                                            color = Color(0xFF10B981),
                                            modifier = Modifier.padding(top = 2.dp)
                                        )
                                    }
                                }

                                RadioButton(
                                    selected = isSelected,
                                    onClick = { selectedProfileId = user.userId },
                                    colors = RadioButtonDefaults.colors(
                                        selectedColor = MaterialTheme.colorScheme.primary
                                    )
                                )
                            }
                        }
                    }
                }

                item {
                    Spacer(modifier = Modifier.height(16.dp))
                }
            }
        }
    }
