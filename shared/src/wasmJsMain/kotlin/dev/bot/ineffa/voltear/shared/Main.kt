package dev.bot.ineffa.voltear.shared

import androidx.compose.ui.window.ComposeViewport
import androidx.compose.ui.ExperimentalComposeUiApi

@OptIn(ExperimentalComposeUiApi::class)
fun main() {
    ComposeViewport {
        VoltEarApp(WebMidiTransport(), WebPlatformServices())
    }
}
