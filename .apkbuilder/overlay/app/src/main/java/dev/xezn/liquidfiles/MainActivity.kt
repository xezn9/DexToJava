package dev.xezn.liquidfiles

import androidx.compose.animation.scaleOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.fadeIn
import androidx.compose.animation.AnimatedVisibility
import android.graphics.Color as AColor
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedContent
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.animation.core.updateTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import io.github.neoruaa.glasmio.glass.glasmioMenuAnchor
import io.github.neoruaa.glasmio.glass.rememberGlasmioMenuAnchorState
import io.github.neoruaa.glasmio.ui.GlasmioCascadingMenu
import io.github.neoruaa.glasmio.ui.GlasmioCascadingMenuItem
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.material3.Text
import io.github.neoruaa.glasmio.core.GlasmioTheme
import io.github.neoruaa.glasmio.glass.GlasmioBackdropProvider
import io.github.neoruaa.glasmio.glass.LocalGlassBackdrop
import io.github.neoruaa.glasmio.glass.render.backdrops.layerBackdrop
import io.github.neoruaa.glasmio.glass.render.backdrops.rememberLayerBackdrop
import io.github.neoruaa.glasmio.glass.render.backdrops.rememberCanvasBackdrop
import io.github.neoruaa.glasmio.icons.SfSymbol
import io.github.neoruaa.glasmio.ui.GlasmioNavigationBar
import io.github.neoruaa.glasmio.ui.GlasmioTabItem
import io.github.neoruaa.glasmio.ui.GlasmioTextSelectionHost
import io.github.neoruaa.glasmio.ui.GlasmioTextSelectionLabels
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

// مدة حركة الانتقال بالملي ثانية: كبّرها حتى تصير أبطأ
private const val SLIDE_MS = 350

private val tabs = listOf(
    GlasmioTabItem(0, "حديثة", SfSymbol.ClockFilled),
    GlasmioTabItem(1, "التصفح", SfSymbol.FolderFilled),
    GlasmioTabItem(2, "الإعدادات", SfSymbol.Gearshape),
)

class MainActivity : ComponentActivity() {
    // يزيد كل ما نرجع للتطبيق حتى نعيد فحص الإذن والملفات
    private val resumes = mutableIntStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(SystemBarStyle.dark(AColor.TRANSPARENT), SystemBarStyle.dark(AColor.TRANSPARENT))
        // ننظف النسخ المؤقتة من الأرشيفات
        if (savedInstanceState == null) File(cacheDir, "archive").deleteRecursively()
        ShizukuAccess.start()
        if (savedInstanceState == null) {
            File(cacheDir, "incoming").deleteRecursively()
            Incoming.take(intent)
        }
        SortOrder.load(this)
        ViewPrefs.load(this)
        io.github.neoruaa.glasmio.ui.GlasmioShareText.handler = Share::text
        setContent {
            GlasmioTheme(isDark = true) {
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                    // خلفية صلبة للقائمة: ما نلتقط الشاشة كلها حتى ما يصير لاق بصفحات الويب
                    GlasmioTextSelectionHost(
                        labels = GlasmioTextSelectionLabels("قص", "نسخ", "لصق", "اختيار الكل", "ملء تلقائي", "المزيد"),
                        backdrop = rememberCanvasBackdrop { drawRect(Color(0xFF1F1F1F)) },
                    ) {
                        App(resumes.intValue)
                        Share.Host()
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        Incoming.take(intent)
    }

    override fun onDestroy() {
        ShizukuAccess.stop()
        super.onDestroy()
    }

    override fun onResume() {
        super.onResume()
        resumes.intValue++
    }
}

@Composable
private fun App(resumes: Int) {
    var selected by rememberSaveable { mutableIntStateOf(1) }
    var path by rememberSaveable { mutableStateOf<String?>(null) }
    val compact = remember { mutableFloatStateOf(0f) }
    val backdrop = rememberLayerBackdrop()
    val inBrowser = selected == 1 && path != null
    var creating by remember { mutableStateOf<CreateRequest?>(null) }
    // البحث: مفتوح لو لا، وين يبحث، وشنو المكتوب
    var searching by rememberSaveable { mutableStateOf(false) }
    var searchFolder by rememberSaveable { mutableStateOf(storageRoot.path) }
    var query by rememberSaveable { mutableStateOf("") }
    var submit by remember { mutableIntStateOf(0) }
    var extracting by remember { mutableStateOf(false) }
    // بحث التطبيقات بواجهة الاستخراج
    var appTyping by remember { mutableStateOf(false) }
    var appQuery by remember { mutableStateOf("") }
    var chosenApp by remember { mutableStateOf<AppItem?>(null) }
    val keyboard = LocalSoftwareKeyboardController.current
    val focusManager = LocalFocusManager.current
    val barSearching = if (extracting) appTyping else searching
    LaunchedEffect(barSearching) {
        if (!barSearching) {
            keyboard?.hide()
            focusManager.clearFocus()
        }
    }
    // الملف المفتوح بالمحرر أو العارض
    var viewing by rememberSaveable { mutableStateOf<String?>(null) }
    var viewingReadOnly by rememberSaveable { mutableStateOf(false) }

    // يحفظ مكان التمرير لكل واجهة حتى ترجع لها مثل ما تركتها
    val pages = rememberSaveableStateHolder()
    var covered by remember { mutableStateOf(false) }
    var picking by remember { mutableStateOf(false) }

    val context = LocalContext.current
    // نجهز قائمة التطبيقات من البداية حتى تطلع فوراً بواجهة الاستخراج
    LaunchedEffect(Unit) { AppList.refresh(context) }

    fun openApps() {
        searching = false
        Selection.clear()
        appTyping = false
        appQuery = ""
        extracting = true
    }
    fun closeApps() {
        appTyping = false
        extracting = false
    }

    // الـ APK اللي نريد نطلع منه وبيه تعديلات ما انحفظت
    var leaving by remember { mutableStateOf<File?>(null) }

    fun leave() {
        val current = path ?: return
        pages.removeState(current)
        // الملف المستلم المنسوخ بالكاش ما نصعد بمجلداته
        val temporary = File(current).parent == File(context.cacheDir, "incoming").path
        path = if (current == storageRoot.path || temporary) null else File(current).parent
    }

    val incoming = Incoming.uri
    LaunchedEffect(incoming) {
        val uri = incoming ?: return@LaunchedEffect
        val opened = withContext(Dispatchers.IO) { runCatching { Incoming.resolve(context, uri) }.getOrNull() }
        Incoming.uri = null
        if (opened == null) return@LaunchedEffect GlassToast.show("تعذّر فتح الملف")
        closeApps()
        searching = false
        selected = 1
        viewing = null
        when {
            Archive.isArchive(opened.name) -> path = opened.path + "!"
            canView(opened) -> { viewingReadOnly = true; viewing = opened.path }
            else -> { Reveal.path = opened.path; path = opened.parent }
        }
    }

    // التحديد يخص المجلد الحالي بس
    LaunchedEffect(path, selected) { Selection.clear() }

    fun up() {
        if (searching) {
            searching = false
            return
        }
        // الرجوع يلغي التحديد أولاً
        if (inBrowser && Selection.active) return Selection.clear()
        val current = path ?: return
        val apk = Archive.pendingRoot(context, current)
        if (apk != null) leaving = apk else leave()
    }
    BackHandler(inBrowser) { up() }
    BackHandler(searching) { searching = false }

    // النوافذ المنبثقة تحتاج هذي حتى تطمس الواجهة اللي وراها
    GlasmioBackdropProvider(backdrop) {
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        Box(
            Modifier.fillMaxSize().drawWithContent { if (!covered) drawContent() }
                .layerBackdrop(backdrop).background(Color.Black),
        ) {
            SearchSwap(
                searching,
                results = {
                    SearchResults(searchFolder, query, submit) { file, isDir ->
                        searching = false
                        Selection.clear()
                        selected = 1
                        // المجلد ندخله، والملف نروح لمكانه ونضويه
                        if (isDir) path = file.path
                        else {
                            Reveal.path = file.path
                            path = file.parent
                        }
                    }
                },
            ) {
            when {
                selected == 0 -> EmptyScreen("حديثة")
                selected == 2 -> EmptyScreen("الإعدادات")
                else -> AnimatedContent(
                    targetState = path,
                    modifier = Modifier.fillMaxSize(),
                    transitionSpec = {
                        // المسار الأطول معناه دخلنا أعمق
                        val from = initialState?.length ?: 0
                        val to = targetState?.length ?: 0
                        val spec = tween<IntOffset>(SLIDE_MS, easing = FastOutSlowInEasing)
                        val transform = if (to > from) {
                            // دخول: الجديدة تجي من اليسار فوق القديمة
                            slideInHorizontally(spec) { -it } togetherWith slideOutHorizontally(spec) { it / 4 }
                        } else {
                            // رجوع: الحالية تطلع لليسار وتبين اللي جوّاها
                            slideInHorizontally(spec) { it / 4 } togetherWith slideOutHorizontally(spec) { -it }
                        }
                        transform.apply { targetContentZIndex = to.toFloat() }
                    },
                    label = "pages",
                ) { page ->
                    pages.SaveableStateProvider(page ?: "home") {
                        // خلفية معتمة حتى ما تتداخل الواجهتين أثناء الحركة
                        Box(Modifier.fillMaxSize().background(Color.Black)) {
                            // الشرط يمنع اللمس على الواجهة الطالعة من تغيير المسار
                            if (page == null) {
                                TopBlur(height = 60.dp) {
                                    HomeScreen(onPhone = { if (path == page) path = storageRoot.path })
                                }
                            } else {
                                BrowserScreen(
                                    page, resumes,
                                    onOpenFolder = { if (path == page) path = it },
                                    onView = { file, readOnly ->
                                        viewingReadOnly = readOnly
                                        viewing = file
                                    },
                                )
                            }
                        }
                    }
                }
            }
            }
            ApkPage(
                visible = extracting,
                query = appQuery,
                onChoose = { appTyping = false; chosenApp = it },
                onBack = {
                    if (appTyping) {
                        appTyping = false
                        appQuery = ""
                    } else closeApps()
                },
            )
        }
        CompositionLocalProvider(LocalGlassBackdrop provides backdrop) {
          Box(Modifier.fillMaxSize().drawWithContent { if (!covered) drawContent() }) {
            // الشريط يصعد فوق الكيبورد، ويبقى وياه لحد ما ينزل كله
            val imeBottom = WindowInsets.ime.getBottom(LocalDensity.current)
            var lifted by remember { mutableStateOf(false) }
            if (barSearching) lifted = true else if (imeBottom == 0) lifted = false
            LiquidSearchBar(
                split = true,
                items = tabs,
                selectedKey = selected,
                backdrop = backdrop,
                barModifier = Modifier.align(Alignment.BottomCenter)
                    .navigationBarsPadding().then(if (lifted) Modifier.imePadding() else Modifier).padding(start = 24.dp, end = 24.dp, top = 8.dp, bottom = 11.dp),
                modifier = Modifier.fillMaxSize(),
                onMerged = {},
                plus = inBrowser || extracting,
                appSearch = extracting,
                onCreate = { isDir -> path?.let { creating = CreateRequest(it, isDir) } },
                onPaste = { FileClipboard.paste(context, path.takeIf { inBrowser }) },
                selectCount = if (inBrowser) Selection.paths.size else 0,
                onSelectAll = Selection::selectAll,
                onDeselectAll = Selection::clear,
                searching = barSearching,
                query = if (extracting) appQuery else query,
                onQuery = { text -> if (extracting) appQuery = text else query = text; Unit },
                onSubmit = { submit++ },
                onSearch = onSearch@{
                    if (extracting) {
                        appTyping = true
                        return@onSearch
                    }
                    // بالتصفح يبحث بالمجلد الحالي، وبغيره بكل الهاتف
                    searchFolder = path.takeIf { selected == 1 } ?: storageRoot.path
                    query = ""
                    Selection.clear()
                    searching = true
                },
                onCloseSearch = { if (extracting) appTyping = false else searching = false; Unit },
            ) {
                GlasmioNavigationBar(
                    items = tabs,
                    selectedKey = selected,
                    onSelected = { selected = it },
                    onExpand = { compact.floatValue = 0f },
                    compactProgress = compact,
                    compactSize = 48.dp,
                )
            }
            val corner = Modifier.statusBarsPadding().padding(horizontal = 18.dp, vertical = 8.dp).size(48.dp)
            // زر النقاط الثلاث: يسار الشاشة، يصير ثنائي داخل "هاتفي"
            var menuOpen by remember { mutableStateOf(false) }
            // قائمة الفرز: نفس قائمة وحركة زر +
            var sortOpen by remember { mutableStateOf(false) }
            var buttonBounds by remember { mutableStateOf<Rect?>(null) }
            val buttonAnchor = rememberGlasmioMenuAnchorState()
            // بواجهة الاستخراج يختفي، بس بعد ما تنسد قائمته وترجع له
            AnimatedVisibility(
                visible = !extracting || menuOpen,
                modifier = Modifier.align(Alignment.TopEnd),
                enter = fadeIn() + scaleIn(initialScale = .8f),
                exit = fadeOut() + scaleOut(targetScale = .8f),
            ) {
                DualButton(
                    expanded = inBrowser,
                    hidden = false,
                    onClick = { menuOpen = true },
                    onSecond = { sortOpen = true },
                    secondOnPress = true,
                    surfaceModifier = Modifier.onGloballyPositioned { buttonBounds = it.boundsInWindow() }
                        .glasmioMenuAnchor(buttonAnchor),
                    modifier = Modifier.statusBarsPadding().padding(horizontal = 18.dp, vertical = 8.dp),
                )
            }
            BackButton(
                visible = inBrowser || extracting,
                onClick = { if (extracting) closeApps() else up() },
                modifier = Modifier.align(Alignment.TopStart).then(corner),
            )

            // آخر شي حتى تطلع القوائم فوق الكل
            if (menuOpen) {
                val shortcuts = ViewPrefs.shortcuts.map { target ->
                    GlasmioCascadingMenuItem(
                        if (target == storageRoot.path) "هاتفي" else File(target).name, "folder",
                        onClick = {
                            if (File(target).isDirectory) {
                                searching = false
                                selected = 1
                                path = target
                            } else {
                                ViewPrefs.toggleShortcut(context, target)
                                GlassToast.show("المجلد لم يعد موجوداً")
                            }
                        },
                        checked = null,
                    )
                } + GlasmioCascadingMenuItem("إضافة اختصار", "plus", onClick = { picking = true }, checked = null)
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                    // نفس قائمة وتأثيرات "فرز حسب"، و"اختصار المسار" تنفتح قائمته فوقها
                    GlasmioCascadingMenu(
                        anchorBounds = buttonBounds,
                        items = mainMenuItems(context, shortcuts, onExtract = ::openApps),
                        title = "المزيد",
                        inWindow = true,
                        expandedDescription = "مفتوحة",
                        collapsedDescription = "مغلقة",
                        onDismiss = { menuOpen = false },
                        backdrop = backdrop,
                        menuAnchorState = buttonAnchor,
                        useAccentIcons = false,
                        expandFromAnchor = Alignment.Start,
                        itemHeight = 40.dp,
                        runImmediately = true,
                        reopenFromAnchor = true,
                    )
                }
            }
            if (sortOpen) {
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                    GlasmioCascadingMenu(
                        anchorBounds = buttonBounds,
                        items = SortKey.entries.map { choice ->
                            val current = SortOrder.key == choice
                            GlasmioCascadingMenuItem(
                                choice.title, choice.icon,
                                onClick = { SortOrder.select(context, choice) },
                                subtitle = if (current) (if (SortOrder.ascending) "تصاعدي" else "تنازلي") else null,
                                checked = current,
                            )
                        },
                        title = "فرز حسب",
                        inWindow = true,
                        expandedDescription = "مفتوحة",
                        collapsedDescription = "مغلقة",
                        // عنوان يوضح إن هاي قائمة الفرز
                        headerContentHeight = 26.dp,
                        headerContent = {
                            // عنوان صغير مصفوف ويا أسماء الخيارات
                            Box(Modifier.fillMaxSize().padding(start = 79.dp), Alignment.CenterStart) {
                                Text("فرز حسب", color = Color(0xFF8E8E93), fontSize = 13.sp)
                            }
                        },
                        onDismiss = { sortOpen = false },
                        backdrop = backdrop,
                        menuAnchorState = buttonAnchor,
                        useAccentIcons = false,
                        expandFromAnchor = Alignment.Start,
                        itemHeight = 40.dp,
                        runImmediately = true,
                        reopenFromAnchor = true,
                    )
                }
            }
            CreateDialog(creating, onCreated = { viewingReadOnly = false; viewing = it }) { creating = null }
          }
        }
        // الملف يدخل من اليسار ويطلع لليسار، مثل المجلدات
        val viewer = updateTransition(viewing, label = "viewer")
        // إذا الملف مغطي الشاشة ومستقر، ما نرسم القائمة اللي وراه
        covered = viewer.currentState != null && viewer.targetState != null
        viewer.AnimatedContent(
            modifier = Modifier.fillMaxSize(),
            transitionSpec = {
                val spec = tween<IntOffset>(SLIDE_MS, easing = FastOutSlowInEasing)
                val transform = if (targetState != null) {
                    slideInHorizontally(spec) { -it } togetherWith ExitTransition.None
                } else {
                    EnterTransition.None togetherWith slideOutHorizontally(spec) { -it }
                }
                transform.apply { targetContentZIndex = if (targetState != null) 1f else -1f }
            },
        ) { file ->
            if (file != null) {
                // المحرر يعالج زر الرجوع بنفسه حتى يسأل عن الحفظ
                BackHandler { viewing = null }
                Viewer(file, viewingReadOnly) {
                    viewing = null
                }
            } else {
                Box(Modifier.fillMaxSize())
            }
        }
        if (picking) ShortcutPicker { picking = false }
        ApkDialogs(chosenApp, onDismiss = { chosenApp = null }) { file ->
            closeApps()
            searching = false
            viewing = null
            selected = 1
            Reveal.path = file.path
            path = file.parent
        }
        ApkSaveDialog(
            leaving,
            onCancel = { leaving = null },
            onDone = { leaving = null; leave() },
        )
        // آخر شي حتى يطلع فوق المحرر والقائمة
        ConflictDialog()
        PasswordDialog()
        GlassToast.Host(
            backdrop,
            Modifier.align(Alignment.BottomCenter).navigationBarsPadding()
                .padding(start = 24.dp, end = 24.dp, bottom = 96.dp),
        )
    }
    }
}
