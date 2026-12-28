package dev.oghimanshu.econarchive

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.webkit.WebView
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.viewinterop.AndroidView
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.AsyncImage
import dev.chrisbanes.haze.HazeState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.ImeAction
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.net.URLEncoder
import java.util.Calendar

@Composable
fun KaTeXText(
    text: String,
    color: Color,
    fontSizeSp: Float = 15f,
    modifier: Modifier = Modifier
) {
    if (!text.contains("$")) {
        Text(
            text = formatMathUnicode(text),
            color = color,
            fontSize = fontSizeSp.sp,
            modifier = modifier
        )
        return
    }

    val argb = color.toArgb()
    val hexColor = String.format("#%06X", 0xFFFFFF and argb)
    val escapedText = text
        .replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")

    val html = """
        <!DOCTYPE html>
        <html>
        <head>
            <meta name="viewport" content="width=device-width, initial-scale=1.0, maximum-scale=1.0, user-scalable=no">
            <link rel="stylesheet" href="katex.min.css">
            <script src="katex.min.js"></script>
            <script src="auto-render.min.js"></script>
            <style>
                html, body {
                    margin: 0;
                    padding: 0;
                    background-color: transparent;
                    color: $hexColor;
                    font-size: ${fontSizeSp}px;
                    font-family: sans-serif;
                    line-height: 1.45;
                    overflow-x: hidden;
                }
                #content {
                    word-wrap: break-word;
                }
                .katex-display {
                    margin: 0.4em 0;
                    overflow-x: auto;
                    overflow-y: hidden;
                }
            </style>
        </head>
        <body>
            <div id="content">$escapedText</div>
            <script>
                document.addEventListener("DOMContentLoaded", function() {
                    if (typeof renderMathInElement === "function") {
                        renderMathInElement(document.getElementById("content"), {
                            delimiters: [
                                {left: "$$", right: "$$", display: true},
                                {left: "$", right: "$", display: false}
                            ],
                            throwOnError: false
                        });
                    }
                });
            </script>
        </body>
        </html>
    """.trimIndent()

    AndroidView(
        modifier = modifier,
        factory = { context ->
            WebView(context).apply {
                setBackgroundColor(android.graphics.Color.TRANSPARENT)
                settings.javaScriptEnabled = true
                settings.allowFileAccess = true
                isVerticalScrollBarEnabled = false
                isHorizontalScrollBarEnabled = false
            }
        },
        update = { webView ->
            webView.loadDataWithBaseURL(
                "file:///android_asset/katex/",
                html,
                "text/html",
                "UTF-8",
                null
            )
        }
    )
}

fun fuzzyScore(query: String, target: String): Int {
    val q = query.trim().lowercase()
    val t = target.trim().lowercase()
    if (q.isEmpty() || t.isEmpty()) return 0

    var score = 0
    if (t == q) {
        score += 100
    } else if (t.startsWith(q)) {
        score += 80
    } else if (t.contains(q)) {
        score += 60
    }

    val queryTokens = q.split(Regex("\\s+")).filter { it.isNotBlank() }
    val targetTokens = t.split(Regex("[\\s\\p{Punct}]+")).filter { it.isNotBlank() }
    if (queryTokens.isEmpty()) return score

    var matchedTokens = 0
    for (qt in queryTokens) {
        when {
            targetTokens.any { it == qt } -> {
                score += 30
                matchedTokens++
            }
            t.contains(qt) -> {
                score += 20
                matchedTokens++
            }
            qt.length >= 3 -> {
                val bestDist = targetTokens
                    .filter { kotlin.math.abs(it.length - qt.length) <= 2 }
                    .minOfOrNull { levenshteinDistance(qt, it) }
                if (bestDist != null && bestDist <= 2) {
                    score += if (bestDist == 1) 15 else 8
                    matchedTokens++
                }
            }
        }
    }


    if (matchedTokens == queryTokens.size && queryTokens.size > 1) {
        score += 20
    }

    return score
}

private fun levenshteinDistance(a: String, b: String): Int {
    if (a == b) return 0
    if (a.isEmpty()) return b.length
    if (b.isEmpty()) return a.length
    var prev = IntArray(b.length + 1) { it }
    var curr = IntArray(b.length + 1)
    for (i in a.indices) {
        curr[0] = i + 1
        for (j in b.indices) {
            val cost = if (a[i] == b[j]) 0 else 1
            curr[j + 1] = minOf(
                curr[j] + 1,
                prev[j + 1] + 1,
                prev[j] + cost
            )
        }
        val tmp = prev
        prev = curr
        curr = tmp
    }
    return prev[b.length]
}

@Composable
fun glassCardColor(liquidGlass: Boolean): Color {
    val isDark = MaterialTheme.colorScheme.surface.luminance() < 0.5f
    return if (liquidGlass) {
        MaterialTheme.colorScheme.surface.copy(alpha = if (isDark) 0.48f else 0.62f)
    } else {
        MaterialTheme.colorScheme.surfaceContainerLow
    }
}

@Composable
fun glassCardColors(liquidGlass: Boolean): CardColors {
    return CardDefaults.cardColors(
        containerColor = glassCardColor(liquidGlass)
    )
}

@Composable
fun glassCardModifier(
    liquidGlass: Boolean,
    @Suppress("UNUSED_PARAMETER") hazeState: HazeState,
    shape: Shape = RoundedCornerShape(16.dp)
): Modifier {
    val fillColor = glassCardColor(liquidGlass)
    return Modifier
        .clip(shape)
        .background(fillColor, shape)
        .let { mod ->
            if (liquidGlass) {
                mod
                    .border(
                        width = 1.dp,
                        brush = Brush.linearGradient(
                            listOf(
                                Color.White.copy(alpha = 0.50f),
                                Color.White.copy(alpha = 0.06f)
                            )
                        ),
                        shape = shape
                    )
            } else {
                mod.border(
                    width = 1.dp,
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
                    shape = shape
                )
            }
        }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LearnScreen(
    chapters: List<CatalogChapter>,
    offlineIds: Set<String>,
    selectedProgramme: String,
    onProgrammeSelected: (String) -> Unit,
    onToggleOffline: (CatalogChapter) -> Unit,
    onOpenChapter: (CatalogChapter) -> Unit,
    isLoading: Boolean,
    fromCache: Boolean,
    onRefresh: () -> Unit,
    onOpenSettings: () -> Unit = {},
    userName: String = "",
    studyStreak: Int = 1,
    masteryMap: Map<String, Int> = emptyMap(),
    facultyUnlocked: Boolean = false,
    onOpenLibrary: () -> Unit = {},
    onSaveModule: (String, List<CatalogChapter>) -> Unit = { _, _ -> },
    onOpenLectureNotes: (CatalogChapter) -> Unit = {},
    diagrams: List<DiagramItem> = emptyList(),
    references: List<ReferenceItem> = emptyList(),
    onOpenDiagram: (DiagramItem) -> Unit = {},
    contentPadding: PaddingValues = PaddingValues(0.dp),
    liquidGlass: Boolean = true,
    hazeState: HazeState = remember { HazeState() }
) {
    val context = LocalContext.current
    var searchQuery by remember { mutableStateOf("") }

    val programmes = remember(chapters) {
        listOf("All") + chapters.map { it.programme }.distinct()
    }

    val filteredChapters = remember(chapters, searchQuery, selectedProgramme) {
        val progFiltered = chapters.filter { ch ->
            selectedProgramme == "All" || ch.programme == selectedProgramme
        }
        val q = searchQuery.trim()
        if (q.isEmpty()) {
            progFiltered
        } else {
            progFiltered.mapNotNull { ch ->
                val total = fuzzyScore(q, ch.title) * 3 +
                    fuzzyScore(q, ch.module) * 2 +
                    fuzzyScore(q, ch.unit) * 2 +
                    fuzzyScore(q, ch.programme) +
                    fuzzyScore(q, ch.summary)
                if (total > 0) ch to total else null
            }
                .sortedByDescending { it.second }
                .map { it.first }
        }
    }

    val matchedDiagrams = remember(diagrams, searchQuery) {
        val q = searchQuery.trim()
        if (q.isEmpty()) emptyList()
        else diagrams.mapNotNull { d ->
            val score = fuzzyScore(q, d.title) * 3 +
                fuzzyScore(q, d.category) * 2 +
                fuzzyScore(q, d.explanation)
            if (score > 0) d to score else null
        }.sortedByDescending { it.second }.map { it.first }
    }

    val matchedReferences = remember(references, searchQuery) {
        val q = searchQuery.trim()
        if (q.isEmpty()) emptyList()
        else references.mapNotNull { r ->
            val score = fuzzyScore(q, r.title) * 3 +
                fuzzyScore(q, r.subject) * 2 +
                fuzzyScore(q, r.category) +
                fuzzyScore(q, r.source) +
                fuzzyScore(q, r.description)
            if (score > 0) r to score else null
        }.sortedByDescending { it.second }.map { it.first }
    }

    var bannerVisible by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { bannerVisible = true }

    val displayName = userName.trim().ifBlank { "Scholar" }
    val greeting = remember(displayName) {
        val hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
        when {
            hour < 12 -> "Good morning, $displayName!"
            hour < 17 -> "Good afternoon, $displayName!"
            else -> "Good evening, $displayName!"
        }
    }

    val reinforcementMessages = remember {
        listOf(
            "Consistency beats cramming. Pick up where you left off!",
            "Every concept mastered today builds tomorrow's edge.",
            "Small daily sessions lead to effortless exam recall.",
            "Graphs and intuition first — formulas follow naturally."
        )
    }
    var msgIndex by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(6000L)
            msgIndex = (msgIndex + 1) % reinforcementMessages.size
        }
    }


    var classMenuExpanded by remember { mutableStateOf(false) }
    var activeStudyAid by remember { mutableStateOf<StudyAidTab?>(null) }
    var studyAidsData by remember { mutableStateOf<StudyAidsData?>(null) }
    var studyAidsLoading by remember { mutableStateOf(false) }
    val studyAidsRepo = remember(context) { DataRepo(context) }

    LaunchedEffect(activeStudyAid) {
        if (activeStudyAid != null && studyAidsData == null && !studyAidsLoading) {
            studyAidsLoading = true
            studyAidsData = studyAidsRepo.fetchStudyAids()
            studyAidsLoading = false
        }
    }

    val groupedByModule = remember(filteredChapters) {
        filteredChapters.groupBy { "${it.programme} • ${it.module}" }
    }
    val layoutDirection = LocalLayoutDirection.current

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = contentPadding.calculateStartPadding(layoutDirection) + 16.dp,
            top = contentPadding.calculateTopPadding() + 8.dp,
            end = contentPadding.calculateEndPadding(layoutDirection) + 16.dp,
            bottom = contentPadding.calculateBottomPadding() + 16.dp
        ),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item(key = "search_bar") {
            val searchShape = RoundedCornerShape(28.dp)
            SearchBar(
                query = searchQuery,
                onQueryChange = { searchQuery = it },
                onSearch = {},
                active = false,
                onActiveChange = {},
                placeholder = { Text("Search units, diagrams, references...") },
                leadingIcon = { Icon(Icons.Default.Search, contentDescription = "Search") },
                trailingIcon = {
                    if (searchQuery.isNotEmpty()) {
                        IconButton(onClick = { searchQuery = "" }) {
                            Icon(Icons.Default.Close, contentDescription = "Clear")
                        }
                    }
                },
                windowInsets = WindowInsets(0, 0, 0, 0),
                shape = searchShape,
                tonalElevation = if (liquidGlass) 0.dp else SearchBarDefaults.TonalElevation,
                colors = SearchBarDefaults.colors(
                    containerColor = glassCardColor(liquidGlass),
                    dividerColor = Color.Transparent
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .let { mod ->
                        if (liquidGlass) {
                            mod.border(
                                width = 1.dp,
                                brush = Brush.verticalGradient(
                                    listOf(
                                        Color.White.copy(alpha = 0.42f),
                                        Color.White.copy(alpha = 0.08f)
                                    )
                                ),
                                shape = searchShape
                            )
                        } else {
                            mod
                        }
                    }
            ) {}
        }

        if (searchQuery.isNotBlank()) {
            if (filteredChapters.isEmpty() && matchedDiagrams.isEmpty() && matchedReferences.isEmpty()) {
                item(key = "unified_empty") {
                    Text(
                        text = "No matching units, diagrams, or references.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(vertical = 24.dp)
                    )
                }
            } else {
                if (filteredChapters.isNotEmpty()) {
                    item(key = "hdr_units") {
                        Text(
                            text = "Units (${filteredChapters.size})",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                    items(filteredChapters, key = { "u_${it.id}" }) { ch ->
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .then(glassCardModifier(liquidGlass, hazeState, RoundedCornerShape(14.dp)))
                                .clickable { onOpenChapter(ch) },
                            shape = RoundedCornerShape(14.dp),
                            color = Color.Transparent
                        ) {
                            Column(modifier = Modifier.padding(12.dp)) {
                                Text(
                                    text = ch.title,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "${ch.programme} • ${ch.module}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                        }
                    }
                }
                if (matchedDiagrams.isNotEmpty()) {
                    item(key = "hdr_diagrams") {
                        Text(
                            text = "Diagrams (${matchedDiagrams.size})",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                    items(matchedDiagrams, key = { "d_${it.id}" }) { diag ->
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .then(glassCardModifier(liquidGlass, hazeState, RoundedCornerShape(14.dp)))
                                .clickable { onOpenDiagram(diag) },
                            shape = RoundedCornerShape(14.dp),
                            color = Color.Transparent
                        ) {
                            Column(modifier = Modifier.padding(12.dp)) {
                                Text(
                                    text = diag.title,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = diag.category,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                        }
                    }
                }
                if (matchedReferences.isNotEmpty()) {
                    item(key = "hdr_refs") {
                        Text(
                            text = "References (${matchedReferences.size})",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                    items(matchedReferences.size, key = { "r_$it" }) { idx ->
                        val ref = matchedReferences[idx]
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .then(glassCardModifier(liquidGlass, hazeState, RoundedCornerShape(14.dp)))
                                .clickable {
                                    runCatching {
                                        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(ref.url)))
                                    }
                                },
                            shape = RoundedCornerShape(14.dp),
                            color = Color.Transparent
                        ) {
                            Column(modifier = Modifier.padding(12.dp)) {
                                Text(
                                    text = ref.title,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "${ref.category} • ${ref.source}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                        }
                    }
                }
            }
            return@LazyColumn
        }

        if (fromCache) {
            item(key = "offline_chip") {
                AssistChip(
                    onClick = onRefresh,
                    label = { Text("Offline cache mode — tap to sync") },
                    leadingIcon = { Icon(Icons.Default.CloudOff, contentDescription = null, modifier = Modifier.size(16.dp)) }
                )
            }
        }

        item(key = "study_aids_row") {
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(vertical = 2.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                items(StudyAidTab.values().toList(), key = { it.name }) { tab ->
                    AssistChip(
                        onClick = { activeStudyAid = tab },
                        label = {
                            Text(
                                text = tab.label,
                                style = MaterialTheme.typography.labelLarge
                            )
                        },
                        leadingIcon = {
                            Icon(
                                imageVector = tab.icon,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                        },
                        shape = RoundedCornerShape(12.dp),
                        colors = AssistChipDefaults.assistChipColors(
                            containerColor = glassCardColor(liquidGlass)
                        )
                    )
                }
            }

            activeStudyAid?.let { tab ->
                StudyAidSheet(
                    tab = tab,
                    data = studyAidsData,
                    isLoading = studyAidsLoading,
                    liquidGlass = liquidGlass,
                    hazeState = hazeState,
                    onDismiss = { activeStudyAid = null }
                )
            }
        }

        item(key = "greeting_banner") {
            AnimatedVisibility(
                visible = bannerVisible,
                enter = fadeIn() + expandVertically()
            ) {
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .then(glassCardModifier(liquidGlass, hazeState, RoundedCornerShape(16.dp)))
                        .animateContentSize(),
                    shape = RoundedCornerShape(16.dp),
                    color = Color.Transparent
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = greeting,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Spacer(modifier = Modifier.height(2.dp))
                            AnimatedContent(
                                targetState = msgIndex,
                                transitionSpec = { fadeIn() togetherWith fadeOut() },
                                label = "reinforcementMsg"
                            ) { idx ->
                                Text(
                                    text = reinforcementMessages[idx],
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.surface.copy(alpha = if (liquidGlass) 0.35f else 0.85f)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.LocalFireDepartment,
                                    contentDescription = "Study Streak",
                                    tint = Color(0xFFEA580C),
                                    modifier = Modifier.size(16.dp)
                                )
                                Text(
                                    text = "${studyStreak}d",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }
                    }
                }
            }
        }

        item(key = "class_dropdown") {
            Box(modifier = Modifier.fillMaxWidth()) {
                OutlinedButton(
                    onClick = { classMenuExpanded = true },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.School,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = if (selectedProgramme == "All") "Class: All Programmes" else "Class: $selectedProgramme",
                        modifier = Modifier.weight(1f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Icon(
                        imageVector = if (classMenuExpanded) Icons.Default.ArrowDropUp else Icons.Default.ArrowDropDown,
                        contentDescription = "Select Class"
                    )
                }
                DropdownMenu(
                    expanded = classMenuExpanded,
                    onDismissRequest = { classMenuExpanded = false },
                    modifier = Modifier.fillMaxWidth(0.85f)
                ) {
                    programmes.forEach { prog ->
                        DropdownMenuItem(
                            text = {
                                Text(
                                    text = if (prog == "All") "All Programmes" else prog,
                                    fontWeight = if (prog == selectedProgramme) FontWeight.Bold else FontWeight.Normal
                                )
                            },
                            leadingIcon = {
                                if (prog == selectedProgramme) {
                                    Icon(Icons.Default.Check, contentDescription = null)
                                }
                            },
                            onClick = {
                                onProgrammeSelected(prog)
                                classMenuExpanded = false
                            }
                        )
                    }
                }
            }
        }

        when {
            isLoading && chapters.isEmpty() -> {
                item(key = "loading_state") {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(260.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        CircularProgressIndicator()
                    }
                }
            }
            filteredChapters.isEmpty() -> {
                item(key = "empty_state") {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(260.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text("No matching study materials found.", style = MaterialTheme.typography.bodyLarge)
                    }
                }
            }
            else -> {
                groupedByModule.forEach { (groupKey, modChapters) ->
                    val allSaved = modChapters.all { offlineIds.contains(it.id) }
                    val savedCount = modChapters.count { offlineIds.contains(it.id) }
                    val modTitle = modChapters.firstOrNull()?.module ?: groupKey
                    item(key = "hdr_$groupKey") {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = Color.Transparent,
                            modifier = Modifier
                                .fillMaxWidth()
                                .then(glassCardModifier(liquidGlass, hazeState, RoundedCornerShape(12.dp)))
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = modTitle,
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = "${modChapters.firstOrNull()?.programme ?: ""} · $savedCount/${modChapters.size} offline",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Spacer(modifier = Modifier.width(8.dp))
                                OutlinedButton(
                                    onClick = { onSaveModule(modTitle, modChapters) },
                                    enabled = !allSaved,
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                                ) {
                                    Icon(
                                        imageVector = if (allSaved) Icons.Default.DownloadDone else Icons.Default.CloudDownload,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = if (allSaved) "Saved" else "Save Module",
                                        style = MaterialTheme.typography.labelMedium
                                    )
                                }
                            }
                        }
                    }
                    items(modChapters, key = { it.id }) { chapter ->
                        val isSaved = offlineIds.contains(chapter.id)
                        ChapterCard(
                            chapter = chapter,
                            isSavedOffline = isSaved,
                            onToggleOffline = { onToggleOffline(chapter) },
                            onClick = { onOpenChapter(chapter) },
                            masteryPercent = masteryMap[chapter.id] ?: 0,
                            facultyUnlocked = facultyUnlocked,
                            onOpenLectureNotes = { onOpenLectureNotes(chapter) },
                            liquidGlass = liquidGlass,
                            hazeState = hazeState
                        )
                    }
                }
            }
        }
    }


}

@Composable
fun ChapterCard(
    chapter: CatalogChapter,
    isSavedOffline: Boolean,
    onToggleOffline: () -> Unit,
    onClick: () -> Unit,
    masteryPercent: Int = 0,
    facultyUnlocked: Boolean = false,
    onOpenLectureNotes: () -> Unit = {},
    liquidGlass: Boolean = true,
    hazeState: HazeState = remember { HazeState() }
) {
    val context = LocalContext.current
    val prefs = remember(context) { context.getSharedPreferences("econ_prefs", Context.MODE_PRIVATE) }
    var isBookmarked by remember(chapter.id) {
        mutableStateOf(
            (prefs.getStringSet("econ_bookmarks_v1", emptySet()) ?: emptySet()).contains(chapter.id)
        )
    }
    var isCompleted by remember(chapter.id) {
        mutableStateOf(
            (prefs.getStringSet("econ_completed_v1", emptySet()) ?: emptySet()).contains(chapter.id)
        )
    }
    val accentColor = remember(chapter.programme) { programmeAccentColor(chapter.programme) }

    fun toggleBookmark() {
        val next = (prefs.getStringSet("econ_bookmarks_v1", emptySet()) ?: emptySet()).toMutableSet()
        if (isBookmarked) next.remove(chapter.id) else next.add(chapter.id)
        prefs.edit().putStringSet("econ_bookmarks_v1", next).apply()
        isBookmarked = !isBookmarked
    }

    fun toggleCompleted() {
        val next = (prefs.getStringSet("econ_completed_v1", emptySet()) ?: emptySet()).toMutableSet()
        if (isCompleted) next.remove(chapter.id) else next.add(chapter.id)
        prefs.edit().putStringSet("econ_completed_v1", next).apply()
        isCompleted = !isCompleted
    }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .then(glassCardModifier(liquidGlass, hazeState, RoundedCornerShape(16.dp)))
            .animateContentSize()
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(16.dp),
        color = Color.Transparent
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Surface(
                        shape = RoundedCornerShape(50),
                        color = accentColor.copy(alpha = 0.16f),
                        border = BorderStroke(1.dp, accentColor.copy(alpha = 0.35f))
                    ) {
                        Text(
                            text = chapter.programme,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = accentColor,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                        )
                    }
                    Text(
                        text = chapter.module,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = ::toggleBookmark) {
                        Icon(
                            imageVector = if (isBookmarked) Icons.Default.Bookmark else Icons.Default.BookmarkBorder,
                            contentDescription = if (isBookmarked) "Remove Bookmark" else "Bookmark",
                            tint = if (isBookmarked) accentColor else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    IconButton(onClick = onToggleOffline) {
                        Icon(
                            imageVector = if (isSavedOffline) Icons.Default.DownloadDone else Icons.Default.DownloadForOffline,
                            contentDescription = if (isSavedOffline) "Saved Offline" else "Save Offline",
                            tint = if (isSavedOffline) Color(0xFF2E7D32) else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
            Text(
                text = chapter.title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold
            )
            if (chapter.summary.isNotBlank()) {
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = chapter.summary,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(modifier = Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(50),
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
                ) {
                    Text(
                        text = chapter.unit,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                    )
                }
                Surface(
                    shape = RoundedCornerShape(50),
                    color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.45f)
                ) {
                    Text(
                        text = "$masteryPercent% mastery",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                    )
                }
                Surface(
                    shape = RoundedCornerShape(50),
                    color = if (isCompleted) Color(0xFF2E7D32).copy(alpha = 0.16f)
                    else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                    border = if (isCompleted) BorderStroke(1.dp, Color(0xFF2E7D32).copy(alpha = 0.4f)) else null,
                    modifier = Modifier.clickable(onClick = ::toggleCompleted)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            imageVector = if (isCompleted) Icons.Default.CheckCircle else Icons.Default.CheckCircleOutline,
                            contentDescription = if (isCompleted) "Completed" else "Mark Completed",
                            tint = if (isCompleted) Color(0xFF2E7D32) else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(14.dp)
                        )
                        Text(
                            text = if (isCompleted) "Completed" else "Mark Completed",
                            style = MaterialTheme.typography.labelSmall,
                            color = if (isCompleted) Color(0xFF2E7D32) else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                if (facultyUnlocked && chapter.lectureUrl.isNotBlank()) {
                    OutlinedButton(
                        onClick = onOpenLectureNotes,
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                        modifier = Modifier.height(32.dp)
                    ) {
                        Text("Lecture Notes", style = MaterialTheme.typography.labelSmall)
                    }
                }
            }
            Text(
                text = if (isSavedOffline) "Available offline" else "Tap to read",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }

}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChapterReaderSheet(
    chapter: CatalogChapter,
    blocks: List<DocxBlock>?,
    isLoading: Boolean,
    error: String?,
    onDismiss: () -> Unit,
    isLectureMode: Boolean = false,
    facultyUnlocked: Boolean = false,
    onToggleLectureMode: (Boolean) -> Unit = {},
    onShareDocx: () -> Unit = {}
) {
    val context = LocalContext.current
    val dataRepo = remember { DataRepo(context) }
    val coroutineScope = rememberCoroutineScope()
    val httpClient = remember { OkHttpClient() }
    var searchQuery by remember { mutableStateOf("") }
    var isSearching by remember { mutableStateOf(false) }
    var searchResults by remember { mutableStateOf<List<ReferenceLinkItem>>(emptyList()) }
    var searchError by remember { mutableStateOf<String?>(null) }
    var references by remember { mutableStateOf<List<ReferenceItem>>(emptyList()) }
    var selectedProgramme by remember { mutableStateOf("All") }
    var selectedCategory by remember { mutableStateOf("All") }
    var localFilterQuery by remember { mutableStateOf("") }

    LaunchedEffect(Unit) {
        references = dataRepo.fetchReferences()
    }

    val programmeFilters = remember {
        listOf("All", "FYBCom II", "SYBCom III", "SYBCom IV", "TYBCom VI", "MABE IV")
    }
    val categoryFilters = remember {
        listOf("All", "Books", "Lectures", "Articles", "News")
    }
    val filteredReferences = remember(references, selectedProgramme, selectedCategory, localFilterQuery) {
        val base = references.filter { item ->
            val matchesProgramme = selectedProgramme == "All" ||
                item.programme.equals(selectedProgramme, ignoreCase = true) ||
                item.subject.equals(selectedProgramme, ignoreCase = true)
            val matchesCategory = selectedCategory == "All" ||
                item.category.equals(selectedCategory, ignoreCase = true)
            matchesProgramme && matchesCategory
        }
        val q = localFilterQuery.trim()
        if (q.isEmpty()) base
        else base.mapNotNull { item ->
            val score = fuzzyScore(q, item.title) * 3 +
                fuzzyScore(q, item.subject) * 2 +
                fuzzyScore(q, item.category) +
                fuzzyScore(q, item.source) +
                fuzzyScore(q, item.description) +
                fuzzyScore(q, item.programme)
            if (score > 0) item to score else null
        }.sortedByDescending { it.second }.map { it.first }
    }


    fun performSearch() {
        val trimmed = searchQuery.trim()
        if (trimmed.isEmpty()) {
            searchResults = emptyList()
            searchError = null
            return
        }
        isSearching = true
        searchError = null
        coroutineScope.launch {
            try {
                val results = withContext(Dispatchers.IO) {
                    val encoded = URLEncoder.encode(trimmed, "UTF-8")
                    val items = mutableListOf<ReferenceLinkItem>()

                    runCatching {
                        val req = Request.Builder()
                            .url("https://api.openalex.org/works?search=$encoded&per-page=4")
                            .build()
                        httpClient.newCall(req).execute().use { resp ->
                            if (resp.isSuccessful) {
                                val body = resp.body?.string().orEmpty()
                                val arr = JSONObject(body).optJSONArray("results")
                                if (arr != null) {
                                    for (i in 0 until arr.length()) {
                                        val obj = arr.optJSONObject(i) ?: continue
                                        val title = obj.optString("title").takeIf { it.isNotBlank() } ?: continue
                                        val year = obj.optInt("publication_year", 0)
                                        val url = obj.optString("doi").takeIf { it.isNotBlank() }
                                            ?: obj.optString("id").takeIf { it.isNotBlank() }
                                            ?: continue
                                        val subtitle = if (year > 0) "OpenAlex • $year" else "OpenAlex"
                                        items.add(ReferenceLinkItem(title = title, subtitle = subtitle, url = url))
                                    }
                                }
                            }
                        }
                    }

                    runCatching {
                        val req = Request.Builder()
                            .url("https://openlibrary.org/search.json?q=$encoded&limit=4")
                            .build()
                        httpClient.newCall(req).execute().use { resp ->
                            if (resp.isSuccessful) {
                                val body = resp.body?.string().orEmpty()
                                val arr = JSONObject(body).optJSONArray("docs")
                                if (arr != null) {
                                    for (i in 0 until arr.length()) {
                                        val obj = arr.optJSONObject(i) ?: continue
                                        val title = obj.optString("title").takeIf { it.isNotBlank() } ?: continue
                                        val author = obj.optJSONArray("author_name")?.optString(0).orEmpty()
                                        val year = obj.optInt("first_publish_year", 0)
                                        val key = obj.optString("key").takeIf { it.isNotBlank() } ?: continue
                                        val url = "https://openlibrary.org$key"
                                        val parts = listOfNotNull(
                                            "Open Library",
                                            author.takeIf { it.isNotBlank() },
                                            year.takeIf { it > 0 }?.toString()
                                        )
                                        items.add(ReferenceLinkItem(title = title, subtitle = parts.joinToString(" • "), url = url))
                                    }
                                }
                            }
                        }
                    }

                    items
                }
                searchResults = results
                if (results.isEmpty()) {
                    searchError = "No papers or books found."
                }
            } catch (e: Exception) {
                searchError = e.localizedMessage ?: "Search failed"
            } finally {
                isSearching = false
            }
        }
    }

    val prefs = remember { context.getSharedPreferences("econ_prefs", Context.MODE_PRIVATE) }
    var highlightedIndices by remember(chapter.id, isLectureMode) {
        val key = "highlights_${chapter.id}" + if (isLectureMode) "_lec" else ""
        val saved = prefs.getStringSet(key, emptySet())?.toSet() ?: emptySet()
        mutableStateOf(saved)
    }
    var notesExpanded by remember(chapter.id) { mutableStateOf(false) }
    var marginNote by remember(chapter.id) {
        mutableStateOf(prefs.getString("margin_note_${chapter.id}", "") ?: "")
    }

    val repo = remember(context) { DataRepo(context) }
    val pdfUrl = remember(chapter.id, isLectureMode) {
        val base = if (isLectureMode && chapter.lectureUrl.isNotBlank()) chapter.lectureUrl else chapter.docxUrl
        base.replace(".docx", ".pdf")
    }
    var pdfFile by remember(pdfUrl) { mutableStateOf<File?>(null) }
    var pdfLoading by remember(pdfUrl) { mutableStateOf(true) }
    var pdfError by remember(pdfUrl) { mutableStateOf<String?>(null) }
    var pdfPages by remember(pdfUrl) { mutableStateOf<List<ImageBitmap>>(emptyList()) }
    var pfd by remember(pdfFile) { mutableStateOf<ParcelFileDescriptor?>(null) }
    var renderer by remember(pdfFile) { mutableStateOf<PdfRenderer?>(null) }

    LaunchedEffect(pdfUrl) {
        pdfLoading = true
        pdfError = null
        pdfPages = emptyList()
        val downloaded = repo.fetchChapterPdf(context, pdfUrl)
        if (downloaded == null) {
            pdfError = "Could not download chapter PDF."
            pdfLoading = false
        } else {
            pdfFile = downloaded
        }
    }


    DisposableEffect(pdfFile) {
        val file = pdfFile
        if (file != null && file.exists()) {
            try {
                val descriptor = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
                val pdfRenderer = PdfRenderer(descriptor)
                pfd = descriptor
                renderer = pdfRenderer
            } catch (e: Exception) {
                pdfError = e.message ?: "Failed to open PDF"
                pdfLoading = false
            }
        }
        onDispose {
            try { renderer?.close() } catch (_: Exception) {}
            try { pfd?.close() } catch (_: Exception) {}
            renderer = null
            pfd = null
        }
    }


    LaunchedEffect(renderer) {
        val r = renderer ?: return@LaunchedEffect
        pdfLoading = true
        val rendered = withContext(Dispatchers.IO) {
            val list = mutableListOf<ImageBitmap>()
            val renderScale = 2
            for (i in 0 until r.pageCount) {
                r.openPage(i).use { page ->
                    val width = (page.width * renderScale).coerceAtLeast(1)
                    val height = (page.height * renderScale).coerceAtLeast(1)
                    val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
                    bmp.eraseColor(android.graphics.Color.WHITE)
                    page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                    list.add(bmp.asImageBitmap())
                }
            }
            list
        }
        pdfPages = rendered
        pdfLoading = false
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        modifier = Modifier.fillMaxHeight(0.95f)
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (isLectureMode) "${chapter.title} (Lecture Notes)" else chapter.title,
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "${chapter.programme} • ${chapter.module}",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
                if (facultyUnlocked && chapter.lectureUrl.isNotBlank()) {
                    FilterChip(
                        selected = isLectureMode,
                        onClick = { onToggleLectureMode(!isLectureMode) },
                        label = { Text(if (isLectureMode) "Lecture" else "Study") },
                        modifier = Modifier.padding(end = 4.dp)
                    )
                }
                IconButton(onClick = {
                    val pdfUrl = chapter.docxUrl.replace(".docx", ".pdf")
                    if (pdfUrl.isNotBlank()) {
                        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(pdfUrl)))
                    }
                }) {
                    Icon(Icons.Default.PictureAsPdf, contentDescription = "Open PDF")
                }
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Default.Close, contentDescription = "Close Reader")
                }
            }
            HorizontalDivider()

            // Collapsible Personal Margin Notes
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { notesExpanded = !notesExpanded }
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.EditNote,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = if (marginNote.isBlank()) "Margin Notes (tap to add)" else "Margin Notes",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                        Icon(
                            imageVector = if (notesExpanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                            contentDescription = "Toggle Margin Notes"
                        )
                    }
                    AnimatedVisibility(visible = notesExpanded) {
                        OutlinedTextField(
                            value = marginNote,
                            onValueChange = { updated ->
                                marginNote = updated
                                prefs.edit().putString("margin_note_${chapter.id}", updated).apply()
                            },
                            label = { Text("Personal Margin Notes") },
                            placeholder = { Text("Jot down key takeaways, page refs, or exam cues...") },
                            minLines = 2,
                            maxLines = 5,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 6.dp, bottom = 6.dp),
                            shape = RoundedCornerShape(12.dp)
                        )
                    }
                }
            }
            HorizontalDivider()

            when {
                pdfLoading -> {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            CircularProgressIndicator()
                            Text(
                                text = "Loading PDF...",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
                pdfError != null -> {
                    Box(modifier = Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                        Text(
                            text = "Could not load chapter PDF: $pdfError",
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodyLarge
                        )
                    }
                }
                pdfPages.isNotEmpty() -> {
                    var zoomScale by remember { mutableStateOf(1f) }
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .pointerInput(Unit) {
                                detectTransformGestures { _, _, zoom, _ ->
                                    zoomScale = (zoomScale * zoom).coerceIn(1f, 4f)
                                }
                            }
                    ) {
                        LazyColumn(
                            contentPadding = PaddingValues(16.dp),
                            verticalArrangement = Arrangement.spacedBy(16.dp),
                            modifier = Modifier
                                .fillMaxSize()
                                .graphicsLayer(
                                    scaleX = zoomScale,
                                    scaleY = zoomScale
                                )
                        ) {
                            itemsIndexed(pdfPages) { index, pageBitmap ->
                                Column(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Surface(
                                        color = Color.White,
                                        shape = RoundedCornerShape(8.dp),
                                        tonalElevation = 2.dp,
                                        shadowElevation = 2.dp,
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Image(
                                            bitmap = pageBitmap,
                                            contentDescription = "Page ${index + 1} of ${pdfPages.size}",
                                            contentScale = ContentScale.FillWidth,
                                            modifier = Modifier.fillMaxWidth()
                                        )
                                    }
                                    Text(
                                        text = "Page ${index + 1} of ${pdfPages.size}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                }
                blocks != null -> {
                    LazyColumn(
                        contentPadding = PaddingValues(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        itemsIndexed(blocks) { index, block ->
                            when (block) {
                                is DocxBlock.Heading -> {
                                    val style = when (block.level) {
                                        1 -> MaterialTheme.typography.headlineSmall
                                        2 -> MaterialTheme.typography.titleLarge
                                        else -> MaterialTheme.typography.titleMedium
                                    }
                                    Text(
                                        text = block.text,
                                        style = style,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                }
                                is DocxBlock.Paragraph -> {
                                    val idxKey = index.toString()
                                    val isHighlighted = highlightedIndices.contains(idxKey)
                                    Text(
                                        text = block.text,
                                        style = MaterialTheme.typography.bodyLarge,
                                        fontWeight = if (block.isBold) FontWeight.SemiBold else FontWeight.Normal,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(
                                                if (isHighlighted) Color(0xFFFFE082).copy(alpha = 0.42f)
                                                else Color.Transparent
                                            )
                                            .clickable {
                                                val next = if (isHighlighted) {
                                                    highlightedIndices - idxKey
                                                } else {
                                                    highlightedIndices + idxKey
                                                }
                                                highlightedIndices = next
                                                val key = "highlights_${chapter.id}" + if (isLectureMode) "_lec" else ""
                                                prefs.edit().putStringSet(key, next).apply()
                                            }
                                            .padding(
                                                horizontal = if (isHighlighted) 8.dp else 0.dp,
                                                vertical = if (isHighlighted) 6.dp else 2.dp
                                            )
                                    )
                                }
                                is DocxBlock.Table -> {
                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(8.dp))
                                            .padding(8.dp)
                                    ) {
                                        block.rows.forEachIndexed { idx, row ->
                                            Row(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .background(
                                                        if (idx == 0) MaterialTheme.colorScheme.surfaceVariant
                                                        else Color.Transparent
                                                    )
                                                    .padding(vertical = 6.dp, horizontal = 4.dp)
                                            ) {
                                                row.forEach { cell ->
                                                    Text(
                                                        text = cell,
                                                        style = MaterialTheme.typography.bodySmall,
                                                        fontWeight = if (idx == 0) FontWeight.Bold else FontWeight.Normal,
                                                        modifier = Modifier.weight(1f).padding(horizontal = 4.dp)
                                                    )
                                                }
                                            }
                                            if (idx < block.rows.lastIndex) {
                                                HorizontalDivider(thickness = 0.5.dp)
                                            }
                                        }
                                    }
                                }
                                is DocxBlock.Equation -> {
                                    Surface(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(vertical = 8.dp),
                                        shape = RoundedCornerShape(12.dp),
                                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                        border = androidx.compose.foundation.BorderStroke(
                                            1.dp,
                                            MaterialTheme.colorScheme.outlineVariant
                                        )
                                    ) {
                                        val hexColor = String.format("#%06X", 0xFFFFFF and MaterialTheme.colorScheme.primary.toArgb())
                                        KatexEquationView(
                                            latex = block.text,
                                            textColorHex = hexColor,
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(horizontal = 8.dp, vertical = 6.dp)
                                        )
                                    }
                                }
                                is DocxBlock.ImageBlock -> {
                                    val bmp = remember(block.bytes) {
                                        BitmapFactory.decodeByteArray(block.bytes, 0, block.bytes.size)
                                    }
                                    if (bmp != null) {
                                        Surface(
                                            color = Color.White,
                                            shape = RoundedCornerShape(12.dp),
                                            tonalElevation = 2.dp,
                                            modifier = Modifier.fillMaxWidth()
                                        ) {
                                            Image(
                                                bitmap = bmp.asImageBitmap(),
                                                contentDescription = block.name,
                                                contentScale = ContentScale.FillWidth,
                                                modifier = Modifier.fillMaxWidth().padding(8.dp)
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }


}

@OptIn(ExperimentalMaterial3Api::class)
@JvmName("PracticeDropdownInt")
@Composable
private fun PracticeDropdown(
    label: String,
    selectedText: String,
    options: List<String>,
    onSelect: (Int) -> Unit
) {
    var expanded by remember { mutableStateOf(false) }
    ExposedDropdownMenuBox(
        expanded = expanded,
        onExpandedChange = { expanded = !expanded }
    ) {
        OutlinedTextField(
            value = selectedText,
            onValueChange = {},
            readOnly = true,
            singleLine = true,
            label = { Text(label) },
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded) },
            colors = ExposedDropdownMenuDefaults.outlinedTextFieldColors(),
            modifier = Modifier
                .menuAnchor()
                .fillMaxWidth()
        )
        ExposedDropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false }
        ) {
            options.forEachIndexed { index, option ->
                DropdownMenuItem(
                    text = { Text(option, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    onClick = {
                        onSelect(index)
                        expanded = false
                    },
                    contentPadding = ExposedDropdownMenuDefaults.ItemContentPadding
                )
            }
        }
    }


}

@Composable
fun KatexEquationView(
    latex: String,
    textColorHex: String,
    modifier: Modifier = Modifier
) {
    val escaped = latex.replace("\\", "\\\\").replace("`", "\\`").replace("$", "\\$")
    val html = """
        <!DOCTYPE html>
        <html>
        <head>
          <meta name="viewport" content="width=device-width, initial-scale=1.0">
          <link rel="stylesheet" href="https://cdn.jsdelivr.net/npm/katex@0.16.11/dist/katex.min.css">
          <script src="https://cdn.jsdelivr.net/npm/katex@0.16.11/dist/katex.min.js"></script>
          <style>
            body { margin: 0; padding: 8px 4px; background: transparent; color: $textColorHex; display: flex; justify-content: center; align-items: center; overflow-x: auto; font-size: 16px; }
          </style>
        </head>
        <body>
          <div id="eq">$escaped</div>
          <script>
            try {
              if (typeof katex !== 'undefined') {
                katex.render(`$escaped`, document.getElementById('eq'), { displayMode: true, throwOnError: false });
              }
            } catch (e) {}
          </script>
        </body>
        </html>
    """.trimIndent()
    AndroidView(
        modifier = modifier,
        factory = { ctx ->
            WebView(ctx).apply {
                setBackgroundColor(android.graphics.Color.TRANSPARENT)
                settings.javaScriptEnabled = true
                loadDataWithBaseURL("https://cdn.jsdelivr.net/", html, "text/html", "UTF-8", null)
            }
        },
        update = { wv ->
            wv.loadDataWithBaseURL("https://cdn.jsdelivr.net/", html, "text/html", "UTF-8", null)
        }
    )
}

@Composable
fun PracticeScreen(
    mcqs: List<McqQuestion>,
    chapters: List<CatalogChapter> = emptyList(),
    onChapterMasteryUpdate: (String, Int) -> Unit = { _, _ -> },
    contentPadding: PaddingValues = PaddingValues(0.dp),
    liquidGlass: Boolean = true,
    hazeState: HazeState = remember { HazeState() }
) {
    val context = LocalContext.current
    val dataRepo = remember { DataRepo(context) }
    val coroutineScope = rememberCoroutineScope()
    val httpClient = remember { OkHttpClient() }
    var searchQuery by remember { mutableStateOf("") }
    var isSearching by remember { mutableStateOf(false) }
    var searchResults by remember { mutableStateOf<List<ReferenceLinkItem>>(emptyList()) }
    var searchError by remember { mutableStateOf<String?>(null) }
    var references by remember { mutableStateOf<List<ReferenceItem>>(emptyList()) }
    var selectedProgramme by remember { mutableStateOf("All") }
    var selectedCategory by remember { mutableStateOf("All") }
    var localFilterQuery by remember { mutableStateOf("") }

    LaunchedEffect(Unit) {
        references = dataRepo.fetchReferences()
    }

    val programmeFilters = remember {
        listOf("All", "FYBCom II", "SYBCom III", "SYBCom IV", "TYBCom VI", "MABE IV")
    }
    val categoryFilters = remember {
        listOf("All", "Books", "Lectures", "Articles", "News")
    }
    val filteredReferences = remember(references, selectedProgramme, selectedCategory, localFilterQuery) {
        val base = references.filter { item ->
            val matchesProgramme = selectedProgramme == "All" ||
                item.programme.equals(selectedProgramme, ignoreCase = true) ||
                item.subject.equals(selectedProgramme, ignoreCase = true)
            val matchesCategory = selectedCategory == "All" ||
                item.category.equals(selectedCategory, ignoreCase = true)
            matchesProgramme && matchesCategory
        }
        val q = localFilterQuery.trim()
        if (q.isEmpty()) base
        else base.mapNotNull { item ->
            val score = fuzzyScore(q, item.title) * 3 +
                fuzzyScore(q, item.subject) * 2 +
                fuzzyScore(q, item.category) +
                fuzzyScore(q, item.source) +
                fuzzyScore(q, item.description) +
                fuzzyScore(q, item.programme)
            if (score > 0) item to score else null
        }.sortedByDescending { it.second }.map { it.first }
    }


    fun performSearch() {
        val trimmed = searchQuery.trim()
        if (trimmed.isEmpty()) {
            searchResults = emptyList()
            searchError = null
            return
        }
        isSearching = true
        searchError = null
        coroutineScope.launch {
            try {
                val results = withContext(Dispatchers.IO) {
                    val encoded = URLEncoder.encode(trimmed, "UTF-8")
                    val items = mutableListOf<ReferenceLinkItem>()

                    runCatching {
                        val req = Request.Builder()
                            .url("https://api.openalex.org/works?search=$encoded&per-page=4")
                            .build()
                        httpClient.newCall(req).execute().use { resp ->
                            if (resp.isSuccessful) {
                                val body = resp.body?.string().orEmpty()
                                val arr = JSONObject(body).optJSONArray("results")
                                if (arr != null) {
                                    for (i in 0 until arr.length()) {
                                        val obj = arr.optJSONObject(i) ?: continue
                                        val title = obj.optString("title").takeIf { it.isNotBlank() } ?: continue
                                        val year = obj.optInt("publication_year", 0)
                                        val url = obj.optString("doi").takeIf { it.isNotBlank() }
                                            ?: obj.optString("id").takeIf { it.isNotBlank() }
                                            ?: continue
                                        val subtitle = if (year > 0) "OpenAlex • $year" else "OpenAlex"
                                        items.add(ReferenceLinkItem(title = title, subtitle = subtitle, url = url))
                                    }
                                }
                            }
                        }
                    }

                    runCatching {
                        val req = Request.Builder()
                            .url("https://openlibrary.org/search.json?q=$encoded&limit=4")
                            .build()
                        httpClient.newCall(req).execute().use { resp ->
                            if (resp.isSuccessful) {
                                val body = resp.body?.string().orEmpty()
                                val arr = JSONObject(body).optJSONArray("docs")
                                if (arr != null) {
                                    for (i in 0 until arr.length()) {
                                        val obj = arr.optJSONObject(i) ?: continue
                                        val title = obj.optString("title").takeIf { it.isNotBlank() } ?: continue
                                        val author = obj.optJSONArray("author_name")?.optString(0).orEmpty()
                                        val year = obj.optInt("first_publish_year", 0)
                                        val key = obj.optString("key").takeIf { it.isNotBlank() } ?: continue
                                        val url = "https://openlibrary.org$key"
                                        val parts = listOfNotNull(
                                            "Open Library",
                                            author.takeIf { it.isNotBlank() },
                                            year.takeIf { it > 0 }?.toString()
                                        )
                                        items.add(ReferenceLinkItem(title = title, subtitle = parts.joinToString(" • "), url = url))
                                    }
                                }
                            }
                        }
                    }

                    items
                }
                searchResults = results
                if (results.isEmpty()) {
                    searchError = "No papers or books found."
                }
            } catch (e: Exception) {
                searchError = e.localizedMessage ?: "Search failed"
            } finally {
                isSearching = false
            }
        }
    }

    val haptic = LocalHapticFeedback.current
    val prefs = remember { context.getSharedPreferences("smart_tutor_prefs", Context.MODE_PRIVATE) }
    val econPrefs = remember(context) { context.getSharedPreferences("econ_prefs", Context.MODE_PRIVATE) }

    // Step 1: Setup state
    var selectedProg by remember { mutableStateOf("All") }
    var selectedSem by remember { mutableStateOf("All") }
    var selectedModule by remember { mutableStateOf("All") }
    var selectedUnit by remember { mutableStateOf("All") }
    var questionCount by remember { mutableIntStateOf(10) }
    var isExamMode by remember { mutableStateOf(false) }
    var negativeMarking by remember { mutableStateOf(false) }
    var focusWeakTopics by remember { mutableStateOf(false) }

    // Flashcards state
    var showFlashcards by remember { mutableStateOf(false) }
    var flashcardData by remember { mutableStateOf<StudyAidsData?>(null) }
    var flashcardLoading by remember { mutableStateOf(false) }

    LaunchedEffect(showFlashcards) {
        if (showFlashcards && flashcardData == null && !flashcardLoading) {
            flashcardLoading = true
            flashcardData = dataRepo.fetchStudyAids()
            flashcardLoading = false
        }
    }

    // Step 2: Quiz Modal state
    var showQuizModal by remember { mutableStateOf(false) }
    var activeQuestions by remember { mutableStateOf<List<McqQuestion>>(emptyList()) }
    var currentIndex by remember { mutableIntStateOf(0) }
    val answersByIndex = remember { mutableStateMapOf<Int, Int>() }
    val flaggedIndices = remember { mutableStateListOf<Int>() }
    val visitedIndices = remember { mutableStateListOf<Int>() }
    var showHint by remember { mutableStateOf(false) }
    var showSummary by remember { mutableStateOf(false) }
    var examSecondsLeft by remember { mutableIntStateOf(0) }

    // Build hierarchy from chapters (fallback to mcqs if chapters empty)
    val programmes = remember(chapters, mcqs) {
        val list = if (chapters.isNotEmpty()) chapters.map { it.programme }.filter { it.isNotBlank() }.distinct()
        else mcqs.map { it.programme }.filter { it.isNotBlank() }.distinct()
        listOf("All") + list
    }
    val semesters = remember(chapters, mcqs, selectedProg) {
        val list = if (chapters.isNotEmpty()) {
            chapters.filter { selectedProg == "All" || it.programme == selectedProg }
                .map { it.semester }.filter { it.isNotBlank() }.distinct()
        } else {
            mcqs.filter { selectedProg == "All" || it.programme == selectedProg }
                .map { it.semester }.filter { it.isNotBlank() }.distinct()
        }
        listOf("All") + list
    }
    val modules = remember(chapters, mcqs, selectedProg, selectedSem) {
        val list = if (chapters.isNotEmpty()) {
            chapters.filter {
                (selectedProg == "All" || it.programme == selectedProg) &&
                    (selectedSem == "All" || it.semester == selectedSem)
            }.map { it.module }.filter { it.isNotBlank() }.distinct()
        } else {
            mcqs.filter {
                (selectedProg == "All" || it.programme == selectedProg) &&
                    (selectedSem == "All" || it.semester == selectedSem)
            }.map { it.module }.filter { it.isNotBlank() }.distinct()
        }
        listOf("All") + list
    }
    val units = remember(chapters, mcqs, selectedProg, selectedSem, selectedModule) {
        val list = if (chapters.isNotEmpty()) {
            chapters.filter {
                (selectedProg == "All" || it.programme == selectedProg) &&
                    (selectedSem == "All" || it.semester == selectedSem) &&
                    (selectedModule == "All" || it.module == selectedModule)
            }.map { it.title }.filter { it.isNotBlank() }.distinct()
        } else {
            mcqs.filter {
                (selectedProg == "All" || it.programme == selectedProg) &&
                    (selectedSem == "All" || it.semester == selectedSem) &&
                    (selectedModule == "All" || it.module == selectedModule)
            }.map { it.chapterTitle }.filter { it.isNotBlank() }.distinct()
        }
        listOf("All") + list
    }

    // Helper to read per-unit accuracy from SharedPreferences
    fun getUnitAccuracy(unitName: String): Float {
        val key = unitName.replace(Regex("[^a-zA-Z0-9_]"), "_")
        val total = prefs.getInt("total_$key", 0)
        if (total == 0) return -1f
        val correct = prefs.getInt("correct_$key", 0)
        return (correct.toFloat() / total.toFloat()) * 100f
    }

    fun recordUnitResult(unitName: String, isCorrect: Boolean) {
        val key = unitName.replace(Regex("[^a-zA-Z0-9_]"), "_")
        val total = prefs.getInt("total_$key", 0) + 1
        val correct = prefs.getInt("correct_$key", 0) + if (isCorrect) 1 else 0
        prefs.edit()
            .putInt("total_$key", total)
            .putInt("correct_$key", correct)
            .apply()
    }

    val filteredPool = remember(mcqs, selectedProg, selectedSem, selectedModule, selectedUnit) {
        mcqs.filter { q ->
            (selectedProg == "All" || q.programme == selectedProg || q.programme.isBlank()) &&
                (selectedSem == "All" || q.semester == selectedSem || q.semester.isBlank()) &&
                (selectedModule == "All" || q.module == selectedModule || q.module.isBlank()) &&
                (selectedUnit == "All" || q.chapterTitle == selectedUnit)
        }
    }


    fun startQuiz(weakOnly: Boolean = focusWeakTopics) {
        val pool = if (weakOnly) {
            val weak = filteredPool.filter { q ->
                val acc = getUnitAccuracy(q.chapterTitle)
                acc < 0f || acc < 70f
            }
            if (weak.isNotEmpty()) weak else filteredPool
        } else {
            filteredPool
        }
        val chosen = pool.shuffled().take(questionCount.coerceAtMost(pool.size.coerceAtLeast(1)))
        if (chosen.isNotEmpty()) {
            activeQuestions = chosen
            currentIndex = 0
            answersByIndex.clear()
            flaggedIndices.clear()
            visitedIndices.clear()
            visitedIndices.add(0)
            showHint = false
            showSummary = false
            examSecondsLeft = chosen.size * 60
            showQuizModal = true
        }
    }

    LaunchedEffect(showQuizModal, currentIndex) {
        if (showQuizModal && !visitedIndices.contains(currentIndex)) {
            visitedIndices.add(currentIndex)
        }
    }


    // Exam countdown timer
    LaunchedEffect(showQuizModal, isExamMode, showSummary) {
        if (showQuizModal && isExamMode && !showSummary) {
            while (examSecondsLeft > 0) {
                delay(1000L)
                examSecondsLeft--
            }
            if (examSecondsLeft == 0) {
                showSummary = true
            }
        }
    }


    // Step 1: Setup Card UI
    val layoutDirection = LocalLayoutDirection.current
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(
                start = contentPadding.calculateStartPadding(layoutDirection) + 16.dp,
                top = contentPadding.calculateTopPadding() + 16.dp,
                end = contentPadding.calculateEndPadding(layoutDirection) + 16.dp,
                bottom = contentPadding.calculateBottomPadding() + 16.dp
            ),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Text(
            text = "Practice & Smart Tutor",
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold
        )
        Text(
            text = "Configure your session below. Offline Smart Tutor tracks your per-unit accuracy locally.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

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
                Text(
                    text = "1. Topic Selection",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )

                PracticeDropdown(
                    label = "Programme",
                    selected = selectedProg,
                    options = programmes,
                    onSelect = {
                        selectedProg = it
                        selectedSem = "All"
                        selectedModule = "All"
                        selectedUnit = "All"
                    }
                )
                PracticeDropdown(
                    label = "Semester",
                    selected = selectedSem,
                    options = semesters,
                    onSelect = {
                        selectedSem = it
                        selectedModule = "All"
                        selectedUnit = "All"
                    }
                )
                PracticeDropdown(
                    label = "Module",
                    selected = selectedModule,
                    options = modules,
                    onSelect = {
                        selectedModule = it
                        selectedUnit = "All"
                    }
                )
                PracticeDropdown(
                    label = "Unit",
                    selected = selectedUnit,
                    options = units,
                    onSelect = { selectedUnit = it }
                )

                HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))

                Text(
                    text = "2. Question Count",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    listOf(5, 10, 15, 20).forEach { count ->
                        FilterChip(
                            selected = questionCount == count,
                            onClick = { questionCount = count },
                            label = { Text("$count Qs") },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }

                HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))

                Text(
                    text = "3. Mode",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FilterChip(
                        selected = !isExamMode,
                        onClick = { isExamMode = false },
                        label = { Text("Practice (Instant Feedback)") },
                        modifier = Modifier.weight(1f)
                    )
                    FilterChip(
                        selected = isExamMode,
                        onClick = { isExamMode = true },
                        label = { Text("Exam (Timed)") },
                        modifier = Modifier.weight(1f)
                    )
                }

                AnimatedVisibility(visible = isExamMode) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                            Text(
                                text = "-0.25 Negative Marking",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = "Deduct 0.25 marks for each incorrect answer",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = negativeMarking,
                            onCheckedChange = { negativeMarking = it }
                        )
                    }
                }

                HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                        Text(
                            text = "Offline Smart Tutor: Focus Weak Topics",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = "Prioritizes units with <70% accuracy or unattempted topics",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = focusWeakTopics,
                        onCheckedChange = { focusWeakTopics = it }
                    )
                }
            }
        }

        Button(
            onClick = { startQuiz(focusWeakTopics) },
            enabled = filteredPool.isNotEmpty(),
            modifier = Modifier
                .fillMaxWidth()
                .height(52.dp),
            shape = RoundedCornerShape(14.dp)
        ) {
            Icon(Icons.Default.PlayArrow, contentDescription = null)
            Spacer(Modifier.width(8.dp))
            Text(
                text = if (filteredPool.isEmpty()) "No Questions Available"
                else if (isExamMode) "Start Exam (${questionCount.coerceAtMost(filteredPool.size)} Qs)"
                else "Start Practice (${questionCount.coerceAtMost(filteredPool.size)} Qs)",
                fontWeight = FontWeight.Bold
            )
        }

        OutlinedButton(
            onClick = { showFlashcards = true },
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp),
            shape = RoundedCornerShape(14.dp)
        ) {
            Icon(Icons.Default.Style, contentDescription = null)
            Spacer(Modifier.width(8.dp))
            Text(
                text = "Flashcards",
                fontWeight = FontWeight.SemiBold
            )
        }
    }


    // Step 2: Full-Screen Distraction-Free Quiz Modal
    if (showQuizModal && activeQuestions.isNotEmpty()) {
        Dialog(
            onDismissRequest = { showQuizModal = false },
            properties = DialogProperties(usePlatformDefaultWidth = false)
        ) {
            Surface(
                modifier = Modifier.fillMaxSize(),
                color = MaterialTheme.colorScheme.background
            ) {
                if (showSummary) {
                    // Post-Quiz Smart Tutor Summary
                    val correctCount = activeQuestions.indices.count { idx ->
                        answersByIndex[idx] == activeQuestions[idx].correctIndex
                    }
                    val wrongCount = activeQuestions.indices.count { idx ->
                        val ans = answersByIndex[idx]
                        ans != null && ans != activeQuestions[idx].correctIndex
                    }
                    val totalCount = activeQuestions.size
                    val netScore = if (isExamMode && negativeMarking) {
                        (correctCount - wrongCount * 0.25).coerceAtLeast(0.0)
                    } else {
                        correctCount.toDouble()
                    }
                    val pct = if (totalCount > 0) ((netScore * 100.0) / totalCount).toInt().coerceIn(0, 100) else 0

                    // Record per-unit accuracy & notify parent mastery
                    LaunchedEffect(showSummary) {
                        val byUnit = activeQuestions.indices.groupBy { activeQuestions[it].chapterTitle }
                        byUnit.forEach { (unitName, indices) ->
                            var unitCorrect = 0
                            indices.forEach { idx ->
                                val isRight = answersByIndex[idx] == activeQuestions[idx].correctIndex
                                if (isRight) unitCorrect++
                                recordUnitResult(unitName, isRight)
                            }
                            val unitPct = (unitCorrect * 100) / indices.size.coerceAtLeast(1)
                            val unitId = activeQuestions[indices.first()].unitId
                            if (unitId.isNotBlank()) {
                                onChapterMasteryUpdate(unitId, unitPct)
                            }
                        }
                    }

                    val weakUnits = activeQuestions.indices
                        .groupBy { activeQuestions[it].chapterTitle }
                        .filter { (_, indices) ->
                            val c = indices.count { answersByIndex[it] == activeQuestions[it].correctIndex }
                            (c * 100) / indices.size.coerceAtLeast(1) < 70
                        }
                        .keys
                        .toList()

                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState())
                            .padding(20.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Smart Tutor Summary",
                                style = MaterialTheme.typography.headlineSmall,
                                fontWeight = FontWeight.Bold
                            )
                            IconButton(onClick = { showQuizModal = false }) {
                                Icon(Icons.Default.Close, contentDescription = "Close")
                            }
                        }

                        ElevatedCard(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(16.dp)
                        ) {
                            Column(
                                modifier = Modifier.padding(20.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    text = "$pct%",
                                    style = MaterialTheme.typography.displayMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = if (pct >= 70) Color(0xFF2E7D32) else MaterialTheme.colorScheme.error
                                )
                                Text(
                                    text = "$correctCount of $totalCount Correct",
                                    style = MaterialTheme.typography.titleMedium
                                )
                                if (isExamMode && negativeMarking) {
                                    Text(
                                        text = "Net Score: ${"%.2f".format(netScore)} / $totalCount (-0.25 for $wrongCount wrong)",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                LinearProgressIndicator(
                                    progress = { pct / 100f },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(8.dp)
                                        .clip(RoundedCornerShape(4.dp))
                                )
                            }
                        }

                        Text(
                            text = "Per-Unit Breakdown",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold
                        )

                        val unitGroups = activeQuestions.indices.groupBy { activeQuestions[it].chapterTitle }
                        unitGroups.forEach { (unitName, indices) ->
                            val uCorrect = indices.count { answersByIndex[it] == activeQuestions[it].correctIndex }
                            val uPct = (uCorrect * 100) / indices.size.coerceAtLeast(1)
                            val isWeak = uPct < 70
                            OutlinedCard(
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(12.dp)
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(14.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = unitName,
                                            style = MaterialTheme.typography.bodyLarge,
                                            fontWeight = FontWeight.Medium,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = "$uCorrect / ${indices.size} correct",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    AssistChip(
                                        onClick = {},
                                        label = {
                                            Text(
                                                text = if (isWeak) "$uPct% (Weak)" else "$uPct%",
                                                color = if (isWeak) MaterialTheme.colorScheme.error else Color(0xFF2E7D32)
                                            )
                                        }
                                    )
                                }
                            }
                        }

                        Spacer(Modifier.height(8.dp))

                        if (weakUnits.isNotEmpty()) {
                            Button(
                                onClick = { startQuiz(weakOnly = true) },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(50.dp),
                                shape = RoundedCornerShape(12.dp)
                            ) {
                                Icon(Icons.Default.Refresh, contentDescription = null)
                                Spacer(Modifier.width(8.dp))
                                Text("Practice Weak Topics", fontWeight = FontWeight.Bold)
                            }
                        }

                        OutlinedButton(
                            onClick = {
                                val scoreLine = if (isExamMode && negativeMarking) {
                                    "Net Score: ${"%.2f".format(netScore)} / $totalCount (-0.25 negative marking)"
                                } else {
                                    "Score: $correctCount / $totalCount ($pct%)"
                                }
                                val shareText = "I completed an Economics ${if (isExamMode) "Mock Exam" else "Practice"} session on EconArchive!\n$scoreLine"
                                val sendIntent = Intent(Intent.ACTION_SEND).apply {
                                    type = "text/plain"
                                    putExtra(Intent.EXTRA_TEXT, shareText)
                                }
                                runCatching {
                                    context.startActivity(Intent.createChooser(sendIntent, "Share Score"))
                                }
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Icon(Icons.Default.Share, contentDescription = null)
                            Spacer(Modifier.width(8.dp))
                            Text("Share Score")
                        }

                        OutlinedButton(
                            onClick = { showQuizModal = false },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Text("Back to Setup")
                        }
                    }
                } else {
                    // Active Quiz View
                    val q = activeQuestions[currentIndex]
                    val selectedOption = answersByIndex[currentIndex]
                    val showFeedback = !isExamMode && selectedOption != null

                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(16.dp)
                    ) {
                        // Top Bar
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            IconButton(onClick = { showQuizModal = false }) {
                                Icon(Icons.Default.Close, contentDescription = "Exit Quiz")
                            }
                            Text(
                                text = "Question ${currentIndex + 1} / ${activeQuestions.size}",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold
                            )
                            if (isExamMode) {
                                val mins = examSecondsLeft / 60
                                val secs = examSecondsLeft % 60
                                val isFlagged = flaggedIndices.contains(currentIndex)
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    IconButton(
                                        onClick = {
                                            if (isFlagged) flaggedIndices.remove(currentIndex)
                                            else flaggedIndices.add(currentIndex)
                                        }
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.Flag,
                                            contentDescription = if (isFlagged) "Unflag question" else "Flag question",
                                            tint = if (isFlagged) Color(0xFFEA580C) else MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    Text(
                                        text = "%02d:%02d".format(mins, secs),
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = if (examSecondsLeft < 60) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
                                    )
                                }
                            } else {
                                TextButton(
                                    onClick = { showHint = !showHint },
                                    enabled = q.formulaHint.isNotBlank()
                                ) {
                                    Icon(Icons.Default.Lightbulb, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Hint")
                                }
                            }
                        }

                        LinearProgressIndicator(
                            progress = { (currentIndex + 1f) / activeQuestions.size.toFloat() },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(6.dp)
                                .clip(RoundedCornerShape(3.dp))
                        )

                        if (isExamMode) {
                            Spacer(Modifier.height(8.dp))
                            LazyRow(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                items(activeQuestions.size) { idx ->
                                    val isCurrent = idx == currentIndex
                                    val isAnswered = answersByIndex.containsKey(idx)
                                    val isFlagged = flaggedIndices.contains(idx)
                                    val isVisited = visitedIndices.contains(idx)
                                    val chipBg = when {
                                        isFlagged -> Color(0xFFEA580C).copy(alpha = 0.2f)
                                        isAnswered -> Color(0xFF2E7D32).copy(alpha = 0.2f)
                                        isVisited -> MaterialTheme.colorScheme.surfaceVariant
                                        else -> MaterialTheme.colorScheme.surface
                                    }
                                    val chipBorder = when {
                                        isCurrent -> MaterialTheme.colorScheme.primary
                                        isFlagged -> Color(0xFFEA580C)
                                        isAnswered -> Color(0xFF2E7D32)
                                        else -> MaterialTheme.colorScheme.outlineVariant
                                    }
                                    Surface(
                                        modifier = Modifier
                                            .size(34.dp)
                                            .clip(RoundedCornerShape(8.dp))
                                            .border(
                                                width = if (isCurrent) 2.dp else 1.dp,
                                                color = chipBorder,
                                                shape = RoundedCornerShape(8.dp)
                                            )
                                            .clickable {
                                                currentIndex = idx
                                                showHint = false
                                            },
                                        color = chipBg,
                                        shape = RoundedCornerShape(8.dp)
                                    ) {
                                        Box(contentAlignment = Alignment.Center) {
                                            Text(
                                                text = "${idx + 1}",
                                                style = MaterialTheme.typography.labelMedium,
                                                fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Medium,
                                                color = MaterialTheme.colorScheme.onSurface
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        Spacer(Modifier.height(12.dp))

                        // Scrollable Question & Options
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .verticalScroll(rememberScrollState()),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Text(
                                text = q.chapterTitle,
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary
                            )

                            KaTeXText(
                                text = q.question,
                                color = MaterialTheme.colorScheme.onSurface,
                                fontSizeSp = 20f,
                                modifier = Modifier.fillMaxWidth()
                            )

                            AnimatedVisibility(visible = showHint && q.formulaHint.isNotBlank()) {
                                Surface(
                                    color = MaterialTheme.colorScheme.secondaryContainer,
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Row(
                                        modifier = Modifier.padding(12.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Icon(
                                            Icons.Default.Lightbulb,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.onSecondaryContainer
                                        )
                                        Spacer(Modifier.width(8.dp))
                                        KaTeXText(
                                            text = q.formulaHint,
                                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                                            fontSizeSp = 14f,
                                            modifier = Modifier.weight(1f)
                                        )
                                    }
                                }
                            }

                            q.options.forEachIndexed { idx, opt ->
                                val isSelected = selectedOption == idx
                                val isCorrect = idx == q.correctIndex
                                val borderColor = when {
                                    showFeedback && isCorrect -> Color(0xFF2E7D32)
                                    showFeedback && isSelected && !isCorrect -> MaterialTheme.colorScheme.error
                                    isSelected -> MaterialTheme.colorScheme.primary
                                    else -> MaterialTheme.colorScheme.outlineVariant
                                }
                                val bgColor = when {
                                    showFeedback && isCorrect -> Color(0xFF2E7D32).copy(alpha = 0.1f)
                                    showFeedback && isSelected && !isCorrect -> MaterialTheme.colorScheme.error.copy(alpha = 0.1f)
                                    isSelected -> MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.4f)
                                    else -> MaterialTheme.colorScheme.surface
                                }

                                Surface(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(12.dp))
                                        .border(1.5.dp, borderColor, RoundedCornerShape(12.dp))
                                        .clickable(enabled = !showFeedback) {
                                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            answersByIndex[currentIndex] = idx
                                        },
                                    color = bgColor
                                ) {
                                    Row(
                                        modifier = Modifier.padding(14.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = "${'A' + idx}.",
                                            style = MaterialTheme.typography.titleMedium,
                                            fontWeight = FontWeight.Bold,
                                            color = borderColor
                                        )
                                        Spacer(Modifier.width(12.dp))
                                        KaTeXText(
                                            text = opt,
                                            color = MaterialTheme.colorScheme.onSurface,
                                            fontSizeSp = 16f,
                                            modifier = Modifier.weight(1f)
                                        )
                                    }
                                }
                            }

                            // Instant Feedback Card
                            AnimatedVisibility(visible = showFeedback) {
                                val isUserRight = selectedOption == q.correctIndex
                                val wrongExp = if (!isUserRight && selectedOption != null) {
                                    q.wrongExplanations.getOrNull(selectedOption).orEmpty()
                                } else ""
                                val rightExp = q.explanation.ifBlank {
                                    "Correct option: ${'A' + q.correctIndex}. ${formatMathUnicode(q.options.getOrElse(q.correctIndex) { "" })}"
                                }

                                ElevatedCard(
                                    modifier = Modifier.fillMaxWidth(),
                                    shape = RoundedCornerShape(12.dp)
                                ) {
                                    Column(
                                        modifier = Modifier.padding(14.dp),
                                        verticalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        if (!isUserRight) {
                                            Text(
                                                text = "Why Your Choice Is Wrong",
                                                style = MaterialTheme.typography.labelLarge,
                                                fontWeight = FontWeight.Bold,
                                                color = MaterialTheme.colorScheme.error
                                            )
                                            KaTeXText(
                                                text = wrongExp.ifBlank {
                                                    "That option does not match the economic relationship tested here."
                                                },
                                                color = MaterialTheme.colorScheme.onSurface,
                                                fontSizeSp = 14f,
                                                modifier = Modifier.fillMaxWidth()
                                            )
                                            HorizontalDivider()
                                        }
                                        Text(
                                            text = "Why This Is Right",
                                            style = MaterialTheme.typography.labelLarge,
                                            fontWeight = FontWeight.Bold,
                                            color = Color(0xFF2E7D32)
                                        )
                                        KaTeXText(
                                            text = rightExp,
                                            color = MaterialTheme.colorScheme.onSurface,
                                            fontSizeSp = 14f,
                                            modifier = Modifier.fillMaxWidth()
                                        )
                                    }
                                }
                            }
                        }

                        Spacer(Modifier.height(12.dp))

                        // Bottom Navigation
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            OutlinedButton(
                                onClick = {
                                    if (currentIndex > 0) {
                                        currentIndex--
                                        showHint = false
                                    }
                                },
                                enabled = currentIndex > 0,
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(Icons.Default.ArrowBack, contentDescription = null)
                                Spacer(Modifier.width(6.dp))
                                Text("Previous")
                            }

                            Button(
                                onClick = {
                                    if (currentIndex < activeQuestions.lastIndex) {
                                        currentIndex++
                                        showHint = false
                                    } else {
                                        showSummary = true
                                    }
                                },
                                modifier = Modifier.weight(1f)
                            ) {
                                Text(if (currentIndex < activeQuestions.lastIndex) "Next" else "Finish")
                                Spacer(Modifier.width(6.dp))
                                Icon(Icons.Default.ArrowForward, contentDescription = null)
                            }
                        }
                    }
                }
            }
        }
    }

    if (showFlashcards) {
        FlashcardsDialog(
            data = flashcardData,
            isLoading = flashcardLoading,
            prefs = econPrefs,
            onDismiss = { showFlashcards = false }
        )
    }

}

private data class FlashcardItem(
    val id: String,
    val type: String,
    val front: String,
    val back: String,
    val subtitle: String
)

@Composable
private fun FlashcardsDialog(
    data: StudyAidsData?,
    isLoading: Boolean,
    prefs: android.content.SharedPreferences,
    onDismiss: () -> Unit
) {
    val cards = remember(data) {
        if (data == null) emptyList()
        else {
            val g = data.glossary.mapIndexed { idx, item ->
                FlashcardItem(
                    id = "g_${item.id.ifBlank { idx.toString() }}",
                    type = "Glossary",
                    front = item.term,
                    back = buildString {
                        append(item.definition)
                        if (item.example.isNotBlank()) {
                            append("\n\nExample: ")
                            append(item.example)
                        }
                    },
                    subtitle = item.topic
                )
            }
            val f = data.formulas.mapIndexed { idx, item ->
                FlashcardItem(
                    id = "f_${item.id.ifBlank { idx.toString() }}",
                    type = "Formula",
                    front = item.name,
                    back = buildString {
                        append(item.expression)
                        if (item.explanation.isNotBlank()) {
                            append("\n\n")
                            append(item.explanation)
                        }
                    },
                    subtitle = item.topic
                )
            }
            g + f
        }
    }

    val progressObj = remember {
        runCatching {
            JSONObject(prefs.getString("econ_flashcards_v1", "{}") ?: "{}")
        }.getOrElse { JSONObject() }
    }

    var currentIndex by remember { mutableIntStateOf(0) }
    var isFlipped by remember { mutableStateOf(false) }

    fun saveCardReview(cardId: String, gotIt: Boolean) {
        val prev = progressObj.optJSONObject(cardId) ?: JSONObject()
        val prevInterval = prev.optInt("interval", 1)
        val prevReps = prev.optInt("reps", 0)
        val nextInterval = if (gotIt) {
            if (prevReps == 0) 1 else (prevInterval * 2).coerceAtMost(30)
        } else {
            1
        }
        val nextReps = if (gotIt) prevReps + 1 else 0
        val dueAt = System.currentTimeMillis() + nextInterval * 86_400_000L
        val updated = JSONObject()
            .put("interval", nextInterval)
            .put("reps", nextReps)
            .put("dueAt", dueAt)
        progressObj.put(cardId, updated)
        prefs.edit().putString("econ_flashcards_v1", progressObj.toString()).apply()
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth(0.94f)
                .fillMaxHeight(0.75f),
            shape = RoundedCornerShape(20.dp),
            color = MaterialTheme.colorScheme.surface
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Flashcards",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold
                    )
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Default.Close, contentDescription = "Close")
                    }
                }

                when {
                    isLoading -> {
                        Box(
                            modifier = Modifier.weight(1f).fillMaxWidth(),
                            contentAlignment = Alignment.Center
                        ) {
                            CircularProgressIndicator()
                        }
                    }
                    cards.isEmpty() -> {
                        Box(
                            modifier = Modifier.weight(1f).fillMaxWidth(),
                            contentAlignment = Alignment.Center
                        ) {
                            Text("No flashcards available yet.")
                        }
                    }
                    else -> {
                        val card = cards[currentIndex % cards.size]
                        Text(
                            text = "${currentIndex + 1} / ${cards.size} • ${card.type}${if (card.subtitle.isNotBlank()) " • ${card.subtitle}" else ""}",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary
                        )

                        ElevatedCard(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxWidth()
                                .clickable { isFlipped = !isFlipped },
                            shape = RoundedCornerShape(16.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(20.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Column(
                                    modifier = Modifier.verticalScroll(rememberScrollState()),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    Text(
                                        text = if (isFlipped) "BACK" else "FRONT",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    KaTeXText(
                                        text = if (isFlipped) card.back else card.front,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        fontSizeSp = if (isFlipped) 16f else 22f,
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                    if (!isFlipped) {
                                        Text(
                                            text = "Tap card to flip",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            OutlinedButton(
                                onClick = {
                                    saveCardReview(card.id, gotIt = false)
                                    isFlipped = false
                                    currentIndex = (currentIndex + 1) % cards.size
                                },
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(12.dp)
                            ) {
                                Text("Review Again")
                            }
                            Button(
                                onClick = {
                                    saveCardReview(card.id, gotIt = true)
                                    isFlipped = false
                                    currentIndex = (currentIndex + 1) % cards.size
                                },
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(12.dp)
                            ) {
                                Text("Got It")
                            }
                        }
                    }
                }
            }
        }
    }
}

@JvmName("PracticeDropdownString")
@Composable
private fun PracticeDropdown(
    label: String,
    selected: String,
    options: List<String>,
    onSelect: (String) -> Unit
) {
    var expanded by remember { mutableStateOf(false) }
    Box(modifier = Modifier.fillMaxWidth()) {
        OutlinedCard(
            modifier = Modifier
                .fillMaxWidth()
                .clickable { expanded = true },
            shape = RoundedCornerShape(10.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = selected,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Icon(Icons.Default.ArrowDropDown, contentDescription = null)
            }
        }
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false }
        ) {
            options.forEach { option ->
                DropdownMenuItem(
                    text = { Text(option) },
                    onClick = {
                        onSelect(option)
                        expanded = false
                    }
                )
            }
        }
    }


}

@Composable
fun DiagramsScreen(
    diagrams: List<DiagramItem>,
    contentPadding: PaddingValues = PaddingValues(0.dp),
    liquidGlass: Boolean = true,
    hazeState: HazeState = remember { HazeState() }
) {
    var zoomedDiagram by remember { mutableStateOf<DiagramItem?>(null) }
    var searchQuery by remember { mutableStateOf("") }

    val filteredDiagrams = remember(diagrams, searchQuery) {
        val q = searchQuery.trim()
        if (q.isEmpty()) diagrams
        else diagrams.mapNotNull { d ->
            val score = fuzzyScore(q, d.title) * 3 +
                fuzzyScore(q, d.category) * 2 +
                fuzzyScore(q, d.explanation)
            if (score > 0) d to score else null
        }.sortedByDescending { it.second }.map { it.first }
    }

    if (diagrams.isEmpty()) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(contentPadding),
            contentAlignment = Alignment.Center
        ) {
            Text("No diagrams loaded yet.")
        }
        return
    }

    val layoutDirection = LocalLayoutDirection.current
    Column(modifier = Modifier.fillMaxSize()) {
        OutlinedTextField(
            value = searchQuery,
            onValueChange = { searchQuery = it },
            placeholder = { Text("Search diagrams...") },
            leadingIcon = { Icon(Icons.Default.Search, contentDescription = "Search diagrams") },
            trailingIcon = {
                if (searchQuery.isNotEmpty()) {
                    IconButton(onClick = { searchQuery = "" }) {
                        Icon(Icons.Default.Close, contentDescription = "Clear")
                    }
                }
            },
            singleLine = true,
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier
                .fillMaxWidth()
                .padding(
                    start = contentPadding.calculateStartPadding(layoutDirection) + 16.dp,
                    top = contentPadding.calculateTopPadding() + 12.dp,
                    end = contentPadding.calculateEndPadding(layoutDirection) + 16.dp,
                    bottom = 4.dp
                )
        )
        LazyVerticalGrid(
            columns = GridCells.Adaptive(minSize = 160.dp),
            modifier = Modifier.weight(1f).fillMaxWidth(),
            contentPadding = PaddingValues(
                start = contentPadding.calculateStartPadding(layoutDirection) + 16.dp,
                top = 8.dp,
                end = contentPadding.calculateEndPadding(layoutDirection) + 16.dp,
                bottom = contentPadding.calculateBottomPadding() + 16.dp
            ),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            items(filteredDiagrams, key = { it.id }) { item ->
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .then(glassCardModifier(liquidGlass, hazeState, RoundedCornerShape(16.dp)))
                    .clickable { zoomedDiagram = item },
                shape = RoundedCornerShape(16.dp),
                color = Color.Transparent
            ) {
                Column {
                    // Solid-white matted card for economic diagrams
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(140.dp)
                            .background(Color.White)
                            .padding(8.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        AsyncImage(
                            model = item.imageUrl,
                            contentDescription = item.title,
                            contentScale = ContentScale.Fit,
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                    Column(modifier = Modifier.padding(10.dp)) {
                        Text(
                            text = item.title,
                            style = MaterialTheme.typography.labelLarge,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = item.category,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            }
        }
    }

    }

    zoomedDiagram?.let { diagram ->
        val currentIndex = filteredDiagrams.indexOfFirst { it.id == diagram.id }
        val hasPrev = currentIndex > 0
        val hasNext = currentIndex in 0 until filteredDiagrams.lastIndex

        Dialog(
            onDismissRequest = { zoomedDiagram = null },
            properties = DialogProperties(usePlatformDefaultWidth = false)
        ) {
            var scale by remember(diagram.id) { mutableFloatStateOf(1f) }
            var offset by remember(diagram.id) { mutableStateOf(Offset.Zero) }

            Surface(
                modifier = Modifier.fillMaxSize(),
                color = Color.Black.copy(alpha = 0.92f)
            ) {
                Box(modifier = Modifier.fillMaxSize()) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(16.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .background(Color.White)
                            .pointerInput(diagram.id) {
                                detectTransformGestures { _, pan, zoom, _ ->
                                    scale = (scale * zoom).coerceIn(1f, 5f)
                                    offset = if (scale > 1f) offset + pan else Offset.Zero
                                }
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        AsyncImage(
                            model = diagram.imageUrl,
                            contentDescription = diagram.title,
                            contentScale = ContentScale.Fit,
                            modifier = Modifier
                                .fillMaxSize()
                                .graphicsLayer(
                                    scaleX = scale,
                                    scaleY = scale,
                                    translationX = offset.x,
                                    translationY = offset.y
                                )
                        )
                    }

                    IconButton(
                        onClick = { zoomedDiagram = null },
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(16.dp)
                    ) {
                        Icon(Icons.Default.Close, contentDescription = "Close", tint = Color.White)
                    }

                    Surface(
                        color = Color.Black.copy(alpha = 0.72f),
                        shape = RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp),
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = diagram.title,
                                color = Color.White,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold
                            )
                            if (diagram.explanation.isNotBlank()) {
                                Text(
                                    text = diagram.explanation,
                                    color = Color.White.copy(alpha = 0.85f),
                                    style = MaterialTheme.typography.bodySmall
                                )
                            }
                            if (filteredDiagrams.size > 1 && currentIndex >= 0) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    TextButton(
                                        onClick = { if (hasPrev) zoomedDiagram = filteredDiagrams[currentIndex - 1] },
                                        enabled = hasPrev,
                                        colors = ButtonDefaults.textButtonColors(
                                            contentColor = Color.White,
                                            disabledContentColor = Color.White.copy(alpha = 0.38f)
                                        )
                                    ) {
                                        Icon(Icons.Default.ChevronLeft, contentDescription = "Previous")
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text("Prev")
                                    }
                                    Text(
                                        text = "${currentIndex + 1} / ${filteredDiagrams.size}",
                                        color = Color.White.copy(alpha = 0.8f),
                                        style = MaterialTheme.typography.labelMedium
                                    )
                                    TextButton(
                                        onClick = { if (hasNext) zoomedDiagram = filteredDiagrams[currentIndex + 1] },
                                        enabled = hasNext,
                                        colors = ButtonDefaults.textButtonColors(
                                            contentColor = Color.White,
                                            disabledContentColor = Color.White.copy(alpha = 0.38f)
                                        )
                                    ) {
                                        Text("Next")
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Icon(Icons.Default.ChevronRight, contentDescription = "Next")
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }


}

@Composable
fun OfflineScreen(
    chapters: List<CatalogChapter>,
    offlineIds: Set<String>,
    onOpenChapter: (CatalogChapter) -> Unit,
    onRemoveOffline: (CatalogChapter) -> Unit,
    contentPadding: PaddingValues = PaddingValues(0.dp),
    liquidGlass: Boolean = true,
    hazeState: HazeState = remember { HazeState() }
) {
    val savedChapters = remember(chapters, offlineIds) {
        chapters.filter { offlineIds.contains(it.id) }
    }

    if (savedChapters.isEmpty()) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(contentPadding)
                .padding(24.dp),
            contentAlignment = Alignment.Center
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(
                    Icons.Default.CloudDone,
                    contentDescription = null,
                    modifier = Modifier.size(48.dp),
                    tint = MaterialTheme.colorScheme.primary
                )
                Text("No offline chapters saved yet.", style = MaterialTheme.typography.titleMedium)
                Text(
                    "Tap the download icon on any chapter in Learn to save it for offline reading.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }


}

data class ReferenceBook(
    val id: String,
    val title: String,
    val author: String,
    val editionYear: String,
    val access: String,
    val programmes: List<String>
)

val REFERENCE_BOOKS: List<ReferenceBook> = listOf(
    ReferenceBook("openstax-econ-3e", "Principles of Economics 3e", "Steven A. Greenlaw, David Shapiro, & Daniel MacDonald (OpenStax)", "3rd ed. · 2022", "Open Access", listOf("FYBCom (Semester II)", "SYBCom (Semester III)", "TYBCom (Semester VI)")),
    ReferenceBook("core-economy-2", "The Economy 2.0 (Microeconomics & Macroeconomics)", "The CORE Team", "2nd ed. · 2023", "Open Access", listOf("FYBCom (Semester II)", "SYBCom (Semester III)", "SYBCom (Semester IV)")),
    ReferenceBook("openstax-macro-3e", "Principles of Macroeconomics 3e", "Steven A. Greenlaw, David Shapiro, & Daniel MacDonald (OpenStax)", "3rd ed. · 2022", "Open Access", listOf("SYBCom (Semester III)", "SYBCom (Semester IV)")),
    ReferenceBook("mit-ocw-trade", "MIT OpenCourseWare: Economics & International Trade", "MIT Department of Economics", "OpenCourseWare · 2024", "Open Access", listOf("MA Business Economics (Semester IV)")),
    ReferenceBook("rbi-handbook", "Annual Report & Handbook of Statistics on the Indian Economy", "Reserve Bank of India", "Official Publication · 2024", "Institutional Source", listOf("MA Business Economics (Semester IV)", "SYBCom (Semester IV)")),
    ReferenceBook("economic-survey", "Economic Survey & Union Budget Documents", "Ministry of Finance, Government of India", "Official Publication · 2024", "Institutional Source", listOf("MA Business Economics (Semester IV)", "SYBCom (Semester III)", "SYBCom (Semester IV)", "TYBCom (Semester VI)")),
    ReferenceBook("mospi-nas", "National Accounts Statistics & EnviStats India", "Ministry of Statistics and Programme Implementation (MoSPI)", "Official Publication · 2024", "Institutional Source", listOf("SYBCom (Semester III)", "SYBCom (Semester IV)")),
    ReferenceBook("wto-report", "World Trade Report & Digital Trade for Development", "World Trade Organization", "Official Publication · 2023", "Institutional Source", listOf("MA Business Economics (Semester IV)", "TYBCom (Semester VI)")),
    ReferenceBook("imf-weo", "World Economic Outlook & Global Financial Stability Report", "International Monetary Fund", "Official Publication · 2024", "Institutional Source", listOf("MA Business Economics (Semester IV)", "TYBCom (Semester VI)")),
    ReferenceBook("wb-wdr-2020", "World Development Report 2020: Trading for Development in the Age of Global Value Chains", "World Bank", "Official Publication · 2020", "Institutional Source", listOf("MA Business Economics (Semester IV)", "TYBCom (Semester VI)")),
    ReferenceBook("oecd-tp-2022", "OECD Transfer Pricing Guidelines & BEPS Framework", "OECD", "2022 ed. · 2022", "Institutional Source", listOf("MA Business Economics (Semester IV)")),
    ReferenceBook("ahuja-be-2019", "Business Economics", "H. L. Ahuja", "13th ed. · 2019", "Textbook Reference", listOf("FYBCom (Semester II)", "SYBCom (Semester III)")),
    ReferenceBook("mankiw-micro-2018", "Principles of Microeconomics", "N. Gregory Mankiw", "8th ed. · 2018", "Textbook Reference", listOf("FYBCom (Semester II)", "SYBCom (Semester III)")),
    ReferenceBook("thomas-maurice-2020", "Managerial Economics: Foundations of Business Analysis and Strategy", "Christopher R. Thomas & S. Charles Maurice", "13th ed. · 2020", "Textbook Reference", listOf("FYBCom (Semester II)", "SYBCom (Semester III)")),
    ReferenceBook("koutsoyiannis-1979", "Modern Microeconomics", "A. Koutsoyiannis", "2nd ed. · 1979", "Textbook Reference", listOf("SYBCom (Semester III)")),
    ReferenceBook("ahuja-macro-2020", "Macroeconomics: Theory and Policy", "H. L. Ahuja", "20th ed. · 2020", "Textbook Reference", listOf("SYBCom (Semester III)", "SYBCom (Semester IV)")),
    ReferenceBook("mankiw-macro-2025", "Macroeconomics", "N. Gregory Mankiw", "12th ed. · 2025", "Textbook Reference", listOf("SYBCom (Semester III)", "SYBCom (Semester IV)")),
    ReferenceBook("stiglitz-2015", "Economics of the Public Sector", "Joseph E. Stiglitz & Jay K. Rosengard", "4th ed. · 2015", "Textbook Reference", listOf("SYBCom (Semester IV)")),
    ReferenceBook("krugman-2023", "International Economics: Theory and Policy", "Paul R. Krugman, Maurice Obstfeld, & Marc J. Melitz", "12th Global ed. · 2023", "Textbook Reference", listOf("MA Business Economics (Semester IV)", "TYBCom (Semester VI)")),
    ReferenceBook("salvatore-2013", "International Economics", "Dominick Salvatore", "11th ed. · 2013", "Textbook Reference", listOf("MA Business Economics (Semester IV)", "TYBCom (Semester VI)")),
    ReferenceBook("carbaugh-2019", "International Economics", "Robert J. Carbaugh", "17th ed. · 2019", "Textbook Reference", listOf("MA Business Economics (Semester IV)"))
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReferenceLibrarySheet(
    selectedProgramme: String,
    onSelectProgramme: (String) -> Unit,
    onDismiss: () -> Unit
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        modifier = Modifier.fillMaxHeight(0.88f)
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Reference Library",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "21 syllabus-mapped textbooks & institutional sources — tap to filter",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Default.Close, contentDescription = "Close Library")
                }
            }
            HorizontalDivider()
            LazyColumn(
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(REFERENCE_BOOKS, key = { it.id }) { book ->
                    ElevatedCard(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                val target = book.programmes.firstOrNull() ?: "All"
                                onSelectProgramme(target)
                                onDismiss()
                            },
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                AssistChip(
                                    onClick = {},
                                    label = { Text(book.access, style = MaterialTheme.typography.labelSmall) }
                                )
                                Text(
                                    text = book.editionYear,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Text(
                                text = book.title,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = book.author,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                items(book.programmes) { prog ->
                                    FilterChip(
                                        selected = selectedProgramme == prog,
                                        onClick = {
                                            onSelectProgramme(prog)
                                            onDismiss()
                                        },
                                        label = { Text(prog, style = MaterialTheme.typography.labelSmall) }
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }


}

private data class ReferenceLinkItem(
    val title: String,
    val subtitle: String,
    val url: String
)

private data class ReferenceSection(
    val title: String,
    val items: List<ReferenceLinkItem>
)

@Composable
fun ReferencesScreen(
    contentPadding: PaddingValues = PaddingValues(0.dp),
    liquidGlass: Boolean = true,
    hazeState: HazeState = remember { HazeState() }
) {
    val context = LocalContext.current
    val dataRepo = remember { DataRepo(context) }
    val coroutineScope = rememberCoroutineScope()
    val httpClient = remember { OkHttpClient() }
    var searchQuery by remember { mutableStateOf("") }
    var isSearching by remember { mutableStateOf(false) }
    var searchResults by remember { mutableStateOf<List<ReferenceLinkItem>>(emptyList()) }
    var searchError by remember { mutableStateOf<String?>(null) }
    var references by remember { mutableStateOf<List<ReferenceItem>>(emptyList()) }
    var selectedProgramme by remember { mutableStateOf("All") }
    var selectedCategory by remember { mutableStateOf("All") }
    var localFilterQuery by remember { mutableStateOf("") }

    LaunchedEffect(Unit) {
        references = dataRepo.fetchReferences()
    }

    val programmeFilters = remember {
        listOf("All", "FYBCom II", "SYBCom III", "SYBCom IV", "TYBCom VI", "MABE IV")
    }
    val categoryFilters = remember {
        listOf("All", "Books", "Lectures", "Articles", "News")
    }
    val filteredReferences = remember(references, selectedProgramme, selectedCategory, localFilterQuery) {
        val base = references.filter { item ->
            val matchesProgramme = selectedProgramme == "All" ||
                item.programme.equals(selectedProgramme, ignoreCase = true) ||
                item.subject.equals(selectedProgramme, ignoreCase = true)
            val matchesCategory = selectedCategory == "All" ||
                item.category.equals(selectedCategory, ignoreCase = true)
            matchesProgramme && matchesCategory
        }
        val q = localFilterQuery.trim()
        if (q.isEmpty()) base
        else base.mapNotNull { item ->
            val score = fuzzyScore(q, item.title) * 3 +
                fuzzyScore(q, item.subject) * 2 +
                fuzzyScore(q, item.category) +
                fuzzyScore(q, item.source) +
                fuzzyScore(q, item.description) +
                fuzzyScore(q, item.programme)
            if (score > 0) item to score else null
        }.sortedByDescending { it.second }.map { it.first }
    }


    fun performSearch() {
        val trimmed = searchQuery.trim()
        if (trimmed.isEmpty()) {
            searchResults = emptyList()
            searchError = null
            return
        }
        isSearching = true
        searchError = null
        coroutineScope.launch {
            try {
                val results = withContext(Dispatchers.IO) {
                    val encoded = URLEncoder.encode(trimmed, "UTF-8")
                    val items = mutableListOf<ReferenceLinkItem>()

                    runCatching {
                        val req = Request.Builder()
                            .url("https://api.openalex.org/works?search=$encoded&per-page=4")
                            .build()
                        httpClient.newCall(req).execute().use { resp ->
                            if (resp.isSuccessful) {
                                val body = resp.body?.string().orEmpty()
                                val arr = JSONObject(body).optJSONArray("results")
                                if (arr != null) {
                                    for (i in 0 until arr.length()) {
                                        val obj = arr.optJSONObject(i) ?: continue
                                        val title = obj.optString("title").takeIf { it.isNotBlank() } ?: continue
                                        val year = obj.optInt("publication_year", 0)
                                        val url = obj.optString("doi").takeIf { it.isNotBlank() }
                                            ?: obj.optString("id").takeIf { it.isNotBlank() }
                                            ?: continue
                                        val subtitle = if (year > 0) "OpenAlex • $year" else "OpenAlex"
                                        items.add(ReferenceLinkItem(title = title, subtitle = subtitle, url = url))
                                    }
                                }
                            }
                        }
                    }

                    runCatching {
                        val req = Request.Builder()
                            .url("https://openlibrary.org/search.json?q=$encoded&limit=4")
                            .build()
                        httpClient.newCall(req).execute().use { resp ->
                            if (resp.isSuccessful) {
                                val body = resp.body?.string().orEmpty()
                                val arr = JSONObject(body).optJSONArray("docs")
                                if (arr != null) {
                                    for (i in 0 until arr.length()) {
                                        val obj = arr.optJSONObject(i) ?: continue
                                        val title = obj.optString("title").takeIf { it.isNotBlank() } ?: continue
                                        val author = obj.optJSONArray("author_name")?.optString(0).orEmpty()
                                        val year = obj.optInt("first_publish_year", 0)
                                        val key = obj.optString("key").takeIf { it.isNotBlank() } ?: continue
                                        val url = "https://openlibrary.org$key"
                                        val parts = listOfNotNull(
                                            "Open Library",
                                            author.takeIf { it.isNotBlank() },
                                            year.takeIf { it > 0 }?.toString()
                                        )
                                        items.add(ReferenceLinkItem(title = title, subtitle = parts.joinToString(" • "), url = url))
                                    }
                                }
                            }
                        }
                    }

                    items
                }
                searchResults = results
                if (results.isEmpty()) {
                    searchError = "No papers or books found."
                }
            } catch (e: Exception) {
                searchError = e.localizedMessage ?: "Search failed"
            } finally {
                isSearching = false
            }
        }
    }

    val sections = remember {
        listOf(
            ReferenceSection(
                title = "Open-Access Textbooks",
                items = listOf(
                    ReferenceLinkItem(
                        title = "International Macroeconomics",
                        subtitle = "Schmitt-Grohé, Uribe & Woodford",
                        url = "https://www.columbia.edu/~mu2166/UIM/"
                    ),
                    ReferenceLinkItem(
                        title = "CORE Econ: The Economy",
                        subtitle = "Open-access introductory economics",
                        url = "https://www.core-econ.org/"
                    ),
                    ReferenceLinkItem(
                        title = "OpenStax Principles of Economics 3e",
                        subtitle = "Peer-reviewed open textbook",
                        url = "https://openstax.org/details/books/principles-economics-3e"
                    )
                )
            ),
            ReferenceSection(
                title = "Official Policy & Data Portals",
                items = listOf(
                    ReferenceLinkItem(
                        title = "RBI DBIE",
                        subtitle = "Reserve Bank of India Database on Indian Economy",
                        url = "https://dbie.rbi.org.in/"
                    ),
                    ReferenceLinkItem(
                        title = "WTO Trade & Disputes",
                        subtitle = "World Trade Organization",
                        url = "https://www.wto.org/"
                    ),
                    ReferenceLinkItem(
                        title = "IMF Data",
                        subtitle = "International Monetary Fund",
                        url = "https://www.imf.org/en/Data"
                    ),
                    ReferenceLinkItem(
                        title = "World Bank Open Data",
                        subtitle = "Global development indicators",
                        url = "https://data.worldbank.org/"
                    )
                )
            ),
            ReferenceSection(
                title = "College Library",
                items = listOf(
                    ReferenceLinkItem(
                        title = "SIES Library OPAC",
                        subtitle = "Online Public Access Catalogue",
                        url = "https://siesnlibrary.ourlib.in/"
                    )
                )
            )
        )
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = 16.dp,
            end = 16.dp,
            top = contentPadding.calculateTopPadding() + 12.dp,
            bottom = contentPadding.calculateBottomPadding() + 24.dp
        ),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item(key = "search_bar") {
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                modifier = Modifier.fillMaxWidth(),
                placeholder = {
                    Text(
                        text = "Search papers & books (OpenAlex + Open Library)",
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                },
                singleLine = true,
                shape = RoundedCornerShape(16.dp),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { performSearch() }),
                trailingIcon = {
                    IconButton(onClick = { performSearch() }) {
                        Icon(
                            imageVector = Icons.Default.Search,
                            contentDescription = "Search papers and books"
                        )
                    }
                }
            )
        }
        item(key = "local_ref_filter") {
            OutlinedTextField(
                value = localFilterQuery,
                onValueChange = { localFilterQuery = it },
                placeholder = { Text("Filter local references...") },
                leadingIcon = { Icon(Icons.Default.Search, contentDescription = "Filter references") },
                trailingIcon = {
                    if (localFilterQuery.isNotEmpty()) {
                        IconButton(onClick = { localFilterQuery = "" }) {
                            Icon(Icons.Default.Close, contentDescription = "Clear")
                        }
                    }
                },
                singleLine = true,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth()
            )
        }
        item(key = "programme_filters") {
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(programmeFilters, key = { "prog_$it" }) { prog ->
                    FilterChip(
                        selected = selectedProgramme == prog,
                        onClick = { selectedProgramme = prog },
                        label = { Text(prog) }
                    )
                }
            }
        }
        item(key = "category_filters") {
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(categoryFilters, key = { "cat_$it" }) { cat ->
                    FilterChip(
                        selected = selectedCategory == cat,
                        onClick = { selectedCategory = cat },
                        label = { Text(cat) }
                    )
                }
            }
        }
        if (filteredReferences.isNotEmpty()) {
            item(key = "header_curated_references") {
                Text(
                    text = "Course References",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(top = 4.dp)
                )
            }
            items(filteredReferences, key = { "ref_${it.programme}_${it.category}_${it.url}" }) { item ->
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .then(glassCardModifier(liquidGlass, hazeState, RoundedCornerShape(16.dp)))
                        .clickable {
                            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(item.url)))
                        },
                    shape = RoundedCornerShape(16.dp),
                    color = Color.Transparent
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = item.title,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                            val meta = listOfNotNull(
                                item.programme.takeIf { it.isNotBlank() },
                                item.subject.takeIf { it.isNotBlank() },
                                item.source.takeIf { it.isNotBlank() }
                            ).joinToString(" • ")
                            if (meta.isNotBlank()) {
                                Spacer(modifier = Modifier.height(2.dp))
                                Text(
                                    text = meta,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.primary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            if (item.description.isNotBlank()) {
                                Spacer(modifier = Modifier.height(2.dp))
                                Text(
                                    text = item.description,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                        Spacer(modifier = Modifier.width(12.dp))
                        Icon(
                            imageVector = Icons.Default.OpenInNew,
                            contentDescription = "Open ${item.title}",
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            }
        }
        if (isSearching) {
            item(key = "search_loading") {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }
        }
        searchError?.let { err ->
            item(key = "search_error") {
                Text(
                    text = err,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        if (searchResults.isNotEmpty()) {
            item(key = "header_search_results") {
                Text(
                    text = "Search Results",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(top = 4.dp)
                )
            }
            items(searchResults, key = { "search_${it.url}" }) { item ->
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .then(glassCardModifier(liquidGlass, hazeState, RoundedCornerShape(16.dp)))
                        .clickable {
                            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(item.url)))
                        },
                    shape = RoundedCornerShape(16.dp),
                    color = Color.Transparent
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = item.title,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = item.subtitle,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Spacer(modifier = Modifier.width(12.dp))
                        Icon(
                            imageVector = Icons.Default.OpenInNew,
                            contentDescription = "Open ${item.title}",
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            }
        }
        sections.forEach { section ->
            item(key = "header_${section.title}") {
                Text(
                    text = section.title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(top = 4.dp)
                )
            }
            items(section.items, key = { it.url }) { item ->
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .then(glassCardModifier(liquidGlass, hazeState, RoundedCornerShape(16.dp)))
                        .clickable {
                            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(item.url)))
                        },
                    shape = RoundedCornerShape(16.dp),
                    color = Color.Transparent
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = item.title,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = item.subtitle,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Spacer(modifier = Modifier.width(12.dp))
                        Icon(
                            imageVector = Icons.Default.OpenInNew,
                            contentDescription = "Open ${item.title}",
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            }
        }
    }


}

private enum class StudyAidTab(
    val label: String,
    val icon: androidx.compose.ui.graphics.vector.ImageVector
) {
    FORMULAS("Formulas", Icons.Default.Functions),
    GLOSSARY("Glossary", Icons.Default.MenuBook),
    RECAPS("Recaps", Icons.Default.AutoStories),
    QBANK("Q-Bank", Icons.Default.Quiz)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun StudyAidSheet(
    tab: StudyAidTab,
    data: StudyAidsData?,
    isLoading: Boolean,
    liquidGlass: Boolean,
    hazeState: HazeState,
    onDismiss: () -> Unit
) {
    var glossaryQuery by remember(tab) { mutableStateOf("") }
    var expandedQuestionIds by remember(tab) { mutableStateOf(setOf<String>()) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 260.dp, max = 560.dp)
                .padding(horizontal = 16.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = tab.icon,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary
                    )
                    Text(
                        text = tab.label,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                }
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Default.Close, contentDescription = "Close")
                }
            }

            if (isLoading) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 32.dp),
                    contentAlignment = Alignment.Center
                ) {
                    CircularProgressIndicator()
                }
            } else if (data == null) {
                Text(
                    text = "Study aids are currently unavailable. Check your connection and try again.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 24.dp)
                )
            } else {
                when (tab) {
                    StudyAidTab.FORMULAS -> {
                        if (data.formulas.isEmpty()) {
                            Text(
                                text = "No formulas available yet.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        } else {
                            LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                items(data.formulas, key = { it.id }) { item ->
                                    Surface(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .then(glassCardModifier(liquidGlass, hazeState, RoundedCornerShape(14.dp))),
                                        shape = RoundedCornerShape(14.dp),
                                        color = Color.Transparent
                                    ) {
                                        Column(
                                            modifier = Modifier.padding(12.dp),
                                            verticalArrangement = Arrangement.spacedBy(4.dp)
                                        ) {
                                            Text(
                                                text = item.name,
                                                style = MaterialTheme.typography.titleSmall,
                                                fontWeight = FontWeight.SemiBold
                                            )
                                            if (item.topic.isNotBlank() || item.unit.isNotBlank()) {
                                                Text(
                                                    text = listOf(item.topic, item.unit).filter { it.isNotBlank() }.joinToString(" • "),
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.primary
                                                )
                                            }
                                            if (item.expression.isNotBlank()) {
                                                Text(
                                                    text = item.expression,
                                                    style = MaterialTheme.typography.bodyMedium,
                                                    fontWeight = FontWeight.Medium,
                                                    color = MaterialTheme.colorScheme.onSurface
                                                )
                                            }
                                            if (item.explanation.isNotBlank()) {
                                                Text(
                                                    text = item.explanation,
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    StudyAidTab.GLOSSARY -> {
                        OutlinedTextField(
                            value = glossaryQuery,
                            onValueChange = { glossaryQuery = it },
                            placeholder = { Text("Search glossary terms...") },
                            leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                            trailingIcon = {
                                if (glossaryQuery.isNotEmpty()) {
                                    IconButton(onClick = { glossaryQuery = "" }) {
                                        Icon(Icons.Default.Close, contentDescription = "Clear")
                                    }
                                }
                            },
                            singleLine = true,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.fillMaxWidth()
                        )
                        val filteredGlossary = remember(data.glossary, glossaryQuery) {
                            val q = glossaryQuery.trim()
                            if (q.isEmpty()) {
                                data.glossary
                            } else {
                                data.glossary.mapNotNull { g ->
                                    val score = fuzzyScore(q, g.term) * 3 +
                                        fuzzyScore(q, g.topic) * 2 +
                                        fuzzyScore(q, g.definition) +
                                        fuzzyScore(q, g.example)
                                    if (score > 0) g to score else null
                                }.sortedByDescending { it.second }.map { it.first }
                            }
                        }
                        if (filteredGlossary.isEmpty()) {
                            Text(
                                text = "No matching glossary terms.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        } else {
                            LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                items(filteredGlossary, key = { it.id }) { item ->
                                    Surface(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .then(glassCardModifier(liquidGlass, hazeState, RoundedCornerShape(14.dp))),
                                        shape = RoundedCornerShape(14.dp),
                                        color = Color.Transparent
                                    ) {
                                        Column(
                                            modifier = Modifier.padding(12.dp),
                                            verticalArrangement = Arrangement.spacedBy(4.dp)
                                        ) {
                                            Text(
                                                text = item.term,
                                                style = MaterialTheme.typography.titleSmall,
                                                fontWeight = FontWeight.SemiBold
                                            )
                                            if (item.topic.isNotBlank()) {
                                                Text(
                                                    text = item.topic,
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.primary
                                                )
                                            }
                                            if (item.definition.isNotBlank()) {
                                                Text(
                                                    text = item.definition,
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            }
                                            if (item.example.isNotBlank()) {
                                                Text(
                                                    text = "Example: ${item.example}",
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.onSurface
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    StudyAidTab.RECAPS -> {
                        if (data.recaps.isEmpty()) {
                            Text(
                                text = "No recap cards available yet.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        } else {
                            LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                items(data.recaps, key = { it.id }) { item ->
                                    Surface(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .then(glassCardModifier(liquidGlass, hazeState, RoundedCornerShape(14.dp))),
                                        shape = RoundedCornerShape(14.dp),
                                        color = Color.Transparent
                                    ) {
                                        Column(
                                            modifier = Modifier.padding(12.dp),
                                            verticalArrangement = Arrangement.spacedBy(4.dp)
                                        ) {
                                            Text(
                                                text = item.title,
                                                style = MaterialTheme.typography.titleSmall,
                                                fontWeight = FontWeight.SemiBold
                                            )
                                            if (item.topic.isNotBlank()) {
                                                Text(
                                                    text = item.topic,
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.primary
                                                )
                                            }
                                            if (item.summary.isNotBlank()) {
                                                Text(
                                                    text = item.summary,
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            }
                                            item.bullets.forEach { bullet ->
                                                Text(
                                                    text = "• $bullet",
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.onSurface
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    StudyAidTab.QBANK -> {
                        if (data.questionBank.isEmpty()) {
                            Text(
                                text = "No question bank items available yet.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        } else {
                            LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                items(data.questionBank, key = { it.id }) { item ->
                                    val expanded = item.id in expandedQuestionIds
                                    Surface(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .then(glassCardModifier(liquidGlass, hazeState, RoundedCornerShape(14.dp)))
                                            .clickable {
                                                expandedQuestionIds = if (expanded) {
                                                    expandedQuestionIds - item.id
                                                } else {
                                                    expandedQuestionIds + item.id
                                                }
                                            },
                                        shape = RoundedCornerShape(14.dp),
                                        color = Color.Transparent
                                    ) {
                                        Column(
                                            modifier = Modifier.padding(12.dp),
                                            verticalArrangement = Arrangement.spacedBy(4.dp)
                                        ) {
                                            Text(
                                                text = item.question,
                                                style = MaterialTheme.typography.titleSmall,
                                                fontWeight = FontWeight.SemiBold
                                            )
                                            val meta = listOf(item.topic, item.difficulty, item.marks).filter { it.isNotBlank() }
                                            if (meta.isNotEmpty()) {
                                                Text(
                                                    text = meta.joinToString(" • "),
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.primary
                                                )
                                            }
                                            if (item.answer.isNotBlank()) {
                                                Text(
                                                    text = if (expanded) item.answer else "Tap to view answer",
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = if (expanded) {
                                                        MaterialTheme.colorScheme.onSurfaceVariant
                                                    } else {
                                                        MaterialTheme.colorScheme.primary
                                                    }
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
