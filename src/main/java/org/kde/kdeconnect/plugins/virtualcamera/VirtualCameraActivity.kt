/*
 * SPDX-FileCopyrightText: 2024 KDE Connect Developers
 *
 * SPDX-License-Identifier: GPL-2.0-only OR GPL-3.0-only OR LicenseRef-KDE-Accepted-GPL
 */
package org.kde.kdeconnect.plugins.virtualcamera

import android.Manifest
import android.content.pm.PackageManager
import android.os.Bundle
import android.util.Log
import android.view.View
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.camera.view.PreviewView
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import org.kde.kdeconnect.BackgroundService
import org.kde.kdeconnect.Device
import org.kde.kdeconnect.KdeConnect
import org.kde.kdeconnect_tp.R
import org.kde.kdeconnect_tp.databinding.ActivityVirtualcameraBinding

/**
 * Activity for controlling camera streaming.
 * Provides a preview of the camera and controls to start/stop streaming.
 */
class VirtualCameraActivity : AppCompatActivity() {

    private lateinit var binding: ActivityVirtualcameraBinding
    private var deviceId: String? = null
    private var device: Device? = null
    private var plugin: VirtualCameraPlugin? = null
    private var cameraStreamer: CameraStreamer? = null
    private var isStreaming = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityVirtualcameraBinding.inflate(layoutInflater)
        setContentView(binding.root)

        setSupportActionBar(binding.toolbar)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        supportActionBar?.title = getString(R.string.pref_plugin_virtualcamera)

        deviceId = intent.getStringExtra("deviceId")
        if (deviceId == null) {
            Log.e(LOG_TAG, "No device ID provided")
            finish()
            return
        }

        setupUI()
        checkPermissions()
    }

    override fun onResume() {
        super.onResume()
        loadDevice()
    }

    override fun onPause() {
        super.onPause()
        if (isStreaming) {
            stopStreaming()
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        cameraStreamer?.stop()
    }

    private fun loadDevice() {
        val kdeConnect = KdeConnect.getInstance()
        device = kdeConnect.getDevice(deviceId)
        
        if (device == null) {
            Log.e(LOG_TAG, "Device not found: $deviceId")
            finish()
            return
        }

        plugin = device?.getPlugin(VirtualCameraPlugin::class.java)
        if (plugin == null) {
            Log.e(LOG_TAG, "Could not find VirtualCameraPlugin for device $deviceId")
            finish()
            return
        }
        updateUI()
    }

    private fun setupUI() {
        binding.startButton.setOnClickListener {
            if (isStreaming) {
                stopStreaming()
            } else {
                startStreaming()
            }
        }

        binding.switchCameraButton.setOnClickListener {
            cameraStreamer?.switchCamera()
        }

        binding.switchCameraButton.visibility = View.GONE
        binding.streamingStatus.text = getString(R.string.virtualcamera_status_idle)
    }

    // Fixed settings: 720p 24fps for optimal performance
    private val fixedWidth = 1280
    private val fixedHeight = 720
    private val fixedFps = 24
    private val jpegQuality = 70  // Lower quality for efficiency


    private fun updateUI() {
        val connected = device?.isReachable == true
        binding.startButton.isEnabled = connected
        
        if (!connected) {
            binding.streamingStatus.text = getString(R.string.virtualcamera_status_disconnected)
        }
    }

    private fun checkPermissions() {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) 
            != PackageManager.PERMISSION_GRANTED) {
            ActivityCompat.requestPermissions(
                this,
                arrayOf(Manifest.permission.CAMERA),
                CAMERA_PERMISSION_REQUEST
            )
        } else {
            initializeCamera()
        }
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == CAMERA_PERMISSION_REQUEST) {
            if (grantResults.isNotEmpty() && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
                initializeCamera()
            } else {
                Toast.makeText(this, R.string.virtualcamera_permission_camera, Toast.LENGTH_LONG).show()
                finish()
            }
        }
    }

    private fun initializeCamera() {
        cameraStreamer = CameraStreamer(
            context = this,
            lifecycleOwner = this,
            onFrameReady = { jpegData ->
                plugin?.sendFrame(jpegData)
            }
        )
        cameraStreamer?.previewView = binding.cameraPreview
        reconfigureCameraStreamer()
    }

    private fun reconfigureCameraStreamer() {
        cameraStreamer?.configure(
            width = fixedWidth,
            height = fixedHeight,
            fps = fixedFps,
            quality = jpegQuality,
            frontCamera = false
        )
    }

    private fun startStreaming() {
        if (device?.isReachable != true) {
            Toast.makeText(this, R.string.virtualcamera_status_disconnected, Toast.LENGTH_SHORT).show()
            return
        }

        val camera = if (cameraStreamer?.isStreaming() == true) "front" else "back"

        // Reconfigure camera streamer with fixed settings
        reconfigureCameraStreamer()

        // Notify the desktop that we're starting to stream
        plugin?.startStreaming(camera, "720p", fixedFps)
        
        cameraStreamer?.start()
        isStreaming = true
        
        binding.startButton.text = getString(R.string.virtualcamera_stop)
        binding.switchCameraButton.visibility = View.VISIBLE
        binding.streamingStatus.text = getString(R.string.virtualcamera_status_streaming)
        
        // Keep screen on while streaming
        window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }

    private fun stopStreaming() {
        cameraStreamer?.stop()
        isStreaming = false
        
        binding.startButton.text = getString(R.string.virtualcamera_start)
        binding.switchCameraButton.visibility = View.GONE
        binding.streamingStatus.text = getString(R.string.virtualcamera_status_idle)
        
        window.clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }

    override fun onSupportNavigateUp(): Boolean {
        onBackPressed()
        return true
    }

    companion object {
        private const val LOG_TAG = "VirtualCameraActivity"
        private const val CAMERA_PERMISSION_REQUEST = 1001
    }
}
