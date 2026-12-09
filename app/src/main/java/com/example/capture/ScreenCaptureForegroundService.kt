package com.example.capture

import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.content.res.Configuration
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import com.example.AstraApplication
import com.example.MainActivity
import com.example.R
import com.example.core.security.SensitiveDataRedactor

/**
 * Foreground service hosting the MediaProjection session (required by Android 10–16+).
 * Displays a persistent, transparent notification with an immediate Stop action.
 */
class ScreenCaptureForegroundService : Service() {

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val app = application as? AstraApplication
        val captureManager = app?.container?.screenCaptureManager

        if (intent == null) {
            stopSelf()
            return START_NOT_STICKY
        }

        when (intent.action) {
            ACTION_STOP -> {
                captureManager?.stopSession(stopService = false)
                app?.container?.assistantController?.onCaptureStoppedExternally()
                runCatching { stopForeground(STOP_FOREGROUND_REMOVE) }
                stopSelf()
                return START_NOT_STICKY
            }

            ACTION_START -> {
                val resultCode = intent.getIntExtra(EXTRA_RESULT_CODE, Activity.RESULT_CANCELED)
                @Suppress("DEPRECATION")
                val dataIntent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    intent.getParcelableExtra(EXTRA_DATA_INTENT, Intent::class.java)
                } else {
                    intent.getParcelableExtra(EXTRA_DATA_INTENT)
                }

                if (resultCode != Activity.RESULT_OK || dataIntent == null || captureManager == null) {
                    stopSelf()
                    return START_NOT_STICKY
                }

                val promoted = runCatching {
                    ensureChannel()
                    val notification = buildNotification()
                    val serviceType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
                    } else {
                        0
                    }
                    ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, serviceType)
                    true
                }.getOrElse { err ->
                    SensitiveDataRedactor.safeLogError(TAG, "Failed to start MediaProjection foreground service", err)
                    captureManager.reportStartError(
                        "Android could not start screen capture foreground service (${err.javaClass.simpleName}). Please retry from the Astra app."
                    )
                    false
                }

                if (!promoted) {
                    stopSelf()
                    return START_NOT_STICKY
                }

                val started = captureManager.startSession(resultCode, dataIntent)
                if (!started) {
                    runCatching { stopForeground(STOP_FOREGROUND_REMOVE) }
                    stopSelf()
                }
            }

            else -> {
                stopSelf()
            }
        }
        return START_NOT_STICKY
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        val app = application as? AstraApplication
        app?.container?.screenCaptureManager?.stopSession(stopService = false)
        app?.container?.assistantController?.onCaptureStoppedExternally()
        runCatching { stopForeground(STOP_FOREGROUND_REMOVE) }
        stopSelf()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        val app = application as? AstraApplication
        app?.container?.screenCaptureManager?.handleDisplayConfigurationChanged()
    }

    override fun onDestroy() {
        val app = application as? AstraApplication
        app?.container?.screenCaptureManager?.stopSession(stopService = false)
        super.onDestroy()
    }

    private fun ensureChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            val channel = NotificationChannel(
                CHANNEL_ID,
                getString(R.string.notification_channel_capture),
                NotificationManager.IMPORTANCE_LOW
            )
            nm.createNotificationChannel(channel)
        }
    }

    private fun buildNotification(): Notification {
        val openAppIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val stopIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, ScreenCaptureForegroundService::class.java).apply { action = ACTION_STOP },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle(getString(R.string.notification_capture_title))
            .setContentText(getString(R.string.notification_capture_body))
            .setOngoing(true)
            .setContentIntent(openAppIntent)
            .addAction(0, getString(R.string.action_stop_capture), stopIntent)
            .build()
    }

    companion object {
        private const val TAG = "ScreenCaptureFGS"
        private const val CHANNEL_ID = "astra_screen_capture_channel"
        private const val NOTIFICATION_ID = 4101
        const val ACTION_START = "com.example.capture.ACTION_START"
        const val ACTION_STOP = "com.example.capture.ACTION_STOP"
        const val EXTRA_RESULT_CODE = "extra_result_code"
        const val EXTRA_DATA_INTENT = "extra_data_intent"

        fun start(context: Context, resultCode: Int, data: Intent): Boolean {
            val intent = Intent(context, ScreenCaptureForegroundService::class.java).apply {
                action = ACTION_START
                putExtra(EXTRA_RESULT_CODE, resultCode)
                putExtra(EXTRA_DATA_INTENT, data)
            }
            return runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    context.startForegroundService(intent)
                } else {
                    context.startService(intent)
                }
                true
            }.getOrElse { err ->
                SensitiveDataRedactor.safeLogError(TAG, "startForegroundService rejected", err)
                false
            }
        }

        fun stop(context: Context) {
            runCatching {
                context.stopService(Intent(context, ScreenCaptureForegroundService::class.java))
            }
        }
    }
}
