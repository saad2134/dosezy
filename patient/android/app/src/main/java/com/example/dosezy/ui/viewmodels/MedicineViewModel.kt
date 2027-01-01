package com.example.dosezy.ui.viewmodels

import android.os.Build
import androidx.annotation.RequiresApi
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.dosezy.data.model.Medicine
import com.example.dosezy.data.model.MedicineSortMode
import com.example.dosezy.data.model.SharedStock
import com.example.dosezy.data.repository.MedicineOrderPreferences
import com.example.dosezy.data.repository.MedicineRepository
import com.example.dosezy.data.repository.UserRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class MedicineViewModel @Inject constructor(
    private val medicineRepository: MedicineRepository,
    private val userRepository: UserRepository,
    private val orderPreferences: MedicineOrderPreferences? = null
) : ViewModel() {

    private val _rawMedicines = MutableStateFlow<List<Medicine>>(emptyList())
    private val _medicines = MutableStateFlow<List<Medicine>>(emptyList())
    val medicines: StateFlow<List<Medicine>> = _medicines.asStateFlow()

    private val _rawArchivedMedicines = MutableStateFlow<List<Medicine>>(emptyList())
    private val _archivedMedicines = MutableStateFlow<List<Medicine>>(emptyList())
    val archivedMedicines: StateFlow<List<Medicine>> = _archivedMedicines.asStateFlow()

    private val _sortMode = MutableStateFlow(MedicineSortMode.DEFAULT)
    val sortMode: StateFlow<MedicineSortMode> = _sortMode.asStateFlow()

    private val _customOrder = MutableStateFlow<List<String>>(emptyList())
    val customOrder: StateFlow<List<String>> = _customOrder.asStateFlow()

    private val _currentUserId = MutableStateFlow<String?>(null)
    private val _loadedUserId = MutableStateFlow<String?>(null)
    val loadedUserId: StateFlow<String?> = _loadedUserId.asStateFlow()
    private val _isLoading = MutableStateFlow(true)
    val isLoading: StateFlow<Boolean> = _isLoading.asStateFlow()

    sealed interface SaveOutcome {
        data class Saved(val isUpdate: Boolean, val cleanupImagePath: String? = null) : SaveOutcome
        data object Failed : SaveOutcome
    }

    private val _isSaving = MutableStateFlow(false)
    val isSaving: StateFlow<Boolean> = _isSaving.asStateFlow()

    private val _saveOutcome = MutableStateFlow<SaveOutcome?>(null)
    val saveOutcome: StateFlow<SaveOutcome?> = _saveOutcome.asStateFlow()

    fun consumeSaveOutcome() {
        _saveOutcome.value = null
    }

    private val _sharedStocks = MutableStateFlow<List<SharedStock>>(emptyList())
    val sharedStocks: StateFlow<List<SharedStock>> = _sharedStocks.asStateFlow()

    private var medicinesJob: kotlinx.coroutines.Job? = null
    private var archivedMedicinesJob: kotlinx.coroutines.Job? = null
    // Guard: Avoid restarting Room observers on non-ID preference updates and flush stale lists on user switches
    private var lastLoadedUserId: String? = null

    init {
        loadCurrentUserAndMedicines()
        observeSharedStocks()
    }

    private fun observeSharedStocks() {
        viewModelScope.launch {
            try {
                medicineRepository.getAllSharedStocks().collect { stocks ->
                    _sharedStocks.value = stocks
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                android.util.Log.e("MedicineViewModel", "Error loading shared stocks", e)
            }
        }
    }

    suspend fun createSharedStock(
        name: String,
        medicationName: String,
        createdByUserId: String?,
        createdByName: String,
        currentStock: Double?,
        refillThreshold: Double?
    ): SharedStock = medicineRepository.createSharedStock(
        name = name,
        medicationName = medicationName,
        createdByUserId = createdByUserId,
        createdByName = createdByName,
        currentStock = currentStock,
        refillThreshold = refillThreshold
    )

    private fun loadCurrentUserAndMedicines() {
        viewModelScope.launch {
            try {
                userRepository.getAllUsers().collect { users ->
                    val currentUser = users.find { it.isCurrentUser }
                    val newUserId = currentUser?.userId
                    _currentUserId.value = newUserId

                    if (newUserId != null) {
                        if (newUserId != lastLoadedUserId) {
                            lastLoadedUserId = newUserId
                            loadUserMedicines(newUserId)
                        }
                    } else {
                        // Guard: Cancel observation jobs and flush cached StateFlow lists when no active user exists to prevent stale patient data leakage across profile lifecycles
                        lastLoadedUserId = null
                        _loadedUserId.value = null
                        medicinesJob?.cancel()
                        archivedMedicinesJob?.cancel()
                        _medicines.value = emptyList()
                        _rawMedicines.value = emptyList()
                        _rawArchivedMedicines.value = emptyList()
                        _archivedMedicines.value = emptyList()
                        _sortMode.value = MedicineSortMode.DEFAULT
                        _customOrder.value = emptyList()
                        _isLoading.value = false
                    }
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                _isLoading.value = false
                android.util.Log.e("MedicineViewModel", "Error observing user medicines", e)
            }
        }
    }

    fun setCurrentUser(userId: String) {
        if (lastLoadedUserId != userId) {
            lastLoadedUserId = userId
            _currentUserId.value = userId
            loadUserMedicines(userId)
        }
    }

    private fun loadUserMedicines(userId: String) {
        medicinesJob?.cancel()
        archivedMedicinesJob?.cancel()
        // Guard: Flush prior profile lists immediately before launching new user's Room queries to avoid cross-profile data flash
        _loadedUserId.value = null
        _medicines.value = emptyList()
        _rawMedicines.value = emptyList()
        _rawArchivedMedicines.value = emptyList()
        _archivedMedicines.value = emptyList()
        _isLoading.value = true

        val initialMode = orderPreferences?.getSortMode(userId) ?: MedicineSortMode.DEFAULT
        val initialOrder = orderPreferences?.getCustomOrder(userId) ?: emptyList()
        _sortMode.value = initialMode
        _customOrder.value = initialOrder

        // Guard: Require both active and archived Room flows to emit before clearing _isLoading so EditMedScreen on an archived medicine does not flash Not Found
        var activeReady = false
        var archivedReady = false
        fun markReady(active: Boolean = false, archived: Boolean = false) {
            if (active) activeReady = true
            if (archived) archivedReady = true
            if (activeReady && archivedReady) {
                _loadedUserId.value = userId
                _isLoading.value = false
            }
        }

        medicinesJob = viewModelScope.launch {
            try {
                medicineRepository.getMedicinesByUser(userId).collect { medicines ->
                    _rawMedicines.value = medicines
                    applySorting()
                    markReady(active = true)
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                markReady(active = true)
                android.util.Log.e("MedicineViewModel", "Error loading medicines", e)
            }
        }
        archivedMedicinesJob = viewModelScope.launch {
            try {
                medicineRepository.getArchivedMedicinesByUser(userId).collect { archived ->
                    _rawArchivedMedicines.value = archived
                    applySorting()
                    markReady(archived = true)
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                markReady(archived = true)
                android.util.Log.e("MedicineViewModel", "Error loading archived medicines", e)
            }
        }
    }

    // Guard: Refresh persisted sortMode and customOrder in-memory after OVERWRITE/MERGE backup restores on the same active user
    fun refreshOrderPreferences() {
        val userId = _currentUserId.value ?: return
        _sortMode.value = orderPreferences?.getSortMode(userId) ?: MedicineSortMode.DEFAULT
        _customOrder.value = orderPreferences?.getCustomOrder(userId) ?: emptyList()
        applySorting()
    }

    private fun applySorting() {
        _medicines.value = MedicineOrderPreferences.sortMedicines(
            medicines = _rawMedicines.value,
            mode = _sortMode.value,
            customOrder = _customOrder.value
        )
        _archivedMedicines.value = MedicineOrderPreferences.sortMedicines(
            medicines = _rawArchivedMedicines.value,
            mode = _sortMode.value,
            customOrder = _customOrder.value
        )
    }

    fun setSortMode(mode: MedicineSortMode) {
        val userId = _currentUserId.value ?: return
        _sortMode.value = mode
        orderPreferences?.setSortMode(userId, mode)
        applySorting()
    }

    fun setCustomOrder(orderedIds: List<String>) {
        val userId = _currentUserId.value ?: return
        _sortMode.value = MedicineSortMode.CUSTOM
        _customOrder.value = orderedIds
        orderPreferences?.setSortMode(userId, MedicineSortMode.CUSTOM)
        orderPreferences?.setCustomOrder(userId, orderedIds)
        applySorting()
    }

    fun moveMedicineUp(medicineId: String) {
        val userId = _currentUserId.value ?: return
        val currentList = if (_sortMode.value == MedicineSortMode.CUSTOM && _customOrder.value.isNotEmpty()) {
            _customOrder.value
        } else {
            _medicines.value.map { it.medicineId }
        }
        val newOrder = MedicineOrderPreferences.reorderMedicine(
            currentOrder = currentList,
            medicineId = medicineId,
            moveUp = true,
            allMedicines = _rawMedicines.value
        )
        // Guard: Switch to CUSTOM mode and persist order so Home screen intra-slot cards and medicines list reflect custom ordering immediately
        _sortMode.value = MedicineSortMode.CUSTOM
        _customOrder.value = newOrder
        orderPreferences?.setSortMode(userId, MedicineSortMode.CUSTOM)
        orderPreferences?.setCustomOrder(userId, newOrder)
        applySorting()
    }

    fun moveMedicineDown(medicineId: String) {
        val userId = _currentUserId.value ?: return
        val currentList = if (_sortMode.value == MedicineSortMode.CUSTOM && _customOrder.value.isNotEmpty()) {
            _customOrder.value
        } else {
            _medicines.value.map { it.medicineId }
        }
        val newOrder = MedicineOrderPreferences.reorderMedicine(
            currentOrder = currentList,
            medicineId = medicineId,
            moveUp = false,
            allMedicines = _rawMedicines.value
        )
        // Guard: Switch to CUSTOM mode and persist order so Home screen intra-slot cards and medicines list reflect custom ordering immediately
        _sortMode.value = MedicineSortMode.CUSTOM
        _customOrder.value = newOrder
        orderPreferences?.setSortMode(userId, MedicineSortMode.CUSTOM)
        orderPreferences?.setCustomOrder(userId, newOrder)
        applySorting()
    }

    @RequiresApi(Build.VERSION_CODES.O)
    @JvmOverloads
    fun addMedicine(
        medicine: Medicine,
        onError: ((Throwable) -> Unit)? = null,
        onComplete: (() -> Unit)? = null
    ) {
        if (_isSaving.value) return
        viewModelScope.launch {
            _isSaving.value = true
            _isLoading.value = true
            try {
                medicineRepository.insertMedicine(medicine)
                _saveOutcome.value = SaveOutcome.Saved(isUpdate = false)
                onComplete?.invoke()
            } catch (e: Exception) {
                // Guard: Catch alarm scheduling or SQLite write exceptions so new medication submission fails gracefully instead of crashing
                android.util.Log.e("MedicineViewModel", "Failed to add medicine", e)
                _saveOutcome.value = SaveOutcome.Failed
                onError?.invoke(e)
            } finally {
                _isSaving.value = false
                _isLoading.value = false
            }
        }
    }

    @RequiresApi(Build.VERSION_CODES.O)
    @JvmOverloads
    fun updateMedicine(
        medicine: Medicine,
        effectiveDate: com.example.dosezy.data.model.ScheduleEffectiveDate = com.example.dosezy.data.model.ScheduleEffectiveDate.TODAY,
        onError: ((Throwable) -> Unit)? = null,
        onComplete: (() -> Unit)? = null,
        cleanupImagePath: String? = null
    ) {
        if (_isSaving.value) return
        viewModelScope.launch {
            _isSaving.value = true
            try {
                medicineRepository.updateMedicine(medicine, effectiveDate)
                _saveOutcome.value = SaveOutcome.Saved(isUpdate = true, cleanupImagePath = cleanupImagePath)
                onComplete?.invoke()
            } catch (e: Exception) {
                android.util.Log.e("MedicineViewModel", "Failed to update medicine", e)
                _saveOutcome.value = SaveOutcome.Failed
                onError?.invoke(e)
            } finally {
                _isSaving.value = false
            }
        }
    }

    fun refillMedicineStock(
        medicineId: String,
        addedQuantity: Double,
        onComplete: ((Double?) -> Unit)? = null
    ) {
        viewModelScope.launch {
            val newStock = try {
                medicineRepository.refillMedicineStock(medicineId, addedQuantity)
            } catch (e: Exception) {
                android.util.Log.e("MedicineViewModel", "Failed to refill medicine stock", e)
                null
            }
            onComplete?.invoke(newStock)
        }
    }

    @RequiresApi(Build.VERSION_CODES.O)
    fun archiveMedicine(medicine: Medicine) {
        viewModelScope.launch {
            medicineRepository.archiveMedicine(medicine)
        }
    }

    @RequiresApi(Build.VERSION_CODES.O)
    fun unarchiveMedicine(medicine: Medicine) {
        viewModelScope.launch {
            medicineRepository.unarchiveMedicine(medicine)
        }
    }

    @RequiresApi(Build.VERSION_CODES.O)
    fun deleteMedicinePermanently(medicine: Medicine) {
        viewModelScope.launch {
            // Guard: Scrub deleted medicine ID from custom sort preferences to prevent orphaned preference leaks
            orderPreferences?.removeMedicine(medicine.userId, medicine.medicineId)
            if (_sortMode.value == MedicineSortMode.CUSTOM) {
                _customOrder.value = _customOrder.value.filter { it != medicine.medicineId }
            }
            medicineRepository.deleteMedicinePermanently(medicine)
        }
    }

    @RequiresApi(Build.VERSION_CODES.O)
    fun deleteMedicine(medicine: Medicine) {
        viewModelScope.launch {
            // Guard: Scrub deleted medicine ID from custom sort preferences to prevent orphaned preference leaks
            orderPreferences?.removeMedicine(medicine.userId, medicine.medicineId)
            if (_sortMode.value == MedicineSortMode.CUSTOM) {
                _customOrder.value = _customOrder.value.filter { it != medicine.medicineId }
            }
            medicineRepository.deleteMedicine(medicine)
        }
    }
}