package com.zoya.ai.service

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.graphics.Bitmap
import android.os.Build
import android.view.Display
import android.view.accessibility.AccessibilityEvent
import androidx.annotation.RequiresApi
import java.io.File
import java.io.FileOutputStream

/**
 * Optional Android Accessibility Service for user-authorized screenshot capture (API 30+)
 * and global navigation actions (Home, Back, Recents). Never simulates or bypasses OS consent.
 */
class ZoyaAccessibilityService : AccessibilityService() {

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // ZOYA does not read screen contents or inspect third-party app windows.
    }

    override fun onInterrupt() = Unit

    override fun onDestroy() {
        if (instance === this) {
            instance = null
        }
        super.onDestroy()
    }

    @RequiresApi(Build.VERSION_CODES.R)
    fun captureScreenshotToCache(
        context: Context,
        onComplete: (success: Boolean, detail: String) -> Unit
    ) {
        try {
            takeScreenshot(
                Display.DEFAULT_DISPLAY,
                context.mainExecutor,
                object : TakeScreenshotCallback {
                    override fun onSuccess(screenshot: ScreenshotResult) {
                        var hwBitmap: Bitmap? = null
                        var softBitmap: Bitmap? = null
                        try {
                            hwBitmap = Bitmap.wrapHardwareBuffer(
                                screenshot.hardwareBuffer,
                                screenshot.colorSpace
                            )
                            if (hwBitmap == null) {
                                onComplete(false, "Screenshot bitmap buffer was empty.")
                                return
                            }
                            softBitmap = hwBitmap.copy(Bitmap.Config.ARGB_8888, false)
                            val outFile = File(context.cacheDir, "zoya_screenshot_latest.png")
                            FileOutputStream(outFile).use { stream ->
                                softBitmap.compress(Bitmap.CompressFormat.PNG, 95, stream)
                            }
                            onComplete(true, outFile.name)
                        } catch (ex: Exception) {
                            onComplete(false, ex.message ?: "Failed to save screenshot")
                        } finally {
                            softBitmap?.recycle()
                            hwBitmap?.recycle()
                            screenshot.hardwareBuffer.close()
                        }
                    }

                    override fun onFailure(errorCode: Int) {
                        val reason = when (errorCode) {
                            ERROR_TAKE_SCREENSHOT_INTERNAL_ERROR -> "Internal screenshot error"
                            ERROR_TAKE_SCREENSHOT_NO_ACCESSIBILITY_ACCESS -> "Accessibility permission unavailable"
                            ERROR_TAKE_SCREENSHOT_INTERVAL_TIME_SHORT -> "Wait a second before taking another screenshot"
                            ERROR_TAKE_SCREENSHOT_INVALID_DISPLAY -> "Display unavailable"
                            ERROR_TAKE_SCREENSHOT_SECURE_WINDOW -> "Blocked by secure window"
                            else -> "Screenshot error code $errorCode"
                        }
                        onComplete(false, reason)
                    }
                }
            )
        } catch (ex: Exception) {
            onComplete(false, ex.message ?: "Screenshot failed")
        }
    }

    companion object {
        @Volatile
        var instance: ZoyaAccessibilityService? = null
            private set
    }
}
