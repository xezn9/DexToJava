package dev.xezn.liquidfiles

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.LocalOverscrollFactory
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat
import kotlinx.coroutines.launch

/** حالة القائمة السفلية: ‎hidden من 0 (مفتوحة) إلى 1 (مخفية)، وما تنزل تحت الصفر أبداً */
class BottomMenuState {
    val hidden = Animatable(1f)

    /** بعد ما يبدي الإغلاق ما يصير أي سحب يقطعه، وإلا تبقى القائمة عالقة */
    var closing = false
        private set

    // بدون ارتداد: القائمة توصل مكانها وتوكف، فما يصير تمطط
    suspend fun show() {
        if (!closing) hidden.animateTo(0f, spring(dampingRatio = 1f, stiffness = 300f))
    }

    suspend fun hide() {
        closing = true
        hidden.animateTo(1f, tween(220, easing = FastOutSlowInEasing))
    }

    suspend fun drag(delta: Float) {
        if (!closing) hidden.snapTo((hidden.value + delta).coerceIn(0f, 1f))
    }
}

/** مكان فوق القائمة السفلية كلها، للقوائم اللي تنفتح من داخلها */
val LocalSheetOverlay = staticCompositionLocalOf<MutableState<(@Composable () -> Unit)?>?> { null }

/**
 * قائمة سفلية تنسحب لجوّه فقط. لفوق مقفولة على ارتفاعها الأصلي:
 * بدون تمدد ولا ارتداد.
 */
@Composable
fun BottomMenu(
    state: BottomMenuState,
    onDismiss: () -> Unit,
    locked: Boolean = false,
    content: @Composable ColumnScope.() -> Unit,
) {
    val scope = rememberCoroutineScope()
    var height by remember { mutableIntStateOf(1) }
    val dismiss by rememberUpdatedState(onDismiss)
    val isLocked by rememberUpdatedState(locked)

    fun drag(delta: Float) {
        scope.launch { state.drag(delta / height) }
    }

    fun settle(velocity: Float) {
        if (state.closing) return
        val value = state.hidden.value
        // أثناء الضغط أو الحذف ترجع لمكانها بدل ما تبقى نص مفتوحة
        if (!isLocked && value > 0f && (velocity > 1200f || value > 0.4f && velocity > -1200f)) dismiss()
        else scope.launch { state.show() }
    }

    // يربط تمرير المحتوى بسحب القائمة
    val connection = remember {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (available.y >= 0f || state.hidden.value == 0f) return Offset.Zero
                drag(available.y)
                return Offset(0f, available.y)
            }

            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                if (available.y > 0f && source == NestedScrollSource.UserInput) drag(available.y)
                return Offset(0f, available.y)
            }

            override suspend fun onPreFling(available: Velocity): Velocity {
                if (state.hidden.value == 0f) return Velocity.Zero
                settle(available.y)
                return available
            }

            override suspend fun onPostFling(consumed: Velocity, available: Velocity) = available
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        val view = LocalView.current
        val window = (view.parent as? DialogWindowProvider)?.window
        SideEffect {
            window?.let {
                it.setDimAmount(0f)
                it.setWindowAnimations(0)
                WindowCompat.getInsetsController(it, view).apply {
                    isAppearanceLightStatusBars = false
                    isAppearanceLightNavigationBars = false
                }
            }
        }
        LaunchedEffect(Unit) { state.show() }
        val overlay = remember { mutableStateOf<(@Composable () -> Unit)?>(null) }
        Box(Modifier.fillMaxSize(), Alignment.BottomCenter) {
            Box(
                Modifier.fillMaxSize()
                    .drawBehind { drawRect(Color.Black.copy(alpha = 0.55f * (1f - state.hidden.value))) }
                    .pointerInput(Unit) { detectTapGestures { dismiss() } },
            )
            Column(
                Modifier.statusBarsPadding().padding(top = 12.dp)
                    .widthIn(max = 640.dp).fillMaxWidth()
                    .onSizeChanged { height = it.height.coerceAtLeast(1) }
                    // قبل graphicsLayer حتى ما تهتز إحداثيات السحب ويه حركة القائمة
                    .draggable(
                        rememberDraggableState(::drag),
                        Orientation.Vertical,
                        onDragStopped = { settle(it) },
                    )
                    .graphicsLayer {
                        val v = state.hidden.value
                        translationY = v.coerceAtLeast(0f) * size.height
                        val blur = v.coerceIn(0f, 1f) * 3.dp.toPx()
                        renderEffect = if (blur > 0.5f) androidx.compose.ui.graphics.BlurEffect(blur, blur, androidx.compose.ui.graphics.TileMode.Decal) else null
                    }
                    .clip(RoundedCornerShape(topStart = 64.dp, topEnd = 64.dp))
                    .background(Color(0xFF121214))
                    // يمنع اللمس من الوصول للتعتيم
                    .pointerInput(Unit) { detectTapGestures { } },
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(
                    Modifier.padding(top = 10.dp, bottom = 12.dp).size(70.dp, 6.dp)
                        .clip(RoundedCornerShape(3.dp)).background(Color.White),
                )
                CompositionLocalProvider(LocalOverscrollFactory provides null, LocalSheetOverlay provides overlay) {
                    Column(
                        Modifier.fillMaxWidth().nestedScroll(connection)
                            .verticalScroll(rememberScrollState())
                            .navigationBarsPadding(),
                        content = content,
                    )
                }
            }
            Box(Modifier.matchParentSize()) { overlay.value?.invoke() }
        }
    }
}
