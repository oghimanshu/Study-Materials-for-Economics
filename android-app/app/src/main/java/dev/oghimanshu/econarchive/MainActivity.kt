package `in`.edu.sies.econstudyportal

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
import androidx.compose.foundation.clickable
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
            var selectedProgramme by remember { mutableStateOf("All") }
            EconStudyPortalTheme(selectedProgramme = selectedProgramme) {
                EconStudyPortalApp(
                    selectedProgramme = selectedProgramme,
                    onProgrammeSelected = { selectedProgramme = it }
                )
            }
        }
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
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    val context = LocalContext.current
    val baseScheme = when {
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }
        darkTheme -> darkColorScheme()
        else -> lightColorScheme()
    }

    val targetAccent = if (selectedProgramme == "All") {
        baseScheme.primary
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

    val colorScheme = baseScheme.copy(
        primary = animatedPrimary,
        primaryContainer = animatedContainer
    )

    MaterialTheme(
        colorScheme = colorScheme,
        content = content
    )
}

@Composable
fun EconStudyPortalApp(
    selectedProgramme: String = "All",
    onProgrammeSelected: (String) -> Unit = {}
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
        val pkgVer = try {
            context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: "0.1"
        } catch (_: Exception) { "0.1" }
        val currentVersion = "v$pkgVer"
        if (release != null && release.tagName.isNotBlank() && release.tagName != currentVersion) {
            availableRelease = release
        }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        bottomBar = {
            Column {
                lastOpenedChapter?.let { resumeChapter ->
                    val pillShape = RoundedCornerShape(24.dp)
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 8.dp)
                            .clip(pillShape)
                            .hazeChild(
                                state = hazeState,
                                style = HazeStyle(
                                    backgroundColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                                    tint = null
                                )
                            )
                            .clickable { openChapter(resumeChapter) },
                        shape = pillShape,
                        color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.72f),
                        tonalElevation = 2.dp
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
                    modifier = Modifier.hazeChild(
                        state = hazeState,
                        style = HazeStyle(
                            backgroundColor = MaterialTheme.colorScheme.surface,
                            tint = null
                        )
                    ),
                    containerColor = NavigationBarDefaults.containerColor.copy(alpha = 0.72f)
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
                    onRefresh = { loadCatalog(forceRefresh = true) }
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
