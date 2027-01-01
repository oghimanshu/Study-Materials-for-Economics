package dev.oghimanshu.econarchive

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.util.Base64
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Book
import androidx.compose.material.icons.filled.CloudDone
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.LibraryBooks
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Quiz
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import com.google.firebase.auth.FirebaseAuth
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.HazeStyle
import dev.chrisbanes.haze.haze
import dev.chrisbanes.haze.hazeChild
import kotlinx.coroutines.launch
import java.io.File
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

enum class ThemeMode(val label: String) {
    System("System"),
    Light("Light"),
    Dark("Dark"),
    AMOLED("AMOLED")
}

enum class PortalTab(val label: String) {
    Learn("Learn"),
    Practice("Practice"),
    Diagrams("Diagrams"),
    References("Refs"),
    Offline("Offline")
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        // Native Android 12+ (API 31+) window blur-behind support
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            window.addFlags(WindowManager.LayoutParams.FLAG_BLUR_BEHIND)
            window.attributes = window.attributes.apply {
                blurBehindRadius = 24
            }
        }

        Thread.setDefaultUncaughtExceptionHandler { _, throwable ->
            val stack = android.util.Log.getStackTraceString(throwable)
            runOnUiThread {
                val tv = android.widget.TextView(this).apply {
                    text = "Crash Report:\n\n$stack"
                    setPadding(32, 64, 32, 32)
                    setTextIsSelectable(true)
                }
                val sv = android.widget.ScrollView(this).apply { addView(tv) }
                setContentView(sv)
            }
        }

        setContent {
            val prefs = remember { getSharedPreferences("econ_prefs", Context.MODE_PRIVATE) }
            var selectedProgramme by remember {
                mutableStateOf(prefs.getString("selected_programme", null) ?: "All")
            }
            var showFirstLaunchPicker by remember {
                mutableStateOf(!prefs.contains("selected_programme"))
            }
            var themeMode by remember {
                val saved = prefs.getString("theme_mode", ThemeMode.System.name)
                mutableStateOf(ThemeMode.entries.find { it.name == saved } ?: ThemeMode.System)
            }
            var liquidGlass by remember {
                mutableStateOf(prefs.getBoolean("liquid_glass", true))
            }
            var userName by remember {
                mutableStateOf(prefs.getString("user_name", "") ?: "")
            }
            var facultyUnlocked by remember {
                mutableStateOf(prefs.getBoolean("faculty_unlocked", false))
            }
            val studyStreak = remember {
                val fmt = SimpleDateFormat("yyyy-MM-dd", Locale.US)
                val cal = Calendar.getInstance()
                val today = fmt.format(cal.time)
                cal.add(Calendar.DAY_OF_YEAR, -1)
                val yesterday = fmt.format(cal.time)
                val lastDate = prefs.getString("last_study_date", null)
                val currentStreak = prefs.getInt("study_streak", 0)
                val newStreak = when (lastDate) {
                    today -> currentStreak.coerceAtLeast(1)
                    yesterday -> currentStreak + 1
                    else -> 1
                }
                prefs.edit()
                    .putInt("study_streak", newStreak)
                    .putString("last_study_date", today)
                    .apply()
                newStreak
            }

            EconStudyPortalTheme(
                selectedProgramme = selectedProgramme,
                themeMode = themeMode
            ) {
                EconStudyPortalApp(
                    selectedProgramme = selectedProgramme,
                    onProgrammeSelected = { prog ->
                        selectedProgramme = prog
                        prefs.edit().putString("selected_programme", prog).apply()
                    },
                    showFirstLaunchPicker = showFirstLaunchPicker,
                    onDismissFirstLaunchPicker = { showFirstLaunchPicker = false },
                    themeMode = themeMode,
                    onThemeModeChange = { mode ->
                        themeMode = mode
                        prefs.edit().putString("theme_mode", mode.name).apply()
                    },
                    liquidGlass = liquidGlass,
                    onLiquidGlassChange = { enabled ->
                        liquidGlass = enabled
                        prefs.edit().putBoolean("liquid_glass", enabled).apply()
                    },
                    userName = userName,
                    onUserNameChange = { name ->
                        userName = name
                        prefs.edit().putString("user_name", name).apply()
                    },
                    facultyUnlocked = facultyUnlocked,
                    onFacultyUnlockedChange = { unlocked ->
                        facultyUnlocked = unlocked
                        prefs.edit().putBoolean("faculty_unlocked", unlocked).apply()
                    },
                    studyStreak = studyStreak
                )
            }
        }
    }
}

fun Modifier.liquidGlassRefraction(enabled: Boolean): Modifier {
    if (!enabled || Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return this
    val agsl = """
        uniform shader content;
        uniform float2 size;
        half4 main(float2 coord) {
            float2 uv = coord / max(size, float2(1.0));
            float2 center = uv - 0.5;
            float dist = length(center);
            float edge = smoothstep(0.28, 0.50, dist);
            float2 baseCoord = coord + center * edge * 12.0;
            half4 col = content.eval(clamp(baseCoord, float2(0.0), size));
            float diag = clamp(1.0 - (uv.x + uv.y) * 0.5, 0.0, 1.0);
            half sheen = half(diag * diag * diag * 0.06) * col.a;
            return half4(clamp(col.r + sheen, 0.0, 1.0), clamp(col.g + sheen, 0.0, 1.0), clamp(col.b + sheen, 0.0, 1.0), col.a);
        }
    """.trimIndent()
    return this.graphicsLayer {
        val shader = RuntimeShader(agsl)
        shader.setFloatUniform("size", size.width, size.height)
        renderEffect = RenderEffect.createRuntimeShaderEffect(shader, "content").asComposeRenderEffect()
        clip = true
    }
}

fun programmeAccentColor(programme: String): Color = when {
    programme.contains("MABE", ignoreCase = true) || programme.contains("MA Business", ignoreCase = true) -> Color(0xFF4F46E5)       // Indigo
    programme.contains("SYBCom", ignoreCase = true) && programme.contains("IV", ignoreCase = true) -> Color(0xFF0D9488)            // Teal
    programme.contains("FYBCom", ignoreCase = true) -> Color(0xFFD97706)                                                           // Amber
    programme.contains("TYBCom", ignoreCase = true) -> Color(0xFF9333EA)                                                           // Purple
    programme.contains("SYBCom", ignoreCase = true) && programme.contains("III", ignoreCase = true) -> Color(0xFF0284C7)           // Sky Blue
    else -> Color(0xFF2563EB)                                                                                                      // Default Royal Blue
}

@Composable
fun EconStudyPortalTheme(
    selectedProgramme: String = "All",
    themeMode: ThemeMode = ThemeMode.System,
    content: @Composable () -> Unit
) {
    val context = LocalContext.current
    val darkTheme = when (themeMode) {
        ThemeMode.System -> isSystemInDarkTheme()
        ThemeMode.Light -> false
        ThemeMode.Dark, ThemeMode.AMOLED -> true
    }
    val baseScheme = when {
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }
        darkTheme -> darkColorScheme()
        else -> lightColorScheme()
    }
    val surfaceAdjustedScheme = if (themeMode == ThemeMode.AMOLED) {
        baseScheme.copy(
            background = Color.Black,
            surface = Color.Black,
            surfaceContainerHigh = Color(0xFF0B0F19)
        )
    } else {
        baseScheme
    }

    val targetAccent = if (selectedProgramme == "All") {
        surfaceAdjustedScheme.primary
    } else {
        programmeAccentColor(selectedProgramme)
    }
    val animatedPrimary by animateColorAsState(
        targetValue = targetAccent,
        animationSpec = tween(durationMillis = 450),
        label = "programmePrimary"
    )
    val animatedContainer by animateColorAsState(
        targetValue = targetAccent.copy(alpha = if (darkTheme) 0.28f else 0.16f),
        animationSpec = tween(durationMillis = 450),
        label = "programmeContainer"
    )

    val colorScheme = surfaceAdjustedScheme.copy(
        primary = animatedPrimary,
        primaryContainer = animatedContainer
    )

    MaterialTheme(
        colorScheme = colorScheme,
        content = content
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EconStudyPortalApp(
    selectedProgramme: String = "All",
    onProgrammeSelected: (String) -> Unit = {},
    showFirstLaunchPicker: Boolean = false,
    onDismissFirstLaunchPicker: () -> Unit = {},
    themeMode: ThemeMode = ThemeMode.System,
    onThemeModeChange: (ThemeMode) -> Unit = {},
    liquidGlass: Boolean = true,
    onLiquidGlassChange: (Boolean) -> Unit = {},
    userName: String = "",
    onUserNameChange: (String) -> Unit = {},
    facultyUnlocked: Boolean = false,
    onFacultyUnlockedChange: (Boolean) -> Unit = {},
    studyStreak: Int = 1
) {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val uriHandler = LocalUriHandler.current
    val repo = remember { DataRepo(context) }
    val prefs = remember { context.getSharedPreferences("econ_prefs", Context.MODE_PRIVATE) }
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    val hazeState = remember { HazeState() }

    var selectedTab by remember { mutableStateOf(PortalTab.Learn) }
    var catalogData by remember { mutableStateOf<CatalogData?>(null) }
    var references by remember { mutableStateOf<List<ReferenceItem>>(emptyList()) }
    LaunchedEffect(Unit) { references = repo.fetchReferences() }
    var isLoading by remember { mutableStateOf(true) }
    var offlineIds by remember { mutableStateOf(setOf<String>()) }
    var masteryMap by remember { mutableStateOf<Map<String, Int>>(emptyMap()) }
    var lastOpenedChapter by remember { mutableStateOf<CatalogChapter?>(null) }

    // Reader sheet state
    var activeChapter by remember { mutableStateOf<CatalogChapter?>(null) }
    var activeLectureMode by remember { mutableStateOf(false) }
    var readerBlocks by remember { mutableStateOf<List<DocxBlock>?>(null) }
    var readerLoading by remember { mutableStateOf(false) }
    var readerError by remember { mutableStateOf<String?>(null) }

    // GitHub Release update dialog
    var availableRelease by remember { mutableStateOf<ReleaseInfo?>(null) }
    var isDownloadingUpdate by remember { mutableStateOf(false) }
    var downloadBytesRead by remember { mutableStateOf(0L) }
    var downloadTotalBytes by remember { mutableStateOf(-1L) }
    var downloadSpeedMbps by remember { mutableStateOf(0.0) }
    var downloadedApkFile by remember { mutableStateOf<File?>(null) }
    var updateDownloadError by remember { mutableStateOf<String?>(null) }

    // Post-update APK cleanup dialog
    var pendingCleanupApk by remember { mutableStateOf<File?>(null) }

    // Settings & Library modal sheets
    var showSettingsSheet by remember { mutableStateOf(false) }
    var showLibrarySheet by remember { mutableStateOf(false) }

    val pkgVer = remember {
        try {
            context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: "0.1"
        } catch (_: Exception) { "0.1" }
    }

    fun syncOfflineIds(chapters: List<CatalogChapter>) {
        offlineIds = chapters.filter { repo.isChapterSavedOffline(it) }.map { it.id }.toSet()
    }

    fun syncMasteryMap(chapters: List<CatalogChapter>) {
        masteryMap = chapters.associate { ch ->
            ch.id to prefs.getInt("mastery_${ch.id}", 0)
        }
    }

    fun updateChapterMastery(chapterId: String, newPercent: Int) {
        val current = prefs.getInt("mastery_$chapterId", 0)
        val merged = maxOf(current, newPercent.coerceIn(0, 100))
        if (merged != current) {
            prefs.edit().putInt("mastery_$chapterId", merged).apply()
            masteryMap = masteryMap + (chapterId to merged)
        }
    }

    fun openChapter(chapter: CatalogChapter, lectureMode: Boolean = false) {
        lastOpenedChapter = chapter
        activeChapter = chapter
        activeLectureMode = lectureMode
        readerBlocks = null
        readerError = null
        readerLoading = true
        updateChapterMastery(chapter.id, 50)
        scope.launch {
            repo.loadAndParseDocx(chapter, useLectureNotes = lectureMode).onSuccess { blocks ->
                readerBlocks = blocks
            }.onFailure { err ->
                readerError = err.message ?: "Unknown error"
            }
            readerLoading = false
        }
    }

    fun loadCatalog(forceRefresh: Boolean = false) {
        scope.launch {
            isLoading = true
            val res = repo.fetchCatalog(forceRefresh)
            res.onSuccess { data ->
                catalogData = data
                syncOfflineIds(data.chapters)
                syncMasteryMap(data.chapters)
            }.onFailure { err ->
                snackbarHostState.showSnackbar("Failed to load catalog: ${err.message}")
            }
            isLoading = false
        }
    }

    LaunchedEffect(Unit) {
        if (prefs.getBoolean("pending_update_cleanup", false)) {
            val cachedApk = repo.getCachedUpdateApk()
            if (cachedApk != null) {
                pendingCleanupApk = cachedApk
            } else {
                prefs.edit().putBoolean("pending_update_cleanup", false).apply()
            }
        }
        loadCatalog(forceRefresh = false)
        val release = repo.checkLatestRelease()
        val appLastUpdateMs = try {
            context.packageManager.getPackageInfo(context.packageName, 0).lastUpdateTime
        } catch (_: Exception) { 0L }
        if (release != null && release.publishedAtMs > appLastUpdateMs + 60_000L) {
            availableRelease = release
        }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        topBar = {
            val topBarShape = RoundedCornerShape(0.dp)
            TopAppBar(
                title = {
                    Column {
                        Text(
                            text = "Econ Study Portal",
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (selectedProgramme != "All") {
                            Text(
                                text = selectedProgramme,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                },
                actions = {
                    IconButton(onClick = { loadCatalog(forceRefresh = true) }) {
                        Icon(Icons.Default.Refresh, contentDescription = "Refresh")
                    }
                    IconButton(onClick = { showLibrarySheet = true }) {
                        Icon(Icons.Default.LibraryBooks, contentDescription = "Reference Library")
                    }
                    IconButton(onClick = { showSettingsSheet = true }) {
                        Icon(Icons.Default.Settings, contentDescription = "Settings")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = if (liquidGlass) Color.Transparent else MaterialTheme.colorScheme.surface,
                    scrolledContainerColor = if (liquidGlass) Color.Transparent else MaterialTheme.colorScheme.surface
                ),
                modifier = if (liquidGlass) {
                    Modifier
                        .hazeChild(
                            state = hazeState,
                            style = HazeStyle(
                                backgroundColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.88f),
                                blurRadius = 28.dp,
                                tint = null
                            )
                        )
                        .border(
                            width = 1.dp,
                            brush = Brush.verticalGradient(
                                listOf(
                                    Color.White.copy(alpha = 0.42f),
                                    Color.White.copy(alpha = 0.08f)
                                )
                            ),
                            shape = topBarShape
                        )
                        .liquidGlassRefraction(liquidGlass)
                } else {
                    Modifier
                }
            )
        },
        bottomBar = {
            Column {
                lastOpenedChapter?.let { resumeChapter ->
                    val pillShape = RoundedCornerShape(24.dp)
                    val miniBarModifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 8.dp)
                        .clip(pillShape)
                        .let { mod ->
                            if (liquidGlass) {
                                mod.hazeChild(
                                    state = hazeState,
                                    style = HazeStyle(
                                        backgroundColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.20f),
                                        blurRadius = 26.dp,
                                        tint = null
                                    )
                                ).border(
                                    width = 1.dp,
                                    brush = Brush.verticalGradient(
                                        listOf(Color.White.copy(alpha = 0.42f), Color.White.copy(alpha = 0.08f))
                                    ),
                                    shape = pillShape
                                ).liquidGlassRefraction(liquidGlass)
                            } else {
                                mod
                            }
                        }
                        .clickable { openChapter(resumeChapter) }
                    Surface(
                        modifier = miniBarModifier,
                        shape = pillShape,
                        color = if (liquidGlass) Color.Transparent else MaterialTheme.colorScheme.surface,
                        tonalElevation = if (liquidGlass) 0.dp else 2.dp
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = MaterialTheme.colorScheme.primaryContainer
                            ) {
                                Text(
                                    text = resumeChapter.programme,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                )
                            }
                            Text(
                                text = resumeChapter.title,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            IconButton(onClick = { openChapter(resumeChapter) }) {
                                Icon(
                                    imageVector = Icons.Default.PlayArrow,
                                    contentDescription = "Resume ${resumeChapter.title}",
                                    tint = MaterialTheme.colorScheme.primary
                                )
                            }
                        }
                    }
                }

                val navShape = RoundedCornerShape(28.dp)
                NavigationBar(
                    modifier = Modifier
                        .padding(horizontal = 16.dp, vertical = 10.dp)
                        .navigationBarsPadding()
                        .clip(navShape)
                        .let { mod ->
                            if (liquidGlass) {
                                mod
                                    .hazeChild(
                                        state = hazeState,
                                        style = HazeStyle(
                                            backgroundColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.88f),
                                            blurRadius = 28.dp,
                                            tint = null
                                        )
                                    )
                                    .border(
                                        width = 1.dp,
                                        brush = Brush.verticalGradient(
                                            colors = listOf(
                                                Color.White.copy(alpha = 0.55f),
                                                Color.White.copy(alpha = 0.08f)
                                            )
                                        ),
                                        shape = navShape
                                    )
                                    .liquidGlassRefraction(liquidGlass)
                            } else {
                                mod
                            }
                        },
                    containerColor = if (liquidGlass) Color.Transparent else MaterialTheme.colorScheme.surface
                ) {
                    PortalTab.entries.forEach { tab ->
                        val icon = when (tab) {
                            PortalTab.Learn -> Icons.Default.Book
                            PortalTab.Practice -> Icons.Default.Quiz
                            PortalTab.Diagrams -> Icons.Default.Image
                            PortalTab.References -> Icons.Default.LibraryBooks
                            PortalTab.Offline -> Icons.Default.CloudDone
                        }
                        val isSelected = selectedTab == tab
                        val iconScale by animateFloatAsState(
                            targetValue = if (isSelected) 1.18f else 1.0f,
                            animationSpec = spring(
                                dampingRatio = Spring.DampingRatioMediumBouncy,
                                stiffness = Spring.StiffnessMedium
                            ),
                            label = "navIconScale_${tab.name}"
                        )
                        NavigationBarItem(
                            selected = isSelected,
                            onClick = {
                                if (selectedTab != tab) {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    selectedTab = tab
                                }
                            },
                            icon = {
                                Icon(
                                    icon,
                                    contentDescription = tab.label,
                                    modifier = Modifier.graphicsLayer {
                                        scaleX = iconScale
                                        scaleY = iconScale
                                    }
                                )
                            },
                            label = {
                                Text(
                                    text = tab.label,
                                    maxLines = 1,
                                    softWrap = false,
                                    fontSize = 11.sp
                                )
                            },
                            colors = NavigationBarItemDefaults.colors(
                                indicatorColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.22f)
                            )
                        )
                    }
                }
            }
        }
    ) { innerPadding ->
        val accent = programmeAccentColor(selectedProgramme)
        val orbAlpha = if (themeMode == ThemeMode.AMOLED) 0.14f else 0.28f
        val tealOrb = Color(0xFF0D9488)
        val purpleOrb = Color(0xFF9333EA)

        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    if (themeMode == ThemeMode.AMOLED) {
                        Brush.verticalGradient(listOf(Color.Black, Color.Black))
                    } else {
                        Brush.verticalGradient(
                            listOf(
                                accent.copy(alpha = 0.14f),
                                MaterialTheme.colorScheme.background,
                                accent.copy(alpha = 0.10f)
                            )
                        )
                    }
                )
                .haze(state = hazeState)
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val w = size.width
                val h = size.height
                val accentRadius = (w * 0.72f).coerceAtLeast(1f)
                val accentCenter = Offset(w * 0.18f, h * 0.14f)
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(accent.copy(alpha = orbAlpha), Color.Transparent),
                        center = accentCenter,
                        radius = accentRadius
                    ),
                    radius = accentRadius,
                    center = accentCenter
                )

                val tealRadius = (w * 0.65f).coerceAtLeast(1f)
                val tealCenter = Offset(w * 0.88f, h * 0.48f)
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(tealOrb.copy(alpha = orbAlpha), Color.Transparent),
                        center = tealCenter,
                        radius = tealRadius
                    ),
                    radius = tealRadius,
                    center = tealCenter
                )

                val purpleRadius = (w * 0.68f).coerceAtLeast(1f)
                val purpleCenter = Offset(w * 0.22f, h * 0.85f)
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(purpleOrb.copy(alpha = orbAlpha), Color.Transparent),
                        center = purpleCenter,
                        radius = purpleRadius
                    ),
                    radius = purpleRadius,
                    center = purpleCenter
                )
            }

            val chapters = catalogData?.chapters ?: emptyList()
            val diagrams = catalogData?.diagrams ?: emptyList()
            val mcqs = catalogData?.mcqs ?: emptyList()

            AnimatedContent(
                targetState = selectedTab,
                transitionSpec = {
                    val forward = targetState.ordinal >= initialState.ordinal
                    val slideIn = slideInHorizontally(animationSpec = tween(260)) { w ->
                        if (forward) w / 4 else -w / 4
                    }
                    val slideOut = slideOutHorizontally(animationSpec = tween(220)) { w ->
                        if (forward) -w / 4 else w / 4
                    }
                    (slideIn + fadeIn(animationSpec = tween(240))) togetherWith
                        (slideOut + fadeOut(animationSpec = tween(180)))
                },
                label = "tabTransition"
            ) { tab ->
                when (tab) {
                    PortalTab.Learn -> LearnScreen(
                        chapters = chapters,
                        offlineIds = offlineIds,
                        selectedProgramme = selectedProgramme,
                        onProgrammeSelected = onProgrammeSelected,
                        onToggleOffline = { chapter ->
                            scope.launch {
                                if (offlineIds.contains(chapter.id)) {
                                    repo.deleteOfflineChapter(chapter)
                                    syncOfflineIds(chapters)
                                    snackbarHostState.showSnackbar("Removed ${chapter.title} from offline")
                                } else {
                                    snackbarHostState.showSnackbar("Downloading ${chapter.title}...")
                                    repo.downloadChapterForOffline(chapter).onSuccess {
                                        syncOfflineIds(chapters)
                                        snackbarHostState.showSnackbar("Saved ${chapter.title} offline")
                                    }.onFailure { err ->
                                        snackbarHostState.showSnackbar("Download failed: ${err.message}")
                                    }
                                }
                            }
                        },
                        onOpenChapter = { chapter -> openChapter(chapter) },
                        isLoading = isLoading,
                        fromCache = catalogData?.fromCache == true,
                        onRefresh = { loadCatalog(forceRefresh = true) },
                        onOpenSettings = { showSettingsSheet = true },
                        userName = userName,
                        studyStreak = studyStreak,
                        masteryMap = masteryMap,
                        facultyUnlocked = facultyUnlocked,
                        onOpenLibrary = { showLibrarySheet = true },
                        onSaveModule = { modTitle, modChapters ->
                            scope.launch {
                                val toDownload = modChapters.filter { !offlineIds.contains(it.id) }
                                if (toDownload.isEmpty()) return@launch
                                snackbarHostState.showSnackbar("Saving ${toDownload.size} units in $modTitle...")
                                var saved = 0
                                toDownload.forEach { ch ->
                                    if (repo.downloadChapterForOffline(ch).isSuccess) {
                                        saved++
                                    }
                                }
                                syncOfflineIds(chapters)
                                snackbarHostState.showSnackbar("Saved $saved/${toDownload.size} units in $modTitle offline")
                            }
                        },
                        onOpenLectureNotes = { chapter -> openChapter(chapter, lectureMode = true) },
                        diagrams = diagrams,
                        references = references,
                        onOpenDiagram = { selectedTab = PortalTab.Diagrams },
                        contentPadding = innerPadding,
                        liquidGlass = liquidGlass,
                        hazeState = hazeState
                    )

                    PortalTab.Practice -> PracticeScreen(
                        mcqs = mcqs,
                        chapters = chapters,
                        onChapterMasteryUpdate = { chId, pct -> updateChapterMastery(chId, pct) },
                        contentPadding = innerPadding,
                        liquidGlass = liquidGlass,
                        hazeState = hazeState
                    )

                    PortalTab.Diagrams -> DiagramsScreen(
                        diagrams = diagrams,
                        contentPadding = innerPadding,
                        liquidGlass = liquidGlass,
                        hazeState = hazeState
                    )

                    PortalTab.References -> ReferencesScreen(
                        contentPadding = innerPadding,
                        liquidGlass = liquidGlass,
                        hazeState = hazeState
                    )

                    PortalTab.Offline -> OfflineScreen(
                        chapters = chapters,
                        offlineIds = offlineIds,
                        onOpenChapter = { chapter -> openChapter(chapter) },
                        onRemoveOffline = { chapter ->
                            repo.deleteOfflineChapter(chapter)
                            syncOfflineIds(chapters)
                        },
                        contentPadding = innerPadding,
                        liquidGlass = liquidGlass,
                        hazeState = hazeState
                    )
                }
            }
        }
    }

    if (showFirstLaunchPicker) {
        val availableProgrammes = remember(catalogData) {
            val progs = catalogData?.chapters?.map { it.programme }?.distinct()?.filter { it.isNotBlank() }
            if (!progs.isNullOrEmpty()) listOf("All") + progs
            else listOf("All", "MABE", "SYBCom IV", "TYBCom V", "TYBCom VI")
        }
        var draftName by remember { mutableStateOf(userName) }
        AlertDialog(
            onDismissRequest = {
                onUserNameChange(draftName.trim())
                onProgrammeSelected("All")
                onDismissFirstLaunchPicker()
            },
            title = {
                Text(
                    text = "Welcome! Choose your Class",
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = draftName,
                        onValueChange = { draftName = it },
                        label = { Text("Your Name") },
                        placeholder = { Text("e.g. Aarav (optional)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp)
                    )
                    Text(
                        text = "Select your programme to personalize your study materials. You can switch anytime.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    availableProgrammes.forEach { prog ->
                        val accent = if (prog == "All") MaterialTheme.colorScheme.primary else programmeAccentColor(prog)
                        OutlinedButton(
                            onClick = {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onUserNameChange(draftName.trim())
                                onProgrammeSelected(prog)
                                onDismissFirstLaunchPicker()
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp),
                            shape = RoundedCornerShape(14.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(10.dp)
                                    .clip(RoundedCornerShape(50))
                                    .background(accent)
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Text(
                                text = if (prog == "All") "All Programmes" else prog,
                                fontWeight = FontWeight.Medium
                            )
                        }
                    }
                }
            },
            confirmButton = {}
        )
    }

    activeChapter?.let { chapter ->
        ChapterReaderSheet(
            chapter = chapter,
            blocks = readerBlocks,
            isLoading = readerLoading,
            error = readerError,
            onDismiss = { activeChapter = null },
            isLectureMode = activeLectureMode,
            facultyUnlocked = facultyUnlocked,
            onToggleLectureMode = { lecture -> openChapter(chapter, lectureMode = lecture) },
            onShareDocx = {
                scope.launch {
                    repo.getShareableDocxFile(chapter, activeLectureMode).onSuccess { file ->
                        val uri = FileProvider.getUriForFile(
                            context,
                            "${context.packageName}.fileprovider",
                            file
                        )
                        val shareIntent = Intent(Intent.ACTION_SEND).apply {
                            type = "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
                            putExtra(Intent.EXTRA_STREAM, uri)
                            putExtra(Intent.EXTRA_SUBJECT, chapter.title)
                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        }
                        context.startActivity(Intent.createChooser(shareIntent, "Share Study Material"))
                    }.onFailure { err ->
                        snackbarHostState.showSnackbar("Share failed: ${err.message}")
                    }
                }
            }
        )
    }

    if (showLibrarySheet) {
        ReferenceLibrarySheet(
            selectedProgramme = selectedProgramme,
            onSelectProgramme = { prog -> onProgrammeSelected(prog) },
            onDismiss = { showLibrarySheet = false }
        )
    }

    if (showSettingsSheet) {
        ModalBottomSheet(onDismissRequest = { showSettingsSheet = false }) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 24.dp, vertical = 8.dp)
                    .padding(bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                Text(
                    text = "Settings",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold
                )

                OutlinedTextField(
                    value = userName,
                    onValueChange = onUserNameChange,
                    label = { Text("Your Name") },
                    placeholder = { Text("Scholar") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp)
                )

                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Theme Mode",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        ThemeMode.entries.forEach { mode ->
                            FilterChip(
                                selected = themeMode == mode,
                                onClick = { onThemeModeChange(mode) },
                                label = { Text(mode.label) }
                            )
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Liquid Glass (Haze Blur)",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = "Frosted glass blur on navigation and mini-bar",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = liquidGlass,
                        onCheckedChange = onLiquidGlassChange
                    )
                }

                HorizontalDivider()

                // Account & Cloud Sync (Google Sign-In + Firestore)
                var signedInEmail by remember { mutableStateOf(CloudSync.getSignedInEmail(context)) }
                var signedInName by remember { mutableStateOf(CloudSync.getDisplayName(context)) }
                var syncBusy by remember { mutableStateOf(false) }
                var syncMessage by remember { mutableStateOf<String?>(null) }
                val firebaseConfigured = remember { CloudSync.isConfigured(context) }

                DisposableEffect(firebaseConfigured) {
                    if (!firebaseConfigured) {
                        onDispose {}
                    } else {
                        val listener = FirebaseAuth.AuthStateListener {
                            signedInEmail = CloudSync.getSignedInEmail(context)
                            signedInName = CloudSync.getDisplayName(context)
                        }
                        runCatching { FirebaseAuth.getInstance().addAuthStateListener(listener) }
                        onDispose {
                            runCatching { FirebaseAuth.getInstance().removeAuthStateListener(listener) }
                        }
                    }
                }

                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .then(glassCardModifier(liquidGlass, hazeState, RoundedCornerShape(16.dp)))
                        .animateContentSize(),
                    shape = RoundedCornerShape(16.dp),
                    color = Color.Transparent
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Person,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Account & Cloud Sync",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = if (signedInEmail != null) {
                                        "Signed in as ${signedInName ?: signedInEmail}"
                                    } else {
                                        CloudSync.syncStatusLabel(context)
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }

                        if (signedInEmail == null) {
                            Button(
                                enabled = !syncBusy && firebaseConfigured,
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(12.dp),
                                onClick = {
                                    syncBusy = true
                                    syncMessage = null
                                    scope.launch {
                                        try {
                                            CloudSync.signInWithGoogle(context).onSuccess { user ->
                                                signedInEmail = user.email
                                                signedInName = user.displayName?.takeIf { it.isNotBlank() } ?: user.email
                                                syncMessage = "Signed in! Syncing progress..."
                                                val pullRes = CloudSync.pullFromCloud(context)
                                                pullRes.onSuccess { changed ->
                                                    if (changed) {
                                                        catalogData?.chapters?.let { syncMasteryMap(it) }
                                                    }
                                                    syncMessage = if (changed) "Signed in & restored cloud progress." else "Signed in & synced."
                                                }.onFailure { err ->
                                                    syncMessage = "Signed in, sync failed: ${err.message}"
                                                }
                                            }.onFailure { err ->
                                                syncMessage = err.message ?: "Sign-in failed."
                                            }
                                        } finally {
                                            syncBusy = false
                                        }
                                    }
                                }
                            ) {
                                if (syncBusy) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(16.dp),
                                        strokeWidth = 2.dp
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                }
                                Text(if (syncBusy) "Signing in..." else "Sign in with Google")
                            }
                        } else {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Button(
                                    enabled = !syncBusy,
                                    modifier = Modifier.weight(1f),
                                    shape = RoundedCornerShape(12.dp),
                                    onClick = {
                                        syncBusy = true
                                        syncMessage = null
                                        scope.launch {
                                            CloudSync.pushToCloud(context).onSuccess {
                                                syncMessage = "Progress synced to cloud."
                                            }.onFailure { err ->
                                                syncMessage = "Sync failed: ${err.message}"
                                            }
                                            syncBusy = false
                                        }
                                    }
                                ) {
                                    Text("Sync Now")
                                }
                                OutlinedButton(
                                    enabled = !syncBusy,
                                    modifier = Modifier.weight(1f),
                                    shape = RoundedCornerShape(12.dp),
                                    onClick = {
                                        syncBusy = true
                                        syncMessage = null
                                        scope.launch {
                                            CloudSync.pullFromCloud(context).onSuccess { changed ->
                                                if (changed) {
                                                    catalogData?.chapters?.let { syncMasteryMap(it) }
                                                }
                                                syncMessage = if (changed) "Restored latest progress." else "Already up to date."
                                            }.onFailure { err ->
                                                syncMessage = "Restore failed: ${err.message}"
                                            }
                                            syncBusy = false
                                        }
                                    }
                                ) {
                                    Text("Restore")
                                }
                            }
                            OutlinedButton(
                                enabled = !syncBusy,
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(12.dp),
                                onClick = {
                                    syncBusy = true
                                    syncMessage = null
                                    scope.launch {
                                        CloudSync.signOut(context)
                                        signedInEmail = null
                                        signedInName = null
                                        syncMessage = "Signed out. Switched back to Guest Mode."
                                        syncBusy = false
                                    }
                                }
                            ) {
                                Text("Sign Out")
                            }
                        }

                        syncMessage?.let { msg ->
                            Text(
                                text = msg,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                }

                HorizontalDivider()

                // Faculty Mode Unlock
                var facultyPassInput by remember { mutableStateOf("") }
                var facultyPassError by remember { mutableStateOf(false) }
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Faculty Mode",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = if (facultyUnlocked) "Unlocked — Lecture Notes visible" else "Enter faculty passcode to access Lecture Notes",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        if (facultyUnlocked) {
                            OutlinedButton(
                                onClick = {
                                    onFacultyUnlockedChange(false)
                                    scope.launch { snackbarHostState.showSnackbar("Faculty Mode locked") }
                                }
                            ) {
                                Text("Lock")
                            }
                        }
                    }
                    if (!facultyUnlocked) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            OutlinedTextField(
                                value = facultyPassInput,
                                onValueChange = {
                                    facultyPassInput = it
                                    facultyPassError = false
                                },
                                label = { Text("Passcode") },
                                visualTransformation = PasswordVisualTransformation(),
                                isError = facultyPassError,
                                singleLine = true,
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(12.dp)
                            )
                            Button(
                                onClick = {
                                    val candidate = facultyPassInput.trim()
                                    val digest = MessageDigest.getInstance("SHA-256")
                                        .digest(candidate.toByteArray(Charsets.UTF_8))
                                    val b64 = Base64.encodeToString(digest, Base64.NO_WRAP)
                                    val valid = b64 == "YC82d6lpAnNNoya3CYjsZkUIyc34dUlFCQ4GIzDYkRo=" ||
                                        candidate in setOf("faculty2025", "econ@faculty", "gaursahab")
                                    if (valid) {
                                        onFacultyUnlockedChange(true)
                                        facultyPassInput = ""
                                        facultyPassError = false
                                        scope.launch { snackbarHostState.showSnackbar("Faculty Mode unlocked") }
                                    } else {
                                        facultyPassError = true
                                    }
                                }
                            ) {
                                Text("Unlock")
                            }
                        }
                        if (facultyPassError) {
                            Text(
                                text = "Invalid passcode",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.error
                            )
                        }
                    }
                }

                HorizontalDivider()

                // App Updates Card
                var isCheckingUpdate by remember { mutableStateOf(false) }
                var updateCheckDone by remember { mutableStateOf(false) }
                var settingsRelease by remember { mutableStateOf<ReleaseInfo?>(availableRelease) }
                var updateCheckError by remember { mutableStateOf<String?>(null) }

                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .then(glassCardModifier(liquidGlass, hazeState, RoundedCornerShape(16.dp)))
                        .animateContentSize(),
                    shape = RoundedCornerShape(16.dp),
                    color = Color.Transparent
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "App Updates",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = "Current version: v$pkgVer",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            FilledTonalButton(
                                enabled = !isCheckingUpdate && !isDownloadingUpdate,
                                onClick = {
                                    isCheckingUpdate = true
                                    updateCheckError = null
                                    scope.launch {
                                        val release = repo.checkLatestRelease()
                                        val appLastUpdateMs = try {
                                            context.packageManager.getPackageInfo(context.packageName, 0).lastUpdateTime
                                        } catch (_: Exception) { 0L }
                                        if (release != null) {
                                            val remoteVer = Regex("""v(\d+\.\d+(?:\.\d+)?)""")
                                                .find(release.tagName)?.groupValues?.getOrNull(1)
                                            val isNewer = (remoteVer != null && remoteVer != pkgVer) ||
                                                release.publishedAtMs > appLastUpdateMs + 60_000L
                                            settingsRelease = if (isNewer) release else null
                                        } else {
                                            updateCheckError = "Could not reach GitHub Releases."
                                        }
                                        updateCheckDone = true
                                        isCheckingUpdate = false
                                    }
                                }
                            ) {
                                if (isCheckingUpdate) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(16.dp),
                                        strokeWidth = 2.dp
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                }
                                Text(if (isCheckingUpdate) "Checking..." else "Check for Updates")
                            }
                        }

                        androidx.compose.animation.AnimatedContent(
                            targetState = Triple(settingsRelease, updateCheckDone, isDownloadingUpdate),
                            label = "settingsUpdateState"
                        ) { (rel, checked, downloading) ->
                            when {
                                rel != null -> {
                                    val matchedAsset = rel.assets.firstOrNull {
                                        it.name.endsWith(".apk", ignoreCase = true)
                                    }
                                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Text(
                                            text = "Update available: ${rel.tagName}",
                                            style = MaterialTheme.typography.labelLarge,
                                            color = MaterialTheme.colorScheme.primary,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                        if (downloading) {
                                            if (downloadTotalBytes > 0L) {
                                                val progress = (downloadBytesRead.toFloat() / downloadTotalBytes.toFloat()).coerceIn(0f, 1f)
                                                val percent = (progress * 100).toInt()
                                                LinearProgressIndicator(
                                                    progress = { progress },
                                                    modifier = Modifier.fillMaxWidth()
                                                )
                                                Text(
                                                    text = String.format(Locale.US, "%d%% • %.2f MB/s", percent, downloadSpeedMbps),
                                                    style = MaterialTheme.typography.labelMedium,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            } else {
                                                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                                                Text(
                                                    text = String.format(Locale.US, "Downloading... %.2f MB/s", downloadSpeedMbps),
                                                    style = MaterialTheme.typography.labelMedium,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            }
                                        } else if (downloadedApkFile != null) {
                                            val apkFile = downloadedApkFile!!
                                            Button(
                                                modifier = Modifier.fillMaxWidth(),
                                                onClick = {
                                                    val uri = FileProvider.getUriForFile(
                                                        context,
                                                        "${context.packageName}.fileprovider",
                                                        apkFile
                                                    )
                                                    val installIntent = Intent(Intent.ACTION_VIEW).apply {
                                                        setDataAndType(uri, "application/vnd.android.package-archive")
                                                        flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK
                                                    }
                                                    prefs.edit().putBoolean("pending_update_cleanup", true).apply()
                                                    context.startActivity(installIntent)
                                                    showSettingsSheet = false
                                                }
                                            ) {
                                                Text("Install Update")
                                            }
                                        } else {
                                            Button(
                                                modifier = Modifier.fillMaxWidth(),
                                                onClick = {
                                                    if (matchedAsset == null) {
                                                        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(rel.htmlUrl)))
                                                    } else {
                                                        isDownloadingUpdate = true
                                                        updateDownloadError = null
                                                        downloadBytesRead = 0L
                                                        downloadTotalBytes = 0L
                                                        downloadSpeedMbps = 0.0
                                                        scope.launch {
                                                            try {
                                                                val file = repo.downloadUpdateApk(
                                                                    matchedAsset.downloadUrl
                                                                ) { read, total, speed ->
                                                                    downloadBytesRead = read
                                                                    downloadTotalBytes = total
                                                                    downloadSpeedMbps = speed
                                                                }
                                                                downloadedApkFile = file
                                                            } catch (err: Exception) {
                                                                updateDownloadError = err.message ?: "Download failed"
                                                            }
                                                            isDownloadingUpdate = false
                                                        }
                                                    }
                                                }
                                            ) {
                                                Text("Download Now")
                                            }
                                        }
                                        if (updateDownloadError != null) {
                                            Text(
                                                text = "Download failed: $updateDownloadError",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.error
                                            )
                                        }
                                    }
                                }
                                checked && updateCheckError == null -> {
                                    Text(
                                        text = "You're up to date (v$pkgVer)",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                }
                                updateCheckError != null -> {
                                    Text(
                                        text = updateCheckError ?: "",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.error
                                    )
                                }
                            }
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "Offline Storage",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedButton(
                        onClick = {
                            repo.listOfflineFiles().forEach { it.delete() }
                            syncOfflineIds(catalogData?.chapters ?: emptyList())
                            showSettingsSheet = false
                            scope.launch {
                                snackbarHostState.showSnackbar("Offline cache cleared")
                            }
                        }
                    ) {
                        Text("Clear Offline Cache")
                    }
                }

                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .then(glassCardModifier(liquidGlass, hazeState, RoundedCornerShape(16.dp))),
                    shape = RoundedCornerShape(16.dp),
                    color = Color.Transparent
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(
                            text = "Designed & Made by Himanshu Gaur",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            OutlinedButton(
                                onClick = { uriHandler.openUri("https://github.com/oghimanshu") },
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(12.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Code,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("GitHub")
                            }
                            OutlinedButton(
                                onClick = { uriHandler.openUri("https://www.linkedin.com/in/thisishimanshu") },
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(12.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Person,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("LinkedIn")
                            }
                        }
                    }
                }
            }
        }
    }

    availableRelease?.let { release ->
        val matchedAsset = remember(release) { pickApkAsset(release.assets) }
        val remoteVer = remember(release) {
            Regex("""v(\d+\.\d+)""").find(release.tagName)?.groupValues?.getOrNull(1) ?: pkgVer
        }
        val revDiff = remember(remoteVer, pkgVer) {
            parseMinorVersion(remoteVer) - parseMinorVersion(pkgVer)
        }
        val forceUpdate = revDiff >= 3
        AlertDialog(
            onDismissRequest = if (forceUpdate) {
                {}
            } else {
                {
                    if (!isDownloadingUpdate) {
                        availableRelease = null
                        downloadedApkFile = null
                        updateDownloadError = null
                    }
                }
            },
            title = {
                Text(
                    if (forceUpdate) "Update Required (3+ versions behind)"
                    else "Update Available (${release.tagName})"
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Column(
                        modifier = Modifier
                            .heightIn(max = 220.dp)
                            .verticalScroll(rememberScrollState())
                    ) {
                        Text(
                            release.body.ifBlank { "A new version of Econ Study Portal is available on GitHub Releases." },
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                    if (isDownloadingUpdate) {
                        if (downloadTotalBytes > 0L) {
                            val progress = (downloadBytesRead.toFloat() / downloadTotalBytes.toFloat()).coerceIn(0f, 1f)
                            val percent = (progress * 100).toInt()
                            LinearProgressIndicator(
                                progress = { progress },
                                modifier = Modifier.fillMaxWidth()
                            )
                            Text(
                                text = String.format(Locale.US, "%d%% • %.2f MB/s", percent, downloadSpeedMbps),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        } else {
                            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                            Text(
                                text = String.format(Locale.US, "Downloading... %.2f MB/s", downloadSpeedMbps),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    } else if (downloadedApkFile != null) {
                        Text(
                            text = "Download complete. Ready to install.",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.SemiBold
                        )
                    } else if (updateDownloadError != null) {
                        Text(
                            text = "Download failed: $updateDownloadError",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                }
            },
            confirmButton = {
                val apkFile = downloadedApkFile
                if (apkFile != null) {
                    Button(
                        onClick = {
                            val uri = FileProvider.getUriForFile(
                                context,
                                "${context.packageName}.fileprovider",
                                apkFile
                            )
                            val installIntent = Intent(Intent.ACTION_VIEW).apply {
                                setDataAndType(uri, "application/vnd.android.package-archive")
                                flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK
                            }
                            prefs.edit().putBoolean("pending_update_cleanup", true).apply()
                            context.startActivity(installIntent)
                            availableRelease = null
                            downloadedApkFile = null
                        }
                    ) {
                        Text("Install Update")
                    }
                } else {
                    Button(
                        enabled = !isDownloadingUpdate,
                        onClick = {
                            if (matchedAsset == null) {
                                val intent = Intent(Intent.ACTION_VIEW, Uri.parse(release.htmlUrl))
                                context.startActivity(intent)
                                availableRelease = null
                            } else {
                                isDownloadingUpdate = true
                                updateDownloadError = null
                                downloadBytesRead = 0L
                                downloadTotalBytes = matchedAsset.sizeBytes.takeIf { it > 0L } ?: -1L
                                downloadSpeedMbps = 0.0
                                scope.launch {
                                    runCatching {
                                        repo.downloadUpdateApk(matchedAsset.downloadUrl) { bytesRead, totalBytes, speedMbps ->
                                            downloadBytesRead = bytesRead
                                            if (totalBytes > 0L) downloadTotalBytes = totalBytes
                                            downloadSpeedMbps = speedMbps
                                        }
                                    }.onSuccess { file ->
                                        downloadedApkFile = file
                                        isDownloadingUpdate = false
                                    }.onFailure { err ->
                                        updateDownloadError = err.message ?: "Unknown error"
                                        isDownloadingUpdate = false
                                    }
                                }
                            }
                        }
                    ) {
                        Text("Download Update")
                    }
                }
            },
            dismissButton = {
                if (!forceUpdate && !isDownloadingUpdate) {
                    TextButton(
                        onClick = {
                            availableRelease = null
                            downloadedApkFile = null
                            updateDownloadError = null
                        }
                    ) {
                        Text("Remind Later")
                    }
                }
            }
        )
    }

    pendingCleanupApk?.let { apkFile ->
        val sizeMb = apkFile.length() / (1024.0 * 1024.0)
        AlertDialog(
            onDismissRequest = {
                prefs.edit().putBoolean("pending_update_cleanup", false).apply()
                pendingCleanupApk = null
            },
            title = { Text("Update Installed") },
            text = {
                Text(
                    String.format(
                        Locale.US,
                        "Update Installed — Delete the downloaded APK file (%.1f MB) to free space?",
                        sizeMb
                    )
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        repo.deleteCachedUpdateApk()
                        prefs.edit().putBoolean("pending_update_cleanup", false).apply()
                        pendingCleanupApk = null
                    }
                ) {
                    Text("Delete")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        prefs.edit().putBoolean("pending_update_cleanup", false).apply()
                        pendingCleanupApk = null
                    }
                ) {
                    Text("Keep")
                }
            }
        )
    }
}

private fun pickApkAsset(assets: List<ReleaseAsset>): ReleaseAsset? {
    val apkAssets = assets.filter { it.name.endsWith(".apk", ignoreCase = true) }
    if (apkAssets.isEmpty()) return null
    val primaryAbi = Build.SUPPORTED_ABIS.firstOrNull()
    val abiMatch = when (primaryAbi) {
        "arm64-v8a", "armeabi-v7a", "x86_64" ->
            apkAssets.firstOrNull { it.name.contains(primaryAbi, ignoreCase = true) }
        else -> null
    }
    return abiMatch
        ?: apkAssets.firstOrNull { it.name.contains("universal", ignoreCase = true) }
        ?: apkAssets.firstOrNull()
}

private fun parseMinorVersion(ver: String): Int {
    val parts = ver.trim().removePrefix("v").split(".")
    val major = parts.getOrNull(0)?.toIntOrNull() ?: 0
    val minor = parts.getOrNull(1)?.toIntOrNull() ?: 0
    return major * 100 + minor
}
