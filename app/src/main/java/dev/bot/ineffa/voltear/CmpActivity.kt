package dev.bot.ineffa.voltear

import android.content.Intent
import android.hardware.usb.UsbManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import dev.bot.ineffa.voltear.shared.AndroidMidiTransport
import dev.bot.ineffa.voltear.shared.AndroidPlatformServices
import dev.bot.ineffa.voltear.shared.VoltEarApp

/** Sole Android entry point hosting the Compose Multiplatform VoltEar app. */
class CmpActivity : ComponentActivity() {
    private val appActive = mutableStateOf(false)
    private val usbAttachSignal = mutableIntStateOf(0)

    private lateinit var transport: AndroidMidiTransport
    private lateinit var platform: AndroidPlatformServices

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (intent?.action == UsbManager.ACTION_USB_DEVICE_ATTACHED) {
            usbAttachSignal.intValue = 1
        }
        transport = AndroidMidiTransport(applicationContext)
        platform = AndroidPlatformServices(applicationContext)
        setContent {
            val darkTheme = isSystemInDarkTheme()
            val view = LocalView.current
            if (!view.isInEditMode) {
                SideEffect {
                    val controller = WindowCompat.getInsetsController(window, view)
                    controller.isAppearanceLightStatusBars = !darkTheme
                    controller.isAppearanceLightNavigationBars = !darkTheme
                }
            }
            VoltEarApp(
                transport = transport,
                platform = platform,
                appActive = appActive.value,
                usbAttachSignal = usbAttachSignal.intValue,
            )
        }
    }

    override fun onStart() {
        super.onStart()
        appActive.value = true
    }

    override fun onStop() {
        appActive.value = false
        super.onStop()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (intent.action == UsbManager.ACTION_USB_DEVICE_ATTACHED) {
            usbAttachSignal.intValue += 1
        }
    }

    override fun onDestroy() {
        if (::transport.isInitialized) {
            transport.dispose()
        }
        super.onDestroy()
    }
}
