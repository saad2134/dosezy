/*
 * Copyright (c) 2026 Saad <reach.saad@outlook.com> (@saad2134)
 * Licensed under the MIT License. See LICENSE in the project root for license information.
 */

package com.example.dosezy.ui.viewmodels

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.dosezy.data.export.BackupRestoreManager
import com.example.dosezy.data.export.ProfileImportDecision
import com.example.dosezy.data.export.ZipInspectionResult
import com.example.dosezy.data.model.User
import com.example.dosezy.data.repository.UserRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import javax.inject.Inject

/**
 * ViewModel encapsulating multi-step onboarding, profile creation, and backup restoration logic.
 * Decouples NewUserScreen from direct database operations and coroutine lifecycle management.
 */
@HiltViewModel
class NewUserViewModel @Inject constructor(
    private val userRepository: UserRepository
) : ViewModel() {

    private val _isImporting = MutableStateFlow(false)
    val isImporting: StateFlow<Boolean> = _isImporting.asStateFlow()

    private val _loadingMessage = MutableStateFlow<String?>(null)
    val loadingMessage: StateFlow<String?> = _loadingMessage.asStateFlow()

    private val _inspectionResult = MutableStateFlow<ZipInspectionResult?>(null)
    val inspectionResult: StateFlow<ZipInspectionResult?> = _inspectionResult.asStateFlow()

    private val _isProfileValid = MutableStateFlow(false)
    val isProfileValid: StateFlow<Boolean> = _isProfileValid.asStateFlow()

    sealed interface RestoreOutcome {
        data class Done(val success: Boolean, val message: String, val targetUser: User?) : RestoreOutcome
    }

    sealed interface ProfileSaveOutcome {
        data object Saved : ProfileSaveOutcome
        data class Failed(val error: Throwable) : ProfileSaveOutcome
    }

    private val _restoreOutcome = MutableStateFlow<RestoreOutcome?>(null)
    val restoreOutcome: StateFlow<RestoreOutcome?> = _restoreOutcome.asStateFlow()

    private val _isSavingProfile = MutableStateFlow(false)
    val isSavingProfile: StateFlow<Boolean> = _isSavingProfile.asStateFlow()

    private val _profileSaveOutcome = MutableStateFlow<ProfileSaveOutcome?>(null)
    val profileSaveOutcome: StateFlow<ProfileSaveOutcome?> = _profileSaveOutcome.asStateFlow()

    fun consumeRestoreOutcome() {
        _restoreOutcome.value = null
    }

    fun consumeProfileSaveOutcome() {
        _profileSaveOutcome.value = null
    }

    fun submitProfile(userViewModel: UserViewModel, user: User, updateExisting: Boolean) {
        if (_isSavingProfile.value) return
        _isSavingProfile.value = true
        val onSaved: () -> Unit = {
            _isSavingProfile.value = false
            _profileSaveOutcome.value = ProfileSaveOutcome.Saved
        }
        val onError: (Throwable) -> Unit = { err ->
            _isSavingProfile.value = false
            _profileSaveOutcome.value = ProfileSaveOutcome.Failed(err)
        }
        if (updateExisting) {
            userViewModel.updateUser(user = user, onComplete = onSaved, onError = onError)
        } else {
            userViewModel.addUser(user = user, onComplete = onSaved, onError = onError)
        }
    }

    fun setProfileValid(valid: Boolean) {
        _isProfileValid.value = valid
    }

    fun setInspectionResult(result: ZipInspectionResult?) {
        _inspectionResult.value = result
    }

    fun inspectBackup(
        uri: Uri,
        backupManager: BackupRestoreManager,
        inspectingMessage: String,
        onResult: (ZipInspectionResult) -> Unit
    ) {
        viewModelScope.launch {
            // Guard: Delete previous unpacked backup tempDir before inspecting a new archive so cacheDir does not leak PHI
            val previousTempDir = _inspectionResult.value?.tempDir
            _inspectionResult.value = null
            _isImporting.value = true
            _loadingMessage.value = inspectingMessage
            val result = withContext(Dispatchers.IO) {
                try { previousTempDir?.deleteRecursively() } catch (_: Exception) {}
                backupManager.inspectBackupZip(uri)
            }
            _isImporting.value = false
            _loadingMessage.value = null
            if (result.success && result.profiles.isNotEmpty()) {
                _inspectionResult.value = result
            } else {
                withContext(Dispatchers.IO) {
                    try { result.tempDir?.deleteRecursively() } catch (_: Exception) {}
                }
            }
            onResult(result)
        }
    }

    override fun onCleared() {
        super.onCleared()
        // Guard: Delete unpacked backup directory when ViewModel is cleared to prevent stranded health data in cacheDir
        val strayTempDir = _inspectionResult.value?.tempDir
        if (strayTempDir != null) {
            Thread {
                try { strayTempDir.deleteRecursively() } catch (_: Exception) {}
            }.start()
        }
    }

    fun executeRestore(
        tempDir: File,
        decisions: List<ProfileImportDecision>,
        backupManager: BackupRestoreManager,
        restoringMessage: String,
        onComplete: ((Boolean, String, User?) -> Unit)? = null
    ) {
        viewModelScope.launch {
            _isImporting.value = true
            _loadingMessage.value = restoringMessage
            // Guard: Execute multi-profile restore under NonCancellable so committing the first profile cannot abort alarms/prefs/additional profiles if NewUserScreen leaves composition
            val (result, targetUser) = kotlinx.coroutines.withContext(kotlinx.coroutines.NonCancellable + Dispatchers.IO) {
                val res = backupManager.executeSelectiveRestore(tempDir, decisions)
                val target = if (res.success) {
                    val users = userRepository.getAllUsersList()
                    // Guard: Prefer newly restored primaryRestoredUserId so CREATE_NEW imports from create_profile activate the imported profile rather than staying on an existing user
                    res.primaryRestoredUserId?.let { id -> users.find { it.userId == id } }
                        ?: users.find { it.isCurrentUser }
                        ?: users.firstOrNull()
                } else null
                Pair(res, target)
            }
            _isImporting.value = false
            _loadingMessage.value = null

            // Guard: Emit StateFlow event so recreated NewUserScreen receives restore navigation outcome across Activity rotation
            _restoreOutcome.value = RestoreOutcome.Done(result.success, result.message, targetUser)
            onComplete?.invoke(result.success, result.message, targetUser)
        }
    }

    fun saveUser(user: User, onComplete: () -> Unit) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                userRepository.insertUser(user)
            }
            onComplete()
        }
    }
}
