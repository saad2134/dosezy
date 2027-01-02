package com.example.dosezy.ui.screens

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.CloudSync
import androidx.compose.material.icons.filled.Loop
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Emergency
import androidx.compose.material.icons.filled.HelpOutline
import androidx.compose.material.icons.filled.ReceiptLong
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.filled.Insights
import androidx.compose.material.icons.filled.People
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.SwitchAccount
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.ui.graphics.luminance
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import kotlin.OptIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import com.example.dosezy.ui.components.mirrorInRtl
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.navigation.NavController
import androidx.navigation.compose.rememberNavController
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.example.dosezy.R
import com.example.dosezy.data.export.DataExporter
import com.example.dosezy.data.model.Gender
import com.example.dosezy.data.model.User
import com.example.dosezy.ui.components.TopBar
import com.example.dosezy.ui.components.navigateSafely
import com.example.dosezy.ui.theme.dosezyStrongBorder
import com.example.dosezy.ui.viewmodels.UserViewModel
import com.example.dosezy.utils.InstallSourceUtils
import kotlinx.coroutines.launch
import java.io.File

@Composable
fun MenuScreen(navController: NavController) {
    val userViewModel: UserViewModel = com.example.dosezy.utils.sharedUserViewModel()
    val users by userViewModel.users.collectAsState()
    val currentUser by userViewModel.currentUser.collectAsState()
    var showExportFormatDialog by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    var selectedExportFormat by androidx.compose.runtime.saveable.rememberSaveable(
        stateSaver = com.example.dosezy.utils.FormStateSavers.enumSaver(com.example.dosezy.ui.components.ExportFormat.CSV)
    ) { mutableStateOf(com.example.dosezy.ui.components.ExportFormat.CSV) }
    var shouldShareDirectly by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    var showExportDialog by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    val showExportProgress by userViewModel.isExportingData.collectAsState()
    val vmExportOutcome by userViewModel.exportOutcome.collectAsState()
    var showExportScopeDialog by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    var exportFilePath by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf<String?>(null) }
    var exportError by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf<String?>(null) }
    val exportFile = exportFilePath?.let { File(it) }
    val context = LocalContext.current

    // Initialize DataExporter using encapsulated helper from UserViewModel
    val dataExporter = remember(context) {
        userViewModel.createDataExporter(context)
    }

    // Guard: Consume ViewModel export outcomes so background export survives rotation or tab switches (#9)
    androidx.compose.runtime.LaunchedEffect(vmExportOutcome) {
        when (val outcome = vmExportOutcome) {
            is UserViewModel.ExportOutcome.Success -> {
                userViewModel.consumeExportOutcome()
                exportFilePath = outcome.filePath
                if (outcome.shareDirectly) {
                    dataExporter.shareFile(File(outcome.filePath))
                } else {
                    showExportDialog = true
                }
            }
            is UserViewModel.ExportOutcome.Error -> {
                userViewModel.consumeExportOutcome()
                exportError = outcome.message
            }
            null -> Unit
        }
    }

    fun startExport(
        exportAll: Boolean,
        format: com.example.dosezy.ui.components.ExportFormat,
        shareDirectly: Boolean = false
    ) {
        exportError = null
        userViewModel.startUserDataExport(
            exportAll = exportAll,
            format = format,
            shareDirectly = shareDirectly
        )
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        val menuListState = androidx.compose.foundation.lazy.rememberLazyListState()
        com.example.dosezy.ui.components.BindSessionLazyListScrollState(
            screenKey = "menu",
            userId = currentUser?.userId,
            isContentReady = currentUser?.userId != null,
            listState = menuListState,
            userViewModel = userViewModel
        )
        TopBar(
            navController = navController,
            currentUser = currentUser,
            title = androidx.compose.ui.res.stringResource(R.string.menu_title),
            showBackButton = false,
            actions = {}
        )

        LazyColumn(
            state = menuListState,
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))
                .padding(horizontal = 16.dp),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(top = 10.dp, bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Profile Card
            item {
                ProfileCard(
                    currentUser = currentUser,
                    onManageProfile = { navController.navigateSafely("manage_profile") },
                    onSwitchProfile = { navController.navigateSafely("switch_profile") }
                )
            }

            // Analytics
            item {
                MenuItem(
                    icon = Icons.Default.Insights,
                    title = androidx.compose.ui.res.stringResource(R.string.menu_analytics),
                    color = MaterialTheme.colorScheme.primary,
                    onClick = { navController.navigateSafely("analytics") }
                )
            }

            // Preferences
            item {
                MenuItem(
                    icon = Icons.Default.Tune,
                    title = androidx.compose.ui.res.stringResource(R.string.menu_preferences),
                    color = MaterialTheme.colorScheme.onSurface,
                    onClick = { navController.navigateSafely("preferences") }
                )
            }

            // Emergency
            item {
                MenuItem(
                    icon = Icons.Default.Emergency,
                    title = androidx.compose.ui.res.stringResource(R.string.menu_emergency),
                    color = Color(0xFFEF4444),
                    onClick = { navController.navigateSafely("emergency") }
                )
            }

            // Data & Sharing Section Header
            item {
                Text(
                    text = androidx.compose.ui.res.stringResource(R.string.menu_data_sharing_section),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.padding(top = 4.dp)
                )
            }

            // 1. Cloud Setup
            item {
                MenuItem(
                    icon = Icons.Default.Cloud,
                    title = androidx.compose.ui.res.stringResource(R.string.menu_cloud_setup),
                    color = MaterialTheme.colorScheme.onSurface,
                    badges = listOf(
                        stringResource(R.string.optional),
                        stringResource(R.string.coming_soon)
                    ),
                    onClick = { navController.navigateSafely("cloud_setup") }
                )
            }

            // 2 & 3. Caregiver Sharing and Backup & Restore (split equally in a single row)
            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(IntrinsicSize.Max),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    CompactMenuTile(
                        icon = Icons.Default.People,
                        title = androidx.compose.ui.res.stringResource(R.string.menu_sharing),
                        color = MaterialTheme.colorScheme.onSurface,
                        onClick = { navController.navigateSafely("caregiver_sharing") },
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                    )
                    CompactMenuTile(
                        icon = Icons.Default.Loop,
                        title = androidx.compose.ui.res.stringResource(R.string.menu_backup_restore),
                        color = MaterialTheme.colorScheme.onSurface,
                        onClick = { navController.navigateSafely("backup_restore") },
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                    )
                }
            }

            // 4. Export Data
            item {
                MenuItem(
                    icon = Icons.Default.Download,
                    title = androidx.compose.ui.res.stringResource(R.string.menu_export_data),
                    color = MaterialTheme.colorScheme.onSurface,
                    onClick = {
                        showExportFormatDialog = true
                    }
                )
            }

            // 5. Pharmacy Refill Order
            item {
                MenuItem(
                    icon = Icons.Default.ReceiptLong,
                    title = androidx.compose.ui.res.stringResource(R.string.menu_pharmacy_order),
                    color = MaterialTheme.colorScheme.onSurface,
                    onClick = {
                        navController.navigateSafely("pharmacy_order")
                    }
                )
            }

            // More Section Header
            item {
                Text(
                    text = androidx.compose.ui.res.stringResource(R.string.menu_more_section),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.padding(top = 4.dp)
                )
            }

            // Help and Support
            item {
                MenuItem(
                    icon = Icons.Default.HelpOutline,
                    title = androidx.compose.ui.res.stringResource(R.string.menu_help_support),
                    color = MaterialTheme.colorScheme.onSurface,
                    onClick = { navController.navigateSafely("help_support") }
                )
            }

            // About Dosezy
            item {
                MenuItem(
                    icon = Icons.Outlined.Info,
                    title = androidx.compose.ui.res.stringResource(R.string.menu_about_dosezy),
                    color = MaterialTheme.colorScheme.onSurface,
                    onClick = { navController.navigateSafely("about") }
                )
            }

            // Check for Updates
            item {
                MenuItem(
                    icon = Icons.Default.Refresh,
                    title = androidx.compose.ui.res.stringResource(R.string.menu_check_updates),
                    color = MaterialTheme.colorScheme.onSurface,
                    onClick = {
                        InstallSourceUtils.checkForUpdates(context)
                    }
                )
            }
        }
    }

    

    // Export Format Dialog (CSV, JSON, PDF)
    if (showExportFormatDialog) {
        com.example.dosezy.ui.components.ExportDialog(
            onDismiss = { showExportFormatDialog = false },
            onExportToDevice = { format ->
                showExportFormatDialog = false
                selectedExportFormat = format
                shouldShareDirectly = false
                if (users.size > 1) {
                    showExportScopeDialog = true
                } else {
                    startExport(exportAll = false, format = format, shareDirectly = false)
                }
            },
            onShareDirectly = { format ->
                showExportFormatDialog = false
                selectedExportFormat = format
                shouldShareDirectly = true
                if (users.size > 1) {
                    showExportScopeDialog = true
                } else {
                    startExport(exportAll = false, format = format, shareDirectly = true)
                }
            }
        )
    }

    // Export Scope Selection Dialog (Current Profile vs All Profiles)
    if (showExportScopeDialog) {
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { showExportScopeDialog = false },
            tonalElevation = 0.dp,
            containerColor = MaterialTheme.colorScheme.surface,
            title = { Text(stringResource(R.string.export_choose_title), style = MaterialTheme.typography.headlineSmall) },
            text = {
                Column {
                    Text(
                        stringResource(R.string.export_choose_desc),
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.padding(bottom = 16.dp)
                    )

                    Button(
                        onClick = {
                            showExportScopeDialog = false
                            startExport(exportAll = false, format = selectedExportFormat, shareDirectly = shouldShareDirectly)
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 8.dp),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text("${stringResource(R.string.export_current_profile)} (${currentUser?.fullName ?: ""})")
                    }

                    androidx.compose.material3.FilledTonalButton(
                        onClick = {
                            showExportScopeDialog = false
                            startExport(exportAll = true, format = selectedExportFormat, shareDirectly = shouldShareDirectly)
                        },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp),
                        border = dosezyStrongBorder(),
                        colors = ButtonDefaults.filledTonalButtonColors(
                            containerColor = MaterialTheme.colorScheme.surfaceVariant,
                            contentColor = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    ) {
                        Text("${stringResource(R.string.export_all_profiles)} (${users.size})")
                    }
                }
            },
            confirmButton = {},
            dismissButton = {
                com.example.dosezy.ui.components.DialogCancelButton(
                    onClick = { showExportScopeDialog = false }
                )
            }
        )
    }

    // Export Progress Dialog (non-dismissible while IO export runs)
    if (showExportProgress) {
        Dialog(
            onDismissRequest = {},
            properties = androidx.compose.ui.window.DialogProperties(
                dismissOnBackPress = false,
                dismissOnClickOutside = false
            )
        ) {
            Surface(
                shape = RoundedCornerShape(24.dp),
                color = MaterialTheme.colorScheme.surface,
                tonalElevation = 0.dp,
                border = dosezyStrongBorder()
            ) {
                Column(
                    modifier = Modifier.padding(32.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(48.dp),
                        color = MaterialTheme.colorScheme.primary
                    )

                    Spacer(modifier = Modifier.height(16.dp))

                    Text(
                        text = stringResource(R.string.export_progress_title),
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface
                    )

                    Spacer(modifier = Modifier.height(8.dp))

                    Text(
                        text = stringResource(R.string.export_progress_desc),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center
                    )
                }
            }
        }
    }

    // Export Success Dialog
    if (showExportDialog) {
        ExportDataDialog(
            exportFile = exportFile,
            onDismiss = { showExportDialog = false },
            onShare = {
                exportFile?.let { file ->
                    dataExporter.shareFile(file)
                }
                showExportDialog = false
            }
        )
    }

    // Export Error Dialog
    exportError?.let { error ->
        Dialog(onDismissRequest = { exportError = null }) {
            Surface(
                shape = RoundedCornerShape(24.dp),
                color = MaterialTheme.colorScheme.surface,
                tonalElevation = 0.dp,
                border = dosezyStrongBorder()
            ) {
                Column(
                    modifier = Modifier.padding(32.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = stringResource(R.string.cd_error),
                        modifier = Modifier
                            .size(48.dp)
                            .background(MaterialTheme.colorScheme.errorContainer, RoundedCornerShape(14.dp))
                            .padding(12.dp),
                        tint = MaterialTheme.colorScheme.onErrorContainer
                    )

                    Spacer(modifier = Modifier.height(16.dp))

                    Text(
                        text = stringResource(R.string.export_failed_title),
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface
                    )

                    Spacer(modifier = Modifier.height(8.dp))

                    Text(
                        text = error,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center
                    )

                    Spacer(modifier = Modifier.height(24.dp))

                    Button(
                        onClick = { exportError = null },
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 56.dp),
                        shape = RoundedCornerShape(16.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary
                        )
                    ) {
                        Text(
                            text = stringResource(R.string.ok),
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun ProfileCard(
    currentUser: User?,
    onManageProfile: () -> Unit,
    onSwitchProfile: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier
            .fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 0.dp,
        shadowElevation = 2.dp,
        border = dosezyStrongBorder()
    ) {
        Column(
            modifier = Modifier.padding(16.dp)
        ) {
            // Profile row
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 16.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                ProfileImage(
                    currentUser = currentUser,
                    modifier = Modifier.size(48.dp)
                )
                Spacer(modifier = Modifier.width(12.dp))
                Text(
                    text = currentUser?.fullName ?: "User",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }

            // Buttons row: IntrinsicSize.Max + fillMaxHeight keeps Manage and Switch Profile equal height on wrap (#15)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(IntrinsicSize.Max),
                horizontalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                // Manage Profile Button
                ProfileActionButton(
                    icon = Icons.Default.AccountCircle,
                    text = stringResource(R.string.manage),
                    onClick = onManageProfile,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                )

                // Switch Profile Button
                ProfileActionButton(
                    icon = Icons.Default.SwitchAccount,
                    text = stringResource(R.string.profile_switch),
                    onClick = onSwitchProfile,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                )
            }
        }
    }
}

@Composable
fun ProfileImage(
    currentUser: User?,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(16.dp))
    ) {
        com.example.dosezy.ui.components.ProfileAvatar(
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
fun ProfileActionButton(
    icon: ImageVector,
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(8.dp),
        color = MaterialTheme.colorScheme.background,
        shadowElevation = 1.dp,
        border = dosezyStrongBorder(width = 1.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = text,
                modifier = Modifier.size(24.dp),
                tint = MaterialTheme.colorScheme.primary
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = text,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurface
            )
        }
    }
}

@Composable
@OptIn(ExperimentalLayoutApi::class)
fun MenuItem(
    icon: ImageVector,
    title: String,
    color: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    badge: String? = null,
    badges: List<String>? = null
) {
    val alpha = if (enabled) 1f else 0.45f
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .then(if (enabled) Modifier.clickable(onClick = onClick) else Modifier),
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surface.copy(alpha = if (enabled) 1f else 0.7f),
        tonalElevation = 0.dp,
        shadowElevation = if (enabled) 2.dp else 0.dp,
        border = if (enabled) dosezyStrongBorder() else dosezyStrongBorder(alpha = 0.3f)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(20.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.weight(1f)
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = title,
                    modifier = Modifier.size(32.dp),
                    tint = color.copy(alpha = alpha)
                )
                Spacer(modifier = Modifier.width(16.dp))
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.Medium,
                    color = color.copy(alpha = alpha),
                    fontSize = 18.sp
                )
            }
            Spacer(modifier = Modifier.width(8.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (badges != null && badges.isNotEmpty()) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.End),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                        modifier = Modifier
                            .widthIn(max = 156.dp)
                            .wrapContentWidth(Alignment.End)
                    ) {
                        badges.forEach { b ->
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)
                            ) {
                                Text(
                                    text = b,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                    fontSize = 11.sp
                                )
                            }
                        }
                    }
                } else if (badge != null) {
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)
                    ) {
                        Text(
                            text = badge,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                            fontSize = 11.sp
                        )
                    }
                }
                if (enabled) {
                    Icon(
                        imageVector = Icons.Default.ChevronRight,
                        contentDescription = "Navigate",
                        tint = Color(0xFF9CA3AF),
                        modifier = Modifier.size(24.dp).mirrorInRtl()
                    )
                }
            }
        }
    }
}

@Composable
fun CompactMenuTile(
    icon: ImageVector,
    title: String,
    color: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier.clickable(onClick = onClick),
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 0.dp,
        shadowElevation = 2.dp,
        border = dosezyStrongBorder()
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(16.dp),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = title,
                    modifier = Modifier.size(28.dp),
                    tint = color
                )
                Icon(
                    imageVector = Icons.Default.ChevronRight,
                    contentDescription = "Navigate",
                    tint = Color(0xFF9CA3AF),
                    modifier = Modifier.size(20.dp).mirrorInRtl()
                )
            }
            Spacer(modifier = Modifier.height(12.dp))
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.Medium,
                color = color,
                fontSize = 15.sp,
                lineHeight = 20.sp,
                maxLines = 2
            )
        }
    }
}

@Composable
fun ExportDataDialog(
    exportFile: File? = null,
    onDismiss: () -> Unit,
    onShare: () -> Unit,
    modifier: Modifier = Modifier
) {
    Dialog(onDismissRequest = onDismiss) {
        Surface(
            modifier = modifier,
            shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 0.dp,
            border = dosezyStrongBorder()
        ) {
            Column(
                modifier = Modifier.padding(32.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                // Success Icon
                Box(
                    modifier = Modifier
                        .size(64.dp)
                        .clip(RoundedCornerShape(18.dp))
                        .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.Download,
                        contentDescription = stringResource(R.string.cd_success),
                        modifier = Modifier.size(32.dp),
                        tint = MaterialTheme.colorScheme.primary
                    )
                }

                Spacer(modifier = Modifier.height(16.dp))

                // Title
                Text(
                    text = stringResource(R.string.export_success_title),
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                    textAlign = TextAlign.Center
                )

                Spacer(modifier = Modifier.height(8.dp))

                // Description
                Text(
                    text = stringResource(R.string.export_success_desc),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )

                exportFile?.let { file ->
                    Spacer(modifier = Modifier.height(10.dp))
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                        border = dosezyStrongBorder(),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text(
                                text = file.name,
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface,
                                textAlign = TextAlign.Center
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = file.absolutePath,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center,
                                lineHeight = 16.sp
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(24.dp))

                // Share Button
                Button(
                    onClick = onShare,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 56.dp),
                    shape = RoundedCornerShape(16.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary
                    )
                ) {
                    Icon(
                        imageVector = Icons.Default.Share,
                        contentDescription = stringResource(R.string.export_share_file),
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = stringResource(R.string.export_share_file),
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold
                    )
                }

                Spacer(modifier = Modifier.height(8.dp))

                // Close Button
                OutlinedButton(
                    onClick = onDismiss,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 56.dp),
                    shape = RoundedCornerShape(16.dp),
                    border = dosezyStrongBorder(),
                    colors = ButtonDefaults.outlinedButtonColors(
                        containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                        contentColor = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                ) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = stringResource(R.string.close),
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = stringResource(R.string.close),
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }
    }
}

@Preview
@Composable
fun MenuScreenPreview() {
    MaterialTheme {
        MenuScreen(navController = rememberNavController())
    }
}

@Preview
@Composable
fun ProfileCardPreview() {
    MaterialTheme {
        ProfileCard(
            currentUser = User(
                userId = "1",
                fullName = "John Doe",
                age = 30,
                gender = Gender.MALE,
                profilePicPath = null,
                contactNumber = "+1234567890",
                isCurrentUser = true
            ),
            onManageProfile = {},
            onSwitchProfile = {}
        )
    }
}

@Preview
@Composable
fun MenuItemPreview() {
    MaterialTheme {
        MenuItem(
            icon = Icons.Default.Tune,
            title = "Preferences (Theme, etc)",
            color = MaterialTheme.colorScheme.onSurface,
            onClick = {}
        )
    }
}