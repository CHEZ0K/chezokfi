package com.quackify.compose.sheets

import android.Manifest
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothClass
import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.os.Build
import androidx.core.content.ContextCompat
import com.quackify.compose.R

data class BluetoothAudioStatus(
    val name: String,
    val address: String,
    val transport: String,
    val sampleRates: List<Int>,
    val channelCounts: List<Int>,
    val formats: List<String>,
    /** The shape of the connected sink: a headset, a car, a speaker — or
     *  the plain bluetooth mark when nothing could say. The row and the
     *  "Listening on" header wear it instead of one fixed glyph. */
    val iconRes: Int = R.drawable.encore_icon_bluetooth_24,
)

object BluetoothAudio {

    fun connectedStatus(context: Context): BluetoothAudioStatus? {
        val manager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return null
        val device = manager.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
            .filter { isBluetoothAudio(it.type) }
            .maxByOrNull { if (it.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP) 1 else 0 }
            ?: return null
        // AudioDeviceInfo.getProductName() and getAddress() only exist from
        // API 28; a call bound to either crashes with NoSuchMethodError on
        // Android 8 and older, so the row stays nameless there instead.
        val hasIdentity = Build.VERSION.SDK_INT >= Build.VERSION_CODES.P
        return BluetoothAudioStatus(
            name = if (hasIdentity) device.productName?.toString().orEmpty() else "",
            address = if (hasIdentity) device.address.orEmpty() else "",
            transport = transportLabel(device.type),
            sampleRates = device.sampleRates.toList(),
            channelCounts = device.channelCounts.toList(),
            formats = device.encodings.toList().mapNotNull { formatLabel(it) },
            iconRes = sinkIcon(context, device),
        )
    }

    fun isBluetoothAudio(type: Int): Boolean = type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP ||
        type == AudioDeviceInfo.TYPE_BLE_HEADSET ||
        type == AudioDeviceInfo.TYPE_BLE_SPEAKER

    /**
     * The icon of the sink that is actually playing: headphones read as
     * headphones, a car as a car, a speaker as a speaker. The audio layer
     * only names the transport, so the shape comes from the pairing
     * record's class of device, read through the sink's address while the
     * BLUETOOTH_CONNECT grant stands; the LE transports carry their shape
     * on their own (a headset is a headset, a speaker a speaker), and a
     * classic A2DP sink whose shape could not be read falls back to the
     * plain bluetooth mark rather than guessing.
     */
    private fun sinkIcon(context: Context, device: AudioDeviceInfo): Int {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            if (ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_CONNECT) !=
                PackageManager.PERMISSION_GRANTED
            ) {
                return fallbackIcon(device.type)
            }
        }
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return fallbackIcon(device.type)
        val address = device.address.orEmpty()
        if (address.isBlank()) return fallbackIcon(device.type)
        val shape = try {
            val adapter: BluetoothAdapter? =
                context.getSystemService(BluetoothManager::class.java)?.adapter
            // The major class only says "audio-video"; the device class —
            // the minor — carries the shape the icons care about, and an
            // audio sink is always inside the audio-video major.
            adapter?.getRemoteDevice(address)?.bluetoothClass?.deviceClass
        } catch (error: SecurityException) {
            null
        } catch (error: IllegalArgumentException) {
            null
        }
        return when (shape) {
            // The record's major class only says "audio-video"; the minor —
            // the device class — carries the shape: what you wear, what
            // rides a dashboard, what sits on a shelf.
            BluetoothClass.Device.AUDIO_VIDEO_WEARABLE_HEADSET,
            BluetoothClass.Device.AUDIO_VIDEO_HEADPHONES,
            BluetoothClass.Device.AUDIO_VIDEO_HANDSFREE,
            BluetoothClass.Device.AUDIO_VIDEO_HEARING_AID,
            -> DeviceIcons.of(com.quackify.backend.model.DeviceKind.HEADPHONES)
            BluetoothClass.Device.AUDIO_VIDEO_CAR_AUDIO ->
                DeviceIcons.of(com.quackify.backend.model.DeviceKind.CAR)
            BluetoothClass.Device.AUDIO_VIDEO_LOUDSPEAKER,
            BluetoothClass.Device.AUDIO_VIDEO_HIFI_AUDIO,
            BluetoothClass.Device.AUDIO_VIDEO_PORTABLE_AUDIO,
            -> DeviceIcons.of(com.quackify.backend.model.DeviceKind.SPEAKER)
            else -> fallbackIcon(device.type)
        }
    }

    private fun fallbackIcon(type: Int): Int = when (type) {
        AudioDeviceInfo.TYPE_BLE_HEADSET ->
            DeviceIcons.of(com.quackify.backend.model.DeviceKind.HEADPHONES)
        AudioDeviceInfo.TYPE_BLE_SPEAKER ->
            DeviceIcons.of(com.quackify.backend.model.DeviceKind.SPEAKER)
        else -> R.drawable.encore_icon_bluetooth_24
    }

    private fun transportLabel(type: Int): String = when (type) {
        AudioDeviceInfo.TYPE_BLUETOOTH_A2DP -> "Bluetooth A2DP"
        AudioDeviceInfo.TYPE_BLE_HEADSET -> "Bluetooth LE Audio"
        AudioDeviceInfo.TYPE_BLE_SPEAKER -> "Bluetooth LE Audio"
        else -> "Bluetooth"
    }

    private fun formatLabel(encoding: Int): String? = when (encoding) {
        AudioFormat.ENCODING_PCM_16BIT -> "16-bit PCM"
        AudioFormat.ENCODING_PCM_24BIT_PACKED -> "24-bit PCM"
        AudioFormat.ENCODING_PCM_32BIT -> "32-bit PCM"
        AudioFormat.ENCODING_PCM_FLOAT -> "32-bit float PCM"
        else -> null
    }
}
