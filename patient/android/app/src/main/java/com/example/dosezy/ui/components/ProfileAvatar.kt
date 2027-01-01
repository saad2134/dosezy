/*
 * Copyright (c) 2026 Saad <reach.saad@outlook.com> (@saad2134)
 * Licensed under the MIT License. See LICENSE in the project root for license information.
 */

package com.example.dosezy.ui.components

import androidx.annotation.StringRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Face
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.example.dosezy.R
import com.example.dosezy.ui.theme.LocalStrongBorders
import com.example.dosezy.ui.theme.dosezyFieldUnfocusedBorderColor
import com.example.dosezy.ui.theme.dosezyStrongBorder
import com.example.dosezy.utils.ImageUtils
import java.io.File
import java.text.BreakIterator
import java.util.Locale

data class AvatarCategorySpec(
    @StringRes val titleRes: Int,
    val glyphs: List<String>
)

object ProfileAvatarPresets {
    const val AVATAR_INITIALS_TOKEN = "INITIALS"
    const val DEFAULT_AVATAR_COLOR = "#1193D4"

    val CATEGORIES: List<AvatarCategorySpec> = listOf(
        AvatarCategorySpec(
            titleRes = R.string.avatar_category_people,
            glyphs = listOf("🧑", "👩", "👨", "👧", "👦", "👵", "👴", "👶")
        ),
        AvatarCategorySpec(
            titleRes = R.string.avatar_category_pets,
            glyphs = listOf("🐶", "😺", "🐰", "🐹", "🐦", "🐄", "🐟", "🐾")
        )
    )

    fun extractReplacementEmoji(previous: String, incoming: String): String {
        val trimmed = incoming.trim()
        if (trimmed.isEmpty()) return ""
        val graphemes = mutableListOf<String>()
        val iterator = BreakIterator.getCharacterInstance()
        iterator.setText(trimmed)
        var start = iterator.first()
        var end = iterator.next()
        while (end != BreakIterator.DONE) {
            if (end > start) {
                graphemes.add(trimmed.substring(start, end))
            }
            start = end
            end = iterator.next()
        }
        if (graphemes.isEmpty()) return trimmed.take(1)
        if (graphemes.size == 1) return graphemes[0]
        return graphemes.firstOrNull { it != previous } ?: graphemes.last()
    }

    fun extractFirstGrapheme(input: String): String {
        val trimmed = input.trim()
        if (trimmed.isEmpty()) return ""
        val iterator = BreakIterator.getCharacterInstance()
        iterator.setText(trimmed)
        val start = iterator.first()
        val end = iterator.next()
        return if (end != BreakIterator.DONE && end > start) {
            trimmed.substring(start, end)
        } else {
            trimmed.take(1)
        }
    }

    fun extractInitials(fullName: String): String {
        val words = fullName.trim().split(Regex("\\s+")).filter { it.isNotBlank() }
        if (words.isEmpty()) return "U"
        if (words.size == 1) {
            val first = extractFirstGrapheme(words[0])
            return first.uppercase(Locale.ROOT).ifEmpty { "U" }
        }
        val a = extractFirstGrapheme(words.first()).uppercase(Locale.ROOT)
        val b = extractFirstGrapheme(words.last()).uppercase(Locale.ROOT)
        return (a + b).ifEmpty { "U" }
    }
}

/**
 * Unified squircle profile avatar renderer supporting uploaded photos, customized emoji/preset/initials
 * avatars with background colors, and the default fallback drawable (#185, Rule 12).
 */
@Composable
fun ProfileAvatar(
    profilePicPath: String?,
    avatarIcon: String?,
    avatarColor: String?,
    fullName: String = "",
    size: Dp = 48.dp,
    cornerRadius: Dp = 12.dp,
    contentDescription: String? = null,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val shape = RoundedCornerShape(cornerRadius)
    val resolvedPhotoModel = remember(profilePicPath) {
        if (profilePicPath.isNullOrBlank()) {
            null
        } else {
            val clean = profilePicPath.removePrefix("file://")
            if (clean.startsWith("/") || profilePicPath.startsWith("file://")) {
                File(clean).takeIf { it.exists() }
            } else {
                ImageUtils.resolveImageModel(profilePicPath)
            }
        }
    }

    if (resolvedPhotoModel != null) {
        AsyncImage(
            model = ImageRequest.Builder(context)
                .data(resolvedPhotoModel)
                .crossfade(true)
                .build(),
            contentDescription = contentDescription,
            modifier = modifier
                .size(size)
                .clip(shape),
            placeholder = painterResource(id = R.drawable.default_profile),
            error = painterResource(id = R.drawable.default_profile),
            contentScale = ContentScale.Crop
        )
    } else if (!avatarIcon.isNullOrBlank()) {
        val bgHex = avatarColor?.let(::normalizeHexColorInput) ?: ProfileAvatarPresets.DEFAULT_AVATAR_COLOR
        val bgColor = parseHexColor(bgHex)
        val isDarkTheme = MaterialTheme.colorScheme.background.luminance() < 0.5f
        val strongBorders = LocalStrongBorders.current
        val bgLum = bgColor.luminance()
        val needsContrastRim = (!isDarkTheme && bgLum > 0.75f) || (isDarkTheme && bgLum < 0.14f)
        val borderColor = resolveSwatchBorderColor(
            swatchColor = bgColor,
            isSelected = false,
            isDarkTheme = isDarkTheme,
            selectedColor = MaterialTheme.colorScheme.onSurface,
            outlineColor = MaterialTheme.colorScheme.outline
        )
        val isInitials = avatarIcon == ProfileAvatarPresets.AVATAR_INITIALS_TOKEN
        val glyphText = if (isInitials) {
            ProfileAvatarPresets.extractInitials(fullName)
        } else {
            avatarIcon
        }
        val fontSize = if (isInitials) (size.value * 0.40f).sp else (size.value * 0.52f).sp

        Box(
            modifier = modifier
                .size(size)
                .clip(shape)
                .background(bgColor)
                .then(
                    if (strongBorders || needsContrastRim) {
                        Modifier.border(width = 1.dp, color = borderColor, shape = shape)
                    } else {
                        Modifier
                    }
                ),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = glyphText,
                style = TextStyle(
                    fontSize = fontSize,
                    fontWeight = if (isInitials) FontWeight.Bold else FontWeight.Normal,
                    color = contrastingContentColor(bgColor),
                    platformStyle = PlatformTextStyle(includeFontPadding = false)
                ),
                maxLines = 1,
                textAlign = TextAlign.Center
            )
        }
    } else {
        Image(
            painter = painterResource(id = R.drawable.default_profile),
            contentDescription = contentDescription,
            modifier = modifier
                .size(size)
                .clip(shape),
            contentScale = ContentScale.Crop
        )
    }
}

/**
 * Dialog for picking a profile avatar (presets, pets, initials, or custom emoji)
 * paired with a customizable squircle background color palette (#185, Rule 12).
 */
@Composable
fun ProfileAvatarDialog(
    fullName: String,
    initialIcon: String?,
    initialColor: String?,
    onDismiss: () -> Unit,
    onAvatarConfirmed: (String?, String?) -> Unit
) {
    val strongBorders = LocalStrongBorders.current
    // Guard: Persist in-progress avatar/color/emoji edits across Activity recreations (#BUG-AVATAR-DIALOG-STATELOSS)
    var selectedIcon by androidx.compose.runtime.saveable.rememberSaveable(initialIcon) {
        mutableStateOf(
            initialIcon?.takeIf { it.isNotBlank() } ?: ProfileAvatarPresets.CATEGORIES.first().glyphs.first()
        )
    }
    var selectedColorHex by androidx.compose.runtime.saveable.rememberSaveable(initialColor) {
        mutableStateOf(initialColor?.let(::normalizeHexColorInput) ?: ProfileAvatarPresets.DEFAULT_AVATAR_COLOR)
    }
    var customEmojiInput by androidx.compose.runtime.saveable.rememberSaveable(initialIcon) {
        val isCustom = !initialIcon.isNullOrBlank() &&
            initialIcon != ProfileAvatarPresets.AVATAR_INITIALS_TOKEN &&
            ProfileAvatarPresets.CATEGORIES.none { cat -> initialIcon in cat.glyphs }
        mutableStateOf(if (isCustom) initialIcon.orEmpty() else "")
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        tonalElevation = 0.dp,
        containerColor = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(24.dp),
        title = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.Face,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(22.dp)
                )
                Text(
                    text = stringResource(R.string.profile_avatar_dialog_title),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // Live Avatar Preview Card
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                    border = dosezyStrongBorder(width = 1.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        ProfileAvatar(
                            profilePicPath = null,
                            avatarIcon = selectedIcon,
                            avatarColor = selectedColorHex,
                            fullName = fullName,
                            size = 56.dp,
                            cornerRadius = 16.dp
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = fullName.trim().ifEmpty { stringResource(R.string.profile_avatar_preview_label) },
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = selectedColorHex,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        if (initialIcon != null) {
                            // Guard: Reset uses a non-border squircle frame by default and adds an outline only when Strong Borders is ON (Rule 12)
                            Surface(
                                onClick = { onAvatarConfirmed(null, null) },
                                shape = RoundedCornerShape(10.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f),
                                tonalElevation = 0.dp,
                                border = dosezyStrongBorder(width = 1.dp)
                            ) {
                                Text(
                                    text = stringResource(R.string.profile_avatar_reset),
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp)
                                )
                            }
                        }
                    }
                }

                // Initials Quick Option
                val initialsSelected = selectedIcon == ProfileAvatarPresets.AVATAR_INITIALS_TOKEN
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = if (initialsSelected) {
                        MaterialTheme.colorScheme.primaryContainer.copy(alpha = if (strongBorders) 0.6f else 0.9f)
                    } else {
                        MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f)
                    },
                    border = if (initialsSelected && strongBorders) {
                        BorderStroke(2.dp, MaterialTheme.colorScheme.primary)
                    } else {
                        dosezyStrongBorder(width = 1.dp)
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .clickable {
                            selectedIcon = ProfileAvatarPresets.AVATAR_INITIALS_TOKEN
                            customEmojiInput = ""
                        }
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        ProfileAvatar(
                            profilePicPath = null,
                            avatarIcon = ProfileAvatarPresets.AVATAR_INITIALS_TOKEN,
                            avatarColor = selectedColorHex,
                            fullName = fullName,
                            size = 32.dp,
                            cornerRadius = 9.dp
                        )
                        Text(
                            text = stringResource(R.string.profile_avatar_use_initials),
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }

                // Categorized Avatar Preset Grids (People, Pets)
                ProfileAvatarPresets.CATEGORIES.forEach { category ->
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = stringResource(category.titleRes),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        category.glyphs.chunked(4).forEach { rowGlyphs ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                rowGlyphs.forEach { glyph ->
                                    val isSelected = selectedIcon == glyph
                                    Surface(
                                        shape = RoundedCornerShape(12.dp),
                                        color = if (isSelected) {
                                            MaterialTheme.colorScheme.primaryContainer.copy(alpha = if (strongBorders) 0.7f else 0.9f)
                                        } else {
                                            MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f)
                                        },
                                        border = if (isSelected && strongBorders) {
                                            BorderStroke(2.dp, MaterialTheme.colorScheme.primary)
                                        } else {
                                            dosezyStrongBorder(width = 1.dp)
                                        },
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(44.dp)
                                            .clip(RoundedCornerShape(12.dp))
                                            .clickable {
                                                selectedIcon = glyph
                                                customEmojiInput = ""
                                            }
                                    ) {
                                        Box(contentAlignment = Alignment.Center) {
                                            Text(
                                                text = glyph,
                                                fontSize = 22.sp,
                                                textAlign = TextAlign.Center
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                // Custom Emoji Entry Field
                OutlinedTextField(
                    value = customEmojiInput,
                    onValueChange = { raw ->
                        val grapheme = ProfileAvatarPresets.extractReplacementEmoji(customEmojiInput, raw)
                        customEmojiInput = grapheme
                        if (grapheme.isNotEmpty()) {
                            selectedIcon = grapheme
                        }
                    },
                    label = { Text(stringResource(R.string.profile_avatar_custom_emoji_label)) },
                    placeholder = { Text("😊") },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = MaterialTheme.colorScheme.primary,
                        unfocusedBorderColor = dosezyFieldUnfocusedBorderColor()
                    ),
                    modifier = Modifier.fillMaxWidth()
                )

                // Background Color Swatches + Custom Color Picker
                SwatchColorPaletteGrid(
                    title = stringResource(R.string.profile_avatar_bg_color_label),
                    selectedColorHex = selectedColorHex,
                    onColorSelected = { hex -> selectedColorHex = hex },
                    previewSubtitle = fullName.trim().ifEmpty { stringResource(R.string.profile_avatar_preview_label) },
                    previewGraphic = { hex ->
                        ProfileAvatar(
                            profilePicPath = null,
                            avatarIcon = selectedIcon,
                            avatarColor = hex,
                            fullName = fullName,
                            size = 48.dp,
                            cornerRadius = 14.dp
                        )
                    }
                )
            }
        },
        dismissButton = {
            DialogCancelButton(onClick = onDismiss)
        },
        confirmButton = {
            Button(
                onClick = { onAvatarConfirmed(selectedIcon, selectedColorHex) },
                shape = RoundedCornerShape(12.dp),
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
                Text(
                    text = stringResource(R.string.action_apply),
                    fontWeight = FontWeight.SemiBold
                )
            }
        }
    )
}
