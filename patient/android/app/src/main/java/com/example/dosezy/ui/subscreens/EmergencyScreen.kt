package com.example.dosezy.ui.subscreens

import androidx.activity.compose.BackHandler
import com.example.dosezy.ui.components.mirrorInRtl

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsBottomHeight
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.MedicalServices
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.outlined.Call
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.LocalFireDepartment
import androidx.compose.material.icons.outlined.LocalHospital
import androidx.compose.material.icons.outlined.LocalPolice
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.dosezy.R
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.navigation.NavController
import com.example.dosezy.ui.components.TopBar
import com.example.dosezy.ui.viewmodels.UserViewModel
import com.example.dosezy.data.model.normalizeArabicDigits
import com.example.dosezy.data.model.getLocalizedName
import com.example.dosezy.ui.theme.dosezyFieldUnfocusedBorderColor
import com.example.dosezy.ui.theme.dosezyStrongBorder

data class CountryEmergency(
    val code: String,
    val flag: String,
    val nameRes: Int,
    val ambulance: String,
    val fire: String,
    val police: String,
    val universal: String? = null
)

val emergencyCountries = listOf(
    CountryEmergency("IN", "🇮🇳", R.string.country_india, ambulance = "108", fire = "101", police = "100", universal = "112"),
    CountryEmergency("US", "🇺🇸", R.string.country_us_ca, ambulance = "911", fire = "911", police = "911", universal = "911"),
    CountryEmergency("GB", "🇬🇧", R.string.country_uk, ambulance = "999", fire = "999", police = "999", universal = "112"),
    CountryEmergency("EU", "🇪🇺", R.string.country_eu, ambulance = "112", fire = "112", police = "112", universal = "112"),
    CountryEmergency("CN", "🇨🇳", R.string.country_china, ambulance = "120", fire = "119", police = "110"),
    CountryEmergency("JP", "🇯🇵", R.string.country_japan, ambulance = "119", fire = "119", police = "110"),
    CountryEmergency("RU", "🇷🇺", R.string.country_russia, ambulance = "103", fire = "101", police = "102", universal = "112"),
    CountryEmergency("BR", "🇧🇷", R.string.country_brazil, ambulance = "192", fire = "193", police = "190"),
    CountryEmergency("BD", "🇧🇩", R.string.country_bangladesh, ambulance = "999", fire = "999", police = "999", universal = "999"),
    CountryEmergency("AU", "🇦🇺", R.string.country_australia, ambulance = "000", fire = "000", police = "000", universal = "000"),
    // Guard: Add New Zealand dedicated 111 emergency dispatch profile (#133)
    CountryEmergency("NZ", "🇳🇿", R.string.country_new_zealand, ambulance = "111", fire = "111", police = "111", universal = "111")
)

fun detectDeviceEmergencyCountry(
    context: android.content.Context,
    userLanguage: com.example.dosezy.data.model.Language,
    fallbackSystemCountryIso: String? = null
): CountryEmergency {
    // 1. Try Telephony Network or SIM Country ISO
    val tm = context.getSystemService(android.content.Context.TELEPHONY_SERVICE) as? android.telephony.TelephonyManager
    val telephonyIso = try {
        // Guard: Use Locale.ROOT so Turkish/Azerbaijani locales do not turn "in"/"it" into "İN"/"İT"
        val netIso = tm?.networkCountryIso?.uppercase(java.util.Locale.ROOT)
        val simIso = tm?.simCountryIso?.uppercase(java.util.Locale.ROOT)
        if (!netIso.isNullOrBlank()) netIso else if (!simIso.isNullOrBlank()) simIso else null
    } catch (_: Exception) { null }

    // 2. Try Context Locale Country ISO, then OS System Locale Country ISO (preserved when app overrides language without country tag)
    val localeIso = try {
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.N) {
            context.resources.configuration.locales[0]?.country?.uppercase(java.util.Locale.ROOT)
        } else {
            @Suppress("DEPRECATION")
            context.resources.configuration.locale?.country?.uppercase(java.util.Locale.ROOT)
        }
    } catch (_: Exception) { null }

    val resolvedFallbackIso = fallbackSystemCountryIso
        ?.trim()
        ?.takeIf { it.isNotBlank() }
        ?.uppercase(java.util.Locale.ROOT)
    val detectedIso = telephonyIso
        ?: localeIso?.takeIf { it.isNotBlank() }
        ?: resolvedFallbackIso

    if (!detectedIso.isNullOrBlank()) {
        val matched = matchEmergencyCountryByIso(detectedIso)
        if (matched != null) return matched
    }

    // 3. Fallback based on user app language setting if explicitly set
    return when (userLanguage) {
        com.example.dosezy.data.model.Language.BENGALI -> emergencyCountries.find { it.code == "BD" }
        com.example.dosezy.data.model.Language.CHINESE -> emergencyCountries.find { it.code == "CN" }
        com.example.dosezy.data.model.Language.JAPANESE -> emergencyCountries.find { it.code == "JP" }
        com.example.dosezy.data.model.Language.RUSSIAN -> emergencyCountries.find { it.code == "RU" }
        // Guard: Portuguese language fallback favors Brazil profile over generic EU
        com.example.dosezy.data.model.Language.PORTUGUESE -> emergencyCountries.find { it.code == "BR" } ?: emergencyCountries.find { it.code == "EU" }
        com.example.dosezy.data.model.Language.SPANISH,
        com.example.dosezy.data.model.Language.FRENCH,
        com.example.dosezy.data.model.Language.GERMAN,
        com.example.dosezy.data.model.Language.ITALIAN -> emergencyCountries.find { it.code == "EU" }
        com.example.dosezy.data.model.Language.HINDI -> emergencyCountries.find { it.code == "IN" }
        else -> emergencyCountries.find { it.code == "US" }
    } ?: emergencyCountries.find { it.code == "GB" } ?: emergencyCountries.first()
}

internal fun matchEmergencyCountryByIso(iso: String): CountryEmergency? {
    return when (iso) {
        "GB" -> emergencyCountries.find { it.code == "GB" }
        // Guard: Map North and Central American 911 jurisdictions (e.g. Mexico MX) to US/CA 911 profile
        "US", "CA", "MX", "CR", "PA", "DO", "EC", "UY" -> emergencyCountries.find { it.code == "US" }
        "IN" -> emergencyCountries.find { it.code == "IN" }
        // Guard: Map Australia to AU profile (000)
        "AU" -> emergencyCountries.find { it.code == "AU" }
        // Guard: Map New Zealand to dedicated 111 profile to prevent routing to Australia 000 (#133)
        "NZ" -> emergencyCountries.find { it.code == "NZ" }
        "BD" -> emergencyCountries.find { it.code == "BD" }
        "BR" -> emergencyCountries.find { it.code == "BR" }
        "CN" -> emergencyCountries.find { it.code == "CN" }
        "JP" -> emergencyCountries.find { it.code == "JP" }
        "RU" -> emergencyCountries.find { it.code == "RU" }
        // Guard: Map European 112 member and affiliated states to EU profile
        "AT", "BE", "BG", "HR", "CY", "CZ", "DK", "EE", "FI", "FR", "DE", "GR", "HU", "IE", "IT", "LV", "LT", "LU", "MT", "NL", "PL", "PT", "RO", "SK", "SI", "ES", "SE", "NO", "CH", "IS", "LI", "UA", "TR" -> emergencyCountries.find { it.code == "EU" }
        else -> null
    }
}

@Composable
fun EmergencyScreen(navController: NavController) {
    val userViewModel: UserViewModel = com.example.dosezy.utils.sharedUserViewModel()
    val currentUser by userViewModel.currentUser.collectAsState()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        TopBar(
            navController = navController,
            currentUser = currentUser,
            title = androidx.compose.ui.res.stringResource(com.example.dosezy.R.string.emergency_title),
            showBackButton = true,
            titleColor = Color(0xFFEF4444),
            actions = {}
        )

        EmergencyContent(currentUser = currentUser)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EmergencyContent(currentUser: com.example.dosezy.data.model.User?) {
    val context = LocalContext.current
    val scrollState = rememberScrollState()
    val userLanguage = currentUser?.language ?: com.example.dosezy.data.model.Language.SYSTEM

    // Persist emergency country selection in SharedPreferences
    val emergencyPrefs = remember { context.getSharedPreferences("emergency_prefs", android.content.Context.MODE_PRIVATE) }
    val userCountryKey = "selected_country_code_${currentUser?.userId ?: "default"}"
    // Guard: Migrate legacy un-namespaced selected_country_code once per first profile without leaking active selections across family profiles
    var savedCountryCode by remember(currentUser?.userId) {
        val currentId = currentUser?.userId
        var code = emergencyPrefs.getString(userCountryKey, null)
        if (currentId != null && code == null) {
            val legacyCode = emergencyPrefs.getString("selected_country_code", null)
            if (legacyCode != null) {
                emergencyPrefs.edit().putString(userCountryKey, legacyCode).remove("selected_country_code").apply()
                code = legacyCode
            }
        } else if (currentId == null && code == null) {
            code = emergencyPrefs.getString("selected_country_code", null)
        }
        mutableStateOf(code)
    }

    val systemCountryIso = remember(userLanguage, context) {
        com.example.dosezy.utils.LocaleHelper.getSystemDefaultLocale(context).country
    }
    val defaultCountry = remember(userLanguage, context, savedCountryCode, systemCountryIso) {
        if (!savedCountryCode.isNullOrBlank()) {
            emergencyCountries.find { it.code == savedCountryCode }
        } else {
            null
        } ?: detectDeviceEmergencyCountry(context, userLanguage, fallbackSystemCountryIso = systemCountryIso)
    }

    // Guard: Recompute selectedCountry when defaultCountry changes (e.g. user profile switch or language update)
    var selectedCountry by remember(defaultCountry) { mutableStateOf(defaultCountry) }
    var countryDropdownExpanded by remember { mutableStateOf(false) }

    // Persist personal contacts via SharedPreferences, namespaced per user profile
    val prefs = context.getSharedPreferences("emergency_contacts", android.content.Context.MODE_PRIVATE)
    val customContacts = remember(currentUser?.userId) {
        val currentUserId = currentUser?.userId
        val userKey = if (currentUserId != null) "contacts_json_$currentUserId" else null
        var saved = if (userKey != null) prefs.getString(userKey, null) else null
        // Guard: Migrate legacy contacts_json only once into active profile; never fall back to contacts_json_default to prevent leaking contacts to newly created profiles
        if (currentUserId != null && saved == null) {
            saved = prefs.getString("contacts_json", null)
            if (saved != null) {
                prefs.edit().putString(userKey, saved).remove("contacts_json").remove("contacts_json_default").apply()
            }
        }
        val list = androidx.compose.runtime.mutableStateListOf<Pair<String, String>>()
        if (!saved.isNullOrEmpty()) {
            try {
                val arr = org.json.JSONArray(saved)
                for (i in 0 until arr.length()) {
                    val obj = arr.getJSONObject(i)
                    list.add(Pair(obj.getString("name"), obj.getString("phone")))
                }
            } catch (_: Exception) {}
        }
        list
    }

    // Helper to persist contacts
    fun saveContacts() {
        // Guard: Prevent saving to unisolated default key when currentUser is null to prevent cross-profile contact leakage
        val userId = currentUser?.userId ?: return
        val arr = org.json.JSONArray()
        customContacts.forEach { (name, phone) ->
            val obj = org.json.JSONObject()
            obj.put("name", name)
            obj.put("phone", phone)
            arr.put(obj)
        }
        val userKey = "contacts_json_$userId"
        prefs.edit().putString(userKey, arr.toString()).remove("contacts_json_default").apply()
    }

    var showAddContactDialog by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    var contactIndexToDelete by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf<Int?>(null) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(scrollState)
            .padding(16.dp)
    ) {
        // Guard: Prominent emergency dispatch disclaimer to prevent wrongful reliance during life-threatening crises (#FCC, #Torts)
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 16.dp),
            shape = RoundedCornerShape(14.dp),
            color = Color(0xFFEF4444).copy(alpha = 0.08f),
            border = dosezyStrongBorder(color = Color(0xFFEF4444))
        ) {
            Row(
                modifier = Modifier.padding(14.dp),
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.Warning,
                    contentDescription = null,
                    tint = Color(0xFFEF4444),
                    modifier = Modifier
                        .padding(top = 1.dp)
                        .size(20.dp)
                )
                Column {
                    val isDarkTheme = MaterialTheme.colorScheme.background.luminance() < 0.5f
                    val warningTitleRed = if (isDarkTheme) Color(0xFFF87171) else Color(0xFFB91C1C)
                    Text(
                        text = stringResource(com.example.dosezy.R.string.emergency_dispatch_warning_title),
                        fontWeight = FontWeight.Bold,
                        fontSize = 13.sp,
                        color = warningTitleRed
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = stringResource(com.example.dosezy.R.string.emergency_dispatch_warning_desc),
                        fontSize = 12.sp,
                        lineHeight = 17.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        // Patient Medical Alert & Emergency Profile Card with smooth tree/branch hierarchy
        val user = currentUser
        if (user != null) {
            // Guard: Premix branch color against card surface at alpha = 1f so meeting trunk/branch/chevron strokes never composite brighter overlap dots
            val branchColor = lerp(MaterialTheme.colorScheme.surface, Color(0xFFEF4444), 0.45f)
            val hasPhone = user.contactNumber.isNotBlank()
            val hasAllergies = !user.allergies.isNullOrBlank()
            val isDarkEmergency = MaterialTheme.colorScheme.background.luminance() < 0.5f
            val emergencyRedText = if (isDarkEmergency) Color(0xFFF87171) else Color(0xFFB91C1C)
            val allergyAccent = if (hasAllergies) emergencyRedText else MaterialTheme.colorScheme.onSurfaceVariant
            val hasConditions = !user.medicalConditions.isNullOrBlank()
            val condAccent = if (hasConditions) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant

            @Composable
            fun TreeBranchRow(
                isLast: Boolean,
                onClick: (() -> Unit)? = null,
                content: @Composable () -> Unit
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .drawBehind {
                            val strokePx = 2.dp.toPx()
                            val isRtl = layoutDirection == LayoutDirection.Rtl
                            val trunkOffset = 19.dp.toPx()
                            val branchLen = 15.dp.toPx()
                            val trunkX = if (isRtl) size.width - trunkOffset else trunkOffset
                            val branchEndX = if (isRtl) trunkX - branchLen else trunkX + branchLen
                            val branchY = 29.dp.toPx().coerceAtMost(size.height * 0.65f)
                            val radius = 8.dp.toPx()
                            val dir = if (isRtl) -1f else 1f
                            val stemStopX = branchEndX - dir * (strokePx * 0.35f)

                            if (!isLast) {
                                // Vertical trunk drawn seamlessly with Butt caps so adjacent rows never double-stroke at seams
                                drawLine(
                                    color = branchColor,
                                    start = androidx.compose.ui.geometry.Offset(trunkX, 0f),
                                    end = androidx.compose.ui.geometry.Offset(trunkX, size.height),
                                    strokeWidth = strokePx,
                                    cap = StrokeCap.Butt
                                )
                            }

                            val branchPath = Path().apply {
                                if (isLast) {
                                    moveTo(trunkX, 0f)
                                    lineTo(trunkX, (branchY - radius).coerceAtLeast(0f))
                                } else {
                                    moveTo(trunkX, (branchY - radius).coerceAtLeast(0f))
                                }
                                quadraticBezierTo(
                                    trunkX,
                                    branchY,
                                    trunkX + dir * radius,
                                    branchY
                                )
                                lineTo(stemStopX, branchY)
                            }
                            drawPath(
                                path = branchPath,
                                color = branchColor,
                                style = Stroke(
                                    width = strokePx,
                                    cap = StrokeCap.Butt,
                                    join = StrokeJoin.Round
                                )
                            )

                            // Smooth directional arrow tip pointing toward row badge
                            val tipSize = 4.dp.toPx()
                            val arrowPath = Path().apply {
                                moveTo(branchEndX - dir * tipSize, branchY - tipSize)
                                lineTo(branchEndX, branchY)
                                lineTo(branchEndX - dir * tipSize, branchY + tipSize)
                            }
                            drawPath(
                                path = arrowPath,
                                color = branchColor,
                                style = Stroke(
                                    width = strokePx,
                                    cap = StrokeCap.Round,
                                    join = StrokeJoin.Round
                                )
                            )
                        }
                        .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
                        .padding(start = 38.dp, top = 12.dp, bottom = if (isLast) 2.dp else 4.dp),
                    verticalAlignment = Alignment.Top,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    content()
                }
            }

            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 16.dp),
                shape = RoundedCornerShape(18.dp),
                color = MaterialTheme.colorScheme.surface,
                tonalElevation = 0.dp,
                shadowElevation = 2.dp,
                border = dosezyStrongBorder(color = Color(0xFFEF4444))
            ) {
                Column(modifier = Modifier.padding(18.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        // Squircle emergency badge frame (trunk originates at horizontal center 19.dp)
                        Box(
                            modifier = Modifier
                                .size(38.dp)
                                .clip(RoundedCornerShape(11.dp))
                                .background(Color(0xFFEF4444).copy(alpha = 0.14f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Default.MedicalServices,
                                contentDescription = null,
                                tint = Color(0xFFEF4444),
                                modifier = Modifier.size(20.dp)
                            )
                        }
                        Text(
                            text = stringResource(com.example.dosezy.R.string.emergency_medical_profile),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            fontSize = 18.sp,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }

                    // Branch 1: Patient Name, Age & Gender
                    TreeBranchRow(isLast = false) {
                        Box(
                            modifier = Modifier
                                .size(34.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Default.Person,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = user.fullName,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = stringResource(
                                    com.example.dosezy.R.string.profile_age_gender_format,
                                    user.age,
                                    user.gender.getLocalizedName()
                                ),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    // Branch 2: Patient Contact Phone (tappable + formatted with spacings)
                    if (hasPhone) {
                        TreeBranchRow(
                            isLast = false,
                            onClick = { openPhone(context, user.contactNumber) }
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(34.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(Color(0xFF10B981).copy(alpha = 0.14f)),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Call,
                                    contentDescription = null,
                                    tint = Color(0xFF10B981),
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = stringResource(com.example.dosezy.R.string.profile_contact_number),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Text(
                                    text = formatEmergencyPhoneForDisplay(user.contactNumber, selectedCountry.code),
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }
                    }

                    // Branch 3: Allergies
                    TreeBranchRow(isLast = false) {
                        Box(
                            modifier = Modifier
                                .size(34.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(allergyAccent.copy(alpha = 0.14f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Default.Warning,
                                contentDescription = null,
                                tint = allergyAccent,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(com.example.dosezy.R.string.profile_allergies),
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = if (hasAllergies) emergencyRedText else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                text = if (hasAllergies) user.allergies!! else stringResource(com.example.dosezy.R.string.emergency_no_allergies),
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = if (hasAllergies) FontWeight.SemiBold else FontWeight.Normal,
                                color = if (hasAllergies) emergencyRedText else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    // Branch 4 (last): Medical Conditions
                    TreeBranchRow(isLast = true) {
                        Box(
                            modifier = Modifier
                                .size(34.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(condAccent.copy(alpha = 0.14f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.LocalHospital,
                                contentDescription = null,
                                tint = condAccent,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(com.example.dosezy.R.string.profile_medical_conditions),
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = if (hasConditions) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                text = if (hasConditions) user.medicalConditions!! else stringResource(com.example.dosezy.R.string.emergency_no_conditions),
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = if (hasConditions) FontWeight.Medium else FontWeight.Normal,
                                color = if (hasConditions) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }

        // Guard: Intercept back navigation when country dropdown is expanded so back press closes menu instead of exiting screen (#BUG-EMERGENCY-BACK-DROPDOWN)
        BackHandler(enabled = countryDropdownExpanded) {
            countryDropdownExpanded = false
        }

        // Country Dropdown Picker (no redundant header - TopBar already shows title)
        ExposedDropdownMenuBox(
            expanded = countryDropdownExpanded,
            onExpandedChange = { countryDropdownExpanded = !countryDropdownExpanded }
        ) {
            OutlinedTextField(
                value = "${selectedCountry.flag} ${stringResource(selectedCountry.nameRes)}",
                onValueChange = {},
                readOnly = true,
                label = { Text(androidx.compose.ui.res.stringResource(com.example.dosezy.R.string.emergency_select_country)) },
                trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = countryDropdownExpanded) },
                modifier = Modifier
                    .fillMaxWidth()
                    .menuAnchor(),
                shape = RoundedCornerShape(16.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = MaterialTheme.colorScheme.primary,
                    unfocusedBorderColor = dosezyFieldUnfocusedBorderColor(),
                    focusedContainerColor = MaterialTheme.colorScheme.surface,
                    unfocusedContainerColor = MaterialTheme.colorScheme.surface,
                    focusedTextColor = MaterialTheme.colorScheme.onSurface,
                    unfocusedTextColor = MaterialTheme.colorScheme.onSurface
                )
            )

            ExposedDropdownMenu(
                expanded = countryDropdownExpanded,
                onDismissRequest = { countryDropdownExpanded = false },
                modifier = Modifier.background(MaterialTheme.colorScheme.surface)
            ) {
                emergencyCountries.forEach { country ->
                    DropdownMenuItem(
                        text = { Text("${country.flag} ${stringResource(country.nameRes)}", color = MaterialTheme.colorScheme.onSurface) },
                        onClick = {
                            selectedCountry = country
                            savedCountryCode = country.code
                            // Guard: Save only to active user's namespaced preference so switching profiles never leaks into new/other profiles
                            val editor = emergencyPrefs.edit().putString(userCountryKey, country.code)
                            if (currentUser == null) {
                                editor.putString("selected_country_code", country.code)
                            }
                            editor.apply()
                            countryDropdownExpanded = false
                        },
                        modifier = Modifier.background(MaterialTheme.colorScheme.surface)
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(20.dp))

        // Universal Emergency Card if available
        if (selectedCountry.universal != null) {
            EmergencyServiceCard(
                icon = Icons.Outlined.Call,
                iconColor = Color(0xFF8B5CF6),
                title = androidx.compose.ui.res.stringResource(com.example.dosezy.R.string.emergency_universal),
                phoneNumber = selectedCountry.universal!!,
                onClick = {
                    openPhone(context, selectedCountry.universal!!)
                }
            )

            Spacer(modifier = Modifier.height(12.dp))
        }

        // Ambulance Card
        EmergencyServiceCard(
            icon = Icons.Outlined.LocalHospital,
            iconColor = Color(0xFFEF4444),
            title = androidx.compose.ui.res.stringResource(com.example.dosezy.R.string.emergency_ambulance),
            phoneNumber = selectedCountry.ambulance,
            onClick = {
                openPhone(context, selectedCountry.ambulance)
            }
        )

        Spacer(modifier = Modifier.height(12.dp))

        // Fire Department Card
        EmergencyServiceCard(
            icon = Icons.Outlined.LocalFireDepartment,
            iconColor = Color(0xFFF97316),
            title = androidx.compose.ui.res.stringResource(com.example.dosezy.R.string.emergency_fire),
            phoneNumber = selectedCountry.fire,
            onClick = {
                openPhone(context, selectedCountry.fire)
            }
        )

        Spacer(modifier = Modifier.height(12.dp))

        // Police Card
        EmergencyServiceCard(
            icon = Icons.Outlined.LocalPolice,
            iconColor = Color(0xFF3B82F6),
            title = androidx.compose.ui.res.stringResource(com.example.dosezy.R.string.emergency_police),
            phoneNumber = selectedCountry.police,
            onClick = {
                openPhone(context, selectedCountry.police)
            }
        )

        Spacer(modifier = Modifier.height(28.dp))

        // ═══ Personal Emergency Contacts Section ═══
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = androidx.compose.foundation.layout.Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = stringResource(R.string.personal_contacts),
                fontSize = 20.sp,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface
            )

            androidx.compose.material3.TextButton(
                onClick = { showAddContactDialog = true },
                enabled = currentUser != null
            ) {
                Icon(
                    imageVector = Icons.Default.Add,
                    contentDescription = "Add Contact",
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp)
                )
                Spacer(modifier = Modifier.width(4.dp))
                Text(stringResource(R.string.personal_contacts_add), color = MaterialTheme.colorScheme.primary)
            }
        }

        Spacer(modifier = Modifier.height(8.dp))

        if (customContacts.isEmpty()) {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 4.dp),
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.surface,
                tonalElevation = 0.dp,
                shadowElevation = 1.dp,
                border = dosezyStrongBorder()
            ) {
                Text(
                    text = stringResource(R.string.personal_contacts_empty),
                    modifier = Modifier.padding(20.dp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                    style = MaterialTheme.typography.bodyMedium
                )
            }
        } else {
            customContacts.forEachIndexed { index, (name, phone) ->
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 4.dp)
                        .clickable { openPhone(context, phone) },
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surface,
                    tonalElevation = 0.dp,
                    shadowElevation = 2.dp,
                    border = dosezyStrongBorder()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        val contactIconBorder = dosezyStrongBorder(color = MaterialTheme.colorScheme.primary, width = 1.dp)
                        // Guard: Frame personal contact avatar in squircle supporting both borderless and Strong Borders modes (Rule 12)
                        Box(
                            modifier = Modifier
                                .size(42.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.12f))
                                .then(if (contactIconBorder != null) Modifier.border(contactIconBorder, RoundedCornerShape(12.dp)) else Modifier),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Default.Person,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                        Spacer(modifier = Modifier.width(14.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = name,
                                fontSize = 18.sp,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = formatEmergencyPhoneForDisplay(phone, selectedCountry.code),
                                fontSize = 15.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        val deleteIconColor = com.example.dosezy.ui.theme.DosezySemanticColors.redText(
                            MaterialTheme.colorScheme.background.luminance() < 0.5f
                        )
                        // Guard: Give delete action an explicit >=48dp Surface(onClick) so near-miss taps never fall through to the dialer row (#6)
                        Surface(
                            onClick = { contactIndexToDelete = index },
                            shape = RoundedCornerShape(10.dp),
                            color = deleteIconColor.copy(alpha = 0.12f),
                            border = dosezyStrongBorder(color = deleteIconColor, width = 1.dp),
                            modifier = Modifier.size(48.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Default.Delete,
                                    contentDescription = stringResource(R.string.btn_delete_permanently),
                                    tint = deleteIconColor,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                    }
                }
            }
        }

        Spacer(modifier = Modifier.windowInsetsBottomHeight(WindowInsets.navigationBars))
        Spacer(modifier = Modifier.height(32.dp))
    }

    // Add Contact Dialog
    if (showAddContactDialog) {
        var contactName by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf("") }
        var contactPhone by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf("") }
        var isNameTouched by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
        var isPhoneTouched by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }

        androidx.compose.material3.AlertDialog(
            onDismissRequest = { showAddContactDialog = false },
            title = { Text(stringResource(R.string.personal_contacts_add_title), fontWeight = FontWeight.Bold) },
            containerColor = MaterialTheme.colorScheme.surface,
            tonalElevation = 0.dp,
            text = {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    OutlinedTextField(
                        value = contactName,
                        onValueChange = {
                            contactName = it
                            isNameTouched = true
                        },
                        isError = isNameTouched && contactName.isBlank(),
                        label = { Text(stringResource(R.string.personal_contacts_name_label)) },
                        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                        shape = RoundedCornerShape(12.dp),
                        singleLine = true,
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = if (isNameTouched && contactName.isBlank()) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                            unfocusedBorderColor = dosezyFieldUnfocusedBorderColor(isError = isNameTouched && contactName.isBlank()),
                            errorBorderColor = MaterialTheme.colorScheme.error
                        )
                    )
                    // Guard: Require at least one numeric digit so punctuation-only inputs like "+" are not saved as uncallable contacts
                    val hasDialableChar = contactPhone.normalizeArabicDigits().any { it in '0'..'9' }
                    OutlinedTextField(
                        value = contactPhone,
                        onValueChange = {
                            contactPhone = it
                            isPhoneTouched = true
                        },
                        isError = isPhoneTouched && !hasDialableChar,
                        label = { Text(stringResource(R.string.personal_contacts_phone_label)) },
                        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                        shape = RoundedCornerShape(12.dp),
                        singleLine = true,
                        keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                            keyboardType = androidx.compose.ui.text.input.KeyboardType.Phone
                        ),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = if (isPhoneTouched && !hasDialableChar) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                            unfocusedBorderColor = dosezyFieldUnfocusedBorderColor(isError = isPhoneTouched && !hasDialableChar),
                            errorBorderColor = MaterialTheme.colorScheme.error
                        )
                    )
                }
            },
            confirmButton = {
                val hasDialableChar = contactPhone.normalizeArabicDigits().any { it in '0'..'9' }
                // Guard: Squircle filled primary CTA matches app-wide confirmation dialog hierarchy (#BUG-EMERGENCY-DIALOG-CTA)
                androidx.compose.material3.Button(
                    onClick = {
                        if (contactName.isNotBlank() && hasDialableChar) {
                            // Guard: Normalize Arabic/Indic numerals when saving contact phone to maintain consistent ASCII digit representation
                            customContacts.add(Pair(contactName.trim(), contactPhone.normalizeArabicDigits().trim()))
                            saveContacts()
                            showAddContactDialog = false
                        }
                    },
                    enabled = contactName.isNotBlank() && hasDialableChar,
                    shape = RoundedCornerShape(12.dp),
                    colors = androidx.compose.material3.ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary
                    )
                ) { Text(stringResource(R.string.personal_contacts_save)) }
            },
            dismissButton = {
                com.example.dosezy.ui.components.DialogCancelButton(
                    text = stringResource(R.string.delete_contact_cancel),
                    onClick = { showAddContactDialog = false }
                )
            }
        )
    }

    // Delete Contact Confirmation Dialog
    contactIndexToDelete?.let { index ->
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { contactIndexToDelete = null },
            tonalElevation = 0.dp,
            containerColor = MaterialTheme.colorScheme.surface,
            title = {
                Text(
                    text = stringResource(R.string.delete_contact_title),
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )
            },
            text = {
                Text(
                    text = stringResource(R.string.delete_contact_desc),
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            },
            confirmButton = {
                androidx.compose.material3.Button(
                    onClick = {
                        if (index < customContacts.size) {
                            customContacts.removeAt(index)
                            saveContacts()
                        }
                        contactIndexToDelete = null
                    },
                    shape = RoundedCornerShape(12.dp),
                    colors = androidx.compose.material3.ButtonDefaults.buttonColors(
                        containerColor = Color(0xFFEF4444),
                        contentColor = Color.White
                    )
                ) {
                    Text(
                        text = stringResource(R.string.delete_contact_confirm),
                        fontWeight = FontWeight.Bold
                    )
                }
            },
            dismissButton = {
                com.example.dosezy.ui.components.DialogCancelButton(
                    text = stringResource(R.string.delete_contact_cancel),
                    onClick = { contactIndexToDelete = null }
                )
            }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EmergencyCard(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    iconColor: Color,
    title: String,
    description: String,
    onClick: () -> Unit
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp)
            .clickable { onClick() },
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 0.dp,
        shadowElevation = 2.dp,
        border = dosezyStrongBorder()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // Icon
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = iconColor,
                modifier = Modifier.size(48.dp)
            )

            Spacer(modifier = Modifier.width(16.dp))

            // Text Content
            Column(
                modifier = Modifier.weight(1f)
            ) {
                Text(
                    text = title,
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = description,
                    fontSize = 16.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            Spacer(modifier = Modifier.width(16.dp))

            // Chevron Icon
            Icon(
                imageVector = Icons.Outlined.ChevronRight,
                contentDescription = "Navigate",
                tint = Color(0xFF94A3B8),
                modifier = Modifier.mirrorInRtl()
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EmergencyServiceCard(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    iconColor: Color,
    title: String,
    phoneNumber: String,
    onClick: () -> Unit
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp)
            .clickable { onClick() },
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 0.dp,
        shadowElevation = 2.dp,
        border = dosezyStrongBorder()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // Service Icon
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = iconColor,
                modifier = Modifier.size(48.dp)
            )

            Spacer(modifier = Modifier.width(16.dp))

            // Text Content
            Column(
                modifier = Modifier.weight(1f)
            ) {
                Text(
                    text = title,
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = phoneNumber,
                    fontSize = 16.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            Spacer(modifier = Modifier.width(16.dp))

            // Call Button in Squircle Frame supporting both border modes (Rule 12)
            val callBorder = dosezyStrongBorder(color = iconColor, width = 1.dp)
            Box(
                modifier = Modifier
                    .size(42.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(iconColor.copy(alpha = 0.12f))
                    .then(if (callBorder != null) Modifier.border(callBorder, RoundedCornerShape(12.dp)) else Modifier),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Outlined.Call,
                    contentDescription = "Call",
                    tint = iconColor,
                    modifier = Modifier.size(20.dp)
                )
            }
        }
    }
}



// Guard: Normalize Arabic/Indic numerals before regex cleaning to prevent stripping digits from Arabic phone numbers
internal fun createDialIntent(phoneNumber: String): android.content.Intent {
    val cleaned = phoneNumber.normalizeArabicDigits().replace(Regex("[^0-9+*#]"), "")
    return android.content.Intent(android.content.Intent.ACTION_DIAL).apply {
        data = android.net.Uri.fromParts("tel", cleaned, null)
        addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
    }
}

/**
 * Formats saved contact phone numbers with readable spacings for Emergency Screen display
 * without mutating the underlying stored number or short emergency dispatch codes.
 */
internal fun formatEmergencyPhoneForDisplay(
    rawPhone: String,
    countryIso: String = ""
): String {
    val normalized = rawPhone.normalizeArabicDigits().trim()
    if (normalized.isEmpty()) return ""
    // Keep existing user-supplied spaces tidy rather than re-splitting manual groupings
    if (normalized.contains(' ')) return normalized.replace(Regex("\\s+"), " ")
    // Leave DTMF / USSD codes untouched
    if (normalized.contains('*') || normalized.contains('#')) return normalized

    val hasPlus = normalized.startsWith("+")
    val digits = normalized.filter { it in '0'..'9' }
    if (digits.length <= 5) return normalized

    val compact = if (hasPlus) "+$digits" else digits
    val effectiveIso = when (countryIso.uppercase(java.util.Locale.ROOT)) {
        "", "EU" -> java.util.Locale.getDefault().country
        else -> countryIso.uppercase(java.util.Locale.ROOT)
    }

    val platformFormatted = if (effectiveIso.length == 2) {
        runCatching {
            @Suppress("DEPRECATION")
            android.telephony.PhoneNumberUtils.formatNumber(compact, effectiveIso)
        }.getOrNull()
    } else {
        null
    }

    if (!platformFormatted.isNullOrBlank() && platformFormatted != compact) {
        return platformFormatted
            .replace(Regex("[()\\-]+"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
    }

    return formatDigitsWithSpacing(digits = digits, hasPlus = hasPlus)
}

private fun formatDigitsWithSpacing(digits: String, hasPlus: Boolean): String {
    if (hasPlus && digits.length >= 7) {
        val ccLen = when {
            digits.startsWith("1") || digits.startsWith("7") -> 1
            digits.length >= 12 && (
                digits.startsWith("880") ||
                    digits.startsWith("971") ||
                    digits.startsWith("966") ||
                    digits.startsWith("351")
                ) -> 3
            else -> 2
        }.coerceAtMost(digits.length - 4)
        val countryPart = "+${digits.substring(0, ccLen)}"
        val nationalPart = formatDomesticDigitsWithSpacing(digits.substring(ccLen))
        return "$countryPart $nationalPart"
    }
    return formatDomesticDigitsWithSpacing(digits)
}

private fun formatDomesticDigitsWithSpacing(digits: String): String {
    val len = digits.length
    if (len <= 4) return digits
    if (len == 10) {
        return "${digits.substring(0, 3)} ${digits.substring(3, 6)} ${digits.substring(6, 10)}"
    }
    if (len == 11) {
        return if (digits.startsWith("1")) {
            "${digits.substring(0, 1)} ${digits.substring(1, 4)} ${digits.substring(4, 7)} ${digits.substring(7, 11)}"
        } else {
            "${digits.substring(0, 4)} ${digits.substring(4, 7)} ${digits.substring(7, 11)}"
        }
    }
    val groups = mutableListOf<String>()
    var idx = 0
    while (idx < len) {
        val remaining = len - idx
        val chunk = when {
            remaining <= 4 -> remaining
            remaining == 5 -> 2
            else -> 3
        }
        groups.add(digits.substring(idx, idx + chunk))
        idx += chunk
    }
    return groups.joinToString(" ")
}

private fun openPhone(context: android.content.Context, phoneNumber: String) {
    // Guard: Reject phone strings without any dialable digit or DTMF char rather than launching an empty "tel:" dialer intent
    val cleaned = phoneNumber.normalizeArabicDigits().replace(Regex("[^0-9+*#]"), "")
    if (cleaned.isEmpty()) {
        android.widget.Toast.makeText(context, context.getString(R.string.err_cannot_make_call), android.widget.Toast.LENGTH_SHORT).show()
        return
    }
    try {
        val intent = createDialIntent(phoneNumber)
        context.startActivity(intent)
    } catch (e: Exception) {
        android.widget.Toast.makeText(context, context.getString(R.string.err_cannot_make_call), android.widget.Toast.LENGTH_SHORT).show()
    }
}