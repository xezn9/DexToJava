package com.xezn.imageresizer

import androidx.compose.animation.core.Animatable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.geometry.Offset

/** حالة واجهة "ثيم التطبيق" */
class ThemeStudioState {
    var visible by mutableStateOf(false)
        private set
    var mounted by mutableStateOf(false)
    var origin = Offset.Zero
        private set
    val progress = Animatable(0f)

    fun open(from: Offset) {
        origin = from
        mounted = true
        visible = true
    }

    fun close() {
        visible = false
    }
}

val LocalThemeStudio = staticCompositionLocalOf<ThemeStudioState?> { null }
