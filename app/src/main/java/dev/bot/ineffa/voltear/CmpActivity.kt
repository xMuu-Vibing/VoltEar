package dev.bot.ineffa.voltear

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import dev.bot.ineffa.voltear.shared.AndroidMidiTransport
import dev.bot.ineffa.voltear.shared.VoltEarApp

/** First CMP Android entry point. The previous Android screen remains available in MainActivity. */
class CmpActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val transport = AndroidMidiTransport(applicationContext)
        setContent { VoltEarApp(transport, BuildConfig.VERSION_NAME + "（" + BuildConfig.VERSION_CODE + "）") }
    }
}
