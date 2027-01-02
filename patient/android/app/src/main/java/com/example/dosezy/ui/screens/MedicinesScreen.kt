/*
 * Copyright (c) 2026 Saad <reach.saad@outlook.com> (@saad2134)
 * Licensed under the MIT License. See LICENSE in the project root for license information.
 */

package com.example.dosezy.ui.screens

import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.luminance
import com.example.dosezy.ui.theme.LocalStrongBorders
import com.example.dosezy.ui.theme.dosezySearchBorderColor
import com.example.dosezy.ui.theme.dosezyStrongBorder

import android.net.Uri
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.shape.RoundedCornerShape
import com.example.dosezy.ui.components.MedicationNoteChip
import com.example.dosezy.ui.components.MedicationStockBadge
import com.example.dosezy.ui.components.mirrorInRtl
import com.example.dosezy.ui.components.navigateSafely
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Medication
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Sort
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Divider
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHostState
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.navigation.NavController
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.compose.ui.res.stringResource
import com.example.dosezy.R
import coil.compose.rememberAsyncImagePainter
import coil.request.ImageRequest
import com.example.dosezy.data.model.DosageUnit
import com.example.dosezy.data.model.FrequencyPattern
import com.example.dosezy.data.model.Medicine
import com.example.dosezy.data.model.MedicineSortMode
import com.example.dosezy.data.model.getLocalizedDosageDisplay
import com.example.dosezy.data.model.getLocalizedFrequencyDisplay
import com.example.dosezy.data.model.getLocalizedName
import com.example.dosezy.ui.components.TopBar
import com.example.dosezy.ui.theme.DosezyTheme
import com.example.dosezy.ui.viewmodels.MedicineViewModel
import com.example.dosezy.ui.viewmodels.UserViewModel
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilledTonalButton
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.ui.draw.alpha
import kotlinx.coroutines.launch

@Composable
fun MedicinesScreen(
    navController: NavController,
    userViewModel: UserViewModel = com.example.dosezy.utils.sharedUserViewModel(),
    medicineViewModel: MedicineViewModel = com.example.dosezy.utils.sharedMedicineViewModel()
) {
    val currentUser by userViewModel.currentUser.collectAsState()
    val medicines by medicineViewModel.medicines.collectAsState()
    val archivedMedicines by medicineViewModel.archivedMedicines.collectAsState()
    val isLoading by medicineViewModel.isLoading.collectAsState()
    val loadedUserId by medicineViewModel.loadedUserId.collectAsState()
    val sortMode by medicineViewModel.sortMode.collectAsState()
    val analyticsViewModel = com.example.dosezy.utils.sharedAnalyticsViewModel()
    val analyticsUiState by analyticsViewModel.uiState.collectAsState()
    val historyByMedicineId = remember(analyticsUiState.medicineHistories) {
        analyticsUiState.medicineHistories.associateBy { it.medicine.medicineId }
    }

    LaunchedEffect(currentUser) {
        currentUser?.let { user ->
            medicineViewModel.setCurrentUser(user.userId)
        }
    }


    // Guard: Persist refill and delete target IDs across Activity recreation while keying by active userId to prevent cross-profile modal leakage
    val activeUserIdKey = currentUser?.userId
    var medicineToRefillId by androidx.compose.runtime.saveable.rememberSaveable(activeUserIdKey) { mutableStateOf<String?>(null) }
    var medicineToPermanentlyDeleteId by androidx.compose.runtime.saveable.rememberSaveable(activeUserIdKey) { mutableStateOf<String?>(null) }

    val snackbarHostState = remember { SnackbarHostState() }
    val coroutineScope = rememberCoroutineScope()
    val context = LocalContext.current

    val navBackStackEntry by navController.currentBackStackEntryAsState()
    LaunchedEffect(navBackStackEntry) {
        val msg = navBackStackEntry?.savedStateHandle?.remove<String>("snackbar_message")
        if (!msg.isNullOrBlank()) {
            snackbarHostState.showSnackbar(msg)
        }
    }

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        snackbarHost = { com.example.dosezy.ui.components.DosezySnackbarHost(snackbarHostState) }
    ) { paddingValues ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
                .background(MaterialTheme.colorScheme.background)
        ) {
            TopBar(
                navController = navController,
                currentUser = currentUser,
                title = androidx.compose.ui.res.stringResource(com.example.dosezy.R.string.medicines_title)
            )

            val isSwitchingProfile = currentUser?.userId != null && loadedUserId != currentUser?.userId
            val isMedicinesContentReady = activeUserIdKey != null &&
                !isSwitchingProfile &&
                !(isLoading && medicines.isEmpty() && archivedMedicines.isEmpty()) &&
                (medicines.isNotEmpty() || archivedMedicines.isNotEmpty())
            val medicinesListState = androidx.compose.foundation.lazy.rememberLazyListState()
            com.example.dosezy.ui.components.BindSessionLazyListScrollState(
                screenKey = "medicines",
                userId = activeUserIdKey,
                isContentReady = isMedicinesContentReady,
                listState = medicinesListState,
                userViewModel = userViewModel
            )
            if (isSwitchingProfile || (isLoading && medicines.isEmpty() && archivedMedicines.isEmpty())) {
                com.example.dosezy.ui.components.MedicineListSkeleton(count = 4)
            } else {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))
                ) {
                    MedicinesContent(
                        medicines = medicines,
                        archivedMedicines = archivedMedicines,
                        onMedicineClick = { medicine ->
                            navController.navigateSafely("edit_med/${medicine.medicineId}")
                        },
                        onHistoryClick = { medicine ->
                            navController.navigateSafely("medicine_history/${medicine.medicineId}")
                        },
                        onRefillClick = { medicine ->
                            medicineToRefillId = medicine.medicineId
                        },
                        onReactivateClick = { medicine ->
                            medicineViewModel.unarchiveMedicine(medicine)
                        },
                        onPermanentDeleteClick = { medicine ->
                            medicineToPermanentlyDeleteId = medicine.medicineId
                        },
                        onAddMedicineClick = {
                            navController.navigateSafely("add_med")
                        },
                        currentUser = currentUser,
                        historyByMedicineId = historyByMedicineId,
                        sortMode = sortMode,
                        onSortModeChange = { medicineViewModel.setSortMode(it) },
                        onMoveUp = { medicineViewModel.moveMedicineUp(it) },
                        onMoveDown = { medicineViewModel.moveMedicineDown(it) },
                        listState = medicinesListState,
                        modifier = Modifier.fillMaxSize()
                    )
                }
            }
        }
    }

    // Quick Refill Dialog
    val allUserMedicines = remember(medicines, archivedMedicines) { medicines + archivedMedicines }
    val medToRefill = medicineToRefillId?.let { id -> allUserMedicines.find { it.medicineId == id } }
    if (medToRefill != null) {
        com.example.dosezy.ui.components.QuickRefillDialog(
            medicine = medToRefill,
            onConfirmRefill = { added ->
                // Guard: Refill atomically against fresh Room stock inside transaction to avoid overwriting concurrent deductions (#BUG-REFILL-STALE)
                val targetMedId = medToRefill.medicineId
                val targetMedName = medToRefill.medicationName
                val optimisticStock = kotlin.math.round(((medToRefill.currentStock ?: 0.0) + added) * 100.0) / 100.0
                medicineViewModel.refillMedicineStock(targetMedId, added) { persistedStock ->
                    val displayStock = persistedStock ?: optimisticStock
                    coroutineScope.launch {
                        val stockStr = com.example.dosezy.utils.DosageFormatUtils.formatStockQuantity(displayStock)
                        snackbarHostState.showSnackbar(
                            context.getString(R.string.quick_refill_success, targetMedName, stockStr)
                        )
                    }
                }
                medicineToRefillId = null
            },
            onDismiss = { medicineToRefillId = null }
        )
    }

    // Permanent Delete Confirmation Dialog
    val medToDelete = medicineToPermanentlyDeleteId?.let { id -> allUserMedicines.find { it.medicineId == id } }
    if (medToDelete != null) {
        // Guard: Key countdown on medicineId so background Room updates never reset the 5s safety timer (#24)
        var deleteCountdown by remember(medToDelete.medicineId) { mutableStateOf(5) }
        LaunchedEffect(medToDelete.medicineId) {
            deleteCountdown = 5
            while (deleteCountdown > 0) {
                kotlinx.coroutines.delay(1000L)
                deleteCountdown--
            }
        }
        AlertDialog(
            onDismissRequest = { medicineToPermanentlyDeleteId = null },
            tonalElevation = 0.dp,
            containerColor = MaterialTheme.colorScheme.surface,
            title = {
                Text(
                    text = stringResource(com.example.dosezy.R.string.dialog_delete_permanent_title),
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Text(stringResource(com.example.dosezy.R.string.dialog_delete_permanent_msg, medToDelete.medicationName))
            },
            confirmButton = {
                Button(
                    onClick = {
                        medicineViewModel.deleteMedicinePermanently(medToDelete)
                        medicineToPermanentlyDeleteId = null
                    },
                    enabled = deleteCountdown == 0,
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Color(0xFFDC2626),
                        contentColor = Color.White,
                        disabledContainerColor = Color(0xFFDC2626).copy(alpha = 0.4f),
                        disabledContentColor = Color.White.copy(alpha = 0.7f)
                    )
                ) {
                    Text(
                        if (deleteCountdown > 0) {
                            "${stringResource(com.example.dosezy.R.string.btn_delete_permanently)} (${deleteCountdown}s)"
                        } else {
                            stringResource(com.example.dosezy.R.string.btn_delete_permanently)
                        }
                    )
                }
            },
            dismissButton = {
                com.example.dosezy.ui.components.DialogCancelButton(
                    onClick = { medicineToPermanentlyDeleteId = null }
                )
            }
        )
    }


}

// Guard: Show medicines search and sort controls only when total roster (active + discontinued) exceeds 4 (5+), never at <= 4 unless a search query is active
internal fun shouldShowMedicinesSearch(
    activeCount: Int,
    archivedCount: Int,
    searchQuery: String
): Boolean = (activeCount + archivedCount) > 4 || searchQuery.isNotBlank()

internal fun shouldShowMedicinesFilter(
    activeCount: Int,
    archivedCount: Int
): Boolean = (activeCount + archivedCount) > 4

internal fun filterMedicinesByQuery(
    medicines: List<Medicine>,
    searchQuery: String
): List<Medicine> {
    val trimmed = searchQuery.trim()
    if (trimmed.isBlank()) return medicines
    return medicines.filter { it.medicationName.contains(trimmed, ignoreCase = true) }
}

@Composable
fun MedicinesContent(
    medicines: List<Medicine>,
    archivedMedicines: List<Medicine> = emptyList(),
    onMedicineClick: (Medicine) -> Unit,
    onHistoryClick: ((Medicine) -> Unit)? = null,
    onRefillClick: (Medicine) -> Unit,
    onReactivateClick: (Medicine) -> Unit = {},
    onPermanentDeleteClick: (Medicine) -> Unit = {},
    onAddMedicineClick: () -> Unit = {},
    currentUser: com.example.dosezy.data.model.User? = null,
    historyByMedicineId: Map<String, com.example.dosezy.domain.MedicineConsumptionSummary> = emptyMap(),
    sortMode: MedicineSortMode = MedicineSortMode.DEFAULT,
    onSortModeChange: (MedicineSortMode) -> Unit = {},
    onMoveUp: (String) -> Unit = {},
    onMoveDown: (String) -> Unit = {},
    listState: androidx.compose.foundation.lazy.LazyListState = androidx.compose.foundation.lazy.rememberLazyListState(),
    modifier: Modifier = Modifier
) {
    // Guard: Persist search, filter, and modal flags across recreation while keying on active userId so profile switches stay isolated
    val activeUserIdKey = currentUser?.userId
    var isArchivedExpanded by androidx.compose.runtime.saveable.rememberSaveable(activeUserIdKey) { mutableStateOf(false) }
    var preSearchArchivedExpanded by androidx.compose.runtime.saveable.rememberSaveable(activeUserIdKey) { mutableStateOf(false) }
    var wasSearchActive by androidx.compose.runtime.saveable.rememberSaveable(activeUserIdKey) { mutableStateOf(false) }
    var autoExpandedForActiveSearch by androidx.compose.runtime.saveable.rememberSaveable(activeUserIdKey) { mutableStateOf(false) }
    var searchQuery by androidx.compose.runtime.saveable.rememberSaveable(activeUserIdKey) { mutableStateOf("") }
    var isSortMenuExpanded by remember(activeUserIdKey) { mutableStateOf(false) }
    var showReorderDialog by androidx.compose.runtime.saveable.rememberSaveable(activeUserIdKey) { mutableStateOf(false) }

    val filteredMedicines = remember(medicines, searchQuery) {
        filterMedicinesByQuery(medicines, searchQuery)
    }
    val filteredArchivedMedicines = remember(archivedMedicines, searchQuery) {
        filterMedicinesByQuery(archivedMedicines, searchQuery)
    }

    // Guard: Auto-expand collapsible Discontinued sub-group when search matches archived items without fighting manual toggles
    LaunchedEffect(searchQuery, filteredArchivedMedicines.size) {
        val searchActive = searchQuery.isNotBlank()
        if (searchActive && !wasSearchActive) {
            preSearchArchivedExpanded = isArchivedExpanded
            wasSearchActive = true
            autoExpandedForActiveSearch = false
        }
        if (searchActive && filteredArchivedMedicines.isNotEmpty() && !autoExpandedForActiveSearch) {
            isArchivedExpanded = true
            autoExpandedForActiveSearch = true
        } else if (!searchActive && wasSearchActive) {
            isArchivedExpanded = preSearchArchivedExpanded
            wasSearchActive = false
            autoExpandedForActiveSearch = false
        }
    }

    val focusManager = LocalFocusManager.current

    if (medicines.isEmpty() && archivedMedicines.isEmpty()) {
        EmptyMedicinesState(onAddMedicineClick = onAddMedicineClick)
    } else {
        val hasSearchBar = shouldShowMedicinesSearch(medicines.size, archivedMedicines.size, searchQuery)
        val hasFilterButton = shouldShowMedicinesFilter(medicines.size, archivedMedicines.size)
        LazyColumn(
            state = listState,
            modifier = modifier
                .imePadding()
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null
                ) {
                    focusManager.clearFocus()
                },
            contentPadding = PaddingValues(start = 16.dp, top = if (hasSearchBar) 0.dp else 8.dp, end = 16.dp, bottom = 16.dp)
        ) {
            // Search bar and sorting controls for medications roster (#120)
            if (hasSearchBar) {
                item {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 8.dp, bottom = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        val strongBorders = LocalStrongBorders.current
                        OutlinedTextField(
                            value = searchQuery,
                            onValueChange = { searchQuery = it },
                            modifier = Modifier
                                .weight(1f)
                                .shadow(
                                    elevation = if (strongBorders) 0.dp else 2.dp,
                                    shape = RoundedCornerShape(12.dp)
                                ),
                            placeholder = {
                                Text(
                                    text = stringResource(R.string.search_medicines_hint),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            },
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Default.Search,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            },
                            trailingIcon = {
                                if (searchQuery.isNotBlank()) {
                                    IconButton(onClick = { searchQuery = "" }) {
                                        Icon(
                                            imageVector = Icons.Default.Clear,
                                            contentDescription = stringResource(R.string.search_clear),
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                            keyboardActions = KeyboardActions(onSearch = { focusManager.clearFocus() }),
                            shape = RoundedCornerShape(12.dp),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = MaterialTheme.colorScheme.primary,
                                unfocusedBorderColor = dosezySearchBorderColor(),
                                focusedContainerColor = MaterialTheme.colorScheme.surface,
                                unfocusedContainerColor = MaterialTheme.colorScheme.surface
                            )
                        )

                        if (hasFilterButton) {
                            Box {
                                Surface(
                                    modifier = Modifier.size(56.dp),
                                    shape = RoundedCornerShape(12.dp),
                                    color = if (sortMode != MedicineSortMode.DEFAULT) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface,
                                    tonalElevation = 0.dp,
                                    shadowElevation = if (strongBorders) 0.dp else 2.dp,
                                    border = dosezyStrongBorder(
                                        color = if (sortMode != MedicineSortMode.DEFAULT) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline
                                    ),
                                    onClick = { isSortMenuExpanded = true }
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(
                                            imageVector = Icons.Default.Sort,
                                            contentDescription = stringResource(R.string.sort_medicines_title),
                                            tint = if (sortMode != MedicineSortMode.DEFAULT) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }

                                DropdownMenu(
                                    expanded = isSortMenuExpanded,
                                    onDismissRequest = { isSortMenuExpanded = false }
                                ) {
                                    DropdownMenuItem(
                                        text = { Text(stringResource(R.string.sort_preset_default)) },
                                        onClick = {
                                            onSortModeChange(MedicineSortMode.DEFAULT)
                                            isSortMenuExpanded = false
                                        },
                                        leadingIcon = {
                                            RadioButton(
                                                selected = sortMode == MedicineSortMode.DEFAULT,
                                                onClick = null
                                            )
                                        }
                                    )
                                    DropdownMenuItem(
                                        text = { Text(stringResource(R.string.sort_preset_name_asc)) },
                                        onClick = {
                                            onSortModeChange(MedicineSortMode.NAME_ASC)
                                            isSortMenuExpanded = false
                                        },
                                        leadingIcon = {
                                            RadioButton(
                                                selected = sortMode == MedicineSortMode.NAME_ASC,
                                                onClick = null
                                            )
                                        }
                                    )
                                    DropdownMenuItem(
                                        text = { Text(stringResource(R.string.sort_preset_name_desc)) },
                                        onClick = {
                                            onSortModeChange(MedicineSortMode.NAME_DESC)
                                            isSortMenuExpanded = false
                                        },
                                        leadingIcon = {
                                            RadioButton(
                                                selected = sortMode == MedicineSortMode.NAME_DESC,
                                                onClick = null
                                            )
                                        }
                                    )
                                    DropdownMenuItem(
                                        text = { Text(stringResource(R.string.sort_preset_time_asc)) },
                                        onClick = {
                                            onSortModeChange(MedicineSortMode.TIME_ASC)
                                            isSortMenuExpanded = false
                                        },
                                        leadingIcon = {
                                            RadioButton(
                                                selected = sortMode == MedicineSortMode.TIME_ASC,
                                                onClick = null
                                            )
                                        }
                                    )
                                    if (medicines.size >= 2) {
                                        Divider()
                                        DropdownMenuItem(
                                            text = { Text(stringResource(R.string.sort_preset_custom)) },
                                            onClick = {
                                                isSortMenuExpanded = false
                                                showReorderDialog = true
                                            },
                                            leadingIcon = {
                                                RadioButton(
                                                    selected = sortMode == MedicineSortMode.CUSTOM,
                                                    onClick = null
                                                )
                                            }
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            if (filteredMedicines.isEmpty() && filteredArchivedMedicines.isEmpty() && searchQuery.isNotBlank()) {
                item {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 48.dp, horizontal = 24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        // Squircle empty state icon frame
                        Box(
                            modifier = Modifier
                                .size(72.dp)
                                .clip(RoundedCornerShape(20.dp))
                                .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Default.Search,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(36.dp)
                            )
                        }
                        Spacer(modifier = Modifier.height(16.dp))
                        Text(
                            text = stringResource(R.string.search_no_results, searchQuery),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface,
                            textAlign = TextAlign.Center
                        )
                        Spacer(modifier = Modifier.height(12.dp))
                        TextButton(
                            onClick = { searchQuery = "" }
                        ) {
                            Text(
                                text = stringResource(R.string.search_clear),
                                color = MaterialTheme.colorScheme.primary,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }
            } else {
                items(filteredMedicines, key = { it.medicineId }) { medicine ->
                    val historySummary = historyByMedicineId[medicine.medicineId]
                    MedicineItem(
                        medicine = medicine,
                        onClick = { onMedicineClick(medicine) },
                        onHistoryClick = onHistoryClick?.let { handler -> { handler(medicine) } },
                        onRefillClick = onRefillClick,
                        historySummary = historySummary,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 4.dp)
                    )
                }
            }

            // Primary Add Medicine button (when center navigation button is hidden)
            if (currentUser?.hideAddMedicineNavButton == true) {
                item {
                    Spacer(modifier = Modifier.height(16.dp))
                    Button(
                        onClick = onAddMedicineClick,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(52.dp),
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary
                        )
                    ) {
                        Icon(
                            imageVector = Icons.Default.Add,
                            contentDescription = null,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = stringResource(R.string.form_add_medicine),
                            fontWeight = FontWeight.Bold,
                            fontSize = 16.sp
                        )
                    }
                    if (filteredArchivedMedicines.isEmpty()) {
                        Spacer(modifier = Modifier.height(24.dp))
                    }
                }
            }

            // Discontinued / Archived Medications Section
            if (filteredArchivedMedicines.isNotEmpty()) {
                item {
                    Spacer(modifier = Modifier.height(if (filteredMedicines.isNotEmpty()) 20.dp else 8.dp))
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { isArchivedExpanded = !isArchivedExpanded },
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                        border = dosezyStrongBorder()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Medication,
                                    contentDescription = null,
                                    tint = Color(0xFF9CA3AF),
                                    modifier = Modifier.size(22.dp)
                                )
                                Text(
                                    text = "${stringResource(com.example.dosezy.R.string.discontinued_medications_section)} (${filteredArchivedMedicines.size})",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                            Icon(
                                imageVector = if (isArchivedExpanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }

                if (isArchivedExpanded) {
                    item {
                        Spacer(modifier = Modifier.height(6.dp))
                    }
                    items(filteredArchivedMedicines, key = { "archived_${it.medicineId}" }) { medicine ->
                        ArchivedMedicineItem(
                            medicine = medicine,
                            onReactivate = { onReactivateClick(medicine) },
                            onDeletePermanently = { onPermanentDeleteClick(medicine) },
                            onHistoryClick = onHistoryClick?.let { handler -> { handler(medicine) } },
                            historySummary = historyByMedicineId[medicine.medicineId],
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 4.dp)
                        )
                    }
                }

                item {
                    Spacer(modifier = Modifier.height(24.dp))
                }
            }
        }
    }

    if (showReorderDialog) {
        ReorderMedicinesDialog(
            medicines = medicines,
            onMoveUp = onMoveUp,
            onMoveDown = onMoveDown,
            onDismiss = { showReorderDialog = false }
        )
    }
}

@Composable
fun ReorderMedicinesDialog(
    medicines: List<Medicine>,
    onMoveUp: (String) -> Unit,
    onMoveDown: (String) -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        tonalElevation = 0.dp,
        containerColor = MaterialTheme.colorScheme.surface,
        title = {
            Text(
                text = stringResource(R.string.sort_custom_reorder_title),
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 420.dp)
            ) {
                Text(
                    text = stringResource(R.string.sort_custom_reorder_desc),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(bottom = 12.dp)
                )
                LazyColumn(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    itemsIndexed(medicines, key = { _, med -> med.medicineId }) { index, med ->
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(10.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                            border = dosezyStrongBorder()
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Text(
                                        text = "${index + 1}.",
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.width(28.dp)
                                    )
                                    Column {
                                        Text(
                                            text = med.medicationName,
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = FontWeight.SemiBold,
                                            color = MaterialTheme.colorScheme.onSurface,
                                            maxLines = 1,
                                            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = med.getLocalizedDosageDisplay(),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    IconButton(
                                        onClick = { onMoveUp(med.medicineId) },
                                        enabled = index > 0,
                                        modifier = Modifier.size(48.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.KeyboardArrowUp,
                                            contentDescription = stringResource(R.string.sort_move_up),
                                            tint = if (index > 0) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline.copy(alpha = 0.4f)
                                        )
                                    }
                                    IconButton(
                                        onClick = { onMoveDown(med.medicineId) },
                                        enabled = index < medicines.size - 1,
                                        modifier = Modifier.size(48.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.KeyboardArrowDown,
                                            contentDescription = stringResource(R.string.sort_move_down),
                                            tint = if (index < medicines.size - 1) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline.copy(alpha = 0.4f)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = onDismiss,
                shape = RoundedCornerShape(12.dp)
            ) {
                Text(stringResource(R.string.close))
            }
        }
    )
}

/**
 * Displays the medication name alongside its optional note badge inside a wrapping FlowRow so a wide
 * note chip wraps cleanly below the name rather than starving the Row name down to zero width (#BUG-MED-CARD-NAME-HIDDEN).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun MedicationNameAndNoteRow(
    medicationName: String,
    notes: String?,
    textStyle: androidx.compose.ui.text.TextStyle,
    textColor: Color,
    modifier: Modifier = Modifier,
    onNameMeasuredWidth: ((Int) -> Unit)? = null,
    onNoteMeasuredWidth: ((Int) -> Unit)? = null
) {
    FlowRow(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Text(
            text = medicationName,
            style = textStyle,
            color = textColor,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .align(Alignment.CenterVertically)
                .let { mod ->
                    if (onNameMeasuredWidth != null) {
                        mod.onGloballyPositioned { onNameMeasuredWidth(it.size.width) }
                    } else mod
                }
        )
        if (!notes.isNullOrBlank()) {
            MedicationNoteChip(
                note = notes,
                maxLines = 2,
                modifier = Modifier
                    .align(Alignment.CenterVertically)
                    .let { mod ->
                        if (onNoteMeasuredWidth != null) {
                            mod.onGloballyPositioned { onNoteMeasuredWidth(it.size.width) }
                        } else mod
                    }
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ArchivedMedicineItem(
    medicine: Medicine,
    onReactivate: () -> Unit,
    onDeletePermanently: () -> Unit,
    onHistoryClick: (() -> Unit)? = null,
    historySummary: com.example.dosezy.domain.MedicineConsumptionSummary? = null,
    modifier: Modifier = Modifier
) {
    val activeLocale = androidx.core.os.ConfigurationCompat.getLocales(
        androidx.compose.ui.platform.LocalConfiguration.current
    )[0] ?: java.util.Locale.getDefault()

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .then(if (onHistoryClick != null) Modifier.clickable { onHistoryClick() } else Modifier),
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
        border = dosezyStrongBorder()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                MedicineImage(
                    imageUri = medicine.imageUri,
                    pillShape = medicine.pillShape,
                    pillColor = medicine.pillColor,
                    modifier = Modifier
                        .size(50.dp)
                        .alpha(0.7f)
                )

                Spacer(modifier = Modifier.width(14.dp))

                Column(modifier = Modifier.weight(1f)) {
                    MedicationNameAndNoteRow(
                        medicationName = medicine.medicationName,
                        notes = medicine.notes,
                        textStyle = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                        textColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.75f)
                    )
                    Text(
                        text = medicine.getLocalizedDosageDisplay(),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (historySummary != null && historySummary.takenCount > 0) {
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = com.example.dosezy.ui.subscreens.formatConsumptionHeadline(historySummary, activeLocale),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            // Guard: Lay out actions in a wrapping bottom row with >=48dp interactive sizing and strong-border parity (#12, #13)
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (onHistoryClick != null) {
                    Surface(
                        onClick = onHistoryClick,
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.12f),
                        border = dosezyStrongBorder(color = MaterialTheme.colorScheme.primary, width = 1.dp, alpha = 0.55f),
                        modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
                            Icon(
                                imageVector = Icons.Default.History,
                                contentDescription = stringResource(R.string.history_view_details_cd),
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }

                // Reactivate Button
                FilledTonalButton(
                    onClick = onReactivate,
                    shape = RoundedCornerShape(10.dp),
                    border = dosezyStrongBorder(),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Text(
                        text = stringResource(com.example.dosezy.R.string.btn_reactivate_med),
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold
                    )
                }

                // Permanent Delete Button with Squircle Frame
                Surface(
                    onClick = onDeletePermanently,
                    shape = RoundedCornerShape(10.dp),
                    color = Color(0xFFDC2626).copy(alpha = 0.12f),
                    border = dosezyStrongBorder(color = Color(0xFFDC2626), width = 1.dp),
                    modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp)
                ) {
                    Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
                        Icon(
                            imageVector = Icons.Default.Delete,
                            contentDescription = stringResource(com.example.dosezy.R.string.btn_delete_permanently),
                            tint = Color(0xFFDC2626),
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun MedicineItem(
    medicine: Medicine,
    onClick: () -> Unit,
    onRefillClick: ((Medicine) -> Unit)? = null,
    onHistoryClick: (() -> Unit)? = null,
    historySummary: com.example.dosezy.domain.MedicineConsumptionSummary? = null,
    modifier: Modifier = Modifier
) {
    val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val activeLocale = androidx.core.os.ConfigurationCompat.getLocales(
        androidx.compose.ui.platform.LocalConfiguration.current
    )[0] ?: java.util.Locale.getDefault()

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .clickable { onClick() },
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 0.dp,
        shadowElevation = 3.dp,
        border = dosezyStrongBorder()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.weight(1f)
            ) {
                // Medicine Image in Squircle Frame with Pill Visual fallback
                MedicineImage(
                    imageUri = medicine.imageUri,
                    pillShape = medicine.pillShape,
                    pillColor = medicine.pillColor,
                    modifier = Modifier.size(54.dp)
                )

                Spacer(modifier = Modifier.width(14.dp))

                Column(modifier = Modifier.weight(1f)) {
                    MedicationNameAndNoteRow(
                        medicationName = medicine.medicationName,
                        notes = medicine.notes,
                        textStyle = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                        textColor = MaterialTheme.colorScheme.onSurface
                    )

                    Spacer(modifier = Modifier.height(2.dp))

                    Text(
                        text = formatDosageInfo(medicine),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    // Finite course end date indicator
                    if (medicine.endDate != null) {
                        val isFinished = java.time.LocalDate.now().isAfter(medicine.endDate)
                        val formattedEndDate = com.example.dosezy.utils.TimeFormatUtils.formatStandardDate(medicine.endDate, activeLocale)
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = if (isFinished) "🏁 ${stringResource(R.string.course_completed_badge)}" else "📅 ${stringResource(R.string.course_end_date_label, formattedEndDate)}",
                            style = MaterialTheme.typography.labelSmall,
                            color = if (isFinished) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.SemiBold
                        )
                    }

                    // Consumption duration badge when intake history exists (#171)
                    if (historySummary != null && historySummary.takenCount > 0) {
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = com.example.dosezy.ui.subscreens.formatConsumptionHeadline(historySummary, activeLocale),
                            style = MaterialTheme.typography.labelSmall,
                            color = com.example.dosezy.ui.theme.DosezySemanticColors.greenText(isDark),
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    val stock = medicine.currentStock
                    if (stock != null || medicine.sharedStockId != null) {
                        Spacer(modifier = Modifier.height(6.dp))
                        FlowRow(
                            verticalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterVertically),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            if (stock != null) {
                                val doseAmount = medicine.getStockDeductionAmount(dateTime = java.time.LocalDateTime.now())
                                MedicationStockBadge(
                                    currentStock = stock,
                                    doseAmount = doseAmount,
                                    refillThreshold = medicine.refillThreshold,
                                    isDarkTheme = isDark,
                                    contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 8.dp, vertical = 3.dp)
                                )
                            }

                            if (medicine.sharedStockId != null) {
                                Surface(
                                    color = MaterialTheme.colorScheme.secondaryContainer,
                                    shape = RoundedCornerShape(8.dp),
                                    border = dosezyStrongBorder(color = MaterialTheme.colorScheme.secondary, width = 1.dp)
                                ) {
                                    Text(
                                        text = stringResource(R.string.stock_shared_badge),
                                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                                        fontSize = 11.sp,
                                        lineHeight = 13.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                    )
                                }
                            }

                            if (onRefillClick != null && stock != null) {
                                Surface(
                                    onClick = { onRefillClick(medicine) },
                                    color = MaterialTheme.colorScheme.primaryContainer,
                                    shape = RoundedCornerShape(8.dp),
                                    border = dosezyStrongBorder(color = MaterialTheme.colorScheme.primary, width = 1.dp),
                                    modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                                ) {
                                    Box(
                                        contentAlignment = Alignment.Center,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                                    ) {
                                        // Guard: Match stock/note badge compact lineHeight so multi-word localized Refill labels stay tight on wrap
                                        Text(
                                            text = stringResource(R.string.btn_quick_refill_action),
                                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                                            fontSize = 11.sp,
                                            lineHeight = 13.sp,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.width(8.dp))

            if (onHistoryClick != null) {
                Surface(
                    onClick = onHistoryClick,
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f),
                    border = dosezyStrongBorder(),
                    modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Default.History,
                            contentDescription = stringResource(R.string.history_view_details_cd),
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
                Spacer(modifier = Modifier.width(6.dp))
            }

            // Action Chevron Pill
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(Color(0xFF1193D4).copy(alpha = 0.12f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Default.ChevronRight,
                    contentDescription = stringResource(R.string.action_edit_medicine_cd),
                    tint = Color(0xFF1193D4),
                    modifier = Modifier.size(22.dp).mirrorInRtl()
                )
            }
        }
    }
}

@Composable
fun MedicineImage(
    imageUri: String?,
    pillShape: com.example.dosezy.data.model.PillShape? = null,
    pillColor: String? = null,
    modifier: Modifier = Modifier,
    iconSize: androidx.compose.ui.unit.Dp = 36.dp
) {
    val frameBorder = dosezyStrongBorder(width = 1.dp)
    Box(
        modifier = modifier
            .background(
                MaterialTheme.colorScheme.surfaceVariant,
                shape = androidx.compose.foundation.shape.RoundedCornerShape(20.dp) // Squircle shape
            )
            .then(
                if (frameBorder != null) {
                    Modifier.border(frameBorder, androidx.compose.foundation.shape.RoundedCornerShape(20.dp))
                } else {
                    Modifier
                }
            ),
        contentAlignment = Alignment.Center
    ) {
        if (!imageUri.isNullOrEmpty()) {
            val modelData = remember(imageUri) {
                val cleanPath = imageUri.removePrefix("file://")
                val file = java.io.File(cleanPath)
                if (file.exists()) file else Uri.parse(imageUri)
            }
            Image(
                painter = rememberAsyncImagePainter(
                    model = ImageRequest.Builder(LocalContext.current)
                        .data(modelData)
                        .crossfade(true)
                        .build()
                ),
                contentDescription = "Medicine image",
                modifier = Modifier
                    .fillMaxSize()
                    .clip(androidx.compose.foundation.shape.RoundedCornerShape(16.dp))
                    .background(
                        MaterialTheme.colorScheme.surfaceVariant,
                        shape = androidx.compose.foundation.shape.RoundedCornerShape(16.dp)
                    ),
                contentScale = ContentScale.Crop
            )
        } else if (pillShape != null) {
            com.example.dosezy.ui.components.PillShapeVisual(
                shape = pillShape,
                colorHex = pillColor ?: "#1193D4",
                size = iconSize
            )
        } else {
            Icon(
                imageVector = Icons.Default.Medication,
                contentDescription = "Default medicine icon",
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(iconSize)
            )
        }
    }
}

@Composable
fun EmptyMedicinesState(onAddMedicineClick: () -> Unit = {}) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        // Empty state icon
        Box(
            modifier = Modifier
                .size(96.dp)
                .clip(MaterialTheme.shapes.extraLarge)
                .background(MaterialTheme.colorScheme.surfaceVariant),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Default.Medication,
                contentDescription = "No medications",
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(48.dp)
            )
        }

        Spacer(modifier = Modifier.height(24.dp))

        // Title
        Text(
            text = stringResource(R.string.medicines_empty),
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurface,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center
        )

        Spacer(modifier = Modifier.height(8.dp))

        Text(
            text = stringResource(R.string.medicines_empty_sub),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            lineHeight = 20.sp,
            modifier = Modifier.padding(horizontal = 16.dp)
        )

        Spacer(modifier = Modifier.height(24.dp))

        Button(
            onClick = onAddMedicineClick,
            shape = RoundedCornerShape(12.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary
            )
        ) {
            Icon(
                imageVector = Icons.Default.Add,
                contentDescription = null,
                modifier = Modifier.size(18.dp)
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = stringResource(R.string.btn_add_first_medicine),
                fontWeight = FontWeight.Bold
            )
        }
    }
}

@Composable
internal fun formatDosageInfo(medicine: Medicine): String {
    // Guard: Resolve active phase metadata for today so Phase-2+ titrations/tapers never render stale Phase-1 dosage or cadence
    val today = java.time.LocalDate.now()
    val activeTimes = medicine.effectiveScheduledTimes(today)
    val referenceDt = java.time.LocalDateTime.of(today, activeTimes.firstOrNull() ?: java.time.LocalTime.NOON)
    val dosageText = medicine.getLocalizedDosageDisplay(dateTime = referenceDt)
    val formText = medicine.medicationForm?.getLocalizedName()
    val prefix = com.example.dosezy.utils.DosageFormatUtils.formatDosageWithForm(dosageText, formText)
    val activeFreq = medicine.effectiveFrequency(today)
    val effectiveTimesPerDay = medicine.effectiveTimesPerDay(today)
    val timesPart = if (effectiveTimesPerDay == 1) {
        stringResource(R.string.time_per_day_format, effectiveTimesPerDay)
    } else {
        stringResource(R.string.times_per_day_format, effectiveTimesPerDay)
    }
    // Guard: Surface the medication's actual configured frequency (Every X Hours, Every X Weeks, Weekly, etc.) instead of always displaying daily (#190)
    val freqPart = when (activeFreq.pattern) {
        FrequencyPattern.DAILY -> {
            if (activeFreq.isRollingInterval) {
                "$timesPart (${stringResource(R.string.freq_rolling_badge)})"
            } else {
                timesPart
            }
        }
        FrequencyPattern.AS_NEEDED, FrequencyPattern.EVERY_X_HOURS -> medicine.getLocalizedFrequencyDisplay(today)
        else -> {
            val baseFreq = medicine.getLocalizedFrequencyDisplay(today)
            if (effectiveTimesPerDay > 1) "$baseFreq • $timesPart" else baseFreq
        }
    }
    return if (prefix.isNotBlank()) "$prefix, $freqPart" else freqPart
}

@Preview(showBackground = true)
@Composable
fun MedicinesScreenPreview() {
    DosezyTheme {
        Surface(
            modifier = Modifier.fillMaxSize(),
            color = MaterialTheme.colorScheme.background
        ) {
            MedicinesScreen(navController = androidx.navigation.compose.rememberNavController())
        }
    }
}

@Preview(showBackground = true)
@Composable
fun MedicineItemPreview() {
    DosezyTheme {
        Surface(
            modifier = Modifier.fillMaxSize(),
            color = MaterialTheme.colorScheme.background
        ) {
            val sampleMedicine = Medicine(
                medicineId = "1",
                userId = "user1",
                medicationName = "Metformin",
                dosage = 1.0,
                dosageUnit = DosageUnit.TABLET,
                timesPerDay = 2,
                frequency = com.example.dosezy.data.model.Frequency(
                    pattern = com.example.dosezy.data.model.FrequencyPattern.DAILY
                ),
                scheduledTimes = listOf()
            )

            MedicineItem(
                medicine = sampleMedicine,
                onClick = {}
            )
        }
    }
}

@Preview(showBackground = true)
@Composable
fun EmptyMedicinesStatePreview() {
    DosezyTheme {
        Surface(
            modifier = Modifier.fillMaxSize(),
            color = MaterialTheme.colorScheme.background
        ) {
            EmptyMedicinesState()
        }
    }
}