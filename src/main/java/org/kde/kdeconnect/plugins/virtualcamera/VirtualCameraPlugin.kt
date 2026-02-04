/*
 * SPDX-FileCopyrightText: 2024 KDE Connect Developers
 *
 * SPDX-License-Identifier: GPL-2.0-only OR GPL-3.0-only OR LicenseRef-KDE-Accepted-GPL
 */
package org.kde.kdeconnect.plugins.virtualcamera

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.os.Build
import org.kde.kdeconnect.NetworkPacket
import org.kde.kdeconnect.plugins.Plugin
import org.kde.kdeconnect.plugins.PluginFactory.LoadablePlugin
import org.kde.kdeconnect.ui.PluginSettingsFragment
import org.kde.kdeconnect_tp.R

/**
 * Virtual Camera Plugin
 *
 * Allows streaming the phone's camera to the desktop as a virtual webcam.
 * The desktop side uses v4l2loopback to create a virtual video device.
 */
@LoadablePlugin
class VirtualCameraPlugin : Plugin() {

    private var isStreaming = false
    private var cameraStreamer: CameraStreamer? = null

    override val displayName: String
        get() = context.resources.getString(R.string.pref_plugin_virtualcamera)

    override val description: String
        get() = context.resources.getString(R.string.pref_plugin_virtualcamera_desc)

    override val supportedPacketTypes: Array<String> = arrayOf(PACKET_TYPE_VIRTUALCAMERA_REQUEST)

    override val outgoingPacketTypes: Array<String> = arrayOf(PACKET_TYPE_VIRTUALCAMERA)

    override fun onCreate(): Boolean {
        return true
    }

    override fun onDestroy() {
        stopStreaming()
    }

    override fun onPacketReceived(np: NetworkPacket): Boolean {
        if (np.type != PACKET_TYPE_VIRTUALCAMERA_REQUEST) {
            return false
        }

        val action = np.getString("action", "")
        
        when (action) {
            "start" -> {
                val camera = np.getString("camera", "back")
                val resolution = np.getString("resolution", "720p")
                val fps = np.getInt("fps", 15)
                startStreaming(camera, resolution, fps)
            }
            "stop" -> {
                stopStreaming()
            }
            "status" -> {
                sendStatus()
            }
        }
        
        return true
    }

    fun startStreaming(camera: String, resolution: String, fps: Int) {
        if (isStreaming) {
            stopStreaming()
        }

        // Parse resolution
        val (width, height) = when (resolution) {
            "480p" -> Pair(640, 480)
            "720p" -> Pair(1280, 720)
            "1080p" -> Pair(1920, 1080)
            else -> Pair(1280, 720)
        }

        // Notify desktop that we're starting
        val startPacket = NetworkPacket(PACKET_TYPE_VIRTUALCAMERA).apply {
            this["streaming"] = true
            this["width"] = width
            this["height"] = height
            this["fps"] = fps
            this["format"] = "mjpeg"
            this["camera"] = camera
        }
        device.sendPacket(startPacket)

        isStreaming = true
    }

    private fun stopStreaming() {
        if (!isStreaming) return

        cameraStreamer?.stop()
        cameraStreamer = null
        isStreaming = false

        // Notify desktop that we've stopped
        val stopPacket = NetworkPacket(PACKET_TYPE_VIRTUALCAMERA).apply {
            this["streaming"] = false
        }
        device.sendPacket(stopPacket)
    }

    private fun sendStatus() {
        val statusPacket = NetworkPacket(PACKET_TYPE_VIRTUALCAMERA).apply {
            this["streaming"] = isStreaming
        }
        device.sendPacket(statusPacket)
    }

    fun sendFrame(jpegData: ByteArray) {
        if (!isStreaming) return

        val framePacket = NetworkPacket(PACKET_TYPE_VIRTUALCAMERA).apply {
            this["frame"] = true
        }
        framePacket.payload = NetworkPacket.Payload(jpegData)
        device.sendPacket(framePacket)
    }

    override fun getUiButtons(): List<PluginUiButton> = listOf(
        PluginUiButton(
            context.getString(R.string.pref_plugin_virtualcamera),
            R.drawable.ic_virtualcamera_24dp
        ) { parentActivity ->
            val intent = Intent(parentActivity, VirtualCameraActivity::class.java)
            intent.putExtra("deviceId", device.deviceId)
            parentActivity.startActivity(intent)
        }
    )



    override fun hasSettings(): Boolean = true

    override fun supportsDeviceSpecificSettings(): Boolean = true

    override fun getSettingsFragment(activity: Activity): PluginSettingsFragment {
        return PluginSettingsFragment.newInstance(pluginKey, R.xml.virtualcameraplugin_preferences)
    }

    companion object {
        const val PACKET_TYPE_VIRTUALCAMERA = "kdeconnect.virtualcamera"
        const val PACKET_TYPE_VIRTUALCAMERA_REQUEST = "kdeconnect.virtualcamera.request"
        private const val LOG_TAG = "VirtualCameraPlugin"
    }
}
