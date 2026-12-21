package com.quackify.compose.sheets

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import android.content.Context
import android.Manifest
import android.content.pm.PackageManager
import android.media.AudioDeviceCallback
import android.os.Build
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import com.quackify.compose.components.animatedNavigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.quackify.compose.R
import com.quackify.backend.model.ConnectDevice
import com.quackify.backend.model.DeviceKind
import com.quackify.compose.components.EncoreIconButton
import com.quackify.compose.components.EncorePlayIndicator
import com.quackify.compose.theme.EncoreColors
import com.quackify.compose.theme.EncoreAnimation
import com.quackify.compose.theme.EncoreCornerRadii
import com.quackify.compose.theme.EncoreSpacers
import com.quackify.compose.theme.EncoreAppTheme
import com.quackify.compose.theme.EncoreTheme
import androidx.compose.ui.res.stringResource

enum class DeviceType {
    PHONE,
    SPEAKER,
    COMPUTER,
    CAST,
    CAR,
    HEADPHONES,
    TV
}

data class EncoreDevice(
    val id: String,
    val name: String,
    val type: DeviceType,
    val isCurrent: Boolean = false,
    val protocol: String = "",
    val local: Boolean = false,
    /** True for a device only the local network browse can see. */
    val lan: Boolean = false,
    /** The device's own volume as a 0..1 fraction of its steps. */
    val volume: Float = 0f,
    /** True when the Connect target accepts volume commands. */
    val canControlVolume: Boolean = false
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EncoreConnectDeviceSheet(
    onDismissRequest: () -> Unit,
    currentDeviceName: String,
    currentTrackTitle: String,
    currentDeviceKind: DeviceKind?,
    currentDeviceLocal: Boolean,
    onSelectDevice: (EncoreDevice) -> Unit,
    onVolumeChange: (Float) -> Unit = {},
    onScanLocalNetwork: (() -> Unit)? = null,
    devices: List<EncoreDevice> = emptyList(),
    modifier: Modifier = Modifier
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = false)
    val context = LocalContext.current
    // The bluetooth row must answer a device as it arrives or leaves, not the
    // moment the sheet happened to open: a plain remember froze the status
    // for the sheet's whole life, so the row only refreshed on reopen. An
    // AudioDeviceCallback keeps the state current while the sheet is open and
    // unregisters itself with it.
    val bluetoothStatusState = remember {
        mutableStateOf(BluetoothAudio.connectedStatus(context))
    }
    DisposableEffect(context) {
        val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        val watcher = object : AudioDeviceCallback() {
            private fun refresh() {
                bluetoothStatusState.value = BluetoothAudio.connectedStatus(context)
            }
            override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>) = refresh()
            override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>) = refresh()
        }
        audioManager?.registerAudioDeviceCallback(watcher, Handler(Looper.getMainLooper()))
        onDispose { audioManager?.unregisterAudioDeviceCallback(watcher) }
    }
    val bluetoothStatus = bluetoothStatusState.value
    var showBluetoothStatus by remember { mutableStateOf(false) }
    // The sink's shape — headset, car, speaker — lives in the pairing
    // record, which only reads under BLUETOOTH_CONNECT on 12+. The sheet
    // asks for that grant once, while a bluetooth sink is actually
    // connected: granted, the row and the "Listening on" header wear the
    // device's own icon; declined, they fall back to the transport's
    // own guess (the LE headsets and speakers carry their shape anyway).
    var shapePermissionAsked by remember { mutableStateOf(false) }
    val shapePermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        shapePermissionAsked = true
        if (granted) {
            bluetoothStatusState.value = BluetoothAudio.connectedStatus(context)
        }
    }
    LaunchedEffect(bluetoothStatus != null) {
        val sinkPresent = bluetoothStatus != null
        if (!sinkPresent || Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return@LaunchedEffect
        if (shapePermissionAsked) return@LaunchedEffect
        shapePermissionAsked = true
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_CONNECT) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            shapePermission.launch(Manifest.permission.BLUETOOTH_CONNECT)
        }
    }

    EncoreModalBottomSheet(
        onDismissRequest = onDismissRequest,
        properties = BackNotDismissSheet,
        sheetState = sheetState,
        containerColor = EncoreColors.Card,
        contentColor = EncoreColors.TextPrimary,
        shape = RoundedCornerShape(topStart = EncoreCornerRadii.Larger3, topEnd = EncoreCornerRadii.Larger3),
        dragHandle = null,
        modifier = modifier
    ) {
        BackHandler {
            if (showBluetoothStatus) showBluetoothStatus = false else onDismissRequest()
        }
        // The status page swaps in with the same rhythm as the sheet itself:
        // it rises from the bottom edge like a nested sheet and retracts the
        // same way on back, instead of appearing in one frame.
        AnimatedContent(
            targetState = if (showBluetoothStatus) bluetoothStatus else null,
            transitionSpec = {
                if (targetState != null) {
                    (slideInVertically(
                        tween(EncoreAnimation.ScreenEnterDuration, easing = EncoreAnimation.BoxInterpolator)
                    ) { it } + fadeIn(tween(EncoreAnimation.ScreenEnterDuration))) togetherWith
                        (slideOutVertically(
                            tween(EncoreAnimation.ScreenExitDuration, easing = EncoreAnimation.BoxInterpolator)
                        ) { -it / 5 } + fadeOut(tween(EncoreAnimation.ScreenExitDuration)))
                } else {
                    (slideInVertically(
                        tween(EncoreAnimation.ScreenEnterDuration, easing = EncoreAnimation.BoxInterpolator)
                    ) { -it / 5 } + fadeIn(tween(EncoreAnimation.ScreenEnterDuration))) togetherWith
                        (slideOutVertically(
                            tween(EncoreAnimation.ScreenExitDuration, easing = EncoreAnimation.BoxInterpolator)
                        ) { it } + fadeOut(tween(EncoreAnimation.ScreenExitDuration)))
                }
            },
            label = "bluetoothStatusPage"
        ) { page ->
            if (page != null) {
                BluetoothAudioStatusPage(
                    status = page,
                    onBack = { showBluetoothStatus = false }
                )
                return@AnimatedContent
            }
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .animatedNavigationBarsPadding()
                    .padding(vertical = EncoreSpacers.Base)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = EncoreSpacers.Base),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = stringResource(R.string.listening_on),
                        style = EncoreTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold)
                    )

                    EncoreIconButton(
                        iconRes = R.drawable.encore_icon_x_24,
                        contentDescription = stringResource(R.string.close),
                        onClick = onDismissRequest,
                        tint = EncoreColors.TextPrimary,
                        size = 36.dp,
                        iconSize = 20.dp
                    )
                }

                Spacer(modifier = Modifier.height(EncoreSpacers.Base))

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = EncoreSpacers.Base)
                        .clip(RoundedCornerShape(EncoreCornerRadii.Larger2))
                        .background(Color(0xFF242424))
                        .padding(EncoreSpacers.Base),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = currentDeviceName.ifBlank { stringResource(R.string.this_phone) },
                            style = EncoreTheme.typography.bodyMediumBold.copy(color = EncoreColors.TextPrimary)
                        )
                        if (currentDeviceLocal || currentTrackTitle.isNotBlank()) {
                            Spacer(modifier = Modifier.height(2.dp))
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                EncorePlayIndicator(
                                    isPlaying = true,
                                    color = EncoreColors.Green,
                                    size = 12.dp
                                )
                                Spacer(modifier = Modifier.width(EncoreSpacers.Tighter4))
                                Text(
                                    text = when {
                                        currentTrackTitle.isBlank() -> Build.MODEL
                                        currentDeviceLocal ->
                                            stringResource(R.string.track_on_device, Build.MODEL, currentTrackTitle)
                                        else ->
                                            stringResource(R.string.track_on_device, currentTrackTitle, currentDeviceName)
                                    },
                                    style = EncoreTheme.typography.marginal.copy(color = EncoreColors.TextSecondary),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                    }

                    Spacer(modifier = Modifier.width(EncoreSpacers.Base))

                    Icon(
                        painter = painterResource(
                            id = DeviceIcons.activeDeviceIcon(
                                currentDeviceKind,
                                currentDeviceLocal,
                                bluetoothIcon = bluetoothStatus?.takeIf { currentDeviceLocal }?.iconRes,
                            )
                        ),
                        contentDescription = stringResource(R.string.active_device),
                        tint = EncoreColors.TextPrimary,
                        modifier = Modifier.size(36.dp)
                    )
                }

                // The active device is a remote Connect target: surface its
                // native volume here. The slider follows the cluster's pushes
                // of the target's own volume changes, except mid-drag, so a
                // push does not yank the thumb out from under the finger.
                val volumeDevice = devices.firstOrNull { it.isCurrent && !it.local }
                if (volumeDevice != null && volumeDevice.canControlVolume) {
                    var volumeLevel by remember(volumeDevice.id) { mutableStateOf(volumeDevice.volume) }
                    var volumeDragging by remember { mutableStateOf(false) }
                    LaunchedEffect(volumeDevice.volume) {
                        if (!volumeDragging) volumeLevel = volumeDevice.volume
                    }
                    Spacer(modifier = Modifier.height(EncoreSpacers.Base))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = EncoreSpacers.Base),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = stringResource(R.string.volume),
                            style = EncoreTheme.typography.bodyMediumBold.copy(color = EncoreColors.TextPrimary)
                        )
                        Text(
                            text = "${(volumeLevel * 100).toInt()}%",
                            style = EncoreTheme.typography.marginal.copy(color = EncoreColors.TextSecondary)
                        )
                    }
                    Slider(
                        value = volumeLevel,
                        onValueChange = {
                            volumeDragging = true
                            volumeLevel = it
                        },
                        onValueChangeFinished = {
                            volumeDragging = false
                            onVolumeChange(volumeLevel)
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = EncoreSpacers.Base)
                    )
                }

                if (bluetoothStatus != null) {
                    Spacer(modifier = Modifier.height(EncoreSpacers.Base))
                    BluetoothStatusRow(
                        status = bluetoothStatus,
                        onClick = { showBluetoothStatus = true }
                    )
                }

                Spacer(modifier = Modifier.height(EncoreSpacers.Looser2))

                var scanningLocal by remember { mutableStateOf(false) }
                var lostFocusDuringScan by remember { mutableStateOf(false) }
                val windowFocused = LocalWindowInfo.current.isWindowFocused
                LaunchedEffect(scanningLocal, windowFocused) {
                    if (!scanningLocal) {
                        lostFocusDuringScan = false
                        return@LaunchedEffect
                    }
                    if (!windowFocused) {
                        lostFocusDuringScan = true
                    } else if (lostFocusDuringScan) {
                        scanningLocal = false
                        lostFocusDuringScan = false
                    }
                }
                LaunchedEffect(scanningLocal) {
                    if (scanningLocal) {
                        kotlinx.coroutines.delay(8_000L)
                        scanningLocal = false
                    }
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = EncoreSpacers.Base),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = stringResource(R.string.select_another_device),
                        style = EncoreTheme.typography.bodySmallBold.copy(color = EncoreColors.TextSecondary)
                    )
                    if (onScanLocalNetwork != null) {
                        Text(
                            text = if (scanningLocal) "Scanning…" else "Scan Wi-Fi",
                            style = EncoreTheme.typography.bodySmallBold.copy(
                                color = if (scanningLocal) EncoreColors.TextSecondary else EncoreColors.Green
                            ),
                            modifier = Modifier
                                .clip(RoundedCornerShape(4.dp))
                                .clickable {
                                    scanningLocal = true
                                    lostFocusDuringScan = false
                                    onScanLocalNetwork()
                                }
                                .padding(horizontal = 8.dp, vertical = 4.dp)
                        )
                    }
                }

                Spacer(modifier = Modifier.height(EncoreSpacers.Tighter2))

                val playingRemote = devices.any { it.isCurrent && !it.local }
                val otherDevices = devices.filter { !it.isCurrent && (!it.local || playingRemote) }
                if (otherDevices.isEmpty()) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = EncoreSpacers.Base)
                            .clip(RoundedCornerShape(EncoreCornerRadii.Larger2))
                            .background(Color(0xFF242424))
                            .padding(EncoreSpacers.Base),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = stringResource(R.string.connect_no_devices),
                            style = EncoreTheme.typography.bodyMedium.copy(color = EncoreColors.TextSecondary),
                            textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = LocalConfiguration.current.screenHeightDp.dp * 0.85f)
                    ) {
                        items(
                            otherDevices,
                            key = { it.id }
                        ) { device ->
                            DeviceRow(
                                device = device,
                                onClick = { onSelectDevice(device) }
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun BluetoothStatusRow(
    status: BluetoothAudioStatus,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = EncoreSpacers.Base)
            .clip(RoundedCornerShape(EncoreCornerRadii.Larger2))
            .background(Color(0xFF242424))
            .clickable(onClick = onClick)
            .padding(EncoreSpacers.Base),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            painter = painterResource(id = status.iconRes),
            contentDescription = null,
            tint = EncoreColors.Green,
            modifier = Modifier.size(26.dp)
        )

        Spacer(modifier = Modifier.width(EncoreSpacers.Base))

        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = stringResource(R.string.bluetooth_connection_status),
                style = EncoreTheme.typography.bodyMediumBold.copy(color = EncoreColors.TextPrimary)
            )
            if (status.name.isNotBlank()) {
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = status.name,
                    style = EncoreTheme.typography.marginal.copy(color = EncoreColors.TextSecondary),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        Icon(
            painter = painterResource(id = R.drawable.encore_icon_chevron_right_24),
            contentDescription = stringResource(R.string.bluetooth_connection_status),
            tint = EncoreColors.TextSecondary,
            modifier = Modifier.size(20.dp)
        )
    }
}

@Composable
private fun BluetoothAudioStatusPage(
    status: BluetoothAudioStatus,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .animatedNavigationBarsPadding()
            .padding(vertical = EncoreSpacers.Base)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = EncoreSpacers.Base),
            verticalAlignment = Alignment.CenterVertically
        ) {
            EncoreIconButton(
                iconRes = R.drawable.encore_icon_arrow_left_24,
                contentDescription = stringResource(R.string.back),
                onClick = onBack,
                tint = EncoreColors.TextPrimary,
                size = 36.dp,
                iconSize = 20.dp
            )
            Spacer(modifier = Modifier.width(EncoreSpacers.Base))
            Text(
                text = stringResource(R.string.bluetooth_connection_status),
                style = EncoreTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold)
            )
        }

        Spacer(modifier = Modifier.height(EncoreSpacers.Looser2))

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = EncoreSpacers.Base)
                .clip(RoundedCornerShape(EncoreCornerRadii.Larger2))
                .background(Color(0xFF242424))
                .padding(EncoreSpacers.Base),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                painter = painterResource(id = R.drawable.encore_icon_bluetooth_24),
                contentDescription = null,
                tint = EncoreColors.Green,
                modifier = Modifier.size(48.dp)
            )

            Spacer(modifier = Modifier.width(EncoreSpacers.Base))

            Column {
                Text(
                    text = status.name.ifBlank { stringResource(R.string.bluetooth_audio_device) },
                    style = EncoreTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.height(2.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    EncorePlayIndicator(
                        isPlaying = true,
                        color = EncoreColors.Green,
                        size = 12.dp
                    )
                    Spacer(modifier = Modifier.width(EncoreSpacers.Tighter4))
                    Text(
                        text = stringResource(R.string.bluetooth_connected),
                        style = EncoreTheme.typography.marginal.copy(color = EncoreColors.TextSecondary)
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(EncoreSpacers.Base))

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = EncoreSpacers.Base)
                .clip(RoundedCornerShape(EncoreCornerRadii.Larger2))
                .background(Color(0xFF242424))
                .padding(EncoreSpacers.Base),
            verticalArrangement = Arrangement.spacedBy(EncoreSpacers.Base)
        ) {
            BluetoothDetailRow(
                label = stringResource(R.string.bluetooth_detail_connection),
                value = status.transport
            )
            if (status.address.isNotBlank()) {
                BluetoothDetailRow(
                    label = stringResource(R.string.bluetooth_detail_address),
                    value = status.address
                )
            }
            if (status.sampleRates.isNotEmpty()) {
                BluetoothDetailRow(
                    label = stringResource(R.string.bluetooth_detail_sample_rate),
                    value = status.sampleRates.joinToString(", ") { sampleRateLabel(it) }
                )
            }
            if (status.channelCounts.isNotEmpty()) {
                BluetoothDetailRow(
                    label = stringResource(R.string.bluetooth_detail_channels),
                    value = status.channelCounts.joinToString(", ") { channelCountLabel(it) }
                )
            }
            if (status.formats.isNotEmpty()) {
                BluetoothDetailRow(
                    label = stringResource(R.string.bluetooth_detail_format),
                    value = status.formats.joinToString(", ")
                )
            }
        }
    }
}

@Composable
private fun BluetoothDetailRow(
    label: String,
    value: String,
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier.fillMaxWidth()) {
        Text(
            text = label,
            style = EncoreTheme.typography.marginal.copy(color = EncoreColors.TextSecondary)
        )
        Spacer(modifier = Modifier.height(2.dp))
        Text(
            text = value,
            style = EncoreTheme.typography.bodyMedium.copy(color = EncoreColors.TextPrimary)
        )
    }
}

private fun sampleRateLabel(hz: Int): String = when {
    hz >= 1000 -> if (hz % 1000 == 0) "${hz / 1000} kHz" else "%.1f kHz".format(hz / 1000f)
    else -> "$hz Hz"
}

private fun channelCountLabel(count: Int): String = when (count) {
    1 -> "Mono"
    2 -> "Stereo"
    else -> "$count"
}

@Composable
private fun DeviceRow(
    device: EncoreDevice,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val iconRes = DeviceIconOptions.forcedIcon() ?: when (device.type) {
        DeviceType.PHONE -> R.drawable.encore_icon_device_mobile_24
        DeviceType.SPEAKER -> R.drawable.encore_icon_device_speaker_24
        DeviceType.COMPUTER -> R.drawable.encore_icon_devices_24
        DeviceType.CAST -> R.drawable.encore_icon_chromecast_disconnected_24
        DeviceType.CAR -> R.drawable.encore_icon_device_car_24
        DeviceType.HEADPHONES -> R.drawable.encore_icon_device_headphones_24
        DeviceType.TV -> R.drawable.encore_icon_device_tv_24
    }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = EncoreSpacers.Base, vertical = EncoreSpacers.Tighter),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            painter = painterResource(id = iconRes),
            contentDescription = device.name,
            tint = EncoreColors.TextSecondary,
            modifier = Modifier.size(26.dp)
        )

        Spacer(modifier = Modifier.width(EncoreSpacers.Base))

        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = device.name,
                style = EncoreTheme.typography.bodyMediumBold.copy(color = EncoreColors.TextPrimary)
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = device.protocol.ifBlank { stringResource(R.string.connect) },
                style = EncoreTheme.typography.marginal.copy(color = EncoreColors.TextSecondary)
            )
        }
    }
}

@Composable
fun ConnectDevice.toEncoreDevice(): EncoreDevice = EncoreDevice(
    id = id,
    name = if (local) stringResource(R.string.this_phone) else name.ifBlank { stringResource(R.string.unknown_device) },
    type = when (kind) {
        DeviceKind.PHONE, DeviceKind.TABLET -> DeviceType.PHONE
        DeviceKind.HEADPHONES -> DeviceType.HEADPHONES
        DeviceKind.COMPUTER, DeviceKind.CONSOLE -> DeviceType.COMPUTER
        DeviceKind.SPEAKER -> DeviceType.SPEAKER
        DeviceKind.TV, DeviceKind.RECEIVER, DeviceKind.STICK,
        DeviceKind.DONGLE -> DeviceType.TV
        DeviceKind.CAR -> DeviceType.CAR
        DeviceKind.CAST -> DeviceType.CAST
        DeviceKind.UNKNOWN -> DeviceType.COMPUTER
    },
    isCurrent = active,
    protocol = brand,
    local = local,
    lan = lan,
    volume = volumeFraction,
    canControlVolume = canControlVolume
)
