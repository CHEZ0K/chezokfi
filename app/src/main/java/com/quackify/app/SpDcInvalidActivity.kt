package com.quackify.app

import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import com.quackify.compose.components.animatedNavigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import com.quackify.compose.components.animatedStatusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.quackify.backend.core.auth.EncoreAuth
import com.quackify.compose.R as ComposeR
import com.quackify.compose.format.parseHexColor
import com.quackify.compose.screens.TestSpDcInvalidAction
import com.quackify.compose.theme.DmMono
import com.quackify.compose.theme.EncoreAnimation
import com.quackify.compose.theme.EncoreAppTheme
import com.quackify.compose.theme.EncoreColors
import com.quackify.compose.theme.EncoreCornerRadii
import com.quackify.compose.theme.EncoreTheme
import kotlin.math.exp

private const val BAND = 0.17f
private const val SWEEP_MS = 2500
private const val BREATHE_MS = 3400
private const val ACCOUNT_PILLS_VISIBLE_COUNT = 3
private val ACCOUNT_PILL_HEIGHT = 62.dp
private val ACCOUNT_PILL_SPACING = 12.dp
private val ACCOUNT_PILLS_MAX_HEIGHT =
    ACCOUNT_PILL_HEIGHT * ACCOUNT_PILLS_VISIBLE_COUNT +
        ACCOUNT_PILL_SPACING * (ACCOUNT_PILLS_VISIBLE_COUNT - 1)

class SpDcInvalidActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            window.isNavigationBarContrastEnforced = false
        }
        setContent {
            EncoreAppTheme {
                val context = LocalContext.current
                val preview = intent?.action == TestSpDcInvalidAction
                var previewWithAccounts by remember { mutableStateOf(true) }
                val destinations = if (preview && previewWithAccounts) {
                    remember {
                        listOf(
                            EncoreAuth.Account(
                                id = "preview-1",
                                name = "BRIB0",
                                colorHex = "#C87D55",
                            ),
                            EncoreAuth.Account(
                                id = "preview-2",
                                name = "Quacker",
                                colorHex = "#1DB954",
                            ),
                            EncoreAuth.Account(
                                id = "preview-3",
                                name = "Duckling",
                                colorHex = "#4CC9F0",
                            ),
                            EncoreAuth.Account(
                                id = "preview-4",
                                name = "Mallard",
                                colorHex = "#F98E02",
                            ),
                            EncoreAuth.Account(
                                id = "preview-5",
                                name = "Puddle",
                                colorHex = "#9B5DE5",
                            ),
                        )
                    }
                } else if (preview) {
                    remember { emptyList<EncoreAuth.Account>() }
                } else {
                    remember { EncoreAuth.customSpDcDestinations(context) }
                }
                Box(modifier = Modifier.fillMaxSize()) {
                    SpDcInvalidPage(
                        destinations = destinations,
                        onSwitch = { account ->
                            if (preview) {
                                finish()
                                return@SpDcInvalidPage
                            }
                            if (!EncoreAuth.removeCustomSpDcTo(context, account.id)) {
                                EncoreAuth.logout(context)
                            }
                            relaunch(context)
                        },
                        onLogin = {
                            if (preview) {
                                finish()
                                return@SpDcInvalidPage
                            }
                            EncoreAuth.removeCustomSpDc(context)
                            relaunch(context)
                        },
                    )
                    if (preview) {
                        SpDcPreviewModeToggle(
                            withAccounts = previewWithAccounts,
                            onPick = { previewWithAccounts = it },
                            modifier = Modifier
                                .align(Alignment.TopStart)
                                .animatedStatusBarsPadding()
                                .padding(start = 16.dp, top = 12.dp),
                        )
                    }
                }
            }
        }
    }

    /** Same restart the debug door uses: the launch intent is registered with
     *  the system before the process dies, so the app comes back on whatever
     *  session the tapped button left behind. */
    private fun relaunch(context: Context) {
        Handler(Looper.getMainLooper()).postDelayed({
            val intent = context.packageManager.getLaunchIntentForPackage(context.packageName)
            if (intent == null) {
                finish()
                return@postDelayed
            }
            intent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TASK or Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
            Runtime.getRuntime().exit(0)
        }, RELAUNCH_DELAY_MS)
    }

    private companion object {
        const val RELAUNCH_DELAY_MS = 400L
    }
}

@Composable
private fun rememberBreath(): Float {
    val transition = rememberInfiniteTransition(label = "cinemaBreath")
    val breath by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = BREATHE_MS, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "cinemaBreathValue",
    )
    return breath
}

/** The cinematic stage: a green spotlight above the hero and a faint brand
 *  ember near the floor, both breathing slowly over the app background. */
@Composable
private fun CinemaGlow(breath: Float) {
    Canvas(Modifier.fillMaxSize()) {
        val pulse = 0.72f + 0.28f * breath
        val spotlight = Offset(size.width * 0.5f, size.height * 0.24f)
        val spotlightRadius = size.minDimension * 1.15f
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(EncoreColors.Green.copy(alpha = 0.17f * pulse), Color.Transparent),
                center = spotlight,
                radius = spotlightRadius,
            ),
            radius = spotlightRadius,
            center = spotlight,
        )
        val ember = Offset(size.width * 0.1f, size.height * 1.02f)
        val emberRadius = size.minDimension * 0.85f
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(Color(0xFFF98E02).copy(alpha = 0.05f * pulse), Color.Transparent),
                center = ember,
                radius = emberRadius,
            ),
            radius = emberRadius,
            center = ember,
        )
    }
}

/** The app icon rebuilt as a medallion: the launcher background clipped into
 *  a disc, the duck foreground scaled past its safe-zone padding, a hairline
 *  ring and a green halo that breathes with the stage. */
@Composable
private fun DuckBadge(diameter: Dp, breath: Float, reveal: Float) {
    Box(contentAlignment = Alignment.Center) {
        Box(
            modifier = Modifier
                .size(diameter * 1.7f)
                .background(
                    Brush.radialGradient(
                        colors = listOf(
                            EncoreColors.Green.copy(alpha = 0.24f * reveal * (0.7f + 0.3f * breath)),
                            Color.Transparent,
                        ),
                    )
                ),
        )
        Box(
            modifier = Modifier
                .size(diameter)
                .graphicsLayer {
                    alpha = reveal
                    val scale = 0.86f + 0.14f * reveal
                    scaleX = scale
                    scaleY = scale
                }
                .clip(CircleShape)
                .background(Color(0xFF111111))
                .border(1.dp, Color.White.copy(alpha = 0.08f), CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Image(
                painter = painterResource(R.drawable.ic_chezokfi_logo),
                contentDescription = null,
                modifier = Modifier
                    .size(diameter)
                    .clip(CircleShape),
            )
        }
    }
}

/** The splash's travelling glow over a monospaced line: each letter brightens
 *  and lifts as the gaussian head passes over it. */
@Composable
private fun SweepGlowText(
    text: String,
    fontSize: TextUnit,
    color: Color,
    dim: Float,
    letterSpacing: TextUnit,
    modifier: Modifier = Modifier,
) {
    val sweep = rememberInfiniteTransition(label = "sweepGlow")
    val head by sweep.animateFloat(
        initialValue = -0.45f,
        targetValue = 1.45f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = SWEEP_MS, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "sweepHead",
    )
    Row(modifier = modifier) {
        text.forEachIndexed { index, letter ->
            val position = if (text.length > 1) {
                index.toFloat() / (text.length - 1)
            } else {
                0.5f
            }
            Text(
                text = letter.toString(),
                modifier = Modifier.graphicsLayer {
                    val distance = (position - head) / BAND
                    val glow = exp(-(distance * distance))
                    alpha = dim + (1f - dim) * glow
                    translationY = -(glow * 1.2f).dp.toPx()
                },
                color = color,
                fontFamily = DmMono,
                fontWeight = FontWeight.Medium,
                fontSize = fontSize,
                letterSpacing = letterSpacing,
                maxLines = 1,
            )
        }
    }
}

private fun Modifier.reveal(progress: Float) = graphicsLayer {
    alpha = progress
    translationY = (1f - progress) * 14.dp.toPx()
}

@Composable
internal fun SpDcStartupGate() {
    var shown by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { shown = true }
    val reveal by animateFloatAsState(
        targetValue = if (shown) 1f else 0f,
        animationSpec = tween(durationMillis = 460, delayMillis = 60, easing = LinearOutSlowInEasing),
        label = "gateReveal",
    )
    val breath = rememberBreath()
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(EncoreColors.Background),
    ) {
        CinemaGlow(breath)
        Column(
            modifier = Modifier
                .align(Alignment.Center)
                .reveal(reveal)
                .padding(horizontal = 32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            DuckBadge(diameter = 88.dp, breath = breath, reveal = reveal)
            Spacer(Modifier.height(34.dp))
            SweepGlowText(
                text = stringResource(R.string.sp_dc_startup_checking),
                fontSize = 12.sp,
                color = Color.White,
                dim = 0.42f,
                letterSpacing = 1.5.sp,
            )
            Spacer(Modifier.height(26.dp))
            LinearProgressIndicator(
                modifier = Modifier
                    .width(148.dp)
                    .height(2.dp)
                    .clip(RoundedCornerShape(2.dp)),
                color = EncoreColors.Green,
                trackColor = Color.White.copy(alpha = 0.08f),
            )
        }
        Wordmark(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .animatedNavigationBarsPadding()
                .padding(bottom = 26.dp),
            reveal = reveal,
        )
    }
}

@Composable
private fun Wordmark(modifier: Modifier = Modifier, reveal: Float) {
    Text(
        text = stringResource(ComposeR.string.quackify),
        modifier = Modifier
            .reveal(reveal)
            .then(modifier),
        color = EncoreColors.TextDisabled,
        fontFamily = DmMono,
        fontWeight = FontWeight.Light,
        fontSize = 10.sp,
        letterSpacing = 5.sp,
        maxLines = 1,
    )
}

@Composable
private fun SpDcInvalidPage(
    destinations: List<EncoreAuth.Account>,
    onSwitch: (EncoreAuth.Account) -> Unit,
    onLogin: () -> Unit,
) {
    var actionTaken by remember { mutableStateOf(false) }
    var shown by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { shown = true }
    val hero by animateFloatAsState(
        targetValue = if (shown) 1f else 0f,
        animationSpec = tween(durationMillis = 460, delayMillis = 60, easing = LinearOutSlowInEasing),
        label = "heroReveal",
    )
    val copyReveal by animateFloatAsState(
        targetValue = if (shown) 1f else 0f,
        animationSpec = tween(durationMillis = 460, delayMillis = 200, easing = LinearOutSlowInEasing),
        label = "copyReveal",
    )
    val actionsReveal by animateFloatAsState(
        targetValue = if (shown) 1f else 0f,
        animationSpec = tween(durationMillis = 460, delayMillis = 340, easing = LinearOutSlowInEasing),
        label = "actionsReveal",
    )
    val breath = rememberBreath()
    val landscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(EncoreColors.Background),
    ) {
        CinemaGlow(breath)
        if (landscape) {
            Row(
                modifier = Modifier
                    .align(Alignment.Center)
                    .verticalScroll(rememberScrollState())
                    .widthIn(max = 760.dp)
                    .padding(horizontal = 48.dp, vertical = 24.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(48.dp),
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    DuckBadge(diameter = 68.dp, breath = breath, reveal = hero)
                    Spacer(Modifier.height(22.dp))
                    SweepGlowText(
                        text = stringResource(R.string.sp_dc_invalid_eyebrow).uppercase(),
                        fontSize = 10.sp,
                        color = EncoreColors.GreenLight,
                        dim = 0.5f,
                        letterSpacing = 3.sp,
                        modifier = Modifier.reveal(copyReveal),
                    )
                    Spacer(Modifier.height(12.dp))
                    Text(
                        text = stringResource(R.string.sp_dc_invalid_title),
                        modifier = Modifier.reveal(copyReveal),
                        style = EncoreTheme.typography.titleLarge.copy(
                            fontSize = 24.sp,
                            lineHeight = 30.sp,
                        ),
                        color = Color.White,
                        textAlign = TextAlign.Center,
                    )
                    Spacer(Modifier.height(10.dp))
                    Text(
                        text = stringResource(R.string.sp_dc_invalid_body),
                        modifier = Modifier.reveal(copyReveal),
                        style = EncoreTheme.typography.bodyMedium.copy(
                            fontSize = 14.sp,
                            lineHeight = 22.sp,
                        ),
                        color = EncoreColors.TextSecondary,
                        textAlign = TextAlign.Center,
                    )
                }
                Column(
                    modifier = Modifier.weight(1f),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    SpDcInvalidActions(
                        destinations = destinations,
                        enabled = !actionTaken,
                        reveal = actionsReveal,
                        onSwitch = { account ->
                            actionTaken = true
                            onSwitch(account)
                        },
                        onLogin = {
                            actionTaken = true
                            onLogin()
                        },
                    )
                }
            }
        } else {
            Column(
                modifier = Modifier
                    .align(Alignment.Center)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 32.dp)
                    .padding(top = 48.dp, bottom = 120.dp)
                    .widthIn(max = 360.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                DuckBadge(diameter = 96.dp, breath = breath, reveal = hero)
                Spacer(Modifier.height(32.dp))
                SweepGlowText(
                    text = stringResource(R.string.sp_dc_invalid_eyebrow).uppercase(),
                    fontSize = 11.sp,
                    color = EncoreColors.GreenLight,
                    dim = 0.5f,
                    letterSpacing = 3.sp,
                    modifier = Modifier.reveal(copyReveal),
                )
                Spacer(Modifier.height(18.dp))
                Text(
                    text = stringResource(R.string.sp_dc_invalid_title),
                    modifier = Modifier.reveal(copyReveal),
                    style = EncoreTheme.typography.titleLarge.copy(
                        fontSize = 30.sp,
                        lineHeight = 37.sp,
                    ),
                    color = Color.White,
                    textAlign = TextAlign.Center,
                )
                Spacer(Modifier.height(14.dp))
                Text(
                    text = stringResource(R.string.sp_dc_invalid_body),
                    modifier = Modifier.reveal(copyReveal),
                    style = EncoreTheme.typography.bodyMedium.copy(
                        fontSize = 15.sp,
                        lineHeight = 24.sp,
                    ),
                    color = EncoreColors.TextSecondary,
                    textAlign = TextAlign.Center,
                )
                Spacer(Modifier.height(44.dp))
                SpDcInvalidActions(
                    destinations = destinations,
                    enabled = !actionTaken,
                    reveal = actionsReveal,
                    onSwitch = { account ->
                        actionTaken = true
                        onSwitch(account)
                    },
                    onLogin = {
                        actionTaken = true
                        onLogin()
                    },
                )
            }
        }
        Wordmark(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .animatedNavigationBarsPadding()
                .padding(bottom = 24.dp),
            reveal = actionsReveal,
        )
    }
}

@Composable
private fun SpDcInvalidActions(
    destinations: List<EncoreAuth.Account>,
    enabled: Boolean,
    reveal: Float,
    onSwitch: (EncoreAuth.Account) -> Unit,
    onLogin: () -> Unit,
) {
    if (destinations.isEmpty()) {
        PrimaryPill(
            label = stringResource(R.string.sp_dc_invalid_login),
            enabled = enabled,
            reveal = reveal,
            onClick = onLogin,
        )
    } else {
        Column(
            modifier = Modifier
                .reveal(reveal)
                .heightIn(max = ACCOUNT_PILLS_MAX_HEIGHT)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(ACCOUNT_PILL_SPACING),
        ) {
            destinations.forEach { account ->
                AccountPill(
                    account = account,
                    enabled = enabled,
                    onClick = { onSwitch(account) },
                )
            }
        }
    }
}

@Composable
private fun PrimaryPill(
    label: String,
    enabled: Boolean,
    reveal: Float,
    onClick: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.97f else 1f,
        animationSpec = tween(
            durationMillis = EncoreAnimation.ButtonDuration,
            easing = EncoreAnimation.ButtonInterpolator,
        ),
        label = "primaryPillPress",
    )
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .reveal(reveal)
            .height(56.dp)
            .graphicsLayer {
                alpha = if (enabled) 1f else 0.55f
                scaleX = scale
                scaleY = scale
            }
            .clip(RoundedCornerShape(EncoreCornerRadii.FollowPill))
            .background(
                Brush.horizontalGradient(
                    listOf(EncoreColors.GreenLight, EncoreColors.Green)
                )
            )
            .clickable(
                interactionSource = interaction,
                indication = null,
                enabled = enabled,
                onClick = onClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            style = EncoreTheme.typography.bodyMediumBold.copy(
                color = EncoreColors.PureBlack,
                fontSize = 15.sp,
                letterSpacing = (-0.2).sp,
            ),
        )
    }
}

@Composable
private fun SpDcPreviewModeToggle(
    withAccounts: Boolean,
    onPick: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .clip(CircleShape)
            .background(Color(0xFF1A1A1A))
            .border(1.dp, Color.White.copy(alpha = 0.07f), CircleShape)
            .padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        SpDcPreviewModeChip(
            label = stringResource(ComposeR.string.debug_spdc_preview_accounts),
            selected = withAccounts,
            onClick = { onPick(true) },
        )
        SpDcPreviewModeChip(
            label = stringResource(ComposeR.string.debug_spdc_preview_no_account),
            selected = !withAccounts,
            onClick = { onPick(false) },
        )
    }
}

@Composable
private fun SpDcPreviewModeChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .clip(CircleShape)
            .background(
                if (selected) {
                    Brush.horizontalGradient(listOf(EncoreColors.GreenLight, EncoreColors.Green))
                } else {
                    Brush.horizontalGradient(listOf(Color.Transparent, Color.Transparent))
                }
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 7.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            color = if (selected) EncoreColors.PureBlack else EncoreColors.TextSecondary,
            fontFamily = DmMono,
            fontWeight = FontWeight.Medium,
            fontSize = 10.sp,
            letterSpacing = 1.2.sp,
            maxLines = 1,
        )
    }
}

@Composable
private fun AccountPill(
    account: EncoreAuth.Account,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.98f else 1f,
        animationSpec = tween(
            durationMillis = EncoreAnimation.ButtonDuration,
            easing = EncoreAnimation.ButtonInterpolator,
        ),
        label = "accountPillPress",
    )
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .graphicsLayer {
                alpha = if (enabled) 1f else 0.6f
                scaleX = scale
                scaleY = scale
            }
            .clip(RoundedCornerShape(16.dp))
            .background(Color(0xFF1A1A1A))
            .border(1.dp, Color.White.copy(alpha = 0.07f), RoundedCornerShape(16.dp))
            .clickable(
                interactionSource = interaction,
                indication = null,
                enabled = enabled,
                onClick = onClick,
            )
            // Pinned so ACCOUNT_PILLS_MAX_HEIGHT matches exactly three pills.
            .height(ACCOUNT_PILL_HEIGHT)
            .padding(horizontal = 16.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(36.dp)
                .clip(CircleShape)
                .background(parseHexColor(account.colorHex) ?: EncoreColors.Green),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = account.name.trim()
                    .take(1)
                    .uppercase()
                    .ifBlank { "?" },
                style = EncoreTheme.typography.bodyMediumBold.copy(
                    color = EncoreColors.PureBlack,
                    fontSize = 14.sp,
                ),
            )
        }
        Spacer(Modifier.width(14.dp))
        Text(
            text = account.name,
            modifier = Modifier.weight(1f),
            style = EncoreTheme.typography.bodyMediumBold.copy(
                color = Color.White,
                fontSize = 15.sp,
            ),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Icon(
            painter = painterResource(ComposeR.drawable.encore_icon_chevron_right_24),
            contentDescription = null,
            tint = EncoreColors.TextSecondary.copy(alpha = 0.55f),
            modifier = Modifier.size(20.dp),
        )
    }
}
