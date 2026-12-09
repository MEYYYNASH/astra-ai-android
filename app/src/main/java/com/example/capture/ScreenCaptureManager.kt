package com.example.capture

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Handler
import android.os.HandlerThread
import android.util.DisplayMetrics
import android.view.WindowManager
import com.example.core.security.SensitiveDataRedactor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume
import kotlinx.coroutines.suspendCancellableCoroutine

data class CaptureSessionState(
    val isActive: Boolean = false,
    val isPaused: Boolean = false,
    val width: Int = 0,
    val height: Int = 0,
    val densityDpi: Int = 0,
    val lastError: String? = null
)

/**
 * Manages user-authorized Android MediaProjection sessions with VirtualDisplay + ImageReader.
 * Uses on-demand capture by default, handles screen rotation/resizing, pauses cleanly,
 * and tears down all native resources immediately on stop or permission revocation.
 */
class ScreenCaptureManager(private val context: Context) {

    private val _state = MutableStateFlow(CaptureSessionState())
    val state: StateFlow<CaptureSessionState> = _state.asStateFlow()

    private var mediaProjection: MediaProjection? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var imageReader: ImageReader? = null
    private var captureThread: HandlerThread? = null
    private var captureHandler: Handler? = null

    private val projectionCallback = object : MediaProjection.Callback() {
        override fun onStop() {
            SensitiveDataRedactor.safeLogDebug(TAG, "MediaProjection revoked or stopped by system.")
            releaseResources(errorMessage = "Screen capture permission was revoked or ended.")
        }

        override fun onCapturedContentResize(width: Int, height: Int) {
            if (width > 0 && height > 0 && _state.value.isActive) {
                recreatePipelineForDimensions(width, height, _state.value.densityDpi.coerceAtLeast(160))
            }
        }
    }

    fun createConsentIntent(): Intent {
        val manager = context.getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        return manager.createScreenCaptureIntent()
    }

    fun startSession(resultCode: Int, data: Intent): Boolean {
        stopSession()
        return runCatching {
            val manager = context.getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
            val projection = manager.getMediaProjection(resultCode, data)
                ?: throw IllegalStateException("MediaProjection token was null.")

            val thread = HandlerThread("AstraCaptureThread").apply { start() }
            val handler = Handler(thread.looper)
            captureThread = thread
            captureHandler = handler
            mediaProjection = projection

            projection.registerCallback(projectionCallback, handler)

            val metrics = currentDisplayMetrics()
            recreatePipelineForDimensions(metrics.widthPixels, metrics.heightPixels, metrics.densityDpi)

            _state.value = CaptureSessionState(
                isActive = true,
                isPaused = false,
                width = metrics.widthPixels,
                height = metrics.heightPixels,
                densityDpi = metrics.densityDpi,
                lastError = null
            )
            true
        }.getOrElse { err ->
            SensitiveDataRedactor.safeLogError(TAG, "Failed to start MediaProjection", err)
            releaseResources(errorMessage = "Unable to start screen capture: ${err.localizedMessage}")
            false
        }
    }

    fun pauseSession() {
        if (_state.value.isActive) {
            _state.value = _state.value.copy(isPaused = true)
        }
    }

    fun resumeSession() {
        if (_state.value.isActive) {
            _state.value = _state.value.copy(isPaused = false, lastError = null)
        }
    }

    fun handleDisplayConfigurationChanged() {
        if (!_state.value.isActive) return
        val metrics = currentDisplayMetrics()
        if (metrics.widthPixels != _state.value.width || metrics.heightPixels != _state.value.height) {
            recreatePipelineForDimensions(metrics.widthPixels, metrics.heightPixels, metrics.densityDpi)
        }
    }

    /**
     * Captures a single on-demand frame from the active ImageReader.
     * Caller owns and must recycle the returned Bitmap when finished.
     */
    suspend fun captureSingleFrame(): Result<Bitmap> = withContext(Dispatchers.Default) {
        val current = _state.value
        if (!current.isActive || mediaProjection == null) {
            return@withContext Result.failure(IllegalStateException("Screen capture session is not active."))
        }
        if (current.isPaused) {
            return@withContext Result.failure(IllegalStateException("Screen capture is paused. Resume to scan."))
        }
        handleDisplayConfigurationChanged()
        val reader = imageReader
            ?: return@withContext Result.failure(IllegalStateException("Capture image pipeline unavailable."))

        // Try immediate latest frame first
        acquireBitmapFromReader(reader)?.let { return@withContext Result.success(it) }

        // Wait briefly for next rendered frame
        val waited = withTimeoutOrNull(2500L) {
            suspendCancellableCoroutine<Bitmap?> { cont ->
                reader.setOnImageAvailableListener({ r ->
                    val bmp = acquireBitmapFromReader(r)
                    if (bmp != null) {
                        r.setOnImageAvailableListener(null, null)
                        if (cont.isActive) cont.resume(bmp)
                    }
                }, captureHandler)
                cont.invokeOnCancellation {
                    runCatching { reader.setOnImageAvailableListener(null, null) }
                }
            }
        }
        if (waited != null) {
            Result.success(waited)
        } else {
            Result.failure(IllegalStateException("No frame available yet. Ensure screen content is visible and retry."))
        }
    }

    fun stopSession() {
        releaseResources(errorMessage = null)
    }

    private fun recreatePipelineForDimensions(width: Int, height: Int, densityDpi: Int) {
        val safeW = width.coerceAtLeast(320)
        val safeH = height.coerceAtLeast(320)
        runCatching { virtualDisplay?.release() }
        runCatching { imageReader?.close() }

        val reader = ImageReader.newInstance(safeW, safeH, PixelFormat.RGBA_8888, 2)
        imageReader = reader
        virtualDisplay = mediaProjection?.createVirtualDisplay(
            "AstraVirtualDisplay",
            safeW,
            safeH,
            densityDpi.coerceAtLeast(160),
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
            reader.surface,
            null,
            captureHandler
        )
        _state.value = _state.value.copy(width = safeW, height = safeH, densityDpi = densityDpi)
    }

    private fun acquireBitmapFromReader(reader: ImageReader): Bitmap? {
        val image = runCatching { reader.acquireLatestImage() }.getOrNull() ?: return null
        return try {
            val plane = image.planes[0]
            val buffer = plane.buffer
            val pixelStride = plane.pixelStride
            val rowStride = plane.rowStride
            val rowPadding = rowStride - pixelStride * image.width
            val paddedWidth = image.width + rowPadding / pixelStride
            val fullBitmap = Bitmap.createBitmap(paddedWidth, image.height, Bitmap.Config.ARGB_8888)
            fullBitmap.copyPixelsFromBuffer(buffer)
            if (paddedWidth == image.width) {
                fullBitmap
            } else {
                val cropped = Bitmap.createBitmap(fullBitmap, 0, 0, image.width, image.height)
                fullBitmap.recycle()
                cropped
            }
        } catch (e: Exception) {
            SensitiveDataRedactor.safeLogError(TAG, "Frame decode failed", e)
            null
        } finally {
            image.close()
        }
    }

    private fun releaseResources(errorMessage: String?) {
        runCatching { imageReader?.setOnImageAvailableListener(null, null) }
        runCatching { virtualDisplay?.release() }
        virtualDisplay = null
        runCatching { imageReader?.close() }
        imageReader = null
        runCatching {
            mediaProjection?.unregisterCallback(projectionCallback)
            mediaProjection?.stop()
        }
        mediaProjection = null
        runCatching { captureThread?.quitSafely() }
        captureThread = null
        captureHandler = null

        _state.value = CaptureSessionState(
            isActive = false,
            isPaused = false,
            lastError = errorMessage
        )
    }

    private fun currentDisplayMetrics(): DisplayMetrics {
        val wm = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
        val metrics = DisplayMetrics()
        val bounds = wm.currentWindowMetrics.bounds
        metrics.widthPixels = bounds.width()
        metrics.heightPixels = bounds.height()
        metrics.densityDpi = context.resources.displayMetrics.densityDpi
        return metrics
    }

    companion object {
        private const val TAG = "ScreenCaptureManager"
    }
}
