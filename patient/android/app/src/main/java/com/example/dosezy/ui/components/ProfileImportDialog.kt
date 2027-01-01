package com.example.dosezy.ui.components

import com.example.dosezy.data.model.getLocalizedName
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.dosezy.ui.theme.dosezyStrongBorder
import androidx.compose.ui.window.Dialog
import coil.compose.AsyncImage
import com.example.dosezy.data.export.ConflictStrategy
import com.example.dosezy.data.export.ProfileImportDecision
import com.example.dosezy.data.export.ZipInspectionResult
import com.example.dosezy.utils.ImageUtils
import java.io.File

@Composable
fun ProfileImportDialog(
    inspectionResult: ZipInspectionResult,
    onDismiss: () -> Unit,
    onConfirmImport: (List<ProfileImportDecision>) -> Unit
) {
    val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f

    val dialogBg = MaterialTheme.colorScheme.surface
    val subCardBg = if (isDark) Color(0xFF15181E) else Color(0xFFF8FAFC)
    val textPrimary = MaterialTheme.colorScheme.onSurface
    val textSecondary = MaterialTheme.colorScheme.onSurfaceVariant

    // Guard: Persist import checkbox selections and conflict strategies across unhandled Activity recreations (#BUG-IMPORT-DIALOG-STATELOSS)
    val selections = androidx.compose.runtime.saveable.rememberSaveable(
        inspectionResult.profiles.map { it.originalUserId },
        saver = com.example.dosezy.utils.FormStateSavers.StringBooleanSnapshotMapSaver
    ) {
        mutableStateMapOf<String, Boolean>().apply {
            inspectionResult.profiles.forEach { put(it.originalUserId, true) }
        }
    }

    val strategies = androidx.compose.runtime.saveable.rememberSaveable(
        inspectionResult.profiles.map { it.originalUserId },
        saver = com.example.dosezy.utils.FormStateSavers.enumSnapshotMapSaver(ConflictStrategy.CREATE_NEW)
    ) {
        mutableStateMapOf<String, ConflictStrategy>().apply {
            inspectionResult.profiles.forEach {
                put(it.originalUserId, ConflictStrategy.CREATE_NEW)
            }
        }
    }

    Dialog(onDismissRequest = onDismiss) {
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = dialogBg,
            tonalElevation = 0.dp,
            shadowElevation = 8.dp,
            border = dosezyStrongBorder(),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(20.dp)
            ) {
                // Header Title
                Text(
                    text = androidx.compose.ui.res.stringResource(com.example.dosezy.R.string.import_profile_title),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = textPrimary
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = androidx.compose.ui.res.stringResource(com.example.dosezy.R.string.import_profile_sub, inspectionResult.profiles.size),
                    style = MaterialTheme.typography.bodySmall,
                    color = textSecondary
                )

                Spacer(modifier = Modifier.height(16.dp))

                // Profiles List
                Column(
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    for (profile in inspectionResult.profiles) {
                        val isSelected = selections[profile.originalUserId] ?: true
                        val strategy = strategies[profile.originalUserId] ?: ConflictStrategy.CREATE_NEW

                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(14.dp),
                            colors = CardDefaults.cardColors(containerColor = subCardBg),
                            border = dosezyStrongBorder()
                        ) {
                            Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Checkbox(
                                        checked = isSelected,
                                        onCheckedChange = { checked ->
                                            selections[profile.originalUserId] = checked
                                        },
                                        colors = CheckboxDefaults.colors(
                                            checkedColor = Color(0xFF1193D4)
                                        )
                                    )
                                    Spacer(modifier = Modifier.width(4.dp))

                                    // Avatar Preview (Squircle frame)
                                    val hasPhotoFile = profile.avatarTempPath?.let { File(it).exists() } == true
                                    if (hasPhotoFile || !profile.avatarIcon.isNullOrBlank()) {
                                        ProfileAvatar(
                                            profilePicPath = if (hasPhotoFile) profile.avatarTempPath else null,
                                            avatarIcon = profile.avatarIcon,
                                            avatarColor = profile.avatarColor,
                                            fullName = profile.name,
                                            size = 40.dp,
                                            cornerRadius = 12.dp
                                        )
                                    } else {
                                        Box(
                                            modifier = Modifier
                                                .size(40.dp)
                                                .clip(RoundedCornerShape(12.dp))
                                                .background(Color(0xFF1193D4).copy(alpha = 0.15f)),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Icon(imageVector = Icons.Default.Person, contentDescription = null, tint = Color(0xFF1193D4))
                                        }
                                    }

                                    Spacer(modifier = Modifier.width(10.dp))

                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = profile.name,
                                            style = MaterialTheme.typography.titleMedium,
                                            fontWeight = FontWeight.Bold,
                                            maxLines = 1,
                                            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                                            color = textPrimary
                                        )
                                        val localizedGender = com.example.dosezy.data.model.Gender.values()
                                            .firstOrNull { it.name == profile.gender }
                                            ?.getLocalizedName()
                                            ?: androidx.compose.ui.res.stringResource(com.example.dosezy.R.string.gender_other)
                                        Text(
                                            text = "${androidx.compose.ui.res.stringResource(com.example.dosezy.R.string.years_format, profile.age)} • $localizedGender • ${profile.medicineCount} ${androidx.compose.ui.res.stringResource(com.example.dosezy.R.string.nav_medicines)}",
                                            style = MaterialTheme.typography.bodySmall,
                                            maxLines = 1,
                                            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                                            color = textSecondary
                                        )
                                    }
                                }

                                // Conflict Resolution Options
                                if (profile.isConflict && isSelected) {
                                    Spacer(modifier = Modifier.height(8.dp))
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(if (isDark) Color(0xFF380D0D) else Color(0xFFFEF2F2))
                                            .padding(horizontal = 8.dp, vertical = 5.dp)
                                    ) {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Icon(
                                                imageVector = Icons.Default.Warning,
                                                contentDescription = null,
                                                tint = Color(0xFFEF4444),
                                                modifier = Modifier.size(14.dp)
                                            )
                                            Spacer(modifier = Modifier.width(6.dp))
                                            Text(
                                                text = androidx.compose.ui.res.stringResource(com.example.dosezy.R.string.import_profile_conflict_warn),
                                                fontSize = 11.sp,
                                                fontWeight = FontWeight.Bold,
                                                maxLines = 1,
                                                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                                                color = if (isDark) Color(0xFFFCA5A5) else Color(0xFF991B1B)
                                            )
                                        }
                                    }

                                    Spacer(modifier = Modifier.height(6.dp))
                                    Text(
                                        text = androidx.compose.ui.res.stringResource(com.example.dosezy.R.string.import_profile_action),
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = textSecondary
                                    )
                                    Spacer(modifier = Modifier.height(4.dp))

                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        val isDarkTheme = MaterialTheme.colorScheme.background.luminance() < 0.5f
                                        StrategyPill(
                                            label = androidx.compose.ui.res.stringResource(com.example.dosezy.R.string.import_strategy_create_new),
                                            isSelected = strategy == ConflictStrategy.CREATE_NEW,
                                            onClick = { strategies[profile.originalUserId] = ConflictStrategy.CREATE_NEW },
                                            activeColor = com.example.dosezy.ui.theme.DosezySemanticColors.greenText(isDarkTheme),
                                            modifier = Modifier.weight(1f)
                                        )
                                        StrategyPill(
                                            label = androidx.compose.ui.res.stringResource(com.example.dosezy.R.string.import_strategy_merge),
                                            isSelected = strategy == ConflictStrategy.MERGE,
                                            onClick = { strategies[profile.originalUserId] = ConflictStrategy.MERGE },
                                            activeColor = com.example.dosezy.ui.theme.DosezySemanticColors.blueText(isDarkTheme),
                                            modifier = Modifier.weight(1f)
                                        )
                                        StrategyPill(
                                            label = androidx.compose.ui.res.stringResource(com.example.dosezy.R.string.import_strategy_overwrite),
                                            isSelected = strategy == ConflictStrategy.OVERWRITE,
                                            onClick = { strategies[profile.originalUserId] = ConflictStrategy.OVERWRITE },
                                            activeColor = com.example.dosezy.ui.theme.DosezySemanticColors.redText(isDarkTheme),
                                            modifier = Modifier.weight(1f)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))

                // Footer Actions
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Surface(
                        onClick = onDismiss,
                        modifier = Modifier
                            .weight(0.35f)
                            .height(48.dp),
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f),
                        tonalElevation = 0.dp,
                        border = dosezyStrongBorder(width = 1.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 4.dp)) {
                            Text(
                                text = androidx.compose.ui.res.stringResource(com.example.dosezy.R.string.cancel),
                                maxLines = 1,
                                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 13.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    val selectedCount = inspectionResult.profiles.count { selections[it.originalUserId] == true }
                    Button(
                        onClick = {
                            val decisions = inspectionResult.profiles.map { summary ->
                                ProfileImportDecision(
                                    summary = summary,
                                    isSelected = selections[summary.originalUserId] ?: true,
                                    conflictStrategy = strategies[summary.originalUserId] ?: ConflictStrategy.CREATE_NEW
                                )
                            }
                            onConfirmImport(decisions)
                        },
                        enabled = selectedCount > 0,
                        modifier = Modifier
                            .weight(0.65f)
                            .height(48.dp),
                        shape = RoundedCornerShape(12.dp),
                        contentPadding = PaddingValues(horizontal = 6.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary
                        )
                    ) {
                        Text(
                            text = "${androidx.compose.ui.res.stringResource(com.example.dosezy.R.string.import_profile_btn)} ($selectedCount)",
                            maxLines = 1,
                            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                            fontWeight = FontWeight.Bold,
                            fontSize = 13.sp
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun StrategyPill(
    label: String,
    isSelected: Boolean,
    onClick: () -> Unit,
    activeColor: Color,
    modifier: Modifier = Modifier
) {
    val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val bg = if (isSelected) activeColor.copy(alpha = 0.2f) else (if (isDark) Color(0xFF272A30) else Color(0xFFE5E7EB))
    val textCol = if (isSelected) activeColor else (if (isDark) Color(0xFF9CA3AF) else Color(0xFF4B5563))

    // Guard: Respect LocalStrongBorders setting in Non-Border Mode instead of drawing unconditional selection borders
    Surface(
        onClick = onClick,
        modifier = modifier.defaultMinSize(minHeight = 48.dp),
        shape = RoundedCornerShape(8.dp),
        color = bg,
        border = if (isSelected) dosezyStrongBorder(color = activeColor, width = 1.dp, alpha = 1f) else null
    ) {
        Box(
            modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = label,
                fontSize = 11.sp,
                maxLines = 2,
                lineHeight = 13.sp,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                color = textCol,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center
            )
        }
    }
}
