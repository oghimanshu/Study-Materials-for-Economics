package dev.oghimanshu.econarchive

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.ui.graphics.Brush
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Book
import androidx.compose.material.icons.filled.CloudDone
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Quiz
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.HazeStyle
import dev.chrisbanes.haze.haze
import dev.chrisbanes.haze.hazeChild
import kotlinx.coroutines.launch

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
            var selectedProgramme by remember { mutableStateOf("All") }
            var themeMode by remember {
                val saved = prefs.getString("theme_mode", ThemeMode.System.name)
                mutableStateOf(ThemeMode.entries.find { it.name == saved } ?: ThemeMode.System)
            }
            var liquidGlass by remember {
                mutableStateOf(prefs.getBoolean("liquid_glass", true))
            }

            EconStudyPortalTheme(
                selectedProgramme = selectedProgramme,
                themeMode = themeMode
            ) {
                EconStudyPortalApp(
                    selectedProgramme = selectedProgramme,
                    onProgrammeSelected = { selectedProgramme = it },
                    themeMode = themeMode,
                    onThemeModeChange = { mode ->
                        themeMode = mode
                        prefs.edit().putString("theme_mode", mode.name).apply()
                    },
                    liquidGlass = liquidGlass,
                    onLiquidGlassChange = { enabled ->
                        liquidGlass = enabled
                        prefs.edit().putBoolean("liquid_glass", enabled).apply()
                    }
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
            float edge = smoothstep(0.32, 0.5, dist);
            float2 refracted = coord + center * edge * 6.0;
            return content.eval(clamp(refracted, float2(0.0), size));
        }
    """.trimIndent()
    return this.graphicsLayer {
        val shader = RuntimeShader(agsl)
        shader.setFloatUniform("size", size.width, size.height)
        renderEffect = RenderEffect.createRuntimeShaderEffect(shader, "content").asComposeRenderEffect()
        clip = true
    }
}

fun programmeAccentColor(programme: String): Color = when (programme) {
    "MABE" -> Color(0xFF4F46E5)       // Indigo
    "SYBCom IV" -> Color(0xFF0D9488)  // Teal
    "FYBCom II" -> Color(0xFFD97706)  // Amber
    "TYBCom VI" -> Color(0xFF9333EA)  // Purple
    "SYBCom III" -> Color(0xFF0284C7) // Sky Blue
    else -> Color(0xFF2563EB)         // Default Royal Blue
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
    themeMode: ThemeMode = ThemeMode.System,
    onThemeModeChange: (ThemeMode) -> Unit = {},
    liquidGlass: Boolean = true,
    onLiquidGlassChange: (Boolean) -> Unit = {}
) {
    val context = LocalContext.current
    val repo = remember { DataRepo(context) }
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    val hazeState = remember { HazeState() }

    var selectedTab by remember { mutableStateOf(PortalTab.Learn) }
    var catalogData by remember { mutableStateOf<CatalogData?>(null) }
    var isLoading by remember { mutableStateOf(true) }
    var offlineIds by remember { mutableStateOf(setOf<String>()) }
    var lastOpenedChapter by remember { mutableStateOf<CatalogChapter?>(null) }

    // Reader sheet state
    var activeChapter by remember { mutableStateOf<CatalogChapter?>(null) }
    var readerBlocks by remember { mutableStateOf<List<DocxBlock>?>(null) }
    var readerLoading by remember { mutableStateOf(false) }
    var readerError by remember { mutableStateOf<String?>(null) }

    // GitHub Release update dialog
    var availableRelease by remember { mutableStateOf<ReleaseInfo?>(null) }

    // Settings modal sheet
    var showSettingsSheet by remember { mutableStateOf(false) }

    val pkgVer = remember {
        try {
            context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: "0.1"
        } catch (_: Exception) { "0.1" }
    }

    fun syncOfflineIds(chapters: List<CatalogChapter>) {
        offlineIds = chapters.filter { repo.isChapterSavedOffline(it) }.map { it.id }.toSet()
    }

    fun openChapter(chapter: CatalogChapter) {
        lastOpenedChapter = chapter
        activeChapter = chapter
        readerBlocks = null
        readerError = null
        readerLoading = true
        scope.launch {
            repo.loadAndParseDocx(chapter).onSuccess { blocks ->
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
            }.onFailure { err ->
                snackbarHostState.showSnackbar("Failed to load catalog: ${err.message}")
            }
            isLoading = false
        }
    }

    LaunchedEffect(Unit) {
        loadCatalog(forceRefresh = false)
        val release = repo.checkLatestRelease()
        val remoteVer = Regex("""v(\d+\.\d+)""").find(release?.tagName ?: "")?.groupValues?.getOrNull(1)
        if (release != null && remoteVer != null && remoteVer != pkgVer) {
            availableRelease = release
        }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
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
                                        backgroundColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.42f),
                                        blurRadius = 36.dp,
                                        tint = null
                                    )
                                ).border(
                                    width = 1.dp,
                                    brush = Brush.verticalGradient(
                                        listOf(Color.White.copy(alpha = 0.35f), Color.White.copy(alpha = 0.05f))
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

                NavigationBar(
                    modifier = if (liquidGlass) {
                        Modifier.hazeChild(
                            state = hazeState,
                            style = HazeStyle(
                                backgroundColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.42f),
                                blurRadius = 36.dp,
                                tint = null
                            )
                        ).liquidGlassRefraction(liquidGlass)
                    } else {
                        Modifier
                    },
                    containerColor = if (liquidGlass) Color.Transparent else MaterialTheme.colorScheme.surface
                ) {
                    PortalTab.entries.forEach { tab ->
                        val icon = when (tab) {
                            PortalTab.Learn -> Icons.Default.Book
                            PortalTab.Practice -> Icons.Default.Quiz
                            PortalTab.Diagrams -> Icons.Default.Image
                            PortalTab.Offline -> Icons.Default.CloudDone
                        }
                        NavigationBarItem(
                            selected = selectedTab == tab,
                            onClick = { selectedTab = tab },
                            icon = { Icon(icon, contentDescription = tab.label) },
                            label = { Text(tab.label) }
                        )
                    }
                }
            }
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .haze(state = hazeState)
                .padding(innerPadding)
        ) {
            val chapters = catalogData?.chapters ?: emptyList()
            val diagrams = catalogData?.diagrams ?: emptyList()
            val mcqs = catalogData?.mcqs ?: emptyList()

            when (selectedTab) {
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
                    onOpenSettings = { showSettingsSheet = true }
                )

                PortalTab.Practice -> PracticeScreen(mcqs = mcqs)

                PortalTab.Diagrams -> DiagramsScreen(diagrams = diagrams)

                PortalTab.Offline -> OfflineScreen(
                    chapters = chapters,
                    offlineIds = offlineIds,
                    onOpenChapter = { chapter -> openChapter(chapter) },
                    onRemoveOffline = { chapter ->
                        repo.deleteOfflineChapter(chapter)
                        syncOfflineIds(chapters)
                    }
                )
            }
        }
    }

    activeChapter?.let { chapter ->
        ChapterReaderSheet(
            chapter = chapter,
            blocks = readerBlocks,
            isLoading = readerLoading,
            error = readerError,
            onDismiss = { activeChapter = null }
        )
    }

    if (showSettingsSheet) {
        ModalBottomSheet(onDismissRequest = { showSettingsSheet = false }) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp, vertical = 8.dp)
                    .padding(bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                Text(
                    text = "Settings",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold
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

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "App Version: v$pkgVer",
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
            }
        }
    }

    availableRelease?.let { release ->
        AlertDialog(
            onDismissRequest = { availableRelease = null },
            title = { Text("Update Available (${release.tagName})") },
            text = {
                Text(
                    release.body.ifBlank { "A new version of Econ Study Portal is available on GitHub Releases." }
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(release.htmlUrl))
                        context.startActivity(intent)
                        availableRelease = null
                    }
                ) {
                    Text("Download")
                }
            },
            dismissButton = {
                TextButton(onClick = { availableRelease = null }) {
                    Text("Later")
                }
            }
        )
    }
}
