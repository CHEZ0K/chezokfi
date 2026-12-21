package com.quackify.compose.sheets

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import com.quackify.compose.components.animatedNavigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.quackify.backend.api.ProfileEditing
import com.quackify.compose.R
import com.quackify.compose.components.EncoreArtworkImage
import com.quackify.compose.theme.EncoreColors
import com.quackify.compose.theme.EncoreTheme
import com.quackify.compose.theme.encoreCardSurface
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.quackify.backend.core.util.runSuspendCatching

/**
 * The edit sheet on your own profile: the display name, the photo, and the
 * privacy switches that decide what other people see on it.
 *
 * The photo follows the same two-step flow the official editor uses: picking
 * a picture uploads it right away and holds the token; Save is what commits
 * it. Picking nothing and saving only touches whatever else changed.
 *
 * [onSaved] fires once everything the user asked for has either landed or
 * been refused, carrying whether anything needs a profile reload.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProfileEditSheet(
    currentName: String,
    currentAvatarUrl: String,
    hasAvatar: Boolean,
    onDismiss: () -> Unit,
    onSaved: (changed: Boolean) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    var name by remember { mutableStateOf(currentName) }
    var nameError by remember { mutableStateOf(false) }
    var avatarUri by remember { mutableStateOf("") }
    var uploadToken by remember { mutableStateOf<String?>(null) }
    var removePhoto by remember { mutableStateOf(false) }
    var photoError by remember { mutableStateOf<String?>(null) }
    var privacy by remember { mutableStateOf<ProfileEditing.PrivacySettings?>(null) }
    var privacyLoaded by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var saveError by remember { mutableStateOf(false) }

    // The switches ride along in the sheet: they live on the profile just
    // as much as the name does, and reading them here means the profile
    // page never has to carry privacy state of its own.
    LaunchedEffect(Unit) {
        privacy = withContext(Dispatchers.IO) { ProfileEditing.privacySettings(context) }
        privacyLoaded = true
    }

    val pickImage = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        photoError = null
        removePhoto = false
        scope.launch {
            val picked = withContext(Dispatchers.IO) {
                runSuspendCatching {
                    val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                    when {
                        bytes == null -> null to context.getString(R.string.profile_photo_read_failed)
                        bytes.size > ProfileEditing.MAX_IMAGE_BYTES ->
                            null to context.getString(R.string.profile_photo_too_big)
                        else -> {
                            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
                            when {
                                bounds.outWidth <= 0 || bounds.outHeight <= 0 ->
                                    null to context.getString(R.string.profile_photo_not_image)
                                bounds.outWidth < ProfileEditing.MIN_IMAGE_DIMENSION ||
                                    bounds.outHeight < ProfileEditing.MIN_IMAGE_DIMENSION ->
                                    null to context.getString(
                                        R.string.profile_photo_too_small,
                                        ProfileEditing.MIN_IMAGE_DIMENSION,
                                    )
                                bounds.outWidth > ProfileEditing.MAX_IMAGE_DIMENSION ||
                                    bounds.outHeight > ProfileEditing.MAX_IMAGE_DIMENSION ->
                                    null to context.getString(
                                        R.string.profile_photo_too_large,
                                        ProfileEditing.MAX_IMAGE_DIMENSION,
                                    )
                                else -> bytes to null
                            }
                        }
                    }
                }.getOrElse { null to context.getString(R.string.profile_photo_read_failed) }
            }
            val (bytes, error) = picked
            if (bytes == null) {
                photoError = error
                return@launch
            }
            // The upload happens on pick, not on save: the bytes go up now
            // and the token waits for Save to commit them.
            val token = withContext(Dispatchers.IO) {
                ProfileEditing.uploadProfileImage(context, bytes, "image/jpeg")
            }
            if (token == null) {
                photoError = context.getString(R.string.profile_photo_upload_failed)
            } else {
                uploadToken = token
                avatarUri = uri.toString()
            }
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = EncoreColors.Card,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .animatedNavigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 8.dp)
        ) {
            Text(
                text = stringResource(R.string.profile_edit_title),
                style = EncoreTheme.typography.titleLarge.copy(
                    fontWeight = FontWeight.Bold,
                    fontSize = 20.sp
                ),
                modifier = Modifier.padding(bottom = 16.dp)
            )

            // ---- Photo ---------------------------------------------------
            Box(
                modifier = Modifier
                    .size(96.dp)
                    .clip(CircleShape)
                    .encoreCardSurface(CircleShape, elevated = true)
                    .clickable {
                        pickImage.launch(
                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                        )
                    },
                contentAlignment = Alignment.Center
            ) {
                when {
                    avatarUri.isNotBlank() -> AsyncImage(
                        model = avatarUri,
                        contentDescription = null,
                        modifier = Modifier.fillMaxWidth().aspectRatio(1f)
                    )
                    !removePhoto && currentAvatarUrl.isNotBlank() -> EncoreArtworkImage(
                        imageUrl = currentAvatarUrl,
                        contentDescription = null,
                        shape = CircleShape,
                        modifier = Modifier.fillMaxWidth().aspectRatio(1f)
                    )
                    else -> Text(
                        text = name.trim().firstOrNull()?.uppercaseChar()?.toString() ?: "Q",
                        style = EncoreTheme.typography.headlineMedium.copy(
                            fontWeight = FontWeight.Bold,
                            color = Color.White
                        )
                    )
                }
            }
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = stringResource(
                    R.string.profile_photo_hint,
                    ProfileEditing.MIN_IMAGE_DIMENSION,
                    ProfileEditing.MAX_IMAGE_BYTES / (1024 * 1024),
                ),
                style = EncoreTheme.typography.bodySmall.copy(color = EncoreColors.TextSecondary),
            )
            if (photoError != null) {
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = photoError.orEmpty(),
                    style = EncoreTheme.typography.bodySmall.copy(color = EncoreColors.Error),
                )
            }
            if (hasAvatar && avatarUri.isBlank()) {
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = stringResource(R.string.profile_photo_remove),
                    style = EncoreTheme.typography.bodySmallBold.copy(color = EncoreColors.Error),
                    modifier = Modifier
                        .clip(androidx.compose.foundation.shape.RoundedCornerShape(8.dp))
                        .clickable {
                            removePhoto = !removePhoto
                            uploadToken = null
                        }
                        .padding(horizontal = 8.dp, vertical = 6.dp)
                )
                if (removePhoto) {
                    Text(
                        text = stringResource(R.string.profile_photo_remove_marked),
                        style = EncoreTheme.typography.marginal.copy(color = EncoreColors.TextSecondary),
                    )
                }
            }

            // ---- Name ----------------------------------------------------
            Spacer(modifier = Modifier.height(20.dp))
            Text(
                text = stringResource(R.string.profile_name_label),
                style = EncoreTheme.typography.marginal.copy(
                    color = EncoreColors.TextSecondary,
                    fontSize = 12.sp
                ),
                modifier = Modifier.padding(bottom = 6.dp)
            )
            BasicTextField(
                value = name,
                onValueChange = {
                    name = it
                    nameError = false
                },
                singleLine = true,
                textStyle = TextStyle(
                    color = EncoreColors.TextPrimary,
                    fontSize = 16.sp,
                ),
                decorationBox = { inner ->
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(androidx.compose.foundation.shape.RoundedCornerShape(10.dp))
                            .background(EncoreColors.Background)
                            .border(1.dp, Color.White.copy(alpha = 0.2f), androidx.compose.foundation.shape.RoundedCornerShape(10.dp))
                            .padding(horizontal = 14.dp, vertical = 12.dp)
                    ) {
                        if (name.isBlank()) {
                            Text(
                                text = stringResource(R.string.profile_name_placeholder),
                                style = EncoreTheme.typography.bodyMedium.copy(
                                    color = EncoreColors.TextDisabled
                                )
                            )
                        }
                        inner()
                    }
                }
            )
            if (nameError) {
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = stringResource(R.string.profile_name_missing),
                    style = EncoreTheme.typography.bodySmall.copy(color = EncoreColors.Error),
                )
            }

            // ---- Privacy -------------------------------------------------
            Spacer(modifier = Modifier.height(20.dp))
            Text(
                text = stringResource(R.string.profile_privacy_title),
                style = EncoreTheme.typography.marginal.copy(
                    color = EncoreColors.TextSecondary,
                    fontSize = 12.sp
                ),
                modifier = Modifier.padding(bottom = 4.dp)
            )
            if (!privacyLoaded) {
                Text(
                    text = stringResource(R.string.profile_privacy_loading),
                    style = EncoreTheme.typography.bodySmall.copy(color = EncoreColors.TextSecondary),
                    modifier = Modifier.padding(vertical = 8.dp)
                )
            } else {
                val settings = privacy
                PrivacySwitchRow(
                    title = stringResource(R.string.profile_privacy_follows),
                    subtitle = stringResource(R.string.profile_privacy_follows_desc),
                    checked = settings?.showFollows != false,
                    enabled = settings != null,
                ) { on ->
                    privacy = (settings ?: ProfileEditing.PrivacySettings()).copy(showFollows = on)
                }
                PrivacySwitchRow(
                    title = stringResource(R.string.profile_privacy_playlists),
                    subtitle = stringResource(R.string.profile_privacy_playlists_desc),
                    checked = settings?.showPublishedPlaylists != false,
                    enabled = settings != null,
                ) { on ->
                    privacy = (settings ?: ProfileEditing.PrivacySettings())
                        .copy(showPublishedPlaylists = on)
                }
                PrivacySwitchRow(
                    title = stringResource(R.string.profile_privacy_allow_follows),
                    subtitle = stringResource(R.string.profile_privacy_allow_follows_desc),
                    checked = settings?.allowFollows != false,
                    enabled = settings != null,
                ) { on ->
                    privacy = (settings ?: ProfileEditing.PrivacySettings()).copy(allowFollows = on)
                }
            }

            // ---- Save ----------------------------------------------------
            Spacer(modifier = Modifier.height(24.dp))
            if (saveError) {
                Text(
                    text = stringResource(R.string.profile_edit_save_failed),
                    style = EncoreTheme.typography.bodySmall.copy(color = EncoreColors.Error),
                    modifier = Modifier.padding(bottom = 8.dp)
                )
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clip(androidx.compose.foundation.shape.RoundedCornerShape(24.dp))
                        .background(EncoreColors.Background)
                        .clickable(onClick = onDismiss)
                        .padding(vertical = 12.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = stringResource(R.string.cancel),
                        style = EncoreTheme.typography.bodyMediumBold.copy(
                            color = EncoreColors.TextPrimary
                        )
                    )
                }
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clip(androidx.compose.foundation.shape.RoundedCornerShape(24.dp))
                        .background(if (saving) EncoreColors.GreenDark else EncoreColors.Green)
                        .clickable(enabled = !saving) {
                            val trimmed = name.trim()
                            if (trimmed.isBlank()) {
                                nameError = true
                                return@clickable
                            }
                            saving = true
                            saveError = false
                            scope.launch {
                                var changed = false
                                var failed = false
                                if (trimmed != currentName) {
                                    val ok = withContext(Dispatchers.IO) {
                                        ProfileEditing.setDisplayName(context, trimmed)
                                    }
                                    if (ok) changed = true else failed = true
                                }
                                val token = uploadToken
                                if (token != null) {
                                    val ok = withContext(Dispatchers.IO) {
                                        ProfileEditing.setProfileImage(context, token)
                                    }
                                    if (ok) changed = true else failed = true
                                } else if (removePhoto) {
                                    val ok = withContext(Dispatchers.IO) {
                                        ProfileEditing.clearProfileImage(context)
                                    }
                                    if (ok) changed = true else failed = true
                                }
                                val settings = privacy
                                if (settings != null && privacyLoaded) {
                                    val ok = withContext(Dispatchers.IO) {
                                        ProfileEditing.setPrivacySettings(
                                            context,
                                            allowFollows = settings.allowFollows,
                                            showFollows = settings.showFollows,
                                            showPublishedPlaylists = settings.showPublishedPlaylists,
                                        )
                                    }
                                    if (ok) changed = true else failed = true
                                }
                                saving = false
                                if (failed) {
                                    saveError = true
                                } else {
                                    onSaved(changed)
                                }
                            }
                        }
                        .padding(vertical = 12.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = if (saving) stringResource(R.string.profile_edit_saving)
                        else stringResource(R.string.save),
                        style = EncoreTheme.typography.bodyMediumBold.copy(
                            color = Color.Black
                        )
                    )
                }
            }
        }
    }
}

@Composable
private fun PrivacySwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    enabled: Boolean,
    onChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = EncoreTheme.typography.bodyMedium.copy(
                    fontWeight = FontWeight.Medium,
                    color = if (enabled) EncoreColors.TextPrimary else EncoreColors.TextSecondary
                )
            )
            Text(
                text = subtitle,
                style = EncoreTheme.typography.bodySmall.copy(color = EncoreColors.TextSecondary)
            )
        }
        Switch(
            checked = checked,
            onCheckedChange = onChange,
            enabled = enabled,
            colors = SwitchDefaults.colors(
                checkedThumbColor = Color.White,
                checkedTrackColor = EncoreColors.Green,
                uncheckedThumbColor = EncoreColors.TextSecondary,
                uncheckedTrackColor = EncoreColors.Background
            )
        )
    }
}
