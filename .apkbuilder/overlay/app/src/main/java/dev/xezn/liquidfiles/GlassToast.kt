package dev.xezn.liquidfiles

import androidx.compose.animation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kyant.shapes.Capsule
import io.github.neoruaa.glasmio.glass.GlassSurface
import io.github.neoruaa.glasmio.glass.render.Backdrop
import kotlinx.coroutines.delay

/** رسالة قصيرة بزجاج liquid glass بدل Toast مال النظام */
object GlassToast {
    private class Message(val text: String)
    private var current by mutableStateOf<Message?>(null)

    fun show(text: String) { current = Message(text) }

    @Composable
    fun Host(backdrop: Backdrop, modifier: Modifier = Modifier) {
        val message = current
        var last by remember { mutableStateOf("") }
        if (message != null) last = message.text
        LaunchedEffect(message) {
            if (message != null) {
                delay(2200)
                current = null
            }
        }
        AnimatedVisibility(
            message != null, modifier,
            enter = fadeIn() + scaleIn(initialScale = .8f),
            exit = fadeOut() + scaleOut(targetScale = .8f),
        ) {
            GlassSurface(backdrop = backdrop, shape = Capsule()) {
                Text(
                    last, Modifier.padding(horizontal = 22.dp, vertical = 12.dp),
                    color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold,
                )
            }
        }
    }
}
