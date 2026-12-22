package com.trailbook

import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import com.trailbook.app.App
import org.maplibre.compose.map.ProvideDesktopMapPresentationHost
import org.maplibre.compose.map.rememberDesktopAwtMapPresentationHost

fun main() = application {
    Window(onCloseRequest = ::exitApplication, title = "TrailBook") {
        ProvideDesktopMapPresentationHost(host = rememberDesktopAwtMapPresentationHost(window)) {
            App()
        }
    }
}
