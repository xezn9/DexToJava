package dev.xezn.liquidfiles

import androidx.compose.runtime.*
import androidx.compose.ui.text.input.TextFieldValue
import io.github.neoruaa.glasmio.ui.GlasmioAlertButtonRole
import io.github.neoruaa.glasmio.ui.GlasmioAlertButtonSpec
import io.github.neoruaa.glasmio.ui.GlasmioAlertDialog
import io.github.neoruaa.glasmio.ui.GlasmioAlertFieldGroup
import io.github.neoruaa.glasmio.ui.GlasmioAlertTextField
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

private class Request(val error: NeedPassword, val answer: CompletableDeferred<String?> = CompletableDeferred())

private var request by mutableStateOf<Request?>(null)
private val asking = Mutex()

/** ينفذ ‎block، وإذا احتاج كلمة سر يطلبها ويعيد. الإلغاء يوقف العملية */
suspend fun <T> withPassword(block: suspend () -> T): T {
    while (true) {
        try {
            return block()
        } catch (e: NeedPassword) {
            asking.withLock {
                if (!e.wrong && Archive.passwords.containsKey(e.archive)) return@withLock
                val current = Request(e)
                request = current
                try {
                    val password = current.answer.await() ?: throw CancellationException("ألغيت")
                    Archive.passwords[e.archive] = password.toCharArray()
                } finally {
                    request = null
                }
            }
        }
    }
}

@Composable
fun PasswordDialog() {
    val current = request
    var text by remember(current) { mutableStateOf(TextFieldValue("")) }
    GlasmioAlertDialog(
        visible = current != null,
        onDismissRequest = { current?.answer?.complete(null) },
        title = if (current?.error?.wrong == true) "كلمة السر غلط" else "كلمة سر الأرشيف",
        buttons = listOf(
            GlasmioAlertButtonSpec("إلغاء", { current?.answer?.complete(null) }, GlasmioAlertButtonRole.Cancel),
            GlasmioAlertButtonSpec("فتح", { if (text.text.isNotEmpty()) current?.answer?.complete(text.text) }),
        ),
    ) {
        GlasmioAlertFieldGroup {
            GlasmioAlertTextField(text, { text = it })
        }
    }
}
