package io.github.ztfang.eye

/** 主 Activity：底部导航（字幕/助手/设置）+ 权限处理 + 悬浮窗开关 + 语言/引擎选择。 */
import android.Manifest
import android.app.DownloadManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Bundle
import android.os.Environment
import android.provider.Settings
import android.util.Log
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.CopyAll
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.automirrored.filled.HelpOutline
import androidx.compose.material.icons.filled.FlashOn
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Subtitles
import androidx.compose.material.icons.filled.Translate
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.getValue
import kotlinx.coroutines.flow.StateFlow
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.navigation.NavController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import kotlin.math.abs
import dagger.hilt.android.AndroidEntryPoint
import io.github.ztfang.eye.domain.model.AiBackend
import io.github.ztfang.eye.domain.model.PostSessionTasks
import io.github.ztfang.eye.domain.model.ModelCatalog
import io.github.ztfang.eye.domain.model.ModelStatus
import io.github.ztfang.eye.domain.model.SessionConfig
import io.github.ztfang.eye.domain.model.SherpaOnnxModel
import io.github.ztfang.eye.domain.model.TranslationEngine
import io.github.ztfang.eye.engine.translation.TranslationPrepFailureKind
import io.github.ztfang.eye.ui.components.AccentTone
import io.github.ztfang.eye.ui.components.AssistantTopBar
import io.github.ztfang.eye.ui.components.ChatBubble
import io.github.ztfang.eye.ui.components.EngineAccent
import io.github.ztfang.eye.ui.components.EngineCard
import io.github.ztfang.eye.ui.components.GlassTab
import io.github.ztfang.eye.ui.components.GradientBackground
import io.github.ztfang.eye.ui.components.LanguageSwitcher
import io.github.ztfang.eye.ui.components.LiquidGlassNavBar
import io.github.ztfang.eye.ui.components.MessageInputBar
import io.github.ztfang.eye.ui.components.OverlayToggleCard
import io.github.ztfang.eye.ui.components.SettingsCard
import io.github.ztfang.eye.ui.components.SettingsRow
import io.github.ztfang.eye.ui.components.TopAppBar
import io.github.ztfang.eye.ui.screen.HistoryScreen
import io.github.ztfang.eye.ui.screens.ApiSettingsScreen
import io.github.ztfang.eye.ui.screens.CloudTranslationSettingsScreen
import io.github.ztfang.eye.ui.session.LiveClassScreen
import io.github.ztfang.eye.ui.session.SessionDetailScreen
import io.github.ztfang.eye.ui.session.NewCourseScreen
import io.github.ztfang.eye.ui.screens.LocalModelsScreen
import io.github.ztfang.eye.ui.screens.LocalModelsSection
import io.github.ztfang.eye.ui.screens.CloudAsrSettingsScreen
import io.github.ztfang.eye.ui.screens.OnboardingScreen
import io.github.ztfang.eye.ui.screens.PersonalizationScreen
import io.github.ztfang.eye.ui.theme.Dimens
import io.github.ztfang.eye.ui.theme.EyeTheme
import io.github.ztfang.eye.util.FeedbackMailer
import io.github.ztfang.eye.util.LocaleHelper
import io.github.ztfang.eye.util.PermissionHelper
import io.github.ztfang.eye.viewmodel.SubtitleManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import javax.inject.Inject

/** 相同 runtimeError 文案在此窗口内只弹一次 Toast，避免流式中断等重复错误刷屏 */
private const val TOAST_DEDUP_WINDOW_MS = 5_000L

/**
 * 离线模型下载超过该时长后，状态条副文案切换为"网络较慢"。
 * ML Kit 无下载进度回调，只能用时长判断"慢"——让用户确信是在慢慢下，而不是卡死了。
 */
private const val SLOW_DOWNLOAD_HINT_MS = 30_000L

/** 已等待时长超过该值才开始显示（太短会闪一下，没有信息量） */
private const val ELAPSED_VISIBLE_MS = 5_000L

/**
 * 把毫秒格式化为"X 分 Y 秒"/"Y 秒"。
 * 走字符串资源而非硬编码，英文版对照时只需改 values-en/strings.xml。
 */
@Composable
private fun formatElapsed(ms: Long): String {
    val totalSeconds = ms / 1000
    val minutes = totalSeconds / 60
    val seconds = totalSeconds % 60
    return if (minutes > 0) {
        stringResource(R.string.trans_model_elapsed_min_sec, minutes.toInt(), seconds.toInt())
    } else {
        stringResource(R.string.trans_model_elapsed_sec, seconds.toInt())
    }
}

/**
 * 失败分类 → 一句人话的字符串资源。
 *
 * 刻意只返回一句：弹窗正文越短越容易被读。域名 / IP / 证书结论 / 原始异常等
 * 技术细节走「设置 → 翻译模型诊断」，那里才是排障的人会去看的地方。
 */
@StringRes
private fun failureKindTextRes(kind: TranslationPrepFailureKind?): Int =
    when (kind) {
        TranslationPrepFailureKind.GMS_UNAVAILABLE -> R.string.trans_model_failed_gms
        TranslationPrepFailureKind.NETWORK_UNREACHABLE -> R.string.trans_model_failed_network
        TranslationPrepFailureKind.DOWNLOAD_INCOMPLETE -> R.string.trans_model_failed_incomplete
        TranslationPrepFailureKind.UNSUPPORTED_LANGUAGE -> R.string.trans_model_failed_unsupported
        TranslationPrepFailureKind.UNKNOWN, null -> R.string.trans_model_failed_unknown
    }

@AndroidEntryPoint
class MainActivity : AppCompatActivity() {
    @Inject lateinit var subtitleManager: SubtitleManager

    @Inject lateinit var historyRepository: io.github.ztfang.eye.domain.repository.HistoryRepository

    /**
     * 待消费的深链目标页。
     *
     * 为什么需要它（2026-09-14 修复）：
     *  - 旧实现只在 onCreate 读一次 `intent.getStringExtra("navigate_to")`，且全项目没有 onNewIntent。
     *  - 后果 A：应用存活时（singleTask 复用实例）再次携带该 extra 启动，extra 无人消费 →
     *    悬浮窗「设置」按钮点了没反应，只把应用切到前台。
     *  - 后果 B：extra 残留在 Activity 的 intent 里，而 MainActivity 未声明 configChanges，
     *    任何配置变化（深色切换 / 旋转 / 字号 / 语言）都会重建 Activity → onCreate 重读残留 extra
     *    → LaunchedEffect 再次导航；而 NavController 的 Saver 又会恢复旧导航栈 →
     *    **导航栈越堆越深**（实测切 6 次夜间模式后需按 6 次返回键才能退出设置页）。
     *
     * 现在：冷启动与热启动都写入这里，Compose 消费后立刻置回 null；且读取时即从 intent 删除该
     * extra。两道保险确保「同一个 extra 只生效一次」。
     */
    private val pendingRoute = mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // 仅在真正的冷启动（无 savedInstanceState）读取深链：
        // 配置变化导致的重建不应重复触发导航（导航栈由 NavController 的 Saver 恢复）。
        if (savedInstanceState == null) {
            pendingRoute.value = consumeNavigateExtra(intent)
        }
        setContent {
            EyeTheme {
                GradientBackground {
                    EyeOpenerApp(
                        pendingRoute = pendingRoute,
                        onRouteConsumed = { pendingRoute.value = null },
                        subtitleManager = subtitleManager,
                        historyRepository = historyRepository,
                    )
                }
            }
        }
    }

    /**
     * singleTask 下「应用存活时被再次启动」走这里（不再走 onCreate）。
     * 与冷启动共用 [consumeNavigateExtra]，保证两条路径行为一致。
     */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        consumeNavigateExtra(intent)?.let { pendingRoute.value = it }
    }

    /**
     * 读取并**立即从 intent 中删除** navigate_to，返回其值。
     * 删除是必须的：否则 Activity 重建时 onCreate 会再次读到它而重复导航。
     */
    private fun consumeNavigateExtra(source: Intent?): String? {
        val route = source?.getStringExtra(EXTRA_NAVIGATE_TO) ?: return null
        source.removeExtra(EXTRA_NAVIGATE_TO)
        return route
    }

    companion object {
        /** 深链参数名，例如 `am start -n io.github.ztfang.eye/.MainActivity --es navigate_to personalization` */
        private const val EXTRA_NAVIGATE_TO = "navigate_to"
    }
}

/**
 * 导航屏幕定义，使用 sealed class 确保类型安全
 * 每个 Screen 包含路由路径、标题资源ID和图标
 */
sealed class Screen(
    val route: String,
    val title: Int,
    val icon: ImageVector,
) {
    object Subtitle : Screen("subtitle", R.string.tab_subtitle, Icons.Filled.Home) // 首页

    object Assistant : Screen("assistant", R.string.tab_chat, Icons.AutoMirrored.Filled.Chat) // 对话（底部 Tab）

    object Settings : Screen("settings", R.string.tab_settings, Icons.Filled.Settings) // 设置屏

    object LocalModels : Screen("local_models", R.string.settings_row_local, Icons.Filled.Subtitles) // 本地模型设置

    object ApiSettings : Screen("api_settings", R.string.settings_row_api, Icons.Filled.Settings) // API设置

    object CloudTranslation : Screen("cloud_translation", R.string.settings_row_cloud, Icons.Filled.Language) // 云端翻译设置

    object CloudAsr : Screen("cloud_asr", R.string.settings_row_cloud_asr, Icons.Filled.Cloud) // 云端语音识别

    object Personalization : Screen("personalization", R.string.personalization_entry, Icons.Filled.Person) // 个性化设置

    object History : Screen("history", R.string.settings_row_history, Icons.Filled.CopyAll) // 历史记录
}

/**
 * 应用主入口 Composable，负责全局导航架构。
 *
 * @param pendingRoute 待消费的深链目标页（由 MainActivity 的 onCreate/onNewIntent 写入）。
 *   有值时跳转到对应页面，随后通过 [onRouteConsumed] 置空，保证「同一 extra 只生效一次」。
 * @param onRouteConsumed 深链已消费回调
 * @param subtitleManager 字幕管理 ViewModel，用于控制悬浮字幕状态
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun EyeOpenerApp(
    pendingRoute: State<String?>? = null,
    onRouteConsumed: () -> Unit = {},
    subtitleManager: SubtitleManager,
    historyRepository: io.github.ztfang.eye.domain.repository.HistoryRepository,
    settingsViewModel: io.github.ztfang.eye.viewmodel.SettingsViewModel = hiltViewModel(),
) {
    // 创建导航控制器，管理应用内页面跳转
    val navController = rememberNavController()
    val context = LocalContext.current
    // 首次引导：全屏显示引导页，覆盖所有内容。
    // showOnboarding 底层是 DataStore 的异步 Flow（不是 StateFlow），首帧必然拿不到真实值。
    // 若 initial 给 true，首帧就会把整页引导画出来，等数据到达后再切走主界面——
    // 表现为每次冷启动都闪一下引导页（API 33 真机实测 0.632s / 15 帧；Frida 观测到
    // 根组件与 OnboardingScreen 在同一次组合内相差 3ms，156ms 后才因数据到达而重组）。
    // 因此初值用 null 表示「未知」：未就绪时只铺一层主题背景，既不闪引导页也不留黑屏。
    val showOnboarding by settingsViewModel.showOnboarding.collectAsState(initial = null)
    // 首页右上角的「?」可以重新打开教程；回放不修改首次引导标记。
    var showOnboardingReplay by rememberSaveable { mutableStateOf(false) }
    if (showOnboarding == null) {
        Box(
            Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background),
        )
        return
    }
    if (showOnboarding == true || showOnboardingReplay) {
        val replay = showOnboardingReplay
        OnboardingScreen(
            replay = replay,
            onFinished = {
                if (replay) showOnboardingReplay = false else settingsViewModel.setShowOnboarding(false)
            },
        )
        return
    }

    // 全屏课堂：只要本节课还在进行，就直接覆盖整个 App（含底部导航）。
    // 结束课堂后由 LiveClassScreen 回调关闭，再进入课后详情。
    val classroom = subtitleManager.classroomSession
    val activeClassId by classroom.activeSessionId.collectAsState()
    var liveClassVisible by remember { mutableStateOf(activeClassId != null) }
    LaunchedEffect(activeClassId) {
        if (activeClassId != null) liveClassVisible = true
    }
    if (liveClassVisible) {
        LiveClassScreen(
            subtitleManager = subtitleManager,
            onFinished = { id ->
                liveClassVisible = false
                if (id != null) {
                    navController.navigate("session_detail/$id")
                } else {
                    // 「课堂」列表已经并入首页，不能再导航到已删除的 sessions 路由
                    // （NavHost 里没有该 destination 时 navigate 会直接抛 IllegalArgumentException）。
                    navController.navigate(Screen.Subtitle.route) {
                        launchSingleTop = true
                        popUpTo(Screen.Subtitle.route) { inclusive = true }
                    }
                }
            },
        )
        return
    }

    // 深链跳转：冷启动（onCreate 读 intent）与热启动（onNewIntent 读新 intent）统一走这条路径。
    // 判定键是「待消费路由的值」而不是初始化时捕获的常量 —— 这样热启动带来的新目标也能生效，
    // 且消费后置空不会再次触发（因此 Activity 重建不会再往导航栈里重复压入同一页）。
    val deepLinkRoute = pendingRoute?.value
    LaunchedEffect(deepLinkRoute) {
        val target = deepLinkRoute ?: return@LaunchedEffect
        val destination =
            when (target) {
                "personalization" -> Screen.Personalization.route
                "api_settings" -> Screen.ApiSettings.route
                "local_models" -> Screen.LocalModels.route
                else -> null
            }
        if (destination != null) {
            // launchSingleTop：用户重复触发同一深链时，不会在栈顶叠加重复页面
            navController.navigate(destination) { launchSingleTop = true }
        }
        onRouteConsumed()
    }

    // Scaffold 提供应用基本结构，包含底部导航栏
    // 只在三个一级 Tab 上显示底部栏：详情页、开始上课页这类「任务页」不该被 Tab 栏压住。
    // 键盘弹出时整条栏隐藏（iOS 的做法）：聊天时它只会占掉输入框上方的空间。
    val scaffoldEntry by navController.currentBackStackEntryAsState()
    val scaffoldRoute = scaffoldEntry?.destination?.route
    val topLevelRoutes = remember { setOf(Screen.Subtitle.route, Screen.Assistant.route, Screen.Settings.route) }
    var hiddenByPage by remember { mutableStateOf(false) }
    val glassTabs =
        remember {
            listOf(
                GlassTab(Screen.Subtitle.route, R.string.tab_subtitle, Icons.Filled.Home),
                GlassTab(Screen.Assistant.route, R.string.tab_chat, Icons.AutoMirrored.Filled.Chat),
                GlassTab(Screen.Settings.route, R.string.tab_settings, Icons.Filled.Settings),
            )
        }
    // 键盘弹出时隐藏底栏是给「对话」页用的（输入框贴键盘）；其它页面不参与。
    // 注意：只在对话页判定 IME，不要全页面生效 —— 应用宝电脑版 / 桌面安卓运行时
    // 经常把 IME insets 长期报成可见，全页面生效会让底栏在整个 App 里凭空消失。
    val imeVisibleOnChat =
        scaffoldRoute == Screen.Assistant.route &&
            WindowInsets.isImeVisible &&
            WindowInsets.ime.getBottom(LocalDensity.current) > 0
    Scaffold(
        bottomBar = {
            if (!hiddenByPage && scaffoldRoute in topLevelRoutes && !imeVisibleOnChat) {
                LiquidGlassNavBar(
                    tabs = glassTabs,
                    currentRoute = scaffoldRoute,
                    onSelect = { tab ->
                        if (scaffoldRoute != tab.route) {
                            navController.navigate(tab.route) {
                                popUpTo(navController.graph.startDestinationId) { saveState = true }
                                launchSingleTop = true
                                restoreState = true
                            }
                        } else if (tab.route == Screen.Subtitle.route) {
                            // 已在首页时再点「课堂」：把首页列表滚回顶部（主流 App 的“再点一次回顶”）
                            val entry = navController.currentBackStackEntry
                            if (entry != null) {
                                val next = (entry.savedStateHandle.get<Long>(SCROLL_TO_TOP_KEY) ?: 0L) + 1L
                                entry.savedStateHandle[SCROLL_TO_TOP_KEY] = next
                            }
                        }
                    },
                    modifier = Modifier.navigationBarsPadding(),
                )
            }
        },
        containerColor = Color.Transparent,
    ) { innerPadding ->
        // 每次启动静默查一次更新，有新版才提示；不打断使用，点「去更新」直接开浏览器
        StartupUpdatePrompt()
        // 导航主机，定义所有页面路由和对应的 Composable
        Box(
            modifier =
                Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    // 屏幕中心附近的左右滑动作为三个一级 Tab 的补充手势：
                    // 只在一级页生效，避开顶部栏、底部栏、输入法和边缘返回手势区。
                    .tabSwipeNavigation(
                        enabled = scaffoldRoute in topLevelRoutes && !imeVisibleOnChat && !hiddenByPage,
                        onSwipe = { direction ->
                            val fromIndex = navTabIndex(scaffoldRoute)
                            if (fromIndex >= 0) {
                                val targetIndex =
                                    (fromIndex + direction).coerceIn(0, TOP_LEVEL_ROUTES.lastIndex)
                                if (targetIndex != fromIndex) {
                                    navController.navigate(TOP_LEVEL_ROUTES[targetIndex]) {
                                        popUpTo(navController.graph.startDestinationId) {
                                            saveState = true
                                        }
                                        launchSingleTop = true
                                        restoreState = true
                                    }
                                }
                            }
                        },
                    ),
        ) {
        NavHost(
            navController = navController,
            startDestination = Screen.Subtitle.route, // 默认启动页为字幕主屏
            modifier = Modifier.fillMaxSize(),
            // 页面切换不再用淡入淡出：底部三个 Tab 按左右顺序横向滑动；
            // 进入子页面时新卡片从右侧覆盖、旧页向左让出；返回时反向推出。
            enterTransition = {
                val from = initialState.destination.route
                val to = targetState.destination.route
                val fromTab = navTabIndex(from)
                val toTab = navTabIndex(to)
                when {
                    from == null || to == null -> EnterTransition.None
                    fromTab >= 0 && toTab >= 0 -> {
                        val direction = if (toTab > fromTab) 1 else -1
                        slideInHorizontally(
                            animationSpec = navSlideSpec(),
                            initialOffsetX = { width -> direction * width },
                        )
                    }
                    fromTab < 0 && toTab >= 0 ->
                        // 从子页面直接回到一级页：一级页从左侧回位，子页面向右推出。
                        slideInHorizontally(
                            animationSpec = navSlideSpec(),
                            initialOffsetX = { width -> -width / 4 },
                        )
                    else ->
                        // 进入更深的页面：新页面从右侧盖上来。
                        slideInHorizontally(
                            animationSpec = navSlideSpec(),
                            initialOffsetX = { width -> width },
                        )
                }
            },
            exitTransition = {
                val from = initialState.destination.route
                val to = targetState.destination.route
                val fromTab = navTabIndex(from)
                val toTab = navTabIndex(to)
                when {
                    from == null || to == null -> ExitTransition.None
                    fromTab >= 0 && toTab >= 0 -> {
                        val direction = if (toTab > fromTab) 1 else -1
                        slideOutHorizontally(
                            animationSpec = navSlideSpec(),
                            targetOffsetX = { width -> -direction * width },
                        )
                    }
                    fromTab < 0 && toTab >= 0 ->
                        slideOutHorizontally(
                            animationSpec = navSlideSpec(),
                            targetOffsetX = { width -> width },
                        )
                    else ->
                        // 被新页面覆盖：旧页只向左退四分之一，露出下面的卡片。
                        slideOutHorizontally(
                            animationSpec = navSlideSpec(),
                            targetOffsetX = { width -> -width / 4 },
                        )
                }
            },
            popEnterTransition = {
                val from = initialState.destination.route
                val to = targetState.destination.route
                val fromTab = navTabIndex(from)
                val toTab = navTabIndex(to)
                when {
                    from == null || to == null -> EnterTransition.None
                    fromTab >= 0 && toTab >= 0 -> {
                        val direction = if (toTab > fromTab) 1 else -1
                        slideInHorizontally(
                            animationSpec = navSlideSpec(),
                            initialOffsetX = { width -> direction * width },
                        )
                    }
                    else ->
                        // 返回上一级：上一页从左侧回位。
                        slideInHorizontally(
                            animationSpec = navSlideSpec(),
                            initialOffsetX = { width -> -width / 4 },
                        )
                }
            },
            popExitTransition = {
                val from = initialState.destination.route
                val to = targetState.destination.route
                val fromTab = navTabIndex(from)
                val toTab = navTabIndex(to)
                when {
                    from == null || to == null -> ExitTransition.None
                    fromTab >= 0 && toTab >= 0 -> {
                        val direction = if (toTab > fromTab) 1 else -1
                        slideOutHorizontally(
                            animationSpec = navSlideSpec(),
                            targetOffsetX = { width -> -direction * width },
                        )
                    }
                    else ->
                        // 当前页向右推出。
                        slideOutHorizontally(
                            animationSpec = navSlideSpec(),
                            targetOffsetX = { width -> width },
                        )
                }
            },
        ) {
            // 三个主 Tab 页面
            page(Screen.Subtitle.route) { entry ->
                SubtitleScreen(
                    subtitleManager = subtitleManager,
                    onNavigateToLocal = { navController.navigate(Screen.LocalModels.route) },
                    onNavigateToApi = { navController.navigate(Screen.ApiSettings.route) },
                    onNavigateToCloud = { navController.navigate(Screen.CloudTranslation.route) },
                    onNavigateToCloudAsr = { navController.navigate(Screen.CloudAsr.route) },
                    onOpenSession = { id -> navController.navigate("session_detail/$id") },
                    onFullScreenChanged = { hiddenByPage = it },
                    onHelpClick = { showOnboardingReplay = true },
                    // 再点一次「课堂」Tab 的回顶信号（LiquidGlassNavBar 写入，这里读出）
                    scrollToTop = entry.savedStateHandle.getStateFlow(SCROLL_TO_TOP_KEY, 0L),
                )
            }
            page(Screen.Assistant.route) {
                // 现在是一级 Tab，不再需要返回箭头
                AssistantScreen()
            }
            // 「课堂」列表并入首页（同一个 Tab 内展示全部课程），不再单独占一个底部 Tab。
            page("session_detail/{sessionId}") { entry ->
                val id = entry.arguments?.getString("sessionId")?.toLongOrNull()
                if (id != null) {
                    SessionDetailScreen(
                        sessionId = id,
                        sessionManager = subtitleManager.classroomSession,
                        onBack = { navController.popBackStack() },
                    )
                }
            }
            page(Screen.Settings.route) {
                val context = LocalContext.current
                // 离线模型失败的技术细节（域名/IP/证书/原始异常），供"翻译模型诊断"查看
                val transDiagnostics by subtitleManager.translationModelDiagnostics.collectAsState()
                SettingsScreen(
                    onLocalClick = { navController.navigate(Screen.LocalModels.route) },
                    onApiClick = { navController.navigate(Screen.ApiSettings.route) },
                    onCloudClick = { navController.navigate(Screen.CloudTranslation.route) },
                    onCloudAsrClick = { navController.navigate(Screen.CloudAsr.route) },
                    onHelpClick = { showOnboardingReplay = true },
                    onPersonalizationClick = { navController.navigate(Screen.Personalization.route) },
                    onHistoryClick = { navController.navigate(Screen.History.route) },
                    // 反馈已改为站内弹窗 + 邮件直发（见 SettingsScreen 里的 showFeedbackDialog）。
                    onShareClick = {
                        val shareIntent =
                            Intent(Intent.ACTION_SEND).apply {
                                type = "text/plain"
                                putExtra(Intent.EXTRA_TITLE, context.getString(R.string.app_name))
                                putExtra(
                                    Intent.EXTRA_TEXT,
                                    context.getString(R.string.share_intro, context.getString(R.string.app_name)) +
                                        "https://github.com/jason121233/ClassEcho\n\n" +
                                        context.getString(R.string.share_desc) + "\n\n" +
                                        "${context.getString(R.string.share_github)}：https://github.com/jason121233/ClassEcho/releases/latest",
                                )
                            }
                        val chooser = Intent.createChooser(shareIntent, context.getString(R.string.share_title))
                        context.startActivity(chooser)
                    },
                    translationDiagnostics = transDiagnostics,
                    onClearTranslationDiagnostics = { subtitleManager.clearTranslationModelDiagnostics() },
                )
            }
            // 设置子页面，通过 popBackStack 返回上一级。
            // 本地模型是三级结构：设置页（一级）→ 本地模型分类总览（二级）→ 答题模型 / 语音识别 / 知识库（三级）。
            page(Screen.LocalModels.route) {
                LocalModelsScreen(
                    onBack = { navController.popBackStack() },
                    onOpenSection = { section -> navController.navigate(section.route) },
                )
            }
            LocalModelsSection.entries.forEach { section ->
                page(section.route) {
                    LocalModelsScreen(
                        onBack = { navController.popBackStack() },
                        section = section,
                    )
                }
            }
            page(Screen.ApiSettings.route) {
                ApiSettingsScreen(
                    onBack = { navController.popBackStack() },
                    onCloudAsrClick = { navController.navigate(Screen.CloudAsr.route) },
                )
            }
            page(Screen.CloudAsr.route) {
                CloudAsrSettingsScreen(onBack = { navController.popBackStack() })
            }
            page(Screen.CloudTranslation.route) {
                CloudTranslationSettingsScreen(onBack = { navController.popBackStack() })
            }
            page(Screen.Personalization.route) {
                PersonalizationScreen(
                    onBack = { navController.popBackStack() },
                    subtitleManager = subtitleManager,
                )
            }
            page(Screen.History.route) {
                HistoryScreen(
                    historyRepository = historyRepository,
                    onBack = { navController.popBackStack() },
                )
            }
        }
        }
    }
}

/** 首页 SavedStateHandle 里“再点一次课堂 Tab 回到顶部”的计数键。 */
private const val SCROLL_TO_TOP_KEY = "scroll_to_top"

/** 底部三个一级 Tab 的顺序，决定横向滑动的方向。 */
private val TOP_LEVEL_ROUTES =
    listOf(
        Screen.Subtitle.route,
        Screen.Assistant.route,
        Screen.Settings.route,
    )

private fun navTabIndex(route: String?): Int = TOP_LEVEL_ROUTES.indexOf(route)

private fun navSlideSpec() =
    tween<IntOffset>(
        durationMillis = 300,
        easing = FastOutSlowInEasing,
    )

/**
 * 给每个 NavHost 页面垫一层不透明的青蓝渐变。
 * 页面本身大多用透明 Scaffold，滑动换页时旧页面会从新页面底下透出来；
 * 统一在这里铺底，卡片左右滑动/覆盖时才是干净的实心页面。
 */
private fun androidx.navigation.NavGraphBuilder.page(
    route: String,
    content: @Composable (androidx.navigation.NavBackStackEntry) -> Unit,
) {
    composable(route) { entry ->
        GradientBackground {
            content(entry)
        }
    }
}

/**
 * 内容区左右滑动切换一级 Tab。
 *
 * 设计约束（参考 Material Tabs 的「swipe within the content area」）：
 *  - 只在屏幕中心区域起手，避开系统边缘返回手势、顶部操作栏和底部导航；
 *  - 先做方向锁定：竖向位移超过 touch slop 就立即放弃，把手势交还给列表滚动；
 *  - 横向锁定后消费事件，避免同一手势同时触发子组件；
 *  - 距离超过屏宽 16% 或横向速度超过 300dp/s 才切换，防止轻触误触；
 *  - 输入法弹出、开始上课整页、非一级页面时完全关闭。
 */
private fun Modifier.tabSwipeNavigation(
    enabled: Boolean,
    onSwipe: (Int) -> Unit,
): Modifier =
    composed {
        if (!enabled) return@composed this
        val currentOnSwipe by rememberUpdatedState(onSwipe)
        val minFling = with(LocalDensity.current) { 300.dp.toPx() }
        pointerInput(enabled, minFling) {
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false)
                val width = size.width.toFloat()
                val height = size.height.toFloat()
                val inCenter =
                    down.position.x in (width * 0.10f)..(width * 0.90f) &&
                        down.position.y in (height * 0.20f)..(height * 0.80f)
                if (!inCenter) return@awaitEachGesture

                val tracker = VelocityTracker()
                tracker.addPosition(down.uptimeMillis, down.position)
                var horizontal = false
                var cancelled = false
                var dx = 0f
                while (true) {
                    val event = awaitPointerEvent()
                    val change = event.changes.firstOrNull { it.id == down.id } ?: break
                    tracker.addPosition(change.uptimeMillis, change.position)
                    if (!change.pressed) break
                    val delta = change.position - down.position
                    if (!horizontal) {
                        val ax = abs(delta.x)
                        val ay = abs(delta.y)
                        if (ax > viewConfiguration.touchSlop && ax > ay * 1.2f) {
                            horizontal = true
                        } else if (ay > viewConfiguration.touchSlop) {
                            cancelled = true
                            break
                        }
                    }
                    if (horizontal) {
                        // 子组件已经在处理这个横向手势（例如横向列表），不要再抢。
                        if (change.isConsumed) {
                            cancelled = true
                            break
                        }
                        change.consume()
                        dx = delta.x
                    }
                }
                if (cancelled || !horizontal) return@awaitEachGesture
                val velocityX = tracker.calculateVelocity().x
                val movedEnough = abs(dx) >= width * 0.16f
                val flickedEnough =
                    abs(velocityX) >= minFling && abs(dx) >= viewConfiguration.touchSlop * 2
                if (movedEnough || flickedEnough) {
                    // 手指向左 = 看右边下一页；向右 = 回上一页。
                    currentOnSwipe(if (dx < 0f) 1 else -1)
                }
            }
        }
    }

// ============================== 字幕主屏 ==============================

data class MlKitLanguage(
    val code: String,
    val displayName: String,
    val nativeName: String,
    val chineseName: String,
)

object MlKitLanguages {
    val AFRIKAANS = MlKitLanguage("af", "Afrikaans", "Afrikaans", "南非语")
    val ALBANIAN = MlKitLanguage("sq", "Albanian", "Shqip", "阿尔巴尼亚语")
    val AMHARIC = MlKitLanguage("am", "Amharic", "አማርኛ", "阿姆哈拉语")
    val ARABIC = MlKitLanguage("ar", "Arabic", "العربية", "阿拉伯语")
    val ARMENIAN = MlKitLanguage("hy", "Armenian", "Հայերեն", "亚美尼亚语")
    val AZERBAIJANI = MlKitLanguage("az", "Azerbaijani", "Azərbaycanlı", "阿塞拜疆语")
    val BASQUE = MlKitLanguage("eu", "Basque", "Euskal", "巴斯克语")
    val BELARUSIAN = MlKitLanguage("be", "Belarusian", "Беларуская", "白俄罗斯语")
    val BENGALI = MlKitLanguage("bn", "Bengali", "বাংলা", "孟加拉语")
    val BOSNIAN = MlKitLanguage("bs", "Bosnian", "Bosanski", "波斯尼亚语")
    val BRETON = MlKitLanguage("br", "Breton", "Brezhoneg", "布列塔尼语")
    val BULGARIAN = MlKitLanguage("bg", "Bulgarian", "Български", "保加利亚语")
    val CATALAN = MlKitLanguage("ca", "Catalan", "Català", "加泰罗尼亚语")
    val CHINESE = MlKitLanguage("zh", "Chinese (Simplified)", "中文(简体)", "中文(简体)")
    val CROATIAN = MlKitLanguage("hr", "Croatian", "Hrvatski", "克罗地亚语")
    val CZECH = MlKitLanguage("cs", "Czech", "Čeština", "捷克语")
    val DANISH = MlKitLanguage("da", "Danish", "Dansk", "丹麦语")
    val DUTCH = MlKitLanguage("nl", "Dutch", "Nederlands", "荷兰语")
    val ENGLISH = MlKitLanguage("en", "English", "English", "英语")
    val ESTONIAN = MlKitLanguage("et", "Estonian", "Eesti", "爱沙尼亚语")
    val FINNISH = MlKitLanguage("fi", "Finnish", "Suomi", "芬兰语")
    val FRENCH = MlKitLanguage("fr", "French", "Français", "法语")
    val GALICIAN = MlKitLanguage("gl", "Galician", "Galego", "加利西亚语")
    val GEORGIAN = MlKitLanguage("ka", "Georgian", "ქართული", "格鲁吉亚语")
    val GERMAN = MlKitLanguage("de", "German", "Deutsch", "德语")
    val GREEK = MlKitLanguage("el", "Greek", "Ελληνικά", "希腊语")
    val GUJARATI = MlKitLanguage("gu", "Gujarati", "ગુજરાતી", "古吉拉特语")
    val HAITIAN_CREOLE = MlKitLanguage("ht", "Haitian Creole", "Kreyòl Ayisyen", "海地克里奥尔语")
    val HEBREW = MlKitLanguage("he", "Hebrew", "עברית", "希伯来语")
    val HINDI = MlKitLanguage("hi", "Hindi", "हिन्दी", "印地语")
    val HUNGARIAN = MlKitLanguage("hu", "Hungarian", "Magyar", "匈牙利语")
    val ICELANDIC = MlKitLanguage("is", "Icelandic", "Íslenska", "冰岛语")
    val INDONESIAN = MlKitLanguage("id", "Indonesian", "Indonesia", "印度尼西亚语")
    val IRISH = MlKitLanguage("ga", "Irish", "Gaeilge", "爱尔兰语")
    val ITALIAN = MlKitLanguage("it", "Italian", "Italiano", "意大利语")
    val JAPANESE = MlKitLanguage("ja", "Japanese", "日本語", "日语")
    val KANNADA = MlKitLanguage("kn", "Kannada", "ಕನ್ನಡ", "卡纳达语")
    val KAZAKH = MlKitLanguage("kk", "Kazakh", "Қазақша", "哈萨克语")
    val KHMER = MlKitLanguage("km", "Khmer", "ភាសាខ្មែរ", "高棉语")
    val KOREAN = MlKitLanguage("ko", "Korean", "한국어", "韩语")
    val KYRGYZ = MlKitLanguage("ky", "Kyrgyz", "Кыргызча", "吉尔吉斯语")
    val LATVIAN = MlKitLanguage("lv", "Latvian", "Latviešu", "拉脱维亚语")
    val LITHUANIAN = MlKitLanguage("lt", "Lithuanian", "Lietuvių", "立陶宛语")
    val MACEDONIAN = MlKitLanguage("mk", "Macedonian", "Македонски", "马其顿语")
    val MALAY = MlKitLanguage("ms", "Malay", "Bahasa Melayu", "马来语")
    val MALTESE = MlKitLanguage("mt", "Maltese", "Malti", "马耳他语")
    val MARATHI = MlKitLanguage("mr", "Marathi", "मराठी", "马拉地语")
    val NORWEGIAN = MlKitLanguage("no", "Norwegian", "Norsk", "挪威语")
    val PERSIAN = MlKitLanguage("fa", "Persian", "فارسی", "波斯语")
    val POLISH = MlKitLanguage("pl", "Polish", "Polski", "波兰语")
    val PORTUGUESE = MlKitLanguage("pt", "Portuguese", "Português", "葡萄牙语")
    val PUNJABI = MlKitLanguage("pa", "Punjabi", "ਪੰਜਾਬੀ", "旁遮普语")
    val ROMANIAN = MlKitLanguage("ro", "Romanian", "Română", "罗马尼亚语")
    val RUSSIAN = MlKitLanguage("ru", "Russian", "Русский", "俄语")
    val SLOVAK = MlKitLanguage("sk", "Slovak", "Slovenčina", "斯洛伐克语")
    val SPANISH = MlKitLanguage("es", "Spanish", "Español", "西班牙语")
    val SWAHILI = MlKitLanguage("sw", "Swahili", "Kiswahili", "斯瓦希里语")
    val SWEDISH = MlKitLanguage("sv", "Swedish", "Svenska", "瑞典语")
    val TAGALOG = MlKitLanguage("tl", "Filipino", "Filipino", "菲律宾语")
    val TAMIL = MlKitLanguage("ta", "Tamil", "தமிழ்", "泰米尔语")
    val TELUGU = MlKitLanguage("te", "Telugu", "తెలుగు", "泰卢固语")
    val THAI = MlKitLanguage("th", "Thai", "ไทย", "泰语")
    val TURKISH = MlKitLanguage("tr", "Turkish", "Türkçe", "土耳其语")
    val UKRAINIAN = MlKitLanguage("uk", "Ukrainian", "Українська", "乌克兰语")
    val URDU = MlKitLanguage("ur", "Urdu", "اردو", "乌尔都语")
    val UZBEK = MlKitLanguage("uz", "Uzbek", "O'zbekcha", "乌兹别克语")
    val VIETNAMESE = MlKitLanguage("vi", "Vietnamese", "Tiếng Việt", "越南语")
    val WELSH = MlKitLanguage("cy", "Welsh", "Cymraeg", "威尔士语")

    // === Vosk ASR 额外支持的语言（与 VoskLanguage 枚举对齐） ===
    val INDIA_ENGLISH = MlKitLanguage("en-in", "English (India)", "English (India)", "印度英语")
    val ESPERANTO = MlKitLanguage("eo", "Esperanto", "Esperanto", "世界语")
    val TAJIK = MlKitLanguage("tg", "Tajik", "Тоҷикӣ", "塔吉克语")
    val FILIPINO = MlKitLanguage("fil", "Filipino", "Filipino", "菲律宾语")

    // === Nemotron 3.5 新增支持的语言（Vosk 不支持） ===
    // 这些语言已在 MlKitLanguage 上面定义(BULGARIAN/CROATIAN/DANISH/ESTONIAN/FINNISH/HUNGARIAN/ROMANIAN/SLOVAK)
    // 仅新增 NORWEGIAN_BOKMAL(代码 "nb",区别于 MlKit 的 "no" 挪威语)
    val NORWEGIAN_BOKMAL = MlKitLanguage("nb", "Norwegian (Bokmål)", "Norsk (Bokmål)", "挪威语(博克马尔)")

    /**
     * 源语言列表（共 41 种主语种）：Vosk 32 + Nemotron-only 9。
     * 主语种口径：去 en-in 变体；BN Vosk 视为孟加拉语在 Vosk 路径下的实现。
     * ASR 引擎由源语言自动决定（resolveAsrEngine），与翻译模式解耦。
     */
    val VOSK_SOURCE_LANGUAGES: List<MlKitLanguage> =
        listOf(
            // Vosk 33（含 en-in 变体）
            CHINESE,
            ENGLISH,
            INDIA_ENGLISH,
            GERMAN,
            FRENCH,
            SPANISH,
            PORTUGUESE,
            RUSSIAN,
            TURKISH,
            VIETNAMESE,
            ITALIAN,
            DUTCH,
            CATALAN,
            ARABIC,
            GREEK,
            PERSIAN,
            FILIPINO,
            UKRAINIAN,
            KAZAKH,
            SWEDISH,
            JAPANESE,
            ESPERANTO,
            HINDI,
            CZECH,
            POLISH,
            UZBEK,
            KOREAN,
            TAJIK,
            KYRGYZ,
            GEORGIAN,
            BRETON,
            GUJARATI,
            TELUGU,
            // BN Vosk 模型（孟加拉语，未下载则不可识别）
            BENGALI,
            // Nemotron-only 9（Vosk 不支持，需下载 Nemotron 3.5 模型）
            DANISH,
            NORWEGIAN_BOKMAL,
            BULGARIAN,
            FINNISH,
            CROATIAN,
            SLOVAK,
            HUNGARIAN,
            ROMANIAN,
            ESTONIAN,
        )

    /**
     * 目标语言列表：LOCAL/CLOUD/AI 引擎共用的统一目标语言集合。
     *
     * - 包含高棉语（km）等 ML Kit 不支持但云端/AI 支持的语种
     * - ML Kit / DeepL / Papago 遇到不支持的语种时 supportsLanguage 返回 false，由 UseCase 静默跳过
     * - 百度 / Azure / AI 支持几乎所有语种
     */
    val MLKIT_TARGET_LANGUAGES: List<MlKitLanguage> =
        listOf(
            AFRIKAANS,
            ALBANIAN,
            AMHARIC,
            ARABIC,
            ARMENIAN,
            AZERBAIJANI,
            BASQUE,
            BELARUSIAN,
            BENGALI,
            BOSNIAN,
            BULGARIAN,
            CATALAN,
            CHINESE,
            CROATIAN,
            CZECH,
            DANISH,
            DUTCH,
            ENGLISH,
            ESTONIAN,
            FINNISH,
            FRENCH,
            GALICIAN,
            GEORGIAN,
            GERMAN,
            GREEK,
            GUJARATI,
            HAITIAN_CREOLE,
            HEBREW,
            HINDI,
            HUNGARIAN,
            ICELANDIC,
            INDONESIAN,
            IRISH,
            ITALIAN,
            JAPANESE,
            KANNADA,
            KAZAKH,
            KHMER,
            KOREAN,
            KYRGYZ,
            LATVIAN,
            LITHUANIAN,
            MACEDONIAN,
            MALAY,
            MALTESE,
            MARATHI,
            NORWEGIAN,
            PERSIAN,
            POLISH,
            PORTUGUESE,
            PUNJABI,
            ROMANIAN,
            RUSSIAN,
            SLOVAK,
            SPANISH,
            SWAHILI,
            SWEDISH,
            TAGALOG,
            TAMIL,
            TELUGU,
            THAI,
            TURKISH,
            UKRAINIAN,
            URDU,
            UZBEK,
            VIETNAMESE,
            WELSH,
        )
}

@Composable
fun LanguagePickerDialog(
    title: String,
    selected: MlKitLanguage,
    languages: List<MlKitLanguage>,
    onSelect: (MlKitLanguage) -> Unit,
    onDismiss: () -> Unit,
) {
    val appLocales =
        androidx.appcompat.app.AppCompatDelegate
            .getApplicationLocales()
    val isChineseLocale = appLocales.isEmpty || appLocales[0]?.language == "zh"
    // 搜索关键词（顶部固定搜索框，支持模糊搜索 nativeName / english displayName / chineseName / language code）
    var keyword by remember { mutableStateOf("") }
    val filtered =
        remember(keyword, languages) {
            val k = keyword.trim().lowercase()
            if (k.isEmpty()) {
                languages
            } else {
                languages.filter { l ->
                    l.code.lowercase().contains(k) ||
                        l.displayName.lowercase().contains(k) ||
                        l.nativeName.lowercase().contains(k) ||
                        l.chineseName.lowercase().contains(k)
                }
            }
        }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(text = title, style = MaterialTheme.typography.titleLarge) },
        text = {
            Column(modifier = Modifier.fillMaxWidth()) {
                // 顶部固定搜索框（根据project memory原设计：固定顶部搜索框+模糊搜索）
                OutlinedTextField(
                    value = keyword,
                    onValueChange = { keyword = it },
                    modifier = Modifier.fillMaxWidth().padding(bottom = Dimens.SpaceSm),
                    placeholder = {
                        Text(
                            text = stringResource(R.string.language_search_hint),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Filled.Search,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(Dimens.SpaceMd),
                        )
                    },
                    trailingIcon = {
                        if (keyword.isNotEmpty()) {
                            IconButton(onClick = { keyword = "" }) {
                                Icon(
                                    imageVector = Icons.Filled.Clear,
                                    contentDescription = stringResource(R.string.common_cancel),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(Dimens.SpaceMd),
                                )
                            }
                        }
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(Dimens.CornerMd),
                    colors =
                        OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = MaterialTheme.colorScheme.primary,
                            unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant,
                        ),
                )
                LazyColumn(
                    modifier = Modifier.fillMaxWidth().height(400.dp),
                    verticalArrangement = Arrangement.spacedBy(Dimens.SpaceXxs),
                ) {
                    items(filtered, key = { it.code }) { lang ->
                        val isSelected = lang.code == selected.code
                        Row(
                            modifier =
                                Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(Dimens.CornerMd))
                                    .clickable { onSelect(lang) }
                                    .padding(horizontal = Dimens.SpaceSm, vertical = Dimens.SpaceSm),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            // 仅显示语言文字名称（不显示语言代码徽标），勾选图标在右侧
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = if (isChineseLocale) lang.chineseName else lang.displayName,
                                    style = MaterialTheme.typography.bodyLarge,
                                    fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                                    color =
                                        if (isSelected) {
                                            MaterialTheme.colorScheme.primary
                                        } else {
                                            MaterialTheme.colorScheme.onBackground
                                        },
                                )
                                Text(
                                    text = if (isChineseLocale) "${lang.nativeName} · ${lang.displayName}" else lang.nativeName,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = LocalContentColor.current.copy(alpha = 0.6f),
                                )
                            }
                            if (isSelected) {
                                Icon(
                                    imageVector = Icons.Filled.Check,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(Dimens.SpaceLg),
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(android.R.string.cancel))
            }
        },
    )
}

/** 字幕主屏：悬浮窗开关 + 翻译引擎选择 + 语言选择 + 权限处理 + ML Kit 模型管理。 */
@Composable
fun SubtitleScreen(
    subtitleManager: SubtitleManager,
    onNavigateToLocal: () -> Unit = {},
    onNavigateToApi: () -> Unit = {},
    onNavigateToCloud: () -> Unit = {},
    onNavigateToCloudAsr: () -> Unit = {},
    onOpenSession: (Long) -> Unit = {},
    // 开始上课页是「整页任务」，需要把底部 Tab 栏藏起来，避免表单被 Tab 栏压住。
    onFullScreenChanged: (Boolean) -> Unit = {},
    // 首页右上角「?」：重新打开新手教程。
    onHelpClick: () -> Unit = {},
    // 再点一次「课堂」Tab 时递增，首页列表随之滚回顶部；null 表示不需要这个行为。
    scrollToTop: StateFlow<Long>? = null,
    settingsViewModel: io.github.ztfang.eye.viewmodel.SettingsViewModel = hiltViewModel(),
) {
    val context = LocalContext.current
    val defaultCourseName by
        settingsViewModel.defaultCourseName.collectAsStateWithLifecycle(initialValue = "")
    val modelStates by settingsViewModel.allModels.collectAsStateWithLifecycle(initialValue = emptyList())
    val bundledPreparing =
        modelStates.firstOrNull {
            it.modelName.startsWith("SHERPA_ONNX_ASR_") && it.status == ModelStatus.DOWNLOADING
        }
    // 高精度离线模型（FireRed）是否已下载：未下载时开始页禁用该档
    val fireRedReady =
        modelStates.any {
            it.modelName == ModelCatalog.sherpaOnnxModelName(SherpaOnnxModel.FIRE_RED_ASR2_CTC_INT8.modelId) &&
                it.status == ModelStatus.AVAILABLE
        }
    // 悬浮字幕开关状态
    // 初值必须从 SubtitleManager 取：Activity 重建（切换应用/后台被回收再回来）时
    // remember 会重新执行，若固定为 false 就会出现「服务仍在运行、翻译仍可用，
    // 但开关显示已关闭」的状态不同步。LaunchedEffect(active) 只在 active 变化时触发，
    // 重建时 active 一直是 true 不会变化，因此无法靠它回填。
    var isOverlayOn by remember { mutableStateOf(subtitleManager.isOverlayActive.value) }
    // 从 SubtitleManager 读取字幕状态（翻译引擎、源语言、目标语言）
    val subtitleState by subtitleManager.subtitleState.collectAsState()
    val selectedEngine = subtitleState.engine
    // 根据语言代码查找对应的 MlKitLanguage
    val sourceLang =
        remember(subtitleState.sourceLanguage) {
            MlKitLanguages.VOSK_SOURCE_LANGUAGES.find { it.code == subtitleState.sourceLanguage } ?: MlKitLanguages.ENGLISH
        }
    val targetLang =
        remember(subtitleState.targetLanguage) {
            MlKitLanguages.MLKIT_TARGET_LANGUAGES.find { it.code == subtitleState.targetLanguage } ?: MlKitLanguages.CHINESE
        }
    // 语言选择器弹窗状态
    var showSourcePicker by remember { mutableStateOf(false) }
    var showTargetPicker by remember { mutableStateOf(false) }
    // ASR 模型下载请求（源语言切换时触发）
    val asrDownloadRequest by subtitleManager.asrDownloadRequest.collectAsState()
    // LLM 配置是否就绪（AI 模式点击时检查）
    val isLlmReady by subtitleManager.isLlmConfigReady.collectAsState()
    // AI 模式未配置提示弹窗
    var showLlmConfigAlert by remember { mutableStateOf(false) }
    // 云端翻译 API Key 是否已配置（CLOUD 模式点击时检查）
    val cloudApiKey by settingsViewModel.cloudTranslationApiKey.collectAsState(initial = "")
    val cloudAsrApiKey by settingsViewModel.cloudAsrApiKey.collectAsState(initial = "")
    var showCloudConfigAlert by remember { mutableStateOf(false) }

    // 与 ViewModel 同步悬浮字幕状态，防止 Service 被系统杀死后界面状态不一致
    val active by subtitleManager.isOverlayActive.collectAsState()
    val runtimeError by subtitleManager.runtimeError.collectAsState()
    // 离线翻译模型准备状态：驱动非模态下载状态条与失败弹窗
    val transModelState by subtitleManager.translationModelState.collectAsState()
    // 音频输入源（0=麦克风, 1=应用内声音）
    val audioSource by subtitleManager.audioSource.collectAsState()
    // ============ 课堂会话（v1.3） ============
    val sessionManager = subtitleManager.classroomSession
    val activeSessionId by sessionManager.activeSessionId.collectAsState()
    val sessionStartedAt by sessionManager.sessionStartedAt.collectAsState()
    // 纯本地 / 混合模式不依赖 API Key；只有全 API 才校验云端配置。
    val qaBackend by sessionManager.aiBackend.collectAsState()
    val localLlmModelId by settingsViewModel.localLlmModelId.collectAsStateWithLifecycle(initialValue = "")
    val localLlmStates by settingsViewModel.localLlmStates.collectAsStateWithLifecycle()
    val localModelReady = localLlmStates[localLlmModelId]?.installed == true
    val sessionProgress by sessionManager.progress.collectAsState()
    val recentSessions by sessionManager.observeSessions().collectAsStateWithLifecycle(initialValue = emptyList())
    // 会话配置（参数/录制开关）——必须在组合期用 State 读取，
    // 直接读 StateFlow.value 会漏掉后续变更，Compose 也不会重组。
    val sessionConfig by sessionManager.config.collectAsState()
    var showNewCoursePage by remember { mutableStateOf(false) }
    // 开始上课页整页时隐藏底部 Tab 栏
    LaunchedEffect(showNewCoursePage) { onFullScreenChanged(showNewCoursePage) }
    DisposableEffect(Unit) { onDispose { onFullScreenChanged(false) } }
    var showTranslationSetup by remember { mutableStateOf(false) }
    var pendingConfig by remember { mutableStateOf<SessionConfig?>(null) }
    var pendingCourse by remember { mutableStateOf("") }
    val sessionScope = rememberCoroutineScope()
    LaunchedEffect(sessionManager) {
        sessionManager.events.collect { event ->
            when (event) {
                is io.github.ztfang.eye.session.ClassroomEvent.Message ->
                    Toast.makeText(context, event.text, Toast.LENGTH_LONG).show()
                is io.github.ztfang.eye.session.ClassroomEvent.Finished ->
                    Toast.makeText(context, "课堂已保存", Toast.LENGTH_SHORT).show()
            }
        }
    }
    LaunchedEffect(active) {
        if (!active && isOverlayOn) {
            isOverlayOn = false
            // 如果 Service 被外部杀死，确保本地也停止 Service
            context.stopService(Intent(context, FloatingSubtitleService::class.java))
        }
    }
    // 监听运行时错误，弹出提示并清除错误状态。
    // 去重：流式中断（"译文可能不完整"）等错误会在连续多句上重复写入同一个值，
    // 原实现每次 clear 后再次写入都会重新弹一次 Toast，连续多句时反复打扰用户。
    // 这里对"相同文案 + 短时间窗口内"的重复错误只弹一次，但仍照常清除状态。
    var lastToastError by remember { mutableStateOf<String?>(null) }
    var lastToastAtMs by remember { mutableStateOf(0L) }
    LaunchedEffect(runtimeError) {
        val err = runtimeError ?: return@LaunchedEffect
        val now = System.currentTimeMillis()
        val isDuplicate = err == lastToastError && now - lastToastAtMs < TOAST_DEDUP_WINDOW_MS
        if (!isDuplicate) {
            Toast.makeText(context, err, Toast.LENGTH_LONG).show()
            lastToastError = err
            lastToastAtMs = now
        }
        subtitleManager.clearRuntimeError()
    }

    // 说明：这里曾有「下载中 → 就绪」弹一次 Toast 的逻辑，已移除。
    // 理由：下载完成本来就是预期结果，字幕随后正常出现即是信号；成功提示属于噪音，
    // 尤其用户切到别的 App 时这条 Toast 只会造成干扰。

    /**
     * 批量请求悬浮字幕所需的所有运行时权限（主要是录音权限）
     * 如果权限已全部授予，直接启动 Service；否则在用户拒绝后引导到系统设置
     */
    // 先声明为 lambda：权限回调与权限请求互相引用，局部 fun 不支持前向引用
    var checkMicAndStart: (Context) -> Unit = {}
    val overlayPermissionsLauncher =
        rememberLauncherForActivityResult(
            ActivityResultContracts.RequestMultiplePermissions(),
        ) { results ->
            val micGranted = results[Manifest.permission.RECORD_AUDIO] == true
            if (micGranted) {
                // 权限获取成功，继续检查音频源（应用内声音需要 MediaProjection）
                checkMicAndStart(context)
            } else {
                // 用户拒绝权限，引导到应用设置页面手动授权
                val intent =
                    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                        data = Uri.fromParts("package", context.packageName, null)
                    }
                context.startActivity(intent)
                Toast
                    .makeText(
                        context,
                        context.getString(R.string.tip_mic_permission_required),
                        Toast.LENGTH_LONG,
                    ).show()
            }
        }

    /**
     * 助手界面麦克风权限请求启动器（单独申请 RECORD_AUDIO）
     * 用户从助手界面长按麦克风按钮时，如果没有权限则触发此请求
     */
    val micPermissionLauncher =
        rememberLauncherForActivityResult(
            ActivityResultContracts.RequestPermission(),
        ) { granted ->
            if (granted) {
                Toast.makeText(context, context.getString(R.string.tip_mic_permission_granted), Toast.LENGTH_SHORT).show()
            } else {
                Toast.makeText(context, context.getString(R.string.tip_mic_permission_denied), Toast.LENGTH_LONG).show()
            }
        }

    /**
     * 启动全屏课堂。
     *
     * v1.5 起课堂不再依赖悬浮窗：只启动一个不带任何窗口的麦克风前台服务，
     * 实时文字与答案由全屏 LiveClassScreen 直接读取单例状态。
     */
    fun startClassroomSession() {
        if (sessionManager.isActive()) {
            subtitleManager.setOverlayActive(true)
            ClassroomAudioService.start(context)
            if (sessionManager.config.value.transcribe) subtitleManager.ensureModelsLoaded()
            return
        }
        val config = pendingConfig
        if (config == null) {
            showNewCoursePage = true
            return
        }
        val course = pendingCourse
        sessionScope.launch {
            sessionManager
                .startSession(config, course)
                .onSuccess {
                    pendingConfig = null
                    pendingCourse = ""
                    // 这个标记只作为“音频会话运行中”的门闩，不再创建任何浮窗。
                    subtitleManager.setOverlayActive(true)
                    runCatching { ClassroomAudioService.start(context) }
                        .onFailure { e ->
                            Toast.makeText(
                                context,
                                "无法启动课堂录音：${e.message ?: "未知错误"}",
                                Toast.LENGTH_LONG,
                            ).show()
                            subtitleManager.setOverlayActive(false)
                        }
                    if (config.transcribe) subtitleManager.ensureModelsLoaded()
                    // activeSessionId 已置位，EyeOpenerApp 会自动切到全屏课堂页。
                }.onFailure { e ->
                    pendingConfig = null
                    pendingCourse = ""
                    subtitleManager.setOverlayActive(false)
                    Toast.makeText(context, e.message ?: "无法开始课堂", Toast.LENGTH_LONG).show()
                }
        }
    }

    /**
     * MediaProjection 授权启动器
     * 用户授权后保存 token 到 SubtitleManager，再启动悬浮字幕服务。
     * 注意：不直接调用 getMediaProjection()，因为 Android 14+ 要求必须在前台服务中调用，
     *       否则抛出 SecurityException。Service 成为 FGS 后会自行创建实例。
     * 应用内声音模式下：授权成功才启动 Service，拒绝则不开启悬浮窗
     */
    val mediaProjectionLauncher =
        rememberLauncherForActivityResult(
            ActivityResultContracts.StartActivityForResult(),
        ) { result ->
            // MediaProjection 授权回调诊断：确认回调是否触发（vivo 杀进程会导致回调丢失）
            Log.i("MediaProjection", "授权回调触发: resultCode=${result.resultCode}, hasData=${result.data != null}")
            if (result.resultCode == android.app.Activity.RESULT_OK && result.data != null) {
                // 授权成功，保存 token 并启动 Service
                Log.i("MediaProjection", "授权成功: resultCode=${result.resultCode}")
                subtitleManager.saveMediaProjectionToken(result.resultCode, result.data)
                Log.i("MediaProjection", "saveMediaProjectionToken 完成, hasToken=${subtitleManager.hasMediaProjectionToken()}")
                startClassroomSession()
            } else {
                // 用户拒绝授权，不开启悬浮窗，不降级到麦克风
                Log.i("MediaProjection", "用户拒绝授权，取消开启悬浮窗")
                isOverlayOn = false
                subtitleManager.setOverlayActive(false)
                Toast.makeText(context, context.getString(R.string.tip_screen_record_denied), Toast.LENGTH_LONG).show()
            }
        }

    /**
     * 发起 MediaProjection 授权请求（开启悬浮字幕时拦截授权）。
     * 授权成功后由 mediaProjectionLauncher 回调启动 Service。
     * 系统不支持时也不降级，直接提示无法开启。
     */
    fun requestMediaProjectionForOverlay() {
        val projectionManager =
            context.getSystemService(Context.MEDIA_PROJECTION_SERVICE)
                as? MediaProjectionManager
        if (projectionManager == null) {
            // 系统不支持 MediaProjection，不降级到麦克风，直接拒绝开启
            Log.i("MediaProjection", "系统不支持 MediaProjection，取消开启")
            isOverlayOn = false
            subtitleManager.setOverlayActive(false)
            Toast.makeText(context, context.getString(R.string.tip_screen_record_unsupported), Toast.LENGTH_LONG).show()
            return
        }
        mediaProjectionLauncher.launch(projectionManager.createScreenCaptureIntent())
    }

    /**
     * 检查麦克风权限并启动悬浮字幕服务
     * 权限顺序：悬浮窗 → 麦克风 → 音频源（应用内声音时需 MediaProjection 授权）
     * 如果缺少权限，先显示权限说明再发起请求
     * 应用内声音模式：必须先授权屏幕录制才能开启，未授权则拒绝开启，不降级到麦克风
     */
    checkMicAndStart = { ctx ->
        val missing = PermissionHelper.missingPermissions(ctx)
        if (missing.isEmpty()) {
            // 麦克风权限齐全，检查音频输入源
            val needMediaProjection =
                !sessionManager.isActive() &&
                    pendingConfig == null &&
                    subtitleManager.audioSource.value == 1 &&
                    !subtitleManager.hasMediaProjectionToken()
            if (needMediaProjection) {
                // 应用内声音模式但未授权 MediaProjection
                // 先请求授权，授权成功后再启动 Service；拒绝则不开启
                Log.i("Overlay", "audioSource=1 且无 MediaProjection token，先请求屏幕录制授权")
                requestMediaProjectionForOverlay()
            } else {
                // 权限齐全且音频源就绪（麦克风模式 或 应用内声音已授权），直接启动
                startClassroomSession()
            }
        } else {
            // 显示权限说明，让用户理解为什么需要这些权限
            val rationale = missing.joinToString("\n") { PermissionHelper.rationaleFor(ctx, it) }
            Toast.makeText(ctx, rationale, Toast.LENGTH_LONG).show()
            overlayPermissionsLauncher.launch(missing.toTypedArray())
        }
    }

    /**
     * 悬浮窗权限请求启动器
     * 用户从系统设置返回后，检查权限是否已授予
     */
    val overlayPermissionLauncher =
        rememberLauncherForActivityResult(
            ActivityResultContracts.StartActivityForResult(),
        ) {
            if (Settings.canDrawOverlays(context)) {
                // 悬浮窗权限已授予，继续检查麦克风权限
                checkMicAndStart(context)
            }
        }

    /**
     * 悬浮字幕开关逻辑
     * 开启时：先检查悬浮窗权限 → 再检查录音权限 → 启动 Service
     * 关闭时：停止 Service 并更新状态
     */
    fun toggleOverlay(enable: Boolean) {
        if (enable) {
            // 已有课堂在跑（例如 Service 被系统杀掉）：直接重启采集，不再弹开始面板
            if (sessionManager.isActive()) {
                checkMicAndStart(context)
                return
            }
            // 新课堂：先让用户确认这节课跑什么、显示什么
            showNewCoursePage = true
        } else {
            isOverlayOn = false
            subtitleManager.setOverlayActive(false)
            context.stopService(Intent(context, FloatingSubtitleService::class.java))
        }
    }

    if (showNewCoursePage) {
        NewCourseScreen(
            // FireRed 一旦装好就作为默认语音识别：只覆盖「用户没主动改过」的默认值，
            // 上次手动选过 X-ASR 的保持原样。
            initial =
                sessionConfig.let { cfg ->
                    if (fireRedReady && cfg.asrModel == SessionConfig.ASR_X_ASR) {
                        cfg.copy(asrModel = SessionConfig.ASR_FIRE_RED)
                    } else {
                        cfg
                    }
                },
            defaultCourseName = defaultCourseName,
            fireRedReady = fireRedReady,
            translationEngine = selectedEngine,
            onBack = { showNewCoursePage = false },
            onStart = { config, course ->
                if (bundledPreparing != null) {
                    Toast.makeText(
                        context,
                        "内置模型首次解压中 ${(bundledPreparing?.progress ?: 0f).times(100).toInt()}%，请稍候再开始",
                        Toast.LENGTH_LONG,
                    ).show()
                    return@NewCourseScreen
                }
                if (config.asrModel == SessionConfig.ASR_FIRE_RED && !fireRedReady) {
                    Toast.makeText(
                        context,
                        "FireRed 高精度模型未下载，请先到「设置 → 本地模型 → 语音识别」下载（约 740MB）",
                        Toast.LENGTH_LONG,
                    ).show()
                    return@NewCourseScreen
                }
                if (config.liveTranslation && config.translationEngine == TranslationEngine.CLOUD && cloudApiKey.isBlank()) {
                    showNewCoursePage = false
                    Toast.makeText(
                        context,
                        "云端翻译需要先填 API Key，已为你打开云端翻译设置",
                        Toast.LENGTH_LONG,
                    ).show()
                    onNavigateToCloud()
                    return@NewCourseScreen
                }
                if (config.liveTranslation && config.translationEngine == io.github.ztfang.eye.domain.model.TranslationEngine.AI && !isLlmReady) {
                    showNewCoursePage = false
                    Toast.makeText(
                        context,
                        "AI 翻译需要先配置大模型，已为你打开 API 设置",
                        Toast.LENGTH_LONG,
                    ).show()
                    onNavigateToApi()
                    return@NewCourseScreen
                }
                pendingConfig = config
                pendingCourse = course
                if (config.liveQa && qaBackend == AiBackend.CLOUD && !isLlmReady) {
                    // 中断开始流程时必须把 pendingConfig 一起清掉：
                    // 旧实现留着一个“已确认但没开课”的快照，下次从别的入口回来点开始
                    // 会用这份过期配置直接建课。
                    pendingConfig = null
                    pendingCourse = ""
                    showNewCoursePage = false
                    Toast.makeText(
                        context,
                        "全 API 模式需要先配置 AI Key；也可以切到本地模型，免 Key 上课",
                        Toast.LENGTH_LONG,
                    ).show()
                    onNavigateToApi()
                    return@NewCourseScreen
                }
                if (config.liveQa && qaBackend == AiBackend.LOCAL && !localModelReady) {
                    pendingConfig = null
                    pendingCourse = ""
                    showNewCoursePage = false
                    Toast.makeText(
                        context,
                        "本地模型还没准备好，先到「设置 → 本地模型」启用；之后不用 API Key",
                        Toast.LENGTH_LONG,
                    ).show()
                    onNavigateToLocal()
                    return@NewCourseScreen
                }
                if (config.liveQa && qaBackend == AiBackend.HYBRID && !localModelReady && !isLlmReady) {
                    pendingConfig = null
                    pendingCourse = ""
                    showNewCoursePage = false
                    Toast.makeText(
                        context,
                        "混合模式至少要有一个可用来源：本地模型或云端 API Key",
                        Toast.LENGTH_LONG,
                    ).show()
                    onNavigateToLocal()
                    return@NewCourseScreen
                }
                // 翻译引擎在“真正开始”这一刻才写全局：用户在表单里来回点几下又取消，
                // 不应该把首页默认值改掉。
                subtitleManager.updateTranslationEngine(config.translationEngine)
                showNewCoursePage = false
                // v1.5：不再申请悬浮窗权限，也不创建浮窗；直接进全屏课堂。
                checkMicAndStart(context)
            },
        )
        return
    }

    // UI 布局：首页 = 课程仪表盘。新建课程 / 最近课程 / 配置状态在前，
    // 字幕引擎与语言收进可折叠的「字幕与翻译」区，避免一打开首页只看到一个开关。
    val homeListState = androidx.compose.foundation.lazy.rememberLazyListState()
    val noScrollSignal = remember { kotlinx.coroutines.flow.MutableStateFlow(0L) }
    val scrollToTopTick by (scrollToTop ?: noScrollSignal).collectAsState()
    LaunchedEffect(scrollToTopTick) {
        if (scrollToTopTick > 0L && homeListState.firstVisibleItemIndex > 0) {
            runCatching { homeListState.animateScrollToItem(0) }
        }
    }
    LazyColumn(
        state = homeListState,
        modifier =
            Modifier
                .fillMaxSize()
                .padding(top = Dimens.ScreenPaddingTop),
        verticalArrangement = Arrangement.spacedBy(Dimens.SectionGap),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        // 顶部栏：标题 + 右上角「?」。底部三个 Tab 负责一级导航，
        // 「?」只做一件事：随时把新手教程重新打开。
        item {
            Row(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = Dimens.ScreenPaddingH),
                verticalAlignment = Alignment.Top,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "课堂回声",
                        style = MaterialTheme.typography.headlineMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onBackground,
                    )
                    Text(
                        text = "录音、转写、答题、总结",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                IconButton(
                    onClick = onHelpClick,
                    modifier =
                        Modifier
                            .size(44.dp)
                            .clip(CircleShape)
                            .background(Color.White.copy(alpha = 0.62f))
                            .border(1.dp, Color.White.copy(alpha = 0.9f), CircleShape),
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.HelpOutline,
                        contentDescription = "新手教程",
                        modifier = Modifier.size(22.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

        // 开始新课程（课堂进行中时整页会被全屏课堂覆盖，这里不需要第二套“正在上课”卡片）
        item {
            Card(
                modifier = Modifier.fillMaxWidth().padding(horizontal = Dimens.ScreenPaddingH),
                shape = RoundedCornerShape(24.dp),
                colors = CardDefaults.cardColors(containerColor = Color.Transparent),
            ) {
                Box(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .background(
                                Brush.linearGradient(
                                    listOf(Color(0xFFE3F7F8), Color(0xFFE7F2FD)),
                                ),
                            ).padding(20.dp),
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = "准备上课",
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                            color = Color(0xFF1F2A44),
                        )
                        Text(
                            text = "填个课程名，或者直接开始。",
                            style = MaterialTheme.typography.bodyMedium,
                            color = Color(0xFF4A5878),
                        )
                        Spacer(Modifier.height(4.dp))
                        Button(
                            onClick = { showNewCoursePage = true },
                            shape = RoundedCornerShape(14.dp),
                        ) { Text("开始一节课") }
                    }
                }
            }
        }

        // 我的课堂：首页就是完整列表，不再留一个「最近 3 条 + 查看全部」的二段式。
        item {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = Dimens.ScreenPaddingH),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "我的课堂",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f),
                )
                if (recentSessions.isNotEmpty()) {
                    Text(
                        "${recentSessions.size} 节",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

        if (recentSessions.isEmpty()) {
            item {
                Card(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = Dimens.ScreenPaddingH),
                    shape = RoundedCornerShape(18.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.66f)),
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(18.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text("还没有课程记录", style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
                        Text(
                            "点右上角 + 新建一节课，记录会自动保存在「课堂」。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                        )
                    }
                }
            }
        } else {
            items(recentSessions) { session ->
                Card(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = Dimens.ScreenPaddingH)
                            .clickable { onOpenSession(session.id) },
                    shape = RoundedCornerShape(18.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.72f)),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = session.courseName,
                                style = MaterialTheme.typography.bodyLarge,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                            )
                            Text(
                                text =
                                    java.text.SimpleDateFormat("MM-dd HH:mm", java.util.Locale.getDefault()).format(java.util.Date(session.startedAt)) +
                                        " · " + formatElapsed(session.durationMs) +
                                        " · " + session.rowCount + " 句",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        if (session.status == io.github.ztfang.eye.domain.model.SessionStatus.RECORDING) {
                            Text("进行中", style = MaterialTheme.typography.labelSmall, color = Color(0xFF0E93A6))
                        }
                    }
                }
            }
        }

        // 只在「真的缺东西」时提示。
        // 旧版常驻一张「配置状态」卡，罗列 3 行，其中两行永远是“已配置”，
        // 每次打开首页都在提醒用户“你配置过的东西”，信息量为零，还占了黄金位置。
        if (bundledPreparing != null || !isLlmReady) {
            item {
                Card(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = Dimens.ScreenPaddingH),
                    shape = RoundedCornerShape(18.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.66f)),
                ) {
                    Column(modifier = Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        if (bundledPreparing != null) {
                            HomeStatusRow(
                                title = "本地识别模型",
                                value = "内置模型准备中 ${(bundledPreparing!!.progress * 100).toInt()}%",
                                ok = false,
                                onClick = onNavigateToLocal,
                            )
                        }
                        if (!isLlmReady) {
                            HomeStatusRow(
                                title = "AI 答题 / 云端总结",
                                value = "未配置 Key，点此配置",
                                ok = false,
                                onClick = onNavigateToApi,
                            )
                        }
                    }
                }
            }
        }

        // 翻译与语言：一行入口。
        // 旧版这里是一张可展开的卡片，展开后是 3 张大引擎卡 + 语言切换器；
        // 而“这节课用什么翻译”其实在开始课堂时已经会问，首页只需要留一个改默认值的地方。
        item {
            Card(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = Dimens.ScreenPaddingH)
                        .clickable { showTranslationSetup = true },
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.66f)),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        imageVector = Icons.Filled.Translate,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp),
                    )
                    Spacer(Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text("翻译与语言", style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
                        Text(
                            text = "${selectedEngine.name} · ${sourceLang.chineseName} → ${targetLang.chineseName}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                        )
                    }
                    Text("›", style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }

        item { Spacer(modifier = Modifier.height(Dimens.SpaceMd)) }
    }

    if (showTranslationSetup) {
        TranslationSetupDialog(
            engine = selectedEngine,
            source = sourceLang,
            target = targetLang,
            isLlmReady = isLlmReady,
            hasCloudKey = cloudApiKey.isNotBlank(),
            downloading = transModelState.status == SubtitleManager.TranslationModelStatus.DOWNLOADING,
            onSelectEngine = { engine ->
                if (engine == TranslationEngine.AI && !isLlmReady) {
                    showLlmConfigAlert = true
                } else if (engine == TranslationEngine.CLOUD && cloudApiKey.isBlank()) {
                    showCloudConfigAlert = true
                } else {
                    subtitleManager.updateTranslationEngine(engine)
                    subtitleManager.ensureModelsLoaded()
                }
            },
            onPickSource = {
                showTranslationSetup = false
                showSourcePicker = true
            },
            onPickTarget = {
                showTranslationSetup = false
                showTargetPicker = true
            },
            onSwap = {
                val tgt = subtitleState.targetLanguage
                val canSwap = MlKitLanguages.VOSK_SOURCE_LANGUAGES.any { it.code == tgt }
                if (!canSwap) {
                    Toast.makeText(context, "目标语言不支持语音识别，无法互换。", Toast.LENGTH_SHORT).show()
                } else {
                    val src = subtitleState.sourceLanguage
                    subtitleManager.updateSourceLanguage(tgt)
                    subtitleManager.updateTargetLanguage(src)
                }
            },
            onGoCloud = {
                showTranslationSetup = false
                onNavigateToCloud()
            },
            onDismiss = { showTranslationSetup = false },
        )
    }
    // 源语言选择弹窗
    if (showSourcePicker) {
        LanguagePickerDialog(
            title = stringResource(R.string.language_source_label),
            selected = sourceLang,
            languages = MlKitLanguages.VOSK_SOURCE_LANGUAGES,
            onSelect = {
                // 更新到 SettingsRepository（DataStore），通过 Flow 自动同步到 UI
                subtitleManager.updateSourceLanguage(it.code)
                // 源语言切换：触发 ASR 模型检查（未下载则弹窗提示用户前往下载）
                val locales =
                    androidx.appcompat.app.AppCompatDelegate
                        .getApplicationLocales()
                val isZh = locales.isEmpty || locales[0]?.language == "zh"
                subtitleManager.checkAsrModel(it.code, if (isZh) it.chineseName else it.displayName)
                showSourcePicker = false
            },
            onDismiss = { showSourcePicker = false },
        )
    }
    // 目标语言选择弹窗
    if (showTargetPicker) {
        LanguagePickerDialog(
            title = stringResource(R.string.language_target_label),
            selected = targetLang,
            languages = MlKitLanguages.MLKIT_TARGET_LANGUAGES,
            onSelect = {
                // 更新到 SettingsRepository（DataStore），通过 Flow 自动同步到 UI
                subtitleManager.updateTargetLanguage(it.code)
                showTargetPicker = false
            },
            onDismiss = { showTargetPicker = false },
        )
    }

    // AI 引擎未配置 API 提醒对话框 — 点击跳转 API 设置页
    if (showLlmConfigAlert) {
        AlertDialog(
            onDismissRequest = { showLlmConfigAlert = false },
            title = { Text(text = stringResource(R.string.api_not_configured_title)) },
            text = { Text(text = stringResource(R.string.api_not_configured_msg)) },
            confirmButton = {
                TextButton(onClick = {
                    showLlmConfigAlert = false
                    onNavigateToApi()
                }) {
                    Text(text = stringResource(R.string.api_go_config))
                }
            },
            dismissButton = {
                TextButton(onClick = { showLlmConfigAlert = false }) {
                    Text(text = stringResource(R.string.common_cancel))
                }
            },
        )
    }

    // 云端翻译未配置提醒对话框 — 点击跳转云端翻译设置页
    if (showCloudConfigAlert) {
        AlertDialog(
            onDismissRequest = { showCloudConfigAlert = false },
            title = { Text(text = stringResource(R.string.cloud_not_configured_title)) },
            text = { Text(text = stringResource(R.string.cloud_not_configured_msg)) },
            confirmButton = {
                TextButton(onClick = {
                    showCloudConfigAlert = false
                    onNavigateToCloud()
                }) {
                    Text(text = stringResource(R.string.cloud_go_config))
                }
            },
            dismissButton = {
                TextButton(onClick = { showCloudConfigAlert = false }) {
                    Text(text = stringResource(R.string.cloud_cancel))
                }
            },
        )
    }

    // 离线翻译模型下载失败弹窗。
    // 正文只给**一句人话**（按失败分类选文案）；技术细节（下载域名 / 解析到的 IP /
    // 证书校验结论 / 原始异常）不在这里，而是收进「设置 → 翻译模型诊断」。
    // 这样弹窗从"标题 + 三四行长文 + 提示句 + 两个按钮"缩到"标题 + 一行 + 两个按钮"。
    if (transModelState.status == SubtitleManager.TranslationModelStatus.FAILED) {
        // 语言对不受支持时"重试"永远不会成功，只给一个"知道了"，
        // 不摆一个点了没用的按钮。
        val unsupported = transModelState.failureKind == TranslationPrepFailureKind.UNSUPPORTED_LANGUAGE
        AlertDialog(
            onDismissRequest = { subtitleManager.dismissTranslationModelError() },
            title = { Text(text = stringResource(R.string.trans_model_failed_title)) },
            text = { Text(text = stringResource(failureKindTextRes(transModelState.failureKind))) },
            dismissButton = {
                if (!unsupported) {
                    TextButton(onClick = { subtitleManager.dismissTranslationModelError() }) {
                        Text(text = stringResource(R.string.trans_model_later))
                    }
                }
            },
            confirmButton = {
                if (unsupported) {
                    TextButton(onClick = { subtitleManager.dismissTranslationModelError() }) {
                        Text(text = stringResource(R.string.trans_model_got_it))
                    }
                } else {
                    TextButton(onClick = { subtitleManager.retryTranslationPrep() }) {
                        Text(text = stringResource(R.string.trans_model_retry))
                    }
                }
            },
        )
    }

    // ASR 模型下载提示弹窗 — 源语言切换时模型未下载则弹出
    // 明确告知所需模型的名称与体积，避免用户下错模型（多语种模型不覆盖中英文）
    asrDownloadRequest?.let { req ->
        val sizeMb = req.modelSizeBytes / 1024 / 1024
        val sizeText = if (sizeMb > 0) "$sizeMb MB" else ""
        AlertDialog(
            onDismissRequest = { subtitleManager.dismissAsrDownload() },
            title = { Text(text = stringResource(R.string.asr_model_not_downloaded_title)) },
            text = {
                Column {
                    Text(
                        text =
                            stringResource(
                                R.string.asr_model_not_downloaded_msg,
                                req.languageDisplayName,
                                req.modelDisplayName,
                                sizeText,
                            ),
                    )
                    Spacer(modifier = Modifier.height(Dimens.SpaceSm))
                    Text(
                        text = stringResource(R.string.asr_model_not_downloaded_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { subtitleManager.dismissAsrDownload() }) {
                    Text(text = stringResource(R.string.cloud_cancel))
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    subtitleManager.dismissAsrDownload()
                    onNavigateToLocal()
                }) {
                    Text(text = stringResource(R.string.asr_model_go_download))
                }
            },
        )
    }

    // 结束课堂只能在全屏课堂里做。首页在课堂进行时会被全屏课堂整页覆盖，
    // 再留一个样式完全不同的底部结束面板，只会让“结束”出现两套逻辑（其中一套还没人看得到）。
}

/** 首页配置状态行：左侧标题，右侧状态 + 箭头；整行可点。 */
@Composable
private fun HomeStatusRow(
    title: String,
    value: String,
    ok: Boolean,
    onClick: () -> Unit,
) {
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .clickable(onClick = onClick)
                .padding(vertical = 10.dp, horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier =
                Modifier
                    .size(8.dp)
                    .clip(CircleShape)
                    .background(if (ok) Color(0xFF2EB89A) else Color(0xFFFFA726)),
        )
        Spacer(Modifier.width(10.dp))
        Text(title, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        Text(
            text = value,
            style = MaterialTheme.typography.bodySmall,
            color = if (ok) Color(0xFF2E7D32) else MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.width(4.dp))
        Text("›", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** 翻译引擎选择区域：LOCAL(ML Kit) / CLOUD / AI 三档。ASR 引擎与翻译解耦，仅由源语言决定。 */
@Composable
private fun EngineSection(
    selected: TranslationEngine,
    onSelect: (TranslationEngine) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier.fillMaxWidth()) {
        // 区域标题
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(R.string.engine_section_title),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onBackground,
            )
        }
        Spacer(modifier = Modifier.height(Dimens.SpaceMd))
        // 三个引擎卡片横向排列
        Row(
            horizontalArrangement = Arrangement.spacedBy(Dimens.SpaceSm),
            modifier = Modifier.fillMaxWidth(),
        ) {
            // 本地翻译
            EngineCard(
                title = stringResource(R.string.engine_local_title),
                subtitle = stringResource(R.string.engine_local_subtitle),
                icon = Icons.Filled.FlashOn,
                selected = selected == TranslationEngine.LOCAL,
                onClick = { onSelect(TranslationEngine.LOCAL) },
                accent = EngineAccent.Blue,
                modifier = Modifier.weight(1f),
            )
            // 云端翻译
            EngineCard(
                title = stringResource(R.string.engine_cloud_title),
                subtitle = stringResource(R.string.engine_cloud_subtitle),
                icon = Icons.Filled.Cloud,
                selected = selected == TranslationEngine.CLOUD,
                onClick = { onSelect(TranslationEngine.CLOUD) },
                accent = EngineAccent.Orange,
                modifier = Modifier.weight(1f),
            )
            // AI 翻译
            EngineCard(
                title = stringResource(R.string.engine_ai_title),
                subtitle = stringResource(R.string.engine_ai_subtitle),
                icon = Icons.Filled.AutoAwesome,
                selected = selected == TranslationEngine.AI,
                onClick = { onSelect(TranslationEngine.AI) },
                accent = EngineAccent.Purple,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

// ============================== 翻译与语言 ==============================

/**
 * 首页唯一的翻译入口。
 *
 * 这里只放三件事：翻译方式、识别语言、翻译语言。旧首页把同样的内容做成
 * 三张等大的引擎卡 + 一个语言切换器 + 一个可折叠卡片，展开后接近两屏；
 * 但用户真正需要决定的只有“用哪种翻译”和“翻成什么语言”。
 */
@Composable
private fun TranslationSetupDialog(
    engine: TranslationEngine,
    source: MlKitLanguage,
    target: MlKitLanguage,
    isLlmReady: Boolean,
    hasCloudKey: Boolean,
    downloading: Boolean,
    onSelectEngine: (TranslationEngine) -> Unit,
    onPickSource: () -> Unit,
    onPickTarget: () -> Unit,
    onSwap: () -> Unit,
    onGoCloud: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("翻译与语言") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(Dimens.SpaceSm)) {
                Text(
                    "翻译方式",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(Dimens.SpaceXs)) {
                    listOf(
                        TranslationEngine.LOCAL to "本地",
                        TranslationEngine.CLOUD to "云端",
                        TranslationEngine.AI to "AI",
                    ).forEach { (value, label) ->
                        FilterChip(
                            selected = engine == value,
                            onClick = { onSelectEngine(value) },
                            label = { Text(label) },
                        )
                    }
                }
                Text(
                    text =
                        when (engine) {
                            TranslationEngine.LOCAL -> "本机 ML Kit 离线翻译：不联网、不计费，首次需下载语言包。"
                            TranslationEngine.CLOUD -> "云端翻译 API：质量更稳，按服务商计费。"
                            TranslationEngine.AI ->
                                if (isLlmReady) "用你配置的大模型翻译：结合上下文，术语更准。" else "尚未配置大模型 Key。"
                        },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (engine == TranslationEngine.CLOUD && !hasCloudKey) {
                    TextButton(onClick = onGoCloud) { Text("云端翻译未配置 Key，去配置") }
                }
                if (downloading) {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }
                HorizontalDivider()
                LanguageRow(label = "识别语言", value = source.chineseName, onClick = onPickSource)
                LanguageRow(label = "翻译为", value = target.chineseName, onClick = onPickTarget)
                TextButton(onClick = onSwap) { Text("互换识别 / 翻译语言") }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("完成") } },
    )
}

@Composable
private fun LanguageRow(
    label: String,
    value: String,
    onClick: () -> Unit,
) {
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(Dimens.CornerMd))
                .clickable(onClick = onClick)
                .padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
        Text(value, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(" ›", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

// ============================== 助手屏 ==============================

/**
 * 聊天消息数据类
 * @param text 消息内容
 * @param isFromUser 是否来自用户
 * @param timestamp 时间戳
 */
data class ChatMessage(
    val text: String,
    val isFromUser: Boolean,
    val timestamp: String = "10:30",
)

/** AI 助手页：LLM 多轮对话 + imePadding 跟随软键盘 + 麦克风长按 SpeechRecognizer + 声波动画。 */
@Composable
fun AssistantScreen(onBack: (() -> Unit)? = null) {
    val viewModel: io.github.ztfang.eye.viewmodel.AssistantViewModel = hiltViewModel()
    val subtitleManager = viewModel.subtitleManager
    val context = LocalContext.current
    val messages by viewModel.messages.collectAsState()
    val isLoading by viewModel.isLoading.collectAsState()

    var inputText by remember { mutableStateOf("") }
    // 麦克风识别状态：true=正在听写
    var isListening by remember { mutableStateOf(false) }
    // 协程作用域
    val coroutineScope = rememberCoroutineScope()

    // 助手界面麦克风权限请求启动器
    val micPermissionLauncher =
        rememberLauncherForActivityResult(
            ActivityResultContracts.RequestPermission(),
        ) { granted ->
            if (granted) {
                Toast.makeText(context, context.getString(R.string.tip_mic_permission_granted), Toast.LENGTH_SHORT).show()
            } else {
                Toast.makeText(context, context.getString(R.string.tip_mic_permission_denied), Toast.LENGTH_LONG).show()
            }
        }

    // 自动滚动到底部
    val listState =
        androidx.compose.foundation.lazy
            .rememberLazyListState()
    LaunchedEffect(messages.size) {
        if (messages.isNotEmpty()) {
            listState.animateScrollToItem(messages.lastIndex)
        }
    }

    Column(
        modifier =
            Modifier
                .fillMaxSize()
                // 助手页没有底部 Tab 栏，也没有别的组件替它处理键盘：输入框聚焦时必须自己
                // 让出软键盘高度，否则输入框和发送键被键盘盖住（表现为“发不出去”）。
                .imePadding(),
    ) {
        // 顶部栏（含返回 + 清除按钮）；助手页不再有底部 Tab，返回键必须显式给出来
        AssistantTopBar(onClearClick = { viewModel.clearMessages() }, onBack = onBack)

        // 消息列表
        LazyColumn(
            state = listState,
            modifier =
                Modifier
                    .weight(1f)
                    .fillMaxWidth(),
            reverseLayout = false,
            verticalArrangement = Arrangement.spacedBy(Dimens.MessageSpacing),
        ) {
            items(messages) { msg ->
                ChatBubble(
                    text = msg.text,
                    timestamp = msg.timestamp,
                    isFromAi = !msg.isFromUser,
                    isRead = msg.isFromUser,
                )
            }
            // 加载中提示
            if (isLoading) {
                item {
                    Box(
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .padding(Dimens.SpaceMd),
                        contentAlignment = Alignment.Center,
                    ) {
                        androidx.compose.material3.CircularProgressIndicator(
                            modifier = Modifier.size(24.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
            }
        }

        // 订阅语音输入实时文本（Vosk 本地识别）
        val voiceText by subtitleManager.voiceInputText.collectAsState()
        // 输入框显示逻辑：正在识别时显示语音识别文本，否则显示用户输入
        val displayText = if (isListening) voiceText else inputText

        MessageInputBar(
            text = displayText,
            onTextChange = {
                // 用户手动编辑时，切换到手动输入模式
                isListening = false
                inputText = it
            },
            onSend = {
                val textToSend = if (isListening) voiceText else inputText
                if (textToSend.isNotBlank()) {
                    viewModel.sendUserMessage(textToSend)
                    inputText = ""
                    // 停止语音识别并清空
                    if (isListening) {
                        subtitleManager.stopVoiceInput()
                        isListening = false
                    }
                }
            },
            isListening = isListening,
            onMicClick = {
                if (isListening) {
                    // 停止识别，直接把识别结果填入输入框（不润色）
                    val rawResult = subtitleManager.stopVoiceInput()
                    isListening = false
                    if (rawResult.isNotBlank()) {
                        val currentText = inputText
                        inputText =
                            if (currentText.isBlank()) {
                                rawResult
                            } else {
                                "$currentText $rawResult"
                            }
                    }
                } else {
                    val hasPerm =
                        androidx.core.content.ContextCompat.checkSelfPermission(
                            context,
                            android.Manifest.permission.RECORD_AUDIO,
                        ) == android.content.pm.PackageManager.PERMISSION_GRANTED
                    if (!hasPerm) {
                        Toast.makeText(context, context.getString(R.string.tip_mic_permission_please), Toast.LENGTH_SHORT).show()
                        micPermissionLauncher.launch(android.Manifest.permission.RECORD_AUDIO)
                    } else {
                        isListening = true
                        subtitleManager.startVoiceInput()
                    }
                }
            },
            modifier = Modifier.padding(bottom = 8.dp),
        )
    }
}

// ============================== 设置屏 ==============================

/** 设置页分组标题：一行小字，替代“一张大卡塞 9 行”的平铺。 */
@Composable
private fun SettingsSectionLabel(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier =
            Modifier
                .fillMaxWidth()
                .padding(start = Dimens.ScreenPaddingH + 8.dp, top = 4.dp),
    )
}

/** 设置页：课堂与识别 / AI 与翻译 / 外观与数据 / 关于。 */
@Composable
fun SettingsScreen(
    onLocalClick: () -> Unit = {}, // 点击本地模型设置
    onApiClick: () -> Unit = {}, // 点击 API 设置
    onCloudClick: () -> Unit = {}, // 点击云端翻译设置
    onCloudAsrClick: () -> Unit = {}, // 点击云端语音识别
    onHelpClick: () -> Unit = {}, // 右上角问号：重新查看引导/帮助
    onPersonalizationClick: () -> Unit = {}, // 点击个性化设置
    onHistoryClick: () -> Unit = {}, // 点击历史记录
    onShareClick: () -> Unit = {}, // 点击分享给朋友
    translationDiagnostics: String? = null, // 最近一次离线模型失败的技术细节
    onClearTranslationDiagnostics: () -> Unit = {},
    settingsViewModel: io.github.ztfang.eye.viewmodel.SettingsViewModel = hiltViewModel(),
) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    // 检查更新状态：null=未检查, "checking"=检查中, "latest"=已最新, "new=版本号"=有新版, "error"=失败
    var updateState by remember { mutableStateOf<String?>(null) }
    var updateUrl by remember { mutableStateOf<String?>(null) }
    var latestVersion by remember { mutableStateOf<String?>(null) }
    // Release 更新说明（GitHub release body）
    var releaseNotes by remember { mutableStateOf<String?>(null) }
    // 更新弹窗是否显示
    var showUpdateDialog by remember { mutableStateOf(false) }
    // 下载状态：null=未下载, "downloading"=下载中(进度%), "downloaded"=已下载待安装, "dl_error"=下载失败
    var downloadState by remember { mutableStateOf<String?>(null) }
    var downloadId by remember { mutableStateOf<Long?>(null) }
    // 界面语言选择弹窗
    var showLanguagePicker by remember { mutableStateOf(false) }
    // 意见反馈弹窗（内容直接发到开发者 QQ 邮箱，走系统邮件客户端预填）
    var showFeedbackDialog by remember { mutableStateOf(false) }
    var feedbackText by remember { mutableStateOf("") }
    var feedbackContact by remember { mutableStateOf("") }
    // 翻译模型诊断弹窗
    var showTransDiagnostics by remember { mutableStateOf(false) }
    val currentLanguage by settingsViewModel.interfaceLanguage.collectAsState(initial = "zh")

    /**
     * 语义化版本比较
     * @return remote 比 current 新返回 true
     */
    fun isNewerVersion(
        current: String,
        remote: String,
    ): Boolean {
        val cur = current.removePrefix("v").split(".").map { it.toIntOrNull() ?: 0 }
        val rem = remote.removePrefix("v").split(".").map { it.toIntOrNull() ?: 0 }
        val maxLen = maxOf(cur.size, rem.size)
        for (i in 0 until maxLen) {
            val c = cur.getOrElse(i) { 0 }
            val r = rem.getOrElse(i) { 0 }
            if (r > c) return true
            if (r < c) return false
        }
        return false
    }

    /** 异步检查 GitHub 最新 release */
    fun doCheckUpdate() {
        updateState = "checking"
        coroutineScope.launch(Dispatchers.IO) {
            try {
                // 仓库已迁移到 jason121233/ClassEcho；旧地址 zt-Fang/EyeOpener-Translator
                // 已经没有新版本，继续指向它会导致「检查更新」永远显示已是最新。
                val url = java.net.URL("https://api.github.com/repos/jason121233/ClassEcho/releases/latest")
                val conn = url.openConnection() as java.net.HttpURLConnection
                conn.requestMethod = "GET"
                conn.connectTimeout = 8000
                conn.readTimeout = 8000
                conn.setRequestProperty("Accept", "application/vnd.github.v3+json")
                val response = conn.inputStream.bufferedReader().use { it.readText() }
                val json = org.json.JSONObject(response)
                val latest = json.optString("tag_name", json.optString("name", ""))
                // 提取 release 更新说明（body 字段）
                val notes = json.optString("body", "").ifBlank { context.getString(R.string.update_no_notes) }
                val apkAsset =
                    json.getJSONArray("assets").let { arr ->
                        (0 until arr.length()).firstNotNullOfOrNull { i ->
                            val obj = arr.getJSONObject(i)
                            if (obj.getString("name").endsWith(".apk")) obj.getString("browser_download_url") else null
                        }
                    } ?: json.getString("html_url")
                // 从 BuildConfig 读取当前版本号，替换硬编码
                val current = BuildConfig.VERSION_NAME
                if (isNewerVersion(current, latest)) {
                    updateState = "new=$latest"
                    latestVersion = latest
                    releaseNotes = notes
                    updateUrl = apkAsset
                    // 有新版本 → 弹窗询问
                    showUpdateDialog = true
                } else {
                    updateState = "latest"
                    // 已是最新 → Toast 提示
                    coroutineScope.launch(Dispatchers.Main) {
                        Toast.makeText(context, context.getString(R.string.update_already_latest), Toast.LENGTH_SHORT).show()
                    }
                }
            } catch (e: Exception) {
                updateState = "error"
                coroutineScope.launch(Dispatchers.Main) {
                    Toast.makeText(context, context.getString(R.string.update_check_failed), Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    /** 应用内下载 APK，完成后调起安装 */
    fun startDownloadApk() {
        val apkUrl = updateUrl ?: return
        downloadState = "downloading=0"
        // 在 IO 线程执行下载和进度查询
        coroutineScope.launch(Dispatchers.IO) {
            try {
                val dm = context.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
                val request =
                    DownloadManager.Request(android.net.Uri.parse(apkUrl)).apply {
                        setTitle(context.getString(R.string.update_notification_title))
                        setDescription(context.getString(R.string.update_notification_desc))
                        // 下载到应用专属目录，无需存储权限
                        setDestinationInExternalFilesDir(
                            context,
                            Environment.DIRECTORY_DOWNLOADS,
                            "ClassEcho-update.apk",
                        )
                        setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE)
                        setAllowedOverMetered(true)
                        setAllowedOverRoaming(true)
                    }
                val id = dm.enqueue(request)
                downloadId = id

                // 轮询查询下载进度
                var lastProgress = -1
                while (true) {
                    val query = DownloadManager.Query().setFilterById(id)
                    val cursor = dm.query(query)
                    if (cursor != null && cursor.moveToFirst()) {
                        val status = cursor.getInt(cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS))
                        val total = cursor.getLong(cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_TOTAL_SIZE_BYTES))
                        val downloaded = cursor.getLong(cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR))
                        cursor.close()

                        when (status) {
                            DownloadManager.STATUS_SUCCESSFUL -> {
                                downloadState = "downloaded"
                                break
                            }
                            DownloadManager.STATUS_FAILED -> {
                                downloadState = "dl_error"
                                break
                            }
                            DownloadManager.STATUS_RUNNING -> {
                                val progress = if (total > 0) (downloaded * 100 / total).toInt() else 0
                                if (progress != lastProgress) {
                                    downloadState = "downloading=$progress"
                                    lastProgress = progress
                                }
                            }
                        }
                    } else {
                        cursor?.close()
                    }
                    delay(500) // 每 500ms 查询一次进度
                }
            } catch (e: Exception) {
                downloadState = "dl_error"
            }
        }
    }

    /** 调起系统安装器安装已下载的 APK */
    fun installApk() {
        try {
            val apkFile =
                java.io.File(
                    context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS),
                    "ClassEcho-update.apk",
                )
            if (!apkFile.exists()) {
                downloadState = "dl_error"
                return
            }
            val uri =
                androidx.core.content.FileProvider.getUriForFile(
                    context,
                    "${context.packageName}.fileprovider",
                    apkFile,
                )
            val intent =
                Intent(Intent.ACTION_VIEW).apply {
                    setDataAndType(uri, "application/vnd.android.package-archive")
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
            context.startActivity(intent)
        } catch (e: Exception) {
            // 安装失败，回退到浏览器下载
            val url = updateUrl ?: return
            val intent = Intent(Intent.ACTION_VIEW, android.net.Uri.parse(url))
            context.startActivity(intent)
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        // 页面标题 + 右上角帮助（问号从首页移到这里）
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(
                        start = Dimens.ScreenPaddingH,
                        top = Dimens.ScreenPaddingTop + Dimens.SpaceSm,
                        end = Dimens.ScreenPaddingH,
                    ),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(R.string.settings_screen_title),
                style = MaterialTheme.typography.headlineSmall,
                color = MaterialTheme.colorScheme.onBackground,
                modifier = Modifier.weight(1f),
            )
            Box(
                modifier =
                    Modifier
                        .size(44.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.7f))
                        .clickable(onClick = onHelpClick),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.HelpOutline,
                    contentDescription = "帮助",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(22.dp),
                )
            }
        }
        Spacer(modifier = Modifier.height(Dimens.SpaceMd))

        // 设置列表
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(Dimens.SettingsSectionGap),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            // 分组 1：课堂与识别
            item { SettingsSectionLabel("课堂与识别") }
            item {
                SettingsCard(
                    modifier = Modifier.padding(horizontal = Dimens.ScreenPaddingH),
                ) {
                    SettingsRow(
                        icon = Icons.Filled.Subtitles,
                        label = stringResource(R.string.settings_row_local),
                        accent = AccentTone.Purple,
                        onClick = onLocalClick,
                    )
                    SettingsRow(
                        icon = Icons.Filled.Cloud,
                        label = stringResource(R.string.settings_row_cloud_asr),
                        accent = AccentTone.Mint,
                        onClick = onCloudAsrClick,
                    )
                }
            }

            // 分组 2：AI 与翻译（三个 Key 入口放在一起，找 Key 不用在 9 行里翻）
            item { SettingsSectionLabel("AI 与翻译") }
            item {
                SettingsCard(
                    modifier = Modifier.padding(horizontal = Dimens.ScreenPaddingH),
                ) {
                    SettingsRow(
                        icon = Icons.Filled.Settings,
                        label = stringResource(R.string.settings_row_api),
                        accent = AccentTone.Mint,
                        onClick = onApiClick,
                    )
                    SettingsRow(
                        icon = Icons.Filled.Language,
                        label = stringResource(R.string.settings_row_cloud),
                        accent = AccentTone.Sky,
                        onClick = onCloudClick,
                    )
                    SettingsRow(
                        icon = Icons.Filled.Search,
                        label = stringResource(R.string.settings_row_trans_diagnostics),
                        accent = AccentTone.Mint,
                        onClick = { showTransDiagnostics = true },
                    )
                }
            }

            // 分组 3：外观与数据
            item { SettingsSectionLabel("外观与数据") }
            item {
                SettingsCard(
                    modifier = Modifier.padding(horizontal = Dimens.ScreenPaddingH),
                ) {
                    SettingsRow(
                        icon = Icons.Filled.Language,
                        label = stringResource(R.string.settings_row_interface_language),
                        accent = AccentTone.Blue,
                        value = LocaleHelper.getDisplayName(currentLanguage),
                        onClick = { showLanguagePicker = true },
                    )
                    SettingsRow(
                        icon = Icons.Filled.Person,
                        label = stringResource(R.string.personalization_entry),
                        accent = AccentTone.Pink,
                        onClick = onPersonalizationClick,
                    )
                    SettingsRow(
                        icon = Icons.Filled.CopyAll,
                        label = stringResource(R.string.settings_row_history),
                        accent = AccentTone.Coral,
                        onClick = onHistoryClick,
                    )
                }
            }

            // 分组 4：关于
            item { SettingsSectionLabel("关于") }
            item {
                SettingsCard(
                    modifier = Modifier.padding(horizontal = Dimens.ScreenPaddingH),
                ) {
                    SettingsRow(
                        icon = Icons.Filled.Share,
                        label = stringResource(R.string.settings_row_share),
                        accent = AccentTone.Sky,
                        onClick = onShareClick,
                    )
                    SettingsRow(
                        icon = Icons.Filled.Star,
                        label = stringResource(R.string.settings_row_feedback),
                        accent = AccentTone.Amber,
                        onClick = {
                            // 一律走站内弹窗 → 邮件客户端，不再跳外部问卷页
                            feedbackText = ""
                            feedbackContact = ""
                            showFeedbackDialog = true
                        },
                    )
                    val updateValue =
                        when {
                            downloadState?.startsWith("downloading=") == true -> {
                                val pct = downloadState?.removePrefix("downloading=") ?: "0"
                                context.getString(R.string.update_downloading, pct.toIntOrNull() ?: 0)
                            }
                            downloadState == "downloaded" -> context.getString(R.string.update_tap_install)
                            downloadState == "dl_error" -> context.getString(R.string.update_download_failed_retry)
                            updateState == "checking" -> context.getString(R.string.update_checking)
                            updateState == "latest" -> context.getString(R.string.update_latest)
                            updateState == "error" -> context.getString(R.string.update_check_error)
                            updateState?.startsWith("new=") == true ->
                                context.getString(R.string.update_new_version, updateState?.removePrefix("new="))
                            else -> ""
                        }
                    val updateValueColor =
                        when {
                            downloadState == "downloaded" -> Color(0xFF2E7D32)
                            downloadState == "dl_error" -> MaterialTheme.colorScheme.error
                            updateState == "latest" -> Color(0xFF2E7D32)
                            updateState == "error" -> MaterialTheme.colorScheme.error
                            updateState?.startsWith("new=") == true -> MaterialTheme.colorScheme.primary
                            else -> MaterialTheme.colorScheme.onSurfaceVariant
                        }
                    SettingsRow(
                        icon = Icons.Filled.Refresh,
                        label = stringResource(R.string.settings_row_check_update),
                        accent = AccentTone.Coral,
                        value = updateValue,
                        valueColor = updateValueColor,
                        onClick = {
                            when {
                                // 下载中：不响应点击
                                downloadState?.startsWith("downloading=") == true -> {}
                                // 已下载：点击安装
                                downloadState == "downloaded" -> installApk()
                                // 下载失败：重新下载
                                downloadState == "dl_error" -> startDownloadApk()
                                // 检查中：不响应
                                updateState == "checking" -> {}
                                // 已有新版本（弹窗被关了）：重新弹窗
                                updateState?.startsWith("new=") == true -> showUpdateDialog = true
                                // 其他：触发检查
                                else -> {
                                    downloadState = null
                                    doCheckUpdate()
                                }
                            }
                        },
                    )
                }
            }

            item { Spacer(modifier = Modifier.height(Dimens.SpaceMd)) }
        }
    }

    // 翻译模型诊断弹窗：呈现最近一次失败的技术细节（下载域名 / 解析到的 IP /
    // 证书校验结论 / 原始异常）。刻意放在设置里而不是失败弹窗里——
    // 普通用户不需要看这些，但排障的人必须能找到，所以两处分开。
    if (showTransDiagnostics) {
        val detail = translationDiagnostics
        AlertDialog(
            onDismissRequest = { showTransDiagnostics = false },
            title = { Text(stringResource(R.string.trans_diag_title)) },
            text = {
                if (detail.isNullOrBlank()) {
                    Text(text = stringResource(R.string.trans_diag_empty))
                } else {
                    // 技术细节可能很长，允许滚动，避免撑爆弹窗
                    Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                        Text(
                            text = detail,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            },
            dismissButton = {
                if (!detail.isNullOrBlank()) {
                    TextButton(onClick = onClearTranslationDiagnostics) {
                        Text(text = stringResource(R.string.trans_diag_clear))
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showTransDiagnostics = false }) {
                    Text(text = stringResource(R.string.trans_diag_close))
                }
            },
        )
    }

    // 界面语言选择弹窗
    if (showLanguagePicker) {
        val languages = listOf("zh" to stringResource(R.string.lang_zh), "en" to stringResource(R.string.lang_en))
        AlertDialog(
            onDismissRequest = { showLanguagePicker = false },
            title = { Text(stringResource(R.string.settings_row_interface_language)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(Dimens.SpaceSm)) {
                    languages.forEach { (code, name) ->
                        val selected = code == currentLanguage
                        Row(
                            modifier =
                                Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(Dimens.CornerMd))
                                    .clickable {
                                        if (code != currentLanguage) {
                                            settingsViewModel.setInterfaceLanguage(code)
                                            LocaleHelper.updateAppLocale(code)
                                            (context as? ComponentActivity)?.recreate()
                                        }
                                        showLanguagePicker = false
                                    }.padding(Dimens.SpaceSm),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = name,
                                style = MaterialTheme.typography.bodyLarge,
                                modifier = Modifier.weight(1f),
                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                color =
                                    if (selected) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.onBackground
                                    },
                            )
                            if (selected) {
                                Icon(
                                    imageVector = Icons.Filled.Check,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(Dimens.SpaceLg),
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showLanguagePicker = false }) {
                    Text(stringResource(android.R.string.cancel))
                }
            },
        )
    }

    // ========== 意见反馈弹窗：写内容 → 唤起邮件客户端预填 ==========
    if (showFeedbackDialog) {
        AlertDialog(
            onDismissRequest = { showFeedbackDialog = false },
            title = { Text(stringResource(R.string.feedback_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(Dimens.SpaceSm)) {
                    Text(
                        // 把收件邮箱直接写出来，用户点之前就知道发去哪
                        text =
                            stringResource(
                                R.string.feedback_hint,
                                FeedbackMailer.address().ifBlank { "开发者邮箱" },
                            ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    OutlinedTextField(
                        value = feedbackText,
                        onValueChange = { if (it.length <= FeedbackMailer.MAX_USER_TEXT) feedbackText = it },
                        modifier = Modifier.fillMaxWidth().heightIn(min = 132.dp),
                        placeholder = { Text(stringResource(R.string.feedback_placeholder)) },
                        minLines = 5,
                        maxLines = 9,
                    )
                    OutlinedTextField(
                        value = feedbackContact,
                        onValueChange = { if (it.length <= 60) feedbackContact = it },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        placeholder = { Text(stringResource(R.string.feedback_contact_hint)) },
                    )
                    // 没配邮箱的手机（比如刚从商店装的纯新机）走这条路：整段复制，粘到 QQ / 微信发过来
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                        TextButton(
                            onClick = {
                                val text =
                                    FeedbackMailer.subject() + "\n\n" +
                                        FeedbackMailer.buildBody(context, feedbackText, feedbackContact)
                                val ok = FeedbackMailer.copyToClipboard(context, text)
                                Toast
                                    .makeText(
                                        context,
                                        context.getString(
                                            if (ok) R.string.feedback_copied else R.string.feedback_copy_failed,
                                        ),
                                        Toast.LENGTH_SHORT,
                                    )
                                    .show()
                            },
                        ) { Text(stringResource(R.string.feedback_copy)) }
                    }
                }
            },
            confirmButton = {
                TextButton(
                    enabled = feedbackText.isNotBlank(),
                    onClick = {
                        val body = FeedbackMailer.buildBody(context, feedbackText, feedbackContact)
                        if (FeedbackMailer.openMailApp(context, body)) {
                            showFeedbackDialog = false
                            Toast
                                .makeText(context, context.getString(R.string.feedback_opened), Toast.LENGTH_SHORT)
                                .show()
                        } else {
                            // 没有邮件客户端就退到剪贴板，不让用户白写一段字
                            FeedbackMailer.copyToClipboard(
                                context,
                                FeedbackMailer.subject() + "\n\n" + body,
                            )
                            Toast
                                .makeText(context, context.getString(R.string.feedback_no_mail_app), Toast.LENGTH_LONG)
                                .show()
                        }
                    },
                ) { Text(stringResource(R.string.feedback_send)) }
            },
            dismissButton = {
                TextButton(onClick = { showFeedbackDialog = false }) {
                    Text(stringResource(android.R.string.cancel))
                }
            },
        )
    }

    // ========== 更新弹窗：显示新版本号 + 更新说明 + 更新/取消 ==========
    if (showUpdateDialog) {
        AlertDialog(
            onDismissRequest = { showUpdateDialog = false },
            title = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Filled.Refresh,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(24.dp),
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = stringResource(R.string.update_dialog_title),
                        style = MaterialTheme.typography.titleLarge,
                    )
                }
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    // 版本号
                    Text(
                        text = stringResource(R.string.update_dialog_latest, latestVersion ?: ""),
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    // 当前版本
                    Text(
                        text = stringResource(R.string.update_dialog_current, BuildConfig.VERSION_NAME),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    // 更新说明标题
                    Text(
                        text = stringResource(R.string.update_dialog_notes_label),
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium,
                    )
                    // 更新说明正文（可滚动）
                    val notes = releaseNotes ?: stringResource(R.string.update_no_notes)
                    Box(
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .heightIn(max = 200.dp)
                                .verticalScroll(rememberScrollState()),
                    ) {
                        Text(
                            text = notes,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurface,
                            lineHeight = MaterialTheme.typography.bodySmall.lineHeight * 1.4,
                        )
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        showUpdateDialog = false
                        startDownloadApk()
                    },
                ) {
                    Text(stringResource(R.string.update_action_update_now))
                }
            },
            dismissButton = {
                TextButton(onClick = { showUpdateDialog = false }) {
                    Text("稍后再说")
                }
            },
        )
    }
}


/** 启动时静默检查 GitHub 最新 release：只有确实有新版才弹窗，检查失败一字不提。 */
@Composable
private fun StartupUpdatePrompt() {
    val context = LocalContext.current
    var latest by remember { mutableStateOf<String?>(null) }
    var downloadUrl by remember { mutableStateOf<String?>(null) }
    var notes by remember { mutableStateOf("") }

    LaunchedEffect(Unit) {
        if (startupUpdateChecked) return@LaunchedEffect
        startupUpdateChecked = true
        val info =
            withContext(Dispatchers.IO) {
                runCatching {
                    val conn =
                        java.net.URL("https://api.github.com/repos/jason121233/ClassEcho/releases/latest")
                            .openConnection() as java.net.HttpURLConnection
                    conn.requestMethod = "GET"
                    conn.connectTimeout = 6_000
                    conn.readTimeout = 6_000
                    conn.setRequestProperty("Accept", "application/vnd.github.v3+json")
                    val json = org.json.JSONObject(conn.inputStream.bufferedReader().use { it.readText() })
                    val tag = json.optString("tag_name", json.optString("name", ""))
                    val apk =
                        json.getJSONArray("assets").let { arr ->
                            (0 until arr.length()).firstNotNullOfOrNull { i ->
                                val obj = arr.getJSONObject(i)
                                if (obj.getString("name").endsWith(".apk")) obj.getString("browser_download_url") else null
                            }
                        } ?: json.optString("html_url")
                    Triple(tag, apk, json.optString("body", ""))
                }.getOrNull()
            }
        val tag = info?.first ?: return@LaunchedEffect
        if (!startupVersionNewer(BuildConfig.VERSION_NAME, tag)) return@LaunchedEffect
        latest = tag
        downloadUrl = info.second
        notes = info.third
    }

    val tag = latest
    if (tag != null) {
        AlertDialog(
            onDismissRequest = { latest = null },
            title = { Text("发现新版本 $tag") },
            text = {
                Text(
                    notes.lineSequence().filter { it.isNotBlank() }.take(8).joinToString("\n").ifBlank {
                        "建议更新到最新版本，体验完整功能。"
                    },
                    maxLines = 10,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val url = downloadUrl
                        latest = null
                        if (!url.isNullOrBlank()) {
                            runCatching {
                                context.startActivity(
                                    Intent(Intent.ACTION_VIEW, android.net.Uri.parse(url)).apply {
                                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                    },
                                )
                            }
                        }
                    },
                ) {
                    Text("去更新")
                }
            },
            dismissButton = {
                TextButton(onClick = { latest = null }) { Text("以后再说") }
            },
        )
    }
}

private var startupUpdateChecked = false

/** 语义化版本比较：remote 比 current 新返回 true。 */
private fun startupVersionNewer(current: String, remote: String): Boolean {
    val cur = current.removePrefix("v").split(".").map { it.toIntOrNull() ?: 0 }
    val rem = remote.removePrefix("v").split(".").map { it.toIntOrNull() ?: 0 }
    for (i in 0 until maxOf(cur.size, rem.size)) {
        val c = cur.getOrElse(i) { 0 }
        val r = rem.getOrElse(i) { 0 }
        if (r > c) return true
        if (r < c) return false
    }
    return false
}
