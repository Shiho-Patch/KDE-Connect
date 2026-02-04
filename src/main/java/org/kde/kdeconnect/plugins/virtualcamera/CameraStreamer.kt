/*
 * SPDX-FileCopyrightText: 2024 KDE Connect Developers
 *
 * SPDX-License-Identifier: GPL-2.0-only OR GPL-3.0-only OR LicenseRef-KDE-Accepted-GPL
 */
package org.kde.kdeconnect.plugins.virtualcamera

import android.content.Context
import android.graphics.ImageFormat
import android.graphics.Rect
import android.graphics.YuvImage
import android.util.Log
import android.util.Size
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleOwner
import java.io.ByteArrayOutputStream
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/**
 * Handles camera capture and MJPEG encoding for streaming.
 */
class CameraStreamer(
    private val context: Context,
    private val lifecycleOwner: LifecycleOwner,
    private val onFrameReady: (ByteArray) -> Unit
) {
    private var cameraProvider: ProcessCameraProvider? = null
    private var imageAnalyzer: ImageAnalysis? = null
    private var cameraExecutor: ExecutorService? = null
    
    private val isRunning = AtomicBoolean(false)
    private val lastFrameTime = AtomicLong(0)
    
    private var targetWidth = 1280
    private var targetHeight = 720
    private var targetFps = 15
    private var jpegQuality = 80
    private var useFrontCamera = false
    
    var previewView: PreviewView? = null

    fun configure(
        width: Int = 1280,
        height: Int = 720,
        fps: Int = 15,
        quality: Int = 80,
        frontCamera: Boolean = false
    ) {
        targetWidth = width
        targetHeight = height
        targetFps = fps
        jpegQuality = quality
        useFrontCamera = frontCamera
    }

    fun start() {
        if (isRunning.get()) {
            Log.w(LOG_TAG, "Camera streamer already running")
            return
        }

        cameraExecutor = Executors.newSingleThreadExecutor()
        
        val cameraProviderFuture = ProcessCameraProvider.getInstance(context)
        cameraProviderFuture.addListener({
            try {
                cameraProvider = cameraProviderFuture.get()
                bindCameraUseCases()
                isRunning.set(true)
            } catch (e: Exception) {
                Log.e(LOG_TAG, "Failed to start camera", e)
            }
        }, ContextCompat.getMainExecutor(context))
    }

    private fun bindCameraUseCases() {
        val provider = cameraProvider ?: return
        
        // Unbind any existing use cases
        provider.unbindAll()

        // Camera selector
        val cameraSelector = if (useFrontCamera) {
            CameraSelector.DEFAULT_FRONT_CAMERA
        } else {
            CameraSelector.DEFAULT_BACK_CAMERA
        }

        // Preview use case (optional, for UI feedback)
        val preview = previewView?.let {
            Preview.Builder()
                .setTargetResolution(Size(targetWidth, targetHeight))
                .build()
                .also { preview ->
                    preview.setSurfaceProvider(it.surfaceProvider)
                }
        }

        // Image analysis for frame capture
        imageAnalyzer = ImageAnalysis.Builder()
            .setTargetResolution(Size(targetWidth, targetHeight))
            .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
            .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_YUV_420_888)
            .build()
            .also { analysis ->
                analysis.setAnalyzer(cameraExecutor!!) { imageProxy ->
                    processFrame(imageProxy)
                }
            }

        try {
            if (preview != null) {
                provider.bindToLifecycle(lifecycleOwner, cameraSelector, preview, imageAnalyzer)
            } else {
                provider.bindToLifecycle(lifecycleOwner, cameraSelector, imageAnalyzer)
            }
            Log.i(LOG_TAG, "Camera bound successfully")
        } catch (e: Exception) {
            Log.e(LOG_TAG, "Failed to bind camera use cases", e)
        }
    }

    private fun processFrame(imageProxy: ImageProxy) {
        if (!isRunning.get()) {
            imageProxy.close()
            return
        }

        // Frame rate limiting
        val now = System.currentTimeMillis()
        val frameInterval = 1000L / targetFps
        val elapsed = now - lastFrameTime.get()
        
        if (elapsed < frameInterval) {
            imageProxy.close()
            return
        }
        lastFrameTime.set(now)

        try {
            // Convert YUV to JPEG
            val jpegData = yuvToJpeg(imageProxy)
            if (jpegData != null) {
                onFrameReady(jpegData)
            }
        } catch (e: Exception) {
            Log.e(LOG_TAG, "Error processing frame", e)
        } finally {
            imageProxy.close()
        }
    }

    private fun yuvToJpeg(imageProxy: ImageProxy): ByteArray? {
        val yBuffer = imageProxy.planes[0].buffer
        val uBuffer = imageProxy.planes[1].buffer
        val vBuffer = imageProxy.planes[2].buffer

        val ySize = yBuffer.remaining()
        val uSize = uBuffer.remaining()
        val vSize = vBuffer.remaining()

        val nv21 = ByteArray(ySize + uSize + vSize)

        // Copy Y plane
        yBuffer.get(nv21, 0, ySize)

        // NV21 format: Y plane followed by interleaved VU
        // ImageProxy gives us YUV_420_888 which may have different plane arrangements
        val uvPixelStride = imageProxy.planes[1].pixelStride
        
        if (uvPixelStride == 1) {
            // Planar format - need to interleave U and V
            val uvSize = imageProxy.width * imageProxy.height / 4
            val uBytes = ByteArray(uSize)
            val vBytes = ByteArray(vSize)
            uBuffer.get(uBytes)
            vBuffer.get(vBytes)
            
            for (i in 0 until uvSize) {
                nv21[ySize + i * 2] = vBytes[i]
                nv21[ySize + i * 2 + 1] = uBytes[i]
            }
        } else {
            // Semi-planar format (already interleaved)
            vBuffer.get(nv21, ySize, vSize)
        }

        val yuvImage = YuvImage(
            nv21,
            ImageFormat.NV21,
            imageProxy.width,
            imageProxy.height,
            null
        )

        val outputStream = ByteArrayOutputStream()
        yuvImage.compressToJpeg(
            Rect(0, 0, imageProxy.width, imageProxy.height),
            jpegQuality,
            outputStream
        )

        return outputStream.toByteArray()
    }

    fun switchCamera() {
        useFrontCamera = !useFrontCamera
        if (isRunning.get()) {
            bindCameraUseCases()
        }
    }

    fun stop() {
        isRunning.set(false)
        cameraProvider?.unbindAll()
        cameraProvider = null
        imageAnalyzer = null
        cameraExecutor?.shutdown()
        cameraExecutor = null
        Log.i(LOG_TAG, "Camera streamer stopped")
    }

    fun isStreaming(): Boolean = isRunning.get()

    companion object {
        private const val LOG_TAG = "CameraStreamer"
    }
}
