/*
 * Copyright (c) 2026 Saad <reach.saad@outlook.com> (@saad2134)
 * Licensed under the MIT License. See LICENSE in the project root for license information.
 */

package com.example.dosezy.ui.subscreens

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.windowInsetsBottomHeight
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.ReceiptLong
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import com.example.dosezy.ui.theme.dosezyFieldUnfocusedBorderColor
import com.example.dosezy.ui.theme.dosezyStrongBorder
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavController
import com.example.dosezy.R
import com.example.dosezy.data.export.DataExporter
import com.example.dosezy.data.model.Medicine
import com.example.dosezy.data.model.User
import com.example.dosezy.data.model.getLocalizedName
import com.example.dosezy.data.model.normalizeArabicDigits
import com.example.dosezy.ui.components.TopBar
import com.example.dosezy.ui.viewmodels.MedicineViewModel
import com.example.dosezy.ui.viewmodels.UserViewModel
import com.example.dosezy.utils.DosageFormatUtils
import com.example.dosezy.utils.sharedMedicineViewModel
import com.example.dosezy.utils.sharedUserViewModel

/**
 * Dedicated subscreen for compiling and exporting pharmacy prescription refill orders (#155).
 *
 * Provides a layman-friendly interface with:
 * - Smart default filter that opens on non-empty medicines lists
 * - Direct "Message Preview" without technical jargon
 * - Consistent grayed-out disabled states for both Copy and Share actions
 * - 100% squircle frame geometry adhering to Rule 12
 */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun PharmacyOrderScreen(
    navController: NavController,
    userViewModel: UserViewModel = sharedUserViewModel(),
    medicineViewModel: MedicineViewModel = sharedMedicineViewModel()
) {
    val context = LocalContext.current
    val currentUser by userViewModel.currentUser.collectAsState()
    val allUsers by userViewModel.users.collectAsState()
    val medicines by medicineViewModel.medicines.collectAsState()

    val dataExporter = remember(context) {
        userViewModel.createDataExporter(context)
    }

    if (currentUser == null) {
        Surface(
            modifier = Modifier.fillMaxSize(),
            color = MaterialTheme.colorScheme.background
        ) {
            Box(contentAlignment = Alignment.Center) {
                Text(
                    text = stringResource(R.string.no_profiles_found),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        return
    }

    val user = currentUser!!
    // Guard: Key rememberSaveable on user.userId so extra family profile selections survive rotation while resetting only on profile switch
    val selectedUserIds = androidx.compose.runtime.saveable.rememberSaveable(
        user.userId,
        saver = com.example.dosezy.utils.FormStateSavers.StringSnapshotListSaver
    ) { mutableStateListOf(user.userId) }

    // Map of userId -> list of active medicines
    var allProfilesMedicines by remember {
        mutableStateOf<Map<String, List<Medicine>>>(mapOf(user.userId to medicines.filter { !it.isArchived }))
    }

    LaunchedEffect(selectedUserIds.toList(), allUsers, medicines) {
        val map = mutableMapOf<String, List<Medicine>>()
        selectedUserIds.forEach { uid ->
            if (uid == user.userId) {
                map[uid] = medicines.filter { !it.isArchived }
            } else {
                try {
                    map[uid] = dataExporter.getActiveMedicinesForUser(uid)
                } catch (e: Exception) {
                    map[uid] = emptyList()
                }
            }
        }
        allProfilesMedicines = map
    }

    val activeMedicines = remember(allProfilesMedicines) {
        allProfilesMedicines.values.flatten()
    }

    val lowStockMedicines = remember(activeMedicines) {
        activeMedicines.filter { med ->
            val stock = med.currentStock ?: return@filter false
            val threshold = med.refillThreshold ?: 0.0
            stock <= threshold || stock <= 5.0
        }
    }

    // Guard: By default the filter opens on a list that already has items (#155 Idea 4)
    var onlyLowStock by androidx.compose.runtime.saveable.rememberSaveable(user.userId) { mutableStateOf(false) }
    var hasAutoSelectedFilter by androidx.compose.runtime.saveable.rememberSaveable(user.userId) { mutableStateOf(false) }

    LaunchedEffect(activeMedicines, lowStockMedicines) {
        if (!hasAutoSelectedFilter && activeMedicines.isNotEmpty()) {
            onlyLowStock = lowStockMedicines.isNotEmpty()
            hasAutoSelectedFilter = true
        }
    }

    var supplyDays by androidx.compose.runtime.saveable.rememberSaveable { mutableIntStateOf(30) }
    var isCustomDays by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    var customDaysInput by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf("28") }
    var includeStockInOrder by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    var includeDosageInOrder by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(true) }

    val displayedMedicines = remember(onlyLowStock, activeMedicines, lowStockMedicines) {
        if (onlyLowStock) lowStockMedicines else activeMedicines
    }

    // Guard: Retain user selections across filter toggles, profile changes, and rotation (#BUG-2)
    val selectedMedicineIds = androidx.compose.runtime.saveable.rememberSaveable(
        saver = com.example.dosezy.utils.FormStateSavers.StringSnapshotListSaver
    ) {
        mutableStateListOf<String>().apply {
            addAll(displayedMedicines.map { it.medicineId })
        }
    }
    val knownMedicineIds = androidx.compose.runtime.saveable.rememberSaveable(
        saver = com.example.dosezy.utils.FormStateSavers.StringMutableSetSaver
    ) { mutableSetOf<String>().apply { addAll(displayedMedicines.map { it.medicineId }) } }

    LaunchedEffect(displayedMedicines) {
        displayedMedicines.forEach { med ->
            if (knownMedicineIds.add(med.medicineId)) {
                if (med.medicineId !in selectedMedicineIds) {
                    selectedMedicineIds.add(med.medicineId)
                }
            }
        }
    }

    val customQuantities = androidx.compose.runtime.saveable.rememberSaveable(
        saver = com.example.dosezy.utils.FormStateSavers.StringIntSnapshotMapSaver
    ) { mutableStateMapOf<String, Int>() }
    val userEditedMedicineIds = androidx.compose.runtime.saveable.rememberSaveable(
        saver = com.example.dosezy.utils.FormStateSavers.StringMutableSetSaver
    ) { mutableSetOf<String>() }

    fun calculateDefaultQty(med: Medicine, days: Int): Int {
        val owner = allUsers.find { it.userId == med.userId }
        val userLocale = owner?.let { com.example.dosezy.utils.LocaleHelper.getLocale(it.language, context) }
            ?: java.util.Locale.getDefault()
        val weekendDays = com.example.dosezy.utils.TimeFormatUtils.resolveWeekendDayOfWeeks(owner?.weekendDays, userLocale)
        return med.calculateRefillQuantity(days, weekendDays)
    }

    // Guard: Only initialize default quantities for medicines not manually adjusted by the user
    LaunchedEffect(displayedMedicines, supplyDays) {
        displayedMedicines.forEach { med ->
            if (med.medicineId !in userEditedMedicineIds) {
                customQuantities[med.medicineId] = calculateDefaultQty(med, supplyDays)
            }
        }
    }

    val selectedMedicinesList = remember(displayedMedicines, selectedMedicineIds.toList()) {
        displayedMedicines.filter { it.medicineId in selectedMedicineIds }
    }

    val isCustomDaysValid = !isCustomDays ||
        (customDaysInput.normalizeArabicDigits().toIntOrNull()?.let { it in 1..365 } == true)

    val orderText = remember(allProfilesMedicines, displayedMedicines, selectedMedicinesList, supplyDays, isCustomDaysValid, customQuantities.toMap(), includeStockInOrder, includeDosageInOrder) {
        if (selectedMedicinesList.isEmpty() || !isCustomDaysValid) ""
        else {
            val selectedUsers = allUsers.filter { it.userId in selectedUserIds }
            // Guard: Restrict generated order text strictly to currently filtered/displayed medicines so Low-Stock filter matches exported lines
            val displayedIds = displayedMedicines.map { it.medicineId }.toSet()
            val profilesWithMeds = selectedUsers.map { u ->
                val userMeds = (allProfilesMedicines[u.userId] ?: emptyList()).filter { med ->
                    med.medicineId in selectedMedicineIds && med.medicineId in displayedIds
                }
                u to userMeds
            }.filter { it.second.isNotEmpty() }

            dataExporter.generateConsolidatedPharmacyOrderText(
                profilesWithMedicines = profilesWithMeds,
                supplyDays = supplyDays,
                customQuantities = customQuantities.toMap(),
                includeStock = includeStockInOrder,
                includeDosage = includeDosageInOrder
            )
        }
    }

    val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val bannerBg = if (isDark) Color(0xFF1193D4).copy(alpha = 0.18f) else Color(0xFF1193D4).copy(alpha = 0.10f)

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            TopBar(
                navController = navController,
                currentUser = user,
                title = stringResource(R.string.menu_pharmacy_order),
                showBackButton = true,
                actions = {}
            )

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .imePadding()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 16.dp)
            ) {
                // Header Intro Banner Card
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp), // Squircle per Rule 12
                    colors = CardDefaults.cardColors(containerColor = bannerBg),
                    border = dosezyStrongBorder(color = MaterialTheme.colorScheme.primary)
                ) {
                    Row(
                        modifier = Modifier.padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Surface(
                            shape = RoundedCornerShape(12.dp), // Squircle per Rule 12
                            color = MaterialTheme.colorScheme.primaryContainer,
                            modifier = Modifier.size(44.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Default.ReceiptLong,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                    modifier = Modifier.size(24.dp)
                                )
                            }
                        }
                        Spacer(modifier = Modifier.width(14.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            // Guard: Header description displayed directly without duplicating Navbar title (#155 follow-up)
                            Text(
                                text = stringResource(R.string.pharmacy_order_desc),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))

                // Non-clinical estimation notice
                Surface(
                    shape = RoundedCornerShape(10.dp), // Squircle per Rule 12
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = stringResource(R.string.pharmacy_refill_estimation_disclaimer),
                        fontSize = 11.sp,
                        lineHeight = 15.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)
                    )
                }

                Spacer(modifier = Modifier.height(16.dp))

                // Multi-Profile Selection (if multiple users exist)
                if (allUsers.size > 1) {
                    Text(
                        text = stringResource(R.string.pharmacy_order_profile_filter),
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        allUsers.forEach { profile ->
                            val isSelected = profile.userId in selectedUserIds
                            val strongBorders = com.example.dosezy.ui.theme.LocalStrongBorders.current
                            Surface(
                                onClick = {
                                    if (isSelected) {
                                        if (selectedUserIds.size > 1) {
                                            selectedUserIds.remove(profile.userId)
                                        }
                                    } else {
                                        selectedUserIds.add(profile.userId)
                                    }
                                },
                                shape = RoundedCornerShape(10.dp), // Squircle per Rule 12
                                color = if (isSelected) {
                                    MaterialTheme.colorScheme.primaryContainer
                                } else {
                                    MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
                                },
                                border = if (strongBorders) {
                                    if (isSelected) androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.primary)
                                    else dosezyStrongBorder(width = 1.dp)
                                } else null
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    if (isSelected) {
                                        Icon(
                                            imageVector = Icons.Default.Check,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                            modifier = Modifier.size(16.dp)
                                        )
                                    }
                                    Text(
                                        text = profile.fullName,
                                        fontSize = 12.sp,
                                        fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                                        color = if (isSelected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1
                                    )
                                }
                            }
                        }
                    }
                    Spacer(modifier = Modifier.height(14.dp))
                }

                // Scope Filter (Low Stock vs All) - uses same pill surface style as Days of Supply but larger
                Text(
                    text = stringResource(R.string.pharmacy_order_refill_filter),
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(6.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    PharmacySegmentedOptionButton(
                        text = "${stringResource(R.string.pharmacy_order_scope_low_stock)} (${lowStockMedicines.size})",
                        selected = onlyLowStock,
                        onClick = { onlyLowStock = true },
                        height = 46.dp,
                        fontSize = 14.sp,
                        horizontalPadding = 10.dp,
                        modifier = Modifier.weight(1f)
                    )

                    PharmacySegmentedOptionButton(
                        text = "${stringResource(R.string.pharmacy_order_scope_all)} (${activeMedicines.size})",
                        selected = !onlyLowStock,
                        onClick = { onlyLowStock = false },
                        height = 46.dp,
                        fontSize = 14.sp,
                        horizontalPadding = 10.dp,
                        modifier = Modifier.weight(1f)
                    )
                }

                Spacer(modifier = Modifier.height(14.dp))

                // Days of Supply Selection
                Text(
                    text = stringResource(R.string.pharmacy_order_days_supply),
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(6.dp))
                val presetDays = listOf(15, 30, 60, 90)
                val isCustomSelected = isCustomDays || supplyDays !in presetDays
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    presetDays.forEach { days ->
                        val isSelected = !isCustomSelected && supplyDays == days
                        PharmacySegmentedOptionButton(
                            text = stringResource(R.string.pharmacy_order_days_format_short, days),
                            selected = isSelected,
                            onClick = {
                                isCustomDays = false
                                supplyDays = days
                            },
                            modifier = Modifier.weight(1f)
                        )
                    }

                    // Custom supply days chip
                    PharmacySegmentedOptionButton(
                        text = if (isCustomSelected && isCustomDaysValid && supplyDays !in presetDays) {
                            stringResource(R.string.pharmacy_order_days_format_short, supplyDays)
                        } else {
                            stringResource(R.string.pharmacy_order_days_custom)
                        },
                        selected = isCustomSelected,
                        onClick = {
                            isCustomDays = true
                            val parsed = customDaysInput.normalizeArabicDigits().filter { it.isDigit() }.toIntOrNull()
                            if (parsed != null && parsed in 1..365) {
                                supplyDays = parsed
                            } else {
                                customDaysInput = "28"
                                supplyDays = 28
                            }
                        },
                        horizontalPadding = 4.dp,
                        modifier = Modifier.weight(1.15f)
                    )
                }

                if (isCustomSelected) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedTextField(
                            value = customDaysInput,
                            onValueChange = { newVal ->
                                val normalized = newVal.normalizeArabicDigits().filter { it.isDigit() }
                                if (normalized.length <= 3) {
                                    customDaysInput = normalized
                                    val parsed = normalized.toIntOrNull()
                                    if (parsed != null && parsed in 1..365) {
                                        supplyDays = parsed
                                    }
                                }
                            },
                            label = {
                                Text(
                                    text = stringResource(R.string.pharmacy_order_custom_days_label),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            },
                            placeholder = { Text(stringResource(R.string.pharmacy_order_custom_days_placeholder)) },
                            singleLine = true,
                            isError = isCustomDays && !isCustomDaysValid,
                            supportingText = if (isCustomDays && !isCustomDaysValid) {
                                { Text("1 - 365") }
                            } else null,
                            keyboardOptions = KeyboardOptions(
                                keyboardType = KeyboardType.Number,
                                imeAction = ImeAction.Done
                            ),
                            shape = RoundedCornerShape(12.dp), // Squircle per Rule 12
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = if (isCustomDays && !isCustomDaysValid) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                                unfocusedBorderColor = dosezyFieldUnfocusedBorderColor(isError = isCustomDays && !isCustomDaysValid),
                                errorBorderColor = MaterialTheme.colorScheme.error
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .defaultMinSize(minHeight = 56.dp),
                            trailingIcon = {
                                Text(
                                    text = stringResource(R.string.unit_days_suffix),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(end = 12.dp)
                                )
                            }
                        )

                        // Decrement button (-)
                        Surface(
                            shape = RoundedCornerShape(10.dp), // Squircle per Rule 12
                            color = MaterialTheme.colorScheme.surfaceVariant,
                            modifier = Modifier
                                .size(48.dp)
                                .clickable {
                                    // Guard: Clamp both stepper bounds within 1..365 so manual >365 input cannot remain out of range
                                    val current = customDaysInput.normalizeArabicDigits().toIntOrNull() ?: supplyDays
                                    val next = (current - 1).coerceIn(1, 365)
                                    customDaysInput = next.toString()
                                    supplyDays = next
                                }
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Text(
                                    text = "-",
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 22.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }

                        // Increment button (+)
                        Surface(
                            shape = RoundedCornerShape(10.dp), // Squircle per Rule 12
                            color = MaterialTheme.colorScheme.surfaceVariant,
                            modifier = Modifier
                                .size(48.dp)
                                .clickable {
                                    val current = customDaysInput.normalizeArabicDigits().toIntOrNull() ?: supplyDays
                                    val next = (current + 1).coerceIn(1, 365)
                                    customDaysInput = next.toString()
                                    supplyDays = next
                                }
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Text(
                                    text = "+",
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 20.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))

                // Options: Dosage & Stock privacy toggles
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(10.dp)) // Squircle per Rule 12
                            .clickable { includeDosageInOrder = !includeDosageInOrder }
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Checkbox(
                            checked = includeDosageInOrder,
                            onCheckedChange = { includeDosageInOrder = it },
                            colors = CheckboxDefaults.colors(
                                checkedColor = MaterialTheme.colorScheme.primary
                            )
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = stringResource(R.string.pharmacy_order_include_dosage),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }

                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(10.dp)) // Squircle per Rule 12
                            .clickable { includeStockInOrder = !includeStockInOrder }
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Checkbox(
                            checked = includeStockInOrder,
                            onCheckedChange = { includeStockInOrder = it },
                            colors = CheckboxDefaults.colors(
                                checkedColor = MaterialTheme.colorScheme.primary
                            )
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = stringResource(R.string.pharmacy_order_include_stock),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))

                // Medicine Selection Checklist
                if (displayedMedicines.isNotEmpty()) {
                    Text(
                        text = stringResource(R.string.pharmacy_order_medicines_include, selectedMedicinesList.size, displayedMedicines.size),
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.height(6.dp))

                    val selectedUsersList = allUsers.filter { it.userId in selectedUserIds }
                    val isMultiProfileSelected = selectedUsersList.size > 1

                    Surface(
                        shape = RoundedCornerShape(14.dp), // Squircle per Rule 12
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                        border = dosezyStrongBorder(),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier
                                .padding(horizontal = 8.dp, vertical = 6.dp)
                        ) {
                            @Composable
                            fun MedicineItemRow(med: Medicine) {
                                val isChecked = med.medicineId in selectedMedicineIds
                                val currentQty = customQuantities[med.medicineId] ?: calculateDefaultQty(med, supplyDays)
                                val unitSuffix = com.example.dosezy.utils.DosageFormatUtils.formatPharmacyRowContainerSuffix(
                                    med.dosageUnit,
                                    med.pillShape,
                                    currentQty
                                )

                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(8.dp)) // Squircle per Rule 12
                                        .padding(horizontal = 4.dp, vertical = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Checkbox(
                                        checked = isChecked,
                                        onCheckedChange = { checked ->
                                            if (checked) {
                                                if (med.medicineId !in selectedMedicineIds) {
                                                    selectedMedicineIds.add(med.medicineId)
                                                }
                                            } else {
                                                selectedMedicineIds.remove(med.medicineId)
                                            }
                                        },
                                        modifier = Modifier.size(48.dp),
                                        colors = CheckboxDefaults.colors(
                                            checkedColor = MaterialTheme.colorScheme.primary
                                        )
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Column(
                                        modifier = Modifier
                                            .weight(1f)
                                            .clickable {
                                                if (isChecked) {
                                                    selectedMedicineIds.remove(med.medicineId)
                                                } else {
                                                    selectedMedicineIds.add(med.medicineId)
                                                }
                                            }
                                    ) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            modifier = Modifier.fillMaxWidth()
                                        ) {
                                            Text(
                                                text = med.medicationName,
                                                style = MaterialTheme.typography.bodyMedium,
                                                fontWeight = FontWeight.SemiBold,
                                                color = MaterialTheme.colorScheme.onSurface,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                // Guard: Allow dosage suffix space so long medicine names ellipsize instead of clipping dosage off-screen
                                                modifier = Modifier.weight(1f, fill = false)
                                            )
                                            if (includeDosageInOrder) {
                                                val metaLabel = com.example.dosezy.utils.DosageFormatUtils.formatLocalizedPharmacyItemMeta(context, med)
                                                if (metaLabel.isNotBlank()) {
                                                    Text(
                                                        text = " ($metaLabel)",
                                                        style = MaterialTheme.typography.bodySmall,
                                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis
                                                    )
                                                }
                                            }
                                        }
                                        if (includeStockInOrder && med.currentStock != null) {
                                            val stockUnitStr = DosageFormatUtils.formatLocalizedStockUnit(
                                                unit = med.dosageUnit,
                                                shape = med.pillShape,
                                                quantity = med.currentStock
                                            )
                                            val stockStr = DosageFormatUtils.formatStockQuantity(med.currentStock)
                                            Text(
                                                text = stringResource(R.string.pharmacy_order_current_stock, stockStr, stockUnitStr),
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.outline
                                            )
                                        }
                                    }

                                    // Compact Stepper with squircle geometry
                                    if (isChecked) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(8.dp)) // Squircle per Rule 12
                                                .background(MaterialTheme.colorScheme.surface)
                                                .padding(horizontal = 4.dp, vertical = 2.dp)
                                        ) {
                                            Surface(
                                                onClick = {
                                                    if (currentQty > 1) {
                                                        userEditedMedicineIds.add(med.medicineId)
                                                        customQuantities[med.medicineId] = currentQty - 1
                                                    }
                                                },
                                                enabled = currentQty > 1,
                                                shape = RoundedCornerShape(8.dp),
                                                color = MaterialTheme.colorScheme.surfaceVariant,
                                                modifier = Modifier.size(48.dp)
                                            ) {
                                                Box(contentAlignment = Alignment.Center) {
                                                    Text(
                                                        text = "-",
                                                        fontWeight = FontWeight.Bold,
                                                        fontSize = 16.sp,
                                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                                    )
                                                }
                                            }

                                            Text(
                                                text = "$currentQty$unitSuffix",
                                                style = MaterialTheme.typography.labelMedium,
                                                fontWeight = FontWeight.Bold,
                                                maxLines = 1,
                                                softWrap = false,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier
                                                    .widthIn(min = 30.dp, max = 96.dp)
                                                    .padding(horizontal = 4.dp),
                                                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                                                color = MaterialTheme.colorScheme.primary
                                            )

                                            Surface(
                                                onClick = {
                                                    userEditedMedicineIds.add(med.medicineId)
                                                    customQuantities[med.medicineId] = currentQty + 1
                                                },
                                                shape = RoundedCornerShape(8.dp),
                                                color = MaterialTheme.colorScheme.primary.copy(alpha = 0.15f),
                                                modifier = Modifier.size(48.dp)
                                            ) {
                                                Box(contentAlignment = Alignment.Center) {
                                                    Text(
                                                        text = "+",
                                                        fontWeight = FontWeight.Bold,
                                                        fontSize = 16.sp,
                                                        color = MaterialTheme.colorScheme.primary
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }

                            if (isMultiProfileSelected) {
                                selectedUsersList.forEach { profileUser ->
                                    val profileMeds = (allProfilesMedicines[profileUser.userId] ?: emptyList()).filter { med ->
                                        if (onlyLowStock) {
                                            val stock = med.currentStock ?: return@filter false
                                            val threshold = med.refillThreshold ?: 0.0
                                            stock <= threshold || stock <= 5.0
                                        } else true
                                    }
                                    if (profileMeds.isNotEmpty()) {
                                        Surface(
                                            shape = RoundedCornerShape(8.dp), // Squircle per Rule 12
                                            color = MaterialTheme.colorScheme.primary.copy(alpha = 0.08f),
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(vertical = 4.dp)
                                        ) {
                                            Row(
                                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Text(
                                                    text = profileUser.fullName,
                                                    style = MaterialTheme.typography.labelMedium,
                                                    fontWeight = FontWeight.Bold,
                                                    color = MaterialTheme.colorScheme.primary
                                                )
                                                Spacer(modifier = Modifier.weight(1f))
                                                val count = profileMeds.count { it.medicineId in selectedMedicineIds }
                                                Text(
                                                    text = "$count/${profileMeds.size}",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            }
                                        }

                                        profileMeds.forEach { med ->
                                            MedicineItemRow(med)
                                        }
                                    }
                                }
                            } else {
                                displayedMedicines.forEach { med ->
                                    MedicineItemRow(med)
                                }
                            }
                        }
                    }
                } else {
                    Surface(
                        shape = RoundedCornerShape(14.dp), // Squircle per Rule 12
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 8.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.pharmacy_order_empty),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(16.dp)
                        )
                    }
                }

                Spacer(modifier = Modifier.height(16.dp))

                // Message Preview (layman-friendly title, #155 Idea 2)
                Text(
                    text = stringResource(R.string.pharmacy_order_markdown_preview),
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(6.dp))

                Surface(
                    shape = RoundedCornerShape(14.dp), // Squircle per Rule 12
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
                    border = dosezyStrongBorder(),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Box(modifier = Modifier.padding(14.dp)) {
                        SelectionContainer {
                            Text(
                                text = if (orderText.isNotBlank()) orderText else stringResource(R.string.pharmacy_order_empty),
                                style = MaterialTheme.typography.bodySmall,
                                fontFamily = FontFamily.Monospace,
                                fontSize = 11.sp,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(24.dp))

                // Bottom Action Buttons with consistent grayed-out disabled states (#155 Idea 3)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    // Copy Text button: Filled with secondaryContainer when enabled, grayed out when disabled
                    Button(
                        onClick = {
                            if (orderText.isNotBlank() && isCustomDaysValid) {
                                dataExporter.copyToClipboard(orderText)
                            }
                        },
                        enabled = orderText.isNotBlank() && isCustomDaysValid,
                        shape = RoundedCornerShape(14.dp), // Squircle per Rule 12
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.secondaryContainer,
                            contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                            disabledContainerColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.12f),
                            disabledContentColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.ContentCopy,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = stringResource(R.string.pharmacy_order_copy),
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 13.sp,
                            maxLines = 1
                        )
                    }

                    // Share via Chat button: Filled with primary when enabled, grayed out when disabled
                    Button(
                        onClick = {
                            if (orderText.isNotBlank() && isCustomDaysValid) {
                                dataExporter.shareText(orderText, context.getString(R.string.pharmacy_order_title))
                            }
                        },
                        enabled = orderText.isNotBlank() && isCustomDaysValid,
                        shape = RoundedCornerShape(14.dp), // Squircle per Rule 12
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary,
                            disabledContainerColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.12f),
                            disabledContentColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)
                        ),
                        modifier = Modifier
                            .weight(1.3f)
                            .height(48.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Share,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = stringResource(R.string.pharmacy_order_share),
                            fontWeight = FontWeight.Bold,
                            fontSize = 13.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                Spacer(modifier = Modifier.height(16.dp))
                // Guard: Navigation bar insets prevent buttons from being obscured by 3-button OS navs when scrolled down (#155 follow-up)
                Spacer(modifier = Modifier.windowInsetsBottomHeight(WindowInsets.navigationBars))
                Spacer(modifier = Modifier.height(16.dp))
            }
        }
    }
}

/**
 * Shared segmented pill option button matching Days of Supply geometry: filled primary when active,
 * filled surfaceVariant with no outline (or strong border when Strong Borders is ON) when inactive.
 */
@Composable
internal fun PharmacySegmentedOptionButton(
    text: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    height: Dp = 38.dp,
    fontSize: TextUnit = 12.sp,
    horizontalPadding: Dp = 6.dp
) {
    // Guard: Match Days of Supply off state (surfaceVariant fill without FilterChip outline unless Strong Borders is ON)
    Surface(
        shape = RoundedCornerShape(10.dp), // Squircle per Rule 12
        color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant,
        border = if (!selected) dosezyStrongBorder() else null,
        modifier = modifier
            .height(height)
            .clickable(onClick = onClick)
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.padding(horizontal = horizontalPadding)
        ) {
            Text(
                text = text,
                fontSize = fontSize,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                color = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
