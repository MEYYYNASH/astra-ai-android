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
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.util.DisplayMetrics
import android.view.Display
import android.view.WindowManager
import com.example.core.security.SensitiveDataRedactor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.resume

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
 *
 * Android 14/15/16 safety rules enforced here:
 * 1. MediaProjection.Callback is registered BEFORE createVirtualDisplay().
 * 2. createVirtualDisplay() is called AT MOST ONCE per MediaProjection token; subsequent
 *    rotation / single-app window resizes reuse virtualDisplay.resize() + virtualDisplay.surface.
 * 3. All VirtualDisplay / ImageReader mutations are guarded by [pipelineLock] and runCatching
 *    so callback threads never crash the app.
 * 4. Display metrics are resolved safely without requiring a visual Activity Context.
 */
class ScreenCaptureManager(private val context: Context) {

    private val _state = MutableStateFlow(CaptureSessionState())
    val state: StateFlow<CaptureSessionState> = _state.asStateFlow()

    private val pipelineLock = Any()

    private var mediaProjection: MediaProjection? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var imageReader: ImageReader? = null
    private var captureThread: HandlerThread? = null
    private var captureHandler: Handler? = null

    private val projectionCallback = object : MediaProjection.Callback() {
        override fun onStop() {
            SensitiveDataRedactor.safeLogDebug(TAG, "MediaProjection revoked or stopped by system.")
            runCatching {
                releaseResources(
                    errorMessage = "Screen sharing ended. Tap Start Capture to share again.",
                    stopService = true
                )
            }
        }

        override fun onCapturedContentResize(width: Int, height: Int) {
            runCatching {
                if (width > 0 && height > 0 && _state.value.isActive) {
                    val dpi = _state.value.densityDpi.coerceAtLeast(160)
                    resizeExistingPipeline(width, height, dpi)
                }
            }.onFailure { err ->
                SensitiveDataRedactor.safeLogError(TAG, "Failed to resize capture pipeline", err)
            }
        }

        override fun onCapturedContentVisibilityChanged(isVisible: Boolean) {
            SensitiveDataRedactor.safeLogDebug(TAG, "Captured content visibility changed: $isVisible")
        }
    }

    fun createConsentIntent(): Intent {
        val manager = context.getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        return manager.createScreenCaptureIntent()
    }

    fun reportStartError(message: String) {
        releaseResources(errorMessage = message, stopService = false)
    }

    fun startSession(resultCode: Int, data: Intent): Boolean {
        releaseResources(errorMessage = null, stopService = false)
        return runCatching {
            val manager = context.getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
            val projection = manager.getMediaProjection(resultCode, data)
                ?: throw IllegalStateException("MediaProjection token was null.")

            val thread = HandlerThread("AstraCaptureThread").apply { start() }
            val handler = Handler(thread.looper)

            val metrics = currentDisplayMetrics()
            val safeW = metrics.widthPixels.coerceAtLeast(320)
            val safeH = metrics.heightPixels.coerceAtLeast(320)
            val safeDpi = metrics.densityDpi.coerceAtLeast(160)

            synchronized(pipelineLock) {
                captureThread = thread
                captureHandler = handler
                mediaProjection = projection

                // Required on Android 14+ BEFORE createVirtualDisplay()
                projection.registerCallback(projectionCallback, handler)

                val reader = ImageReader.newInstance(safeW, safeH, PixelFormat.RGBA_8888, 2)
                imageReader = reader
                virtualDisplay = projection.createVirtualDisplay(
                    "AstraVirtualDisplay",
                    safeW,
                    safeH,
                    safeDpi,
                    DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
                    reader.surface,
                    null,
                    handler
                )
            }

            _state.value = CaptureSessionState(
                isActive = true,
                isPaused = false,
                width = safeW,
                height = safeH,
                densityDpi = safeDpi,
                lastError = null
            )
            true
        }.getOrElse { err ->
            SensitiveDataRedactor.safeLogError(TAG, "Failed to start MediaProjection", err)
            releaseResources(
                errorMessage = "Unable to start screen capture: ${err.localizedMessage ?: err.javaClass.simpleName}",
                stopService = false
            )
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
        runCatching {
            val metrics = currentDisplayMetrics()
            if (metrics.widthPixels != _state.value.width || metrics.heightPixels != _state.value.height) {
                resizeExistingPipeline(metrics.widthPixels, metrics.heightPixels, metrics.densityDpi)
            }
        }.onFailure { err ->
            SensitiveDataRedactor.safeLogError(TAG, "Configuration resize skipped", err)
        }
    }

    /**
     * Captures a single on-demand frame from the active ImageReader.
     * Caller owns and must recycle the returned Bitmap when finished.
     */
    suspend fun captureSingleFrame(): Result<Bitmap> = withContext(Dispatchers.Default) {
        val current = _state.value
        if (!current.isActive) {
            return@withContext Result.failure(IllegalStateException("Screen capture session is not active."))
        }
        if (current.isPaused) {
            return@withContext Result.failure(IllegalStateException("Screen capture is paused. Resume to scan."))
        }

        val (reader, handler) = synchronized(pipelineLock) {
            if (mediaProjection == null || imageReader == null) {
                return@withContext Result.failure(IllegalStateException("Capture image pipeline unavailable."))
            }
            imageReader!! to captureHandler
        }

        // Try immediate latest frame first
        acquireBitmapFromReader(reader)?.let { return@withContext Result.success(it) }

        // Wait briefly for next rendered frame
        val waited = withTimeoutOrNull(2500L) {
            suspendCancellableCoroutine<Bitmap?> { cont ->
                val resumed = AtomicBoolean(false)
                val listenerSet = runCatching {
                    synchronized(pipelineLock) {
                        if (imageReader !== reader) return@runCatching false
                        reader.setOnImageAvailableListener({ r ->
                            val bmp = acquireBitmapFromReader(r)
                            if (bmp != null) {
                                runCatching { r.setOnImageAvailableListener(null, null) }
                                if (resumed.compareAndSet(false, true) && cont.isActive) {
                                    cont.resume(bmp)
                                } else {
                                    if (!bmp.isRecycled) bmp.recycle()
                                }
                            }
                        }, handler)
                        true
                    }
                }.getOrDefault(false)

                if (!listenerSet && resumed.compareAndSet(false, true) && cont.isActive) {
                    cont.resume(null)
                }

                cont.invokeOnCancellation {
                    runCatching {
                        synchronized(pipelineLock) {
                            if (imageReader === reader) {
                                reader.setOnImageAvailableListener(null, null)
                            }
                        }
                    }
                }
            }
        }
        if (waited != null) {
            Result.success(waited)
        } else {
            Result.failure(IllegalStateException("No frame available yet. Ensure screen content is visible and tap Scan again."))
        }
    }

    fun stopSession(stopService: Boolean = false) {
        releaseResources(errorMessage = null, stopService = stopService)
    }

    /**
     * Resizes the existing VirtualDisplay in place WITHOUT calling createVirtualDisplay() again.
     * On Android 14+ (API 34+), calling createVirtualDisplay() twice on one MediaProjection token
     * throws SecurityException.
     */
    private fun resizeExistingPipeline(width: Int, height: Int, densityDpi: Int) {
        val safeW = width.coerceAtLeast(320)
        val safeH = height.coerceAtLeast(320)
        val safeDpi = densityDpi.coerceAtLeast(160)

        synchronized(pipelineLock) {
            val vd = virtualDisplay ?: return
            if (mediaProjection == null) return
            if (_state.value.width == safeW && _state.value.height == safeH && imageReader != null) return

            val oldReader = imageReader
            val newReader = ImageReader.newInstance(safeW, safeH, PixelFormat.RGBA_8888, 2)
            try {
                oldReader?.setOnImageAvailableListener(null, null)
                vd.resize(safeW, safeH, safeDpi)
                vd.surface = newReader.surface
                imageReader = newReader
                runCatching { oldReader?.close() }
                _state.value = _state.value.copy(width = safeW, height = safeH, densityDpi = safeDpi)
            } catch (e: Exception) {
                runCatching { newReader.close() }
                SensitiveDataRedactor.safeLogError(TAG, "VirtualDisplay resize failed", e)
            }
        }
    }

    private fun acquireBitmapFromReader(reader: ImageReader): Bitmap? {
        synchronized(pipelineLock) {
            if (imageReader !== reader) return null
            val image = runCatching { reader.acquireLatestImage() }.getOrNull() ?: return null
            return try {
                val width = image.width
                val height = image.height
                val planes = image.planes
                if (width <= 0 || height <= 0 || planes.isEmpty()) return null

                val plane = planes[0]
                val buffer = plane.buffer ?: return null
                val pixelStride = plane.pixelStride
                val rowStride = plane.rowStride
                if (pixelStride <= 0 || rowStride < pixelStride * width) return null

                val rowPadding = rowStride - pixelStride * width
                val paddedWidth = width + rowPadding / pixelStride
                if (paddedWidth < width) return null

                buffer.rewind()
                val fullBitmap = Bitmap.createBitmap(paddedWidth, height, Bitmap.Config.ARGB_8888)
                fullBitmap.copyPixelsFromBuffer(buffer)
                if (paddedWidth == width) {
                    fullBitmap
                } else {
                    val cropped = Bitmap.createBitmap(fullBitmap, 0, 0, width, height)
                    fullBitmap.recycle()
                    cropped
                }
            } catch (e: Exception) {
                SensitiveDataRedactor.safeLogError(TAG, "Frame decode failed", e)
                null
            } finally {
                runCatching { image.close() }
            }
        }
    }

    private fun releaseResources(errorMessage: String?, stopService: Boolean) {
        synchronized(pipelineLock) {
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
        }

        _state.value = CaptureSessionState(
            isActive = false,
            isPaused = false,
            lastError = errorMessage
        )

        if (stopService) {
            ScreenCaptureForegroundService.stop(context)
        }
    }

    private fun currentDisplayMetrics(): DisplayMetrics {
        val metrics = DisplayMetrics()
        val resMetrics = context.resources.displayMetrics
        metrics.widthPixels = resMetrics.widthPixels.coerceAtLeast(320)
        metrics.heightPixels = resMetrics.heightPixels.coerceAtLeast(320)
        metrics.densityDpi = resMetrics.densityDpi.coerceAtLeast(160)

        runCatching {
            val dm = context.getSystemService(Context.DISPLAY_SERVICE) as? DisplayManager
            val defaultDisplay = dm?.getDisplay(Display.DEFAULT_DISPLAY)
            if (defaultDisplay != null) {
                val displayContext = context.createDisplayContext(defaultDisplay)
                val dmMetrics = displayContext.resources.displayMetrics
                if (dmMetrics.widthPixels > 0 && dmMetrics.heightPixels > 0) {
                    metrics.widthPixels = dmMetrics.widthPixels
                    metrics.heightPixels = dmMetrics.heightPixels
                    metrics.densityDpi = dmMetrics.densityDpi.coerceAtLeast(160)
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    val wm = displayContext.getSystemService(Context.WINDOW_SERVICE) as? WindowManager
                    val bounds = wm?.maximumWindowMetrics?.bounds
                    if (bounds != null && bounds.width() > 0 && bounds.height() > 0) {
                        metrics.widthPixels = bounds.width()
                        metrics.heightPixels = bounds.height()
                    }
                }
            }
        }
        return metrics
    }

    companion object {
        private const val TAG = "ScreenCaptureManager"
    }
}
