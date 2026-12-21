package com.quackify.compose.player

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import com.quackify.compose.components.animatedNavigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import com.quackify.compose.components.animatedStatusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.quackify.backend.core.auth.EncoreAuth
import com.quackify.compose.R
import com.quackify.compose.components.EncoreIconButton
import com.quackify.compose.theme.EncoreColors
import com.quackify.compose.theme.EncoreTheme
import androidx.core.content.FileProvider
import androidx.core.graphics.createBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.DateFormat
import java.util.Date
import java.util.Locale
import androidx.compose.ui.res.stringResource
import com.quackify.backend.core.util.runSuspendCatching

private const val SHARE_NOTE_LIMIT = 140

private fun Color.luminance(): Float = 0.299f * red + 0.587f * green + 0.114f * blue

private fun shade(color: Color, factor: Float): Color = Color(
    red = color.red * factor,
    green = color.green * factor,
    blue = color.blue * factor,
    alpha = 1f,
)

/**
 * - `lyrics_share_button_action_label`
 * - `enhanced_share_card_text_alignment_state_center` / left / right
 * - Story card preview with multi-line selection (up to 5 lines)
 * - Color swatch background palette selection
 * - Profile, date-and-time and note stamps over light or dark backgrounds
 */
@Composable
fun LyricsShareDialog(
    title: String,
    artist: String,
    lyrics: List<TimeSyncedLyric>,
    initialDominantColor: Color,
    onDismiss: () -> Unit,
    onShareConfirm: (List<String>, Color, TextAlign) -> Unit,
    modifier: Modifier = Modifier
) {
    val selectedIndices = remember(lyrics) {
        mutableStateListOf<Int>().apply {
            if (lyrics.isNotEmpty()) add(0)
            if (lyrics.size > 1) add(1)
        }
    }

    val palette = remember {
        listOf(
            initialDominantColor,
            Color(0xFF1DB954),
            Color(0xFFE91429),
            Color(0xFF8D67AB), // Purple
            Color(0xFF2E77D0), // Blue
            Color(0xFFE1306C), // Magenta
            Color(0xFFF59B23), // Amber
            Color(0xFF282828), // Dark Graphite
            Color(0xFFFFFFFF),  // White
            Color(0xFFF3E7D3), // Cream
            Color(0xFFBBD7F2), // Sky
            Color(0xFFF4D9EC), // Blush
            Color(0xFF12406B), // Night Blue
            Color(0xFF0F5F5A)  // Deep Teal
        )
    }

    var selectedColor by remember { mutableStateOf(palette.first()) }
    var textAlignIndex by remember { mutableIntStateOf(0) } // 0: Left, 1: Center, 2: Right
    var styleIndex by remember { mutableIntStateOf(0) }

    val textAlign = when (textAlignIndex) {
        0 -> TextAlign.Start
        1 -> TextAlign.Center
        else -> TextAlign.End
    }

    val context = LocalContext.current
    val account = remember { EncoreAuth.account(context) }
    var showProfile by remember { mutableStateOf(account != null) }
    var showDateTime by remember { mutableStateOf(true) }
    var note by remember { mutableStateOf("") }
    var noteOpen by remember { mutableStateOf(false) }
    val stamp = remember {
        val locale = context.resources.configuration.locales[0] ?: Locale.getDefault()
        val date = DateFormat.getDateInstance(DateFormat.MEDIUM, locale).format(Date())
        val time = DateFormat.getTimeInstance(DateFormat.SHORT, locale).format(Date())
        "$date · $time"
    }
    val ink = if (selectedColor.luminance() > 0.55f) Color(0xFF161616) else Color.White

    val configuration = LocalConfiguration.current
    val isLandscape = configuration.screenWidthDp > configuration.screenHeightDp

    val cardLayer = rememberGraphicsLayer()
    val shareScope = rememberCoroutineScope()

    BackHandler(onBack = onDismiss)

    if (noteOpen) {
        ShareNoteDialog(
            initialNote = note,
            // Saving is the popup's own last act: the note is taken and
            // the editor closes itself, back to the card it now stamps.
            onSave = {
                note = it
                noteOpen = false
            },
            onDismiss = { noteOpen = false }
        )
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(EncoreColors.Background)
            .animatedStatusBarsPadding()
            .animatedNavigationBarsPadding()
            .padding(16.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            EncoreIconButton(
                iconRes = R.drawable.encore_icon_x_24,
                contentDescription = stringResource(R.string.close),
                onClick = onDismiss,
                tint = Color.White
            )

            Text(
                text = stringResource(R.string.share_lyrics),
                style = EncoreTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold)
            )

            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(999.dp))
                    .background(EncoreColors.Green)
                    .clickable {
                        val selectedLines = selectedIndices.sorted().map { lyrics[it].text }
                        shareScope.launch {
                            val card = runSuspendCatching {
                                cardLayer.toImageBitmap().asAndroidBitmap()
                            }.getOrNull()
                            shareLyricCard(context, card, selectedLines, title, artist, note)
                            onShareConfirm(selectedLines, selectedColor, textAlign)
                        }
                    }
                    .padding(horizontal = 16.dp, vertical = 8.dp)
            ) {
                Text(
                    text = stringResource(R.string.share),
                    style = EncoreTheme.typography.bodySmallBold.copy(
                        color = EncoreColors.PureBlack,
                        fontWeight = FontWeight.Bold
                    )
                )
            }
        }

        Spacer(modifier = Modifier.height(16.dp))

        if (isLandscape) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
            ) {
                ShareCardPreview(
                    title = title,
                    artist = artist,
                    lyrics = lyrics,
                    selectedIndices = selectedIndices,
                    selectedColor = selectedColor,
                    ink = ink,
                    textAlign = textAlign,
                    textAlignIndex = textAlignIndex,
                    stamp = stamp,
                    showDateTime = showDateTime,
                    showProfile = showProfile,
                    profileName = account?.name.orEmpty(),
                    profileAvatarUrl = account?.imageUrl.orEmpty(),
                    note = note,
                    styleIndex = styleIndex,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .drawWithContent {
                            cardLayer.record(IntSize(size.width.toInt(), size.height.toInt())) {
                                this@drawWithContent.drawContent()
                            }
                            drawContent()
                        }
                )

                Spacer(modifier = Modifier.width(16.dp))

                Column(
                    modifier = Modifier
                        .width(300.dp)
                        .fillMaxHeight()
                ) {
                    ShareFormatControls(
                        textAlignIndex = textAlignIndex,
                        onCycleAlignment = { textAlignIndex = (textAlignIndex + 1) % 3 },
                        palette = palette,
                        selectedColor = selectedColor,
                        onSelectColor = { selectedColor = it },
                        selectedCount = selectedIndices.size,
                        showProfile = showProfile,
                        profileAvailable = account != null,
                        onToggleProfile = { showProfile = !showProfile },
                        showDateTime = showDateTime,
                        onToggleDateTime = { showDateTime = !showDateTime },
                        noteActive = note.isNotBlank(),
                        onEditNote = { noteOpen = true },
                        styleIndex = styleIndex,
                        onSelectStyle = { styleIndex = it }
                    )

                    Spacer(modifier = Modifier.height(12.dp))

                    ShareLineSelector(
                        lyrics = lyrics,
                        selectedIndices = selectedIndices,
                        selectedColor = selectedColor,
                        onToggleLine = { idx ->
                            if (selectedIndices.contains(idx)) {
                                selectedIndices.remove(idx)
                            } else if (selectedIndices.size < 5) {
                                selectedIndices.add(idx)
                            }
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f)
                    )
                }
            }
        } else {
            ShareCardPreview(
                title = title,
                artist = artist,
                lyrics = lyrics,
                selectedIndices = selectedIndices,
                selectedColor = selectedColor,
                ink = ink,
                textAlign = textAlign,
                textAlignIndex = textAlignIndex,
                stamp = stamp,
                showDateTime = showDateTime,
                showProfile = showProfile,
                profileName = account?.name.orEmpty(),
                profileAvatarUrl = account?.imageUrl.orEmpty(),
                note = note,
                styleIndex = styleIndex,
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .drawWithContent {
                        cardLayer.record(IntSize(size.width.toInt(), size.height.toInt())) {
                            this@drawWithContent.drawContent()
                        }
                        drawContent()
                    }
            )

            Spacer(modifier = Modifier.height(16.dp))

            ShareFormatControls(
                textAlignIndex = textAlignIndex,
                onCycleAlignment = { textAlignIndex = (textAlignIndex + 1) % 3 },
                palette = palette,
                selectedColor = selectedColor,
                onSelectColor = { selectedColor = it },
                selectedCount = selectedIndices.size,
                showProfile = showProfile,
                profileAvailable = account != null,
                onToggleProfile = { showProfile = !showProfile },
                showDateTime = showDateTime,
                onToggleDateTime = { showDateTime = !showDateTime },
                noteActive = note.isNotBlank(),
                onEditNote = { noteOpen = true },
                styleIndex = styleIndex,
                onSelectStyle = { styleIndex = it }
            )

            Spacer(modifier = Modifier.height(12.dp))

            ShareLineSelector(
                lyrics = lyrics,
                selectedIndices = selectedIndices,
                selectedColor = selectedColor,
                onToggleLine = { idx ->
                    if (selectedIndices.contains(idx)) {
                        selectedIndices.remove(idx)
                    } else if (selectedIndices.size < 5) {
                        selectedIndices.add(idx)
                    }
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(160.dp)
            )
        }
    }
}

@Composable
private fun ShareCardPreview(
    title: String,
    artist: String,
    lyrics: List<TimeSyncedLyric>,
    selectedIndices: List<Int>,
    selectedColor: Color,
    ink: Color,
    textAlign: TextAlign,
    textAlignIndex: Int,
    stamp: String,
    showDateTime: Boolean,
    showProfile: Boolean,
    profileName: String,
    profileAvatarUrl: String,
    note: String,
    styleIndex: Int,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val appIcon = remember {
        runSuspendCatching {
            val drawable = context.packageManager.getApplicationIcon(context.packageName)
            val iconWidth = drawable.intrinsicWidth.coerceAtLeast(1)
            val iconHeight = drawable.intrinsicHeight.coerceAtLeast(1)
            val bitmap = createBitmap(iconWidth, iconHeight)
            val canvas = Canvas(bitmap)
            drawable.setBounds(0, 0, iconWidth, iconHeight)
            drawable.draw(canvas)
            bitmap
        }.getOrNull()
    }
    val cardInk = if (styleIndex == 1) Color.White else ink
    val cardShape = RoundedCornerShape(16.dp)
    val cardBackground = when (styleIndex) {
        1 -> Modifier.background(
            Brush.radialGradient(
                colors = listOf(selectedColor.copy(alpha = 0.5f), Color(0xFF0A0A0C))
            )
        )
        2 -> Modifier.background(selectedColor)
        3 -> Modifier.background(selectedColor)
        else -> Modifier.background(
            Brush.verticalGradient(
                colors = listOf(
                    selectedColor,
                    shade(selectedColor, 0.88f),
                    shade(selectedColor, 0.68f)
                )
            )
        )
    }
    val cardFrame = if (styleIndex == 3) {
        Modifier
            .padding(12.dp)
            .border(2.dp, cardInk, cardShape)
            .padding(20.dp)
    } else {
        Modifier.padding(24.dp)
    }
    Box(
        modifier = modifier
            .clip(cardShape)
            .shadow(elevation = if (styleIndex == 2) 0.dp else 16.dp, shape = cardShape)
            .then(cardBackground)
            .then(cardFrame),
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState()),
            horizontalAlignment = when (textAlignIndex) {
                0 -> Alignment.Start
                1 -> Alignment.CenterHorizontally
                else -> Alignment.End
            }
        ) {
            if (showDateTime) {
                Text(
                    text = if (styleIndex == 1) stamp.uppercase() else stamp,
                    style = when (styleIndex) {
                        1 -> EncoreTheme.typography.marginal.copy(
                            color = cardInk.copy(alpha = 0.6f),
                            letterSpacing = 3.sp
                        )
                        2 -> EncoreTheme.typography.marginal.copy(
                            color = cardInk.copy(alpha = 0.55f),
                            fontSize = 10.sp
                        )
                        else -> EncoreTheme.typography.marginal.copy(color = cardInk.copy(alpha = 0.62f))
                    },
                    textAlign = textAlign,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 20.dp)
                )
            }
            if (styleIndex == 3) {
                Text(
                    text = title.uppercase(),
                    style = EncoreTheme.typography.titleLarge.copy(
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 22.sp,
                        lineHeight = 28.sp,
                        letterSpacing = 1.sp,
                        color = cardInk
                    ),
                    textAlign = textAlign,
                    modifier = Modifier.fillMaxWidth()
                )
                Text(
                    text = artist,
                    style = EncoreTheme.typography.bodyMedium.copy(
                        color = cardInk.copy(alpha = 0.7f),
                        fontSize = 14.sp
                    ),
                    textAlign = textAlign,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 4.dp)
                )
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 18.dp)
                        .height(2.dp)
                        .background(cardInk)
                )
            }
            if (selectedIndices.isEmpty()) {
                Text(
                    text = stringResource(R.string.tap_up_to_5_lines_to_share),
                    style = EncoreTheme.typography.bodyMedium.copy(color = cardInk.copy(alpha = 0.6f)),
                    textAlign = textAlign
                )
            } else {
                selectedIndices.sorted().forEach { idx ->
                    Text(
                        text = lyrics[idx].text,
                        style = when (styleIndex) {
                            1 -> EncoreTheme.typography.titleLarge.copy(
                                fontWeight = FontWeight.ExtraBold,
                                fontSize = 23.sp,
                                lineHeight = 33.sp,
                                color = cardInk
                            )
                            2 -> EncoreTheme.typography.titleLarge.copy(
                                fontWeight = FontWeight.Medium,
                                fontSize = 17.sp,
                                lineHeight = 27.sp,
                                color = cardInk
                            )
                            3 -> EncoreTheme.typography.titleLarge.copy(
                                fontWeight = FontWeight.ExtraBold,
                                fontSize = 22.sp,
                                lineHeight = 31.sp,
                                color = cardInk
                            )
                            else -> EncoreTheme.typography.titleLarge.copy(
                                fontWeight = FontWeight.ExtraBold,
                                fontSize = 20.sp,
                                lineHeight = 28.sp,
                                color = cardInk
                            )
                        },
                        textAlign = textAlign,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = if (styleIndex == 1) 6.dp else 4.dp)
                    )
                }
                if (note.isNotBlank()) {
                    Text(
                        text = "\u201C${note}\u201D",
                        style = EncoreTheme.typography.bodyMedium.copy(
                            fontStyle = FontStyle.Italic,
                            fontSize = 15.sp,
                            lineHeight = 21.sp,
                            color = cardInk.copy(alpha = 0.78f)
                        ),
                        textAlign = textAlign,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 14.dp)
                    )
                }
            }

            Spacer(modifier = Modifier.height(28.dp))

            if (styleIndex == 1 || styleIndex == 2) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(if (styleIndex == 2) 0.32f else 1f)
                        .height(1.dp)
                        .background(cardInk.copy(alpha = if (styleIndex == 2) 0.4f else 0.22f))
                )
                Spacer(modifier = Modifier.height(16.dp))
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    if (showProfile && profileName.isNotBlank()) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(bottom = 10.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(28.dp)
                                    .clip(CircleShape)
                                    .background(cardInk.copy(alpha = 0.14f)),
                                contentAlignment = Alignment.Center
                            ) {
                                if (profileAvatarUrl.isNotBlank()) {
                                    AsyncImage(
                                        model = ImageRequest.Builder(LocalContext.current)
                                            .data(profileAvatarUrl)
                                            .crossfade(true)
                                            .build(),
                                        contentDescription = null,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.fillMaxSize()
                                    )
                                } else {
                                    Text(
                                        text = profileName.trim().firstOrNull()?.uppercase() ?: "?",
                                        style = EncoreTheme.typography.bodySmallBold.copy(
                                            color = cardInk,
                                            fontSize = 13.sp
                                        )
                                    )
                                }
                            }
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = profileName,
                                style = EncoreTheme.typography.bodySmallBold.copy(
                                    color = cardInk,
                                    fontWeight = FontWeight.Bold
                                ),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    if (styleIndex != 3) {
                        Text(
                            text = if (styleIndex == 1) title.uppercase() else title,
                            style = EncoreTheme.typography.bodySmallBold.copy(
                                fontWeight = FontWeight.Bold,
                                letterSpacing = if (styleIndex == 1) 2.sp else 0.sp,
                                color = cardInk
                            ),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Text(
                        text = artist,
                        style = EncoreTheme.typography.marginal.copy(
                            color = cardInk.copy(alpha = 0.7f)
                        ),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (appIcon != null) {
                        Box(
                            modifier = Modifier
                                .size(20.dp)
                                .clip(CircleShape)
                        ) {
                            Image(
                                bitmap = appIcon.asImageBitmap(),
                                contentDescription = null,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize()
                            )
                        }
                    } else {
                        Box(
                            modifier = Modifier
                                .size(20.dp)
                                .clip(CircleShape)
                                .background(EncoreColors.PureBlack),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "♫",
                                fontSize = 11.sp,
                                color = EncoreColors.Green,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = if (styleIndex == 1 || styleIndex == 3) {
                            stringResource(R.string.quackify).uppercase()
                        } else {
                            stringResource(R.string.quackify)
                        },
                        style = EncoreTheme.typography.bodySmallBold.copy(
                            fontWeight = FontWeight.Bold,
                            letterSpacing = if (styleIndex == 1 || styleIndex == 3) 2.sp else 0.5.sp,
                            color = cardInk
                        )
                    )
                }
            }
        }
    }
}

@Composable
private fun ShareFormatControls(
    textAlignIndex: Int,
    onCycleAlignment: () -> Unit,
    palette: List<Color>,
    selectedColor: Color,
    onSelectColor: (Color) -> Unit,
    selectedCount: Int,
    showProfile: Boolean,
    profileAvailable: Boolean,
    onToggleProfile: () -> Unit,
    showDateTime: Boolean,
    onToggleDateTime: () -> Unit,
    noteActive: Boolean,
    onEditNote: () -> Unit,
    styleIndex: Int,
    onSelectStyle: (Int) -> Unit
) {
    Column {
        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            listOf(
                R.string.share_card_style_classic,
                R.string.share_card_style_cinematic,
                R.string.share_card_style_minimalist,
                R.string.share_card_style_poster,
            ).forEachIndexed { index, labelRes ->
                ShareOptionChip(
                    label = stringResource(labelRes),
                    active = styleIndex == index,
                    onClick = { onSelectStyle(index) }
                )
            }
        }

        Spacer(modifier = Modifier.height(6.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .background(Color(0xFF282828))
                    .clickable(onClick = onCycleAlignment)
                    .padding(horizontal = 12.dp, vertical = 8.dp)
            ) {
                Text(
                    text = when (textAlignIndex) {
                        0 -> stringResource(R.string.align_left)
                        1 -> stringResource(R.string.align_center)
                        else -> stringResource(R.string.align_right)
                    },
                    style = EncoreTheme.typography.marginal.copy(
                        fontWeight = FontWeight.SemiBold,
                        color = Color.White
                    )
                )
            }

            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                palette.forEach { color ->
                    val isSelected = color == selectedColor
                    Box(
                        modifier = Modifier
                            .size(28.dp)
                            .clip(CircleShape)
                            .background(color)
                            .border(
                                width = if (isSelected) 2.dp else 0.dp,
                                color = Color.White,
                                shape = CircleShape
                            )
                            .clickable { onSelectColor(color) }
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(6.dp))

        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            ShareOptionChip(
                label = stringResource(R.string.share_card_profile),
                active = showProfile,
                enabled = profileAvailable,
                onClick = onToggleProfile
            )
            ShareOptionChip(
                label = stringResource(R.string.share_card_datetime),
                active = showDateTime,
                onClick = onToggleDateTime
            )
            ShareOptionChip(
                label = stringResource(R.string.share_card_note),
                active = noteActive,
                onClick = onEditNote
            )
        }

        Spacer(modifier = Modifier.height(6.dp))

        Text(
            text = stringResource(R.string.select_lines_limit, selectedCount),
            style = EncoreTheme.typography.marginal.copy(
                fontWeight = FontWeight.Medium,
                color = EncoreColors.TextSecondary
            )
        )
    }
}

@Composable
private fun ShareOptionChip(
    label: String,
    active: Boolean,
    onClick: () -> Unit,
    enabled: Boolean = true
) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(999.dp))
            .background(
                when {
                    active -> EncoreColors.Green
                    else -> Color(0xFF282828)
                }
            )
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            style = EncoreTheme.typography.marginal.copy(
                fontWeight = FontWeight.SemiBold,
                color = if (active) Color.Black else Color.White.copy(
                    alpha = if (enabled) 1f else 0.4f
                )
            )
        )
    }
}

@Composable
private fun ShareNoteDialog(
    initialNote: String,
    onSave: (String) -> Unit,
    onDismiss: () -> Unit
) {
    var draft by remember(initialNote) { mutableStateOf(initialNote) }
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false
        )
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color(0xB0000000))
                .imePadding(),
            contentAlignment = Alignment.Center
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 40.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(Color(0xFF242424))
                    .padding(24.dp)
            ) {
                Text(
                    text = stringResource(R.string.share_note_title),
                    style = EncoreTheme.typography.bodyMediumBold.copy(fontSize = 16.sp)
                )
                Spacer(modifier = Modifier.height(12.dp))
                BasicTextField(
                    value = draft,
                    onValueChange = { if (it.length <= SHARE_NOTE_LIMIT) draft = it },
                    textStyle = TextStyle(
                        color = Color.White,
                        fontSize = 15.sp,
                        lineHeight = 21.sp
                    ),
                    cursorBrush = SolidColor(EncoreColors.Green),
                    decorationBox = { inner ->
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .background(Color(0xFF1A1A1A))
                                .padding(horizontal = 12.dp, vertical = 12.dp)
                        ) {
                            if (draft.isEmpty()) {
                                Text(
                                    text = stringResource(R.string.share_note_hint),
                                    style = EncoreTheme.typography.marginal.copy(
                                        color = Color.White.copy(alpha = 0.4f)
                                    )
                                )
                            }
                            inner()
                        }
                    }
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "${draft.length}/$SHARE_NOTE_LIMIT",
                    style = EncoreTheme.typography.marginal.copy(color = Color.White.copy(alpha = 0.4f)),
                    modifier = Modifier.align(Alignment.End)
                )
                Spacer(modifier = Modifier.height(16.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .background(Color(0xFF3A3A3A))
                            .clickable(onClick = onDismiss)
                            .padding(horizontal = 20.dp, vertical = 10.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.cancel),
                            style = EncoreTheme.typography.bodySmallBold.copy(
                                color = Color.White,
                                fontWeight = FontWeight.Bold
                            )
                        )
                    }
                    Spacer(modifier = Modifier.width(10.dp))
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .background(EncoreColors.Green)
                            .clickable(onClick = { onSave(draft.trim()) })
                            .padding(horizontal = 20.dp, vertical = 10.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.save),
                            style = EncoreTheme.typography.bodySmallBold.copy(
                                color = Color.Black,
                                fontWeight = FontWeight.Bold
                            )
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ShareLineSelector(
    lyrics: List<TimeSyncedLyric>,
    selectedIndices: List<Int>,
    selectedColor: Color,
    onToggleLine: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    LazyColumn(
        modifier = modifier
            .clip(RoundedCornerShape(8.dp))
            .background(Color(0xFF1E1E1E))
            .padding(8.dp)
    ) {
        itemsIndexed(lyrics) { idx, line ->
            val isChecked = selectedIndices.contains(idx)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(6.dp))
                    .background(if (isChecked) selectedColor.copy(alpha = 0.35f) else Color.Transparent)
                    .clickable { onToggleLine(idx) }
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(18.dp)
                        .clip(CircleShape)
                        .border(
                            width = 1.5.dp,
                            color = if (isChecked) selectedColor else Color.Gray,
                            shape = CircleShape
                        )
                        .background(if (isChecked) selectedColor else Color.Transparent),
                    contentAlignment = Alignment.Center
                ) {
                    if (isChecked) {
                        Icon(
                            painter = painterResource(id = R.drawable.encore_icon_check_24),
                            contentDescription = null,
                            tint = if (selectedColor.luminance() > 0.55f) Color(0xFF161616) else Color.White,
                            modifier = Modifier.size(12.dp)
                        )
                    }
                }

                Spacer(modifier = Modifier.width(10.dp))

                Text(
                    text = line.text,
                    style = EncoreTheme.typography.bodySmall.copy(
                        fontWeight = if (isChecked) FontWeight.Bold else FontWeight.Normal,
                        color = if (isChecked) Color.White else Color.White.copy(alpha = 0.7f)
                    ),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

/**
 * Fires the Android share sheet with the lyric card as a png image (and the
 * lyric text as a fallback for apps that only accept plain text).
 */
private suspend fun shareLyricCard(
    context: Context,
    card: Bitmap?,
    lines: List<String>,
    title: String,
    artist: String,
    note: String = "",
) {
    val text = buildString {
        append(lines.joinToString("\n"))
        if (note.isNotBlank()) {
            append("\n\n")
            append("\u201C")
            append(note)
            append("\u201D")
        }
        append("\n\n")
        append(title)
        if (artist.isNotBlank()) append(" • ").append(artist)
    }
    val send = Intent(Intent.ACTION_SEND).apply {
        type = if (card != null) "image/png" else "text/plain"
        putExtra(Intent.EXTRA_TEXT, text)
    }
    if (card != null) {
        val shared = withContext(Dispatchers.Default) {
            runSuspendCatching {
                val file = File(context.cacheDir, "share/lyric_card.png")
                file.parentFile?.mkdirs()
                file.outputStream().use { out -> card.compress(Bitmap.CompressFormat.PNG, 100, out) }
                FileProvider.getUriForFile(context, context.packageName + ".fileprovider", file)
            }.getOrNull()
        }
        if (shared != null) {
            send.putExtra(Intent.EXTRA_STREAM, shared)
            send.clipData = ClipData.newRawUri("lyric card", shared)
            send.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        } else {
            send.type = "text/plain"
        }
    }
    withContext(Dispatchers.Main) {
        runSuspendCatching { context.startActivity(Intent.createChooser(send, context.getString(R.string.share_lyrics))) }
    }
}
