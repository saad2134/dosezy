// ui/components/ProfilePicturePicker.kt
package com.example.dosezy.ui.components

import android.content.Context
import android.net.Uri
import android.util.Log
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Face
import androidx.compose.material.icons.filled.Medication
import androidx.compose.material.icons.filled.Palette
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.width
import androidx.compose.material3.OutlinedButton
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.res.stringResource
import com.example.dosezy.data.model.PillShape
import com.example.dosezy.ui.theme.LocalStrongBorders
import com.example.dosezy.ui.theme.dosezyStrongBorder

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.example.dosezy.R
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun ProfilePicturePicker(
    profilePicPath: String?,
    onProfilePictureSelected: (String?) -> Unit,
    modifier: Modifier = Modifier,
    onDraftImageCreated: ((String) -> Unit)? = null,
    avatarIcon: String? = null,
    avatarColor: String? = null,
    fullName: String = "",
    onAvatarSelected: ((String?, String?) -> Unit)? = null
) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    var showImageSourceDialog by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    var showAvatarDialog by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    // Guard: Persist camera capture URIs/paths across Activity recreation or low-memory process death (#BUG-CAMERA-STATE-LOSS)
    var tempUriStr by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf<String?>(null) }
    var tempFilePath by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf<String?>(null) }
    var tempUri by remember { mutableStateOf<Uri?>(null) }
    var tempFile by remember { mutableStateOf<File?>(null) }
    var showError by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    var errorMessage by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf("") }

    var uncommittedDraftPath by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf<String?>(null) }

    // Gallery launcher
    val galleryLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent(),
        onResult = { uri ->
            if (uri != null) {
                coroutineScope.launch {
                    try {
                        // Guard: Decode and downsample gallery images on Dispatchers.IO instead of blocking the Main thread
                        val savedPath = withContext(Dispatchers.IO) { saveImageToInternalStorage(context, uri) }
                        uncommittedDraftPath?.let { draft ->
                            deleteOldImage(context, draft)
                        }
                        uncommittedDraftPath = savedPath
                        onDraftImageCreated?.invoke(savedPath)
                        onProfilePictureSelected(savedPath)
                    } catch (e: Exception) {
                        Log.e("ProfilePicturePicker", "Gallery error: ${e.message}", e)
                        errorMessage = context.getString(R.string.image_picker_error_load_gallery)
                        showError = true
                    }
                }
            }
        }
    )

    // Camera launcher
    val cameraLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.TakePicture(),
        onResult = { success ->
            val resolvedUri = tempUri ?: tempUriStr?.let { runCatching { Uri.parse(it) }.getOrNull() }
            val resolvedFile = tempFile ?: tempFilePath?.let { File(it) }
            if (success) {
                resolvedUri?.let { uri ->
                    coroutineScope.launch {
                        try {
                            // Guard: Decode and downsample camera captures on Dispatchers.IO instead of blocking the Main thread
                            val savedPath = withContext(Dispatchers.IO) { saveImageToInternalStorage(context, uri) }
                            uncommittedDraftPath?.let { draft ->
                                deleteOldImage(context, draft)
                            }
                            uncommittedDraftPath = savedPath
                            onDraftImageCreated?.invoke(savedPath)
                            onProfilePictureSelected(savedPath)
                        } catch (e: Exception) {
                            Log.e("ProfilePicturePicker", "Camera save error: ${e.message}", e)
                            errorMessage = context.getString(R.string.image_picker_error_save_captured)
                            showError = true
                        } finally {
                            // Guard: Clean up temporary camera capture file after IO decode completes
                            try {
                                resolvedFile?.let { if (it.exists()) it.delete() }
                            } catch (_: Exception) {}
                        }
                    }
                } ?: run {
                    try {
                        resolvedFile?.let { if (it.exists()) it.delete() }
                    } catch (_: Exception) {}
                }
            } else {
                // Guard: Clean up temporary file without showing a spurious failure AlertDialog when user cancels camera capture
                try {
                    resolvedFile?.let { if (it.exists()) it.delete() }
                } catch (_: Exception) {}
            }
            tempUri = null
            tempFile = null
            tempUriStr = null
            tempFilePath = null
        }
    )

    // Camera open action (lambda)
    val openCamera = {
        try {
            // Guard: Clean up any prior unconfirmed camera capture file before launching new capture
            try {
                (tempFile ?: tempFilePath?.let { File(it) })?.let { if (it.exists()) it.delete() }
            } catch (_: Exception) {}
            val fileResult = createImageFile(context)
            if (fileResult != null) {
                tempUri = fileResult.first
                tempFile = fileResult.second
                tempUriStr = fileResult.first.toString()
                tempFilePath = fileResult.second.absolutePath
                cameraLauncher.launch(fileResult.first)
            } else {
                errorMessage = context.getString(R.string.image_picker_error_temp_file)
                showError = true
            }
        } catch (e: Exception) {
            Log.e("ProfilePicturePicker", "Camera open error: ${e.message}", e)
            errorMessage = "${context.getString(R.string.image_picker_error_open_camera)}: ${e.message}"
            showError = true
        }
    }

    // Camera permission launcher
    val cameraPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
        onResult = { isGranted ->
            if (isGranted) {
                // Permission granted, open camera
                openCamera()
            } else {
                // Permission denied
                errorMessage = context.getString(R.string.camera_permission_required)
                showError = true
            }
        }
    )

    fun openCameraWithPermissionCheck() {
        try {
            val permission = android.Manifest.permission.CAMERA
            val hasPermission = ContextCompat.checkSelfPermission(
                context,
                permission
            ) == android.content.pm.PackageManager.PERMISSION_GRANTED

            if (hasPermission) {
                openCamera()
            } else {
                // Request camera permission
                cameraPermissionLauncher.launch(permission)
            }
        } catch (e: Exception) {
            Log.e("ProfilePicturePicker", "Camera permission check error: ${e.message}", e)
            errorMessage = "${context.getString(R.string.image_picker_error_access_camera)}: ${e.message}"
            showError = true
        }
    }

    fun openGallery() {
        try {
            galleryLauncher.launch("image/*")
        } catch (e: Exception) {
            Log.e("ProfilePicturePicker", "Gallery open error: ${e.message}", e)
            errorMessage = context.getString(R.string.image_picker_error_open_gallery)
            showError = true
        }
    }

    val hasPhoto = !profilePicPath.isNullOrEmpty()
    val hasAvatar = !hasPhoto && !avatarIcon.isNullOrBlank()

    fun clearActiveVisual() {
        if (hasPhoto) {
            // Guard: Only delete uncommitted draft; defer active saved image deletion until form save to prevent data loss on cancel (#BUG-02)
            uncommittedDraftPath?.let { draft ->
                deleteOldImage(context, draft)
                uncommittedDraftPath = null
            }
            onProfilePictureSelected(null)
        } else if (hasAvatar) {
            onAvatarSelected?.invoke(null, null)
        }
    }

    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp, Alignment.CenterHorizontally)
    ) {
        if (onAvatarSelected != null) {
            MedicineVisualSideButton(
                icon = Icons.Default.CameraAlt,
                label = if (hasPhoto) stringResource(R.string.profile_change_photo_short) else stringResource(R.string.profile_upload_photo_short),
                onClick = { showImageSourceDialog = true }
            )
        }

        // Center Profile Photo / Avatar Squircle Container
        Box(
            modifier = Modifier
                .size(128.dp)
                .clickable {
                    if (hasAvatar && !hasPhoto) {
                        showAvatarDialog = true
                    } else {
                        showImageSourceDialog = true
                    }
                },
            contentAlignment = Alignment.Center
        ) {
            if (hasPhoto) {
                ProfileAvatar(
                    profilePicPath = profilePicPath,
                    avatarIcon = avatarIcon,
                    avatarColor = avatarColor,
                    fullName = fullName,
                    size = 128.dp,
                    cornerRadius = 24.dp,
                    contentDescription = stringResource(R.string.cd_profile_picture)
                )
            } else if (hasAvatar) {
                ProfileAvatar(
                    profilePicPath = null,
                    avatarIcon = avatarIcon,
                    avatarColor = avatarColor,
                    fullName = fullName,
                    size = 128.dp,
                    cornerRadius = 24.dp,
                    contentDescription = stringResource(R.string.cd_profile_picture)
                )
            } else {
                // Empty placeholder container (Squircle frame)
                Surface(
                    shape = RoundedCornerShape(24.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    border = dosezyStrongBorder(
                        width = 2.dp,
                        alpha = 0.65f,
                        defaultBorder = BorderStroke(2.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.2f))
                    ),
                    modifier = Modifier.size(128.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Default.Add,
                            contentDescription = stringResource(R.string.cd_add_profile_picture),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(32.dp)
                        )
                    }
                }
            }

            // Remove Picture / Avatar Button (Squircle badge)
            if (hasPhoto || hasAvatar) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .size(32.dp)
                        .clickable { clearActiveVisual() }
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = stringResource(R.string.image_picker_remove),
                            tint = Color.White,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
            }

            if (onAvatarSelected == null) {
                // Camera Icon Overlay (Squircle badge for compact mode)
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .size(40.dp)
                        .clickable { showImageSourceDialog = true }
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Default.CameraAlt,
                            contentDescription = stringResource(R.string.cd_change_profile_picture),
                            tint = MaterialTheme.colorScheme.onPrimary,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }
        }

        if (onAvatarSelected != null) {
            MedicineVisualSideButton(
                icon = Icons.Default.Face,
                label = stringResource(R.string.profile_choose_avatar_short),
                onClick = { showAvatarDialog = true }
            )
        }
    }

    if (showAvatarDialog && onAvatarSelected != null) {
        ProfileAvatarDialog(
            fullName = fullName,
            initialIcon = avatarIcon,
            initialColor = avatarColor,
            onDismiss = { showAvatarDialog = false },
            onAvatarConfirmed = { icon, colorHex ->
                // Guard: Choosing an avatar clears custom photo selection so the selected avatar renders immediately; old disk cleanup still waits until profile Save (#BUG-02, #185)
                if (icon != null && hasPhoto) {
                    uncommittedDraftPath?.let { draft ->
                        deleteOldImage(context, draft)
                        uncommittedDraftPath = null
                    }
                    onProfilePictureSelected(null)
                }
                onAvatarSelected(icon, colorHex)
                showAvatarDialog = false
            }
        )
    }

    // Image Source Selection Dialog
    if (showImageSourceDialog) {
        ImageSourceDialog(
            onDismiss = { showImageSourceDialog = false },
            onCameraSelected = {
                showImageSourceDialog = false
                openCameraWithPermissionCheck()
            },
            onGallerySelected = {
                showImageSourceDialog = false
                openGallery()
            }
        )
    }

    // Error Dialog
    if (showError) {
        AlertDialog(
            onDismissRequest = { showError = false },
            tonalElevation = 0.dp,
            containerColor = MaterialTheme.colorScheme.surface,
            title = { Text(stringResource(R.string.image_picker_error_title)) },
            text = { Text(errorMessage) },
            confirmButton = {
                TextButton(onClick = { showError = false }) {
                    Text(stringResource(android.R.string.ok))
                }
            }
        )
    }
}

@Composable
fun ImageSourceDialog(
    onDismiss: () -> Unit,
    onCameraSelected: () -> Unit,
    onGallerySelected: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        tonalElevation = 0.dp,
        containerColor = MaterialTheme.colorScheme.surface,
        title = { Text(stringResource(R.string.image_picker_select_source)) },
        text = {
            Column {
                Text(stringResource(R.string.image_picker_choose_method))
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    stringResource(R.string.image_picker_camera_desc),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    stringResource(R.string.image_picker_gallery_desc),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        },
        dismissButton = {
            ImageSourceActionButton(
                icon = Icons.Default.CameraAlt,
                label = stringResource(R.string.image_picker_camera),
                onClick = onCameraSelected
            )
        },
        confirmButton = {
            ImageSourceActionButton(
                icon = Icons.Default.PhotoLibrary,
                label = stringResource(R.string.image_picker_gallery),
                onClick = onGallerySelected
            )
        }
    )
}

@Composable
private fun ImageSourceActionButton(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(12.dp), // Guard: Squircle action frame visible in both bordered and non-bordered modes (Rule 12)
        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.12f),
        border = dosezyStrongBorder(
            color = MaterialTheme.colorScheme.primary,
            width = 1.dp,
            alpha = 0.55f
        ),
        modifier = modifier
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(18.dp)
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                color = MaterialTheme.colorScheme.primary
            )
        }
    }
}

// Utility function to create a file URI for camera
// Utility function to create a file and URI for camera
internal fun createImageFile(context: Context): Pair<Uri, File>? {
    return try {
        val timeStamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.getDefault()).format(Date())
        val storageDir = context.externalCacheDir ?: context.cacheDir

        // Ensure directory exists
        storageDir?.mkdirs()

        val tempFile = File.createTempFile(
            "JPEG_${timeStamp}_",
            ".jpg",
            storageDir
        ).apply {
            createNewFile()
        }

        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.provider",
            tempFile
        )
        Pair(uri, tempFile)
    } catch (e: Exception) {
        Log.e("ProfilePicturePicker", "Error creating temp file: ${e.message}", e)
        null
    }
}

// Guard: Backward compatible helper delegating to createImageFile
fun createImageFileUri(context: Context): Uri? = createImageFile(context)?.first

// Utility function to save image to internal storage with bitmap downsampling
private fun saveImageToInternalStorage(context: Context, uri: Uri): String {
    val timeStamp = System.currentTimeMillis()
    val file = File(context.filesDir, "profile_$timeStamp.jpg")
    // Guard: Downsample camera and gallery images to max 1024x1024 to prevent memory OOM and reduce storage footprint
    return com.example.dosezy.utils.ImageUtils.saveDownsampledImage(context, uri, file)
}

// Guard: Validate canonicalPath against context.filesDir and context.cacheDir to prevent path traversal and arbitrary sandbox file deletion
fun deleteOldImage(context: Context, path: String?) {
    if (path.isNullOrBlank()) return
    try {
        // Guard: Strip file:// prefix so File() can locate the file on disk without FileNotFoundException
        val cleanPath = path.removePrefix("file://")
        val file = File(cleanPath)
        val filesDir = context.filesDir
        val cacheDir = context.cacheDir
        val isWithinFilesDir = file.parentFile?.canonicalPath == filesDir.canonicalPath ||
                file.canonicalPath.startsWith(filesDir.canonicalPath + File.separator)
        val isWithinCacheDir = file.parentFile?.canonicalPath == cacheDir.canonicalPath ||
                file.canonicalPath.startsWith(cacheDir.canonicalPath + File.separator)
        if (file.exists() && (isWithinFilesDir || isWithinCacheDir)) {
            val deleted = file.delete()
            Log.d("ProfilePicturePicker", "Deleted image: $cleanPath, success=$deleted")
        }
    } catch (e: Exception) {
        Log.e("ProfilePicturePicker", "Failed to delete old image: ${e.message}")
    }
}

@Composable
fun MedicinePhotoVisualPicker(
    imagePath: String?,
    pillShape: PillShape,
    pillColor: String,
    onImageSelected: (String?) -> Unit,
    onVisualSelected: (PillShape, String) -> Unit,
    modifier: Modifier = Modifier,
    onDraftImageCreated: ((String) -> Unit)? = null
) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    var showImageSourceDialog by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    var showPillVisualDialog by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    // Guard: Persist camera capture URIs/paths across Activity recreation or low-memory process death (#BUG-CAMERA-STATE-LOSS)
    var tempUriStr by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf<String?>(null) }
    var tempFilePath by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf<String?>(null) }
    var tempUri by remember { mutableStateOf<Uri?>(null) }
    var tempFile by remember { mutableStateOf<File?>(null) }
    var showError by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    var errorMessage by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf("") }

    var uncommittedDraftPath by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf<String?>(null) }

    val galleryLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent(),
        onResult = { uri ->
            if (uri != null) {
                coroutineScope.launch {
                    try {
                        // Guard: Decode and downsample medication gallery images on Dispatchers.IO
                        val savedPath = withContext(Dispatchers.IO) { saveImageToInternalStorage(context, uri) }
                        uncommittedDraftPath?.let { draft ->
                            deleteOldImage(context, draft)
                        }
                        uncommittedDraftPath = savedPath
                        onDraftImageCreated?.invoke(savedPath)
                        onImageSelected(savedPath)
                    } catch (e: Exception) {
                        Log.e("ProfilePicturePicker", "Gallery error: ${e.message}", e)
                        errorMessage = context.getString(R.string.image_picker_error_load_gallery)
                        showError = true
                    }
                }
            }
        }
    )

    val cameraLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.TakePicture(),
        onResult = { success ->
            val resolvedUri = tempUri ?: tempUriStr?.let { runCatching { Uri.parse(it) }.getOrNull() }
            val resolvedFile = tempFile ?: tempFilePath?.let { File(it) }
            if (success) {
                resolvedUri?.let { uri ->
                    coroutineScope.launch {
                        try {
                            // Guard: Decode and downsample medication camera captures on Dispatchers.IO
                            val savedPath = withContext(Dispatchers.IO) { saveImageToInternalStorage(context, uri) }
                            uncommittedDraftPath?.let { draft ->
                                deleteOldImage(context, draft)
                            }
                            uncommittedDraftPath = savedPath
                            onDraftImageCreated?.invoke(savedPath)
                            onImageSelected(savedPath)
                        } catch (e: Exception) {
                            Log.e("ProfilePicturePicker", "Camera save error: ${e.message}", e)
                            errorMessage = context.getString(R.string.image_picker_error_save_captured)
                            showError = true
                        } finally {
                            try {
                                resolvedFile?.let { if (it.exists()) it.delete() }
                            } catch (_: Exception) {}
                        }
                    }
                } ?: run {
                    try {
                        resolvedFile?.let { if (it.exists()) it.delete() }
                    } catch (_: Exception) {}
                }
            } else {
                try {
                    resolvedFile?.let { if (it.exists()) it.delete() }
                } catch (_: Exception) {}
            }
            tempUri = null
            tempFile = null
            tempUriStr = null
            tempFilePath = null
        }
    )

    val openCamera = {
        try {
            // Guard: Clean up any prior unconfirmed camera capture file before launching new capture
            try {
                (tempFile ?: tempFilePath?.let { File(it) })?.let { if (it.exists()) it.delete() }
            } catch (_: Exception) {}
            val fileResult = createImageFile(context)
            if (fileResult != null) {
                tempUri = fileResult.first
                tempFile = fileResult.second
                tempUriStr = fileResult.first.toString()
                tempFilePath = fileResult.second.absolutePath
                cameraLauncher.launch(fileResult.first)
            } else {
                errorMessage = context.getString(R.string.image_picker_error_temp_file)
                showError = true
            }
        } catch (e: Exception) {
            errorMessage = "${context.getString(R.string.image_picker_error_open_camera)}: ${e.message}"
            showError = true
        }
    }

    val cameraPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
        onResult = { isGranted ->
            if (isGranted) openCamera()
            else {
                errorMessage = context.getString(R.string.camera_permission_required)
                showError = true
            }
        }
    )

    fun openCameraWithPermissionCheck() {
        val permission = android.Manifest.permission.CAMERA
        if (ContextCompat.checkSelfPermission(context, permission) == android.content.pm.PackageManager.PERMISSION_GRANTED) {
            openCamera()
        } else {
            cameraPermissionLauncher.launch(permission)
        }
    }

    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp, Alignment.CenterHorizontally)
    ) {
        // Left: Upload / Change Medicine Image (~50% size of center 128.dp preview frame, vertically centered)
        MedicineVisualSideButton(
            icon = Icons.Default.CameraAlt,
            label = if (!imagePath.isNullOrEmpty()) stringResource(R.string.form_change_img) else stringResource(R.string.form_upload_img),
            onClick = { showImageSourceDialog = true }
        )

        // Center: Main Container (Squircle) - Unobstructed medication preview
        Box(
            modifier = Modifier.size(128.dp),
            contentAlignment = Alignment.Center
        ) {
            Surface(
                shape = RoundedCornerShape(24.dp),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                border = dosezyStrongBorder(
                    width = 2.dp,
                    alpha = 0.65f,
                    defaultBorder = BorderStroke(2.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.2f))
                ),
                modifier = Modifier
                    .size(128.dp)
                    .clickable {
                        // Guard: Direct frame tap opens relevant editor without redundant overlay badges
                        if (!imagePath.isNullOrEmpty()) {
                            showImageSourceDialog = true
                        } else {
                            showPillVisualDialog = true
                        }
                    }
            ) {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center
                ) {
                    if (!imagePath.isNullOrEmpty()) {
                        val modelData = remember(imagePath) { com.example.dosezy.utils.ImageUtils.resolveImageModel(imagePath) }
                        AsyncImage(
                            model = ImageRequest.Builder(context)
                                .data(modelData)
                                .crossfade(true)
                                .build(),
                            contentDescription = stringResource(R.string.cd_medicine_image),
                            modifier = Modifier
                                .fillMaxSize()
                                .clip(RoundedCornerShape(24.dp)),
                            contentScale = ContentScale.Crop
                        )
                    } else {
                        // Display Selected Pill Shape & Color in the frame!
                        PillShapeVisual(
                            shape = pillShape,
                            colorHex = pillColor,
                            size = 64.dp
                        )
                    }
                }
            }

            // Top-Right: Remove photo button (if photo exists - Squircle badge)
            if (!imagePath.isNullOrEmpty()) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .size(32.dp)
                        .clickable {
                            // Guard: Only delete uncommitted draft; defer active saved image deletion until form save to prevent data loss on cancel (#BUG-02)
                            uncommittedDraftPath?.let { draft ->
                                deleteOldImage(context, draft)
                                uncommittedDraftPath = null
                            }
                            onImageSelected(null)
                        }
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = stringResource(R.string.image_picker_remove),
                            tint = Color.White,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
            }
        }

        // Right: Create / Customize Medication Icon (~50% size of center 128.dp preview frame, vertically centered)
        MedicineVisualSideButton(
            icon = Icons.Default.Palette,
            label = stringResource(R.string.form_pill_appearance),
            onClick = { showPillVisualDialog = true }
        )
    }

    if (showPillVisualDialog) {
        PillVisualDialog(
            selectedShape = pillShape,
            selectedColorHex = pillColor,
            onShapeSelected = { shape -> onVisualSelected(shape, pillColor) },
            onColorSelected = { color -> onVisualSelected(pillShape, color) },
            onDismiss = { showPillVisualDialog = false }
        )
    }

    if (showImageSourceDialog) {
        ImageSourceDialog(
            onDismiss = { showImageSourceDialog = false },
            onCameraSelected = {
                showImageSourceDialog = false
                openCameraWithPermissionCheck()
            },
            onGallerySelected = {
                showImageSourceDialog = false
                try {
                    galleryLauncher.launch("image/*")
                } catch (e: Exception) {
                    Log.e("MedicinePhotoVisualPicker", "Gallery launch error: ${e.message}", e)
                    errorMessage = context.getString(R.string.image_picker_error_open_gallery)
                    showError = true
                }
            }
        )
    }

    if (showError) {
        AlertDialog(
            onDismissRequest = { showError = false },
            tonalElevation = 0.dp,
            containerColor = MaterialTheme.colorScheme.surface,
            title = { Text(stringResource(R.string.image_picker_error_title)) },
            text = { Text(errorMessage) },
            confirmButton = {
                TextButton(onClick = { showError = false }) {
                    Text(stringResource(android.R.string.ok))
                }
            }
        )
    }
}

@Composable
private fun MedicineVisualSideButton(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
        border = dosezyStrongBorder(width = 1.dp),
        modifier = modifier
            .size(64.dp)
            .clip(RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 4.dp, vertical = 6.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                modifier = Modifier.size(18.dp),
                tint = MaterialTheme.colorScheme.primary
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall.copy(
                    fontSize = 10.sp,
                    lineHeight = 11.sp,
                    fontWeight = FontWeight.SemiBold
                ),
                color = MaterialTheme.colorScheme.onSurface,
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
