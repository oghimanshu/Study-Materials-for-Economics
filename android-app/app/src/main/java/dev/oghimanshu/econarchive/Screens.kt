package dev.oghimanshu.econarchive

import android.content.Context
import android.webkit.WebView
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.viewinterop.AndroidView
import android.graphics.BitmapFactory
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.AsyncImage
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.Calendar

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
    onOpenLectureNotes: (CatalogChapter) -> Unit = {}
) {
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

    Column(modifier = Modifier.fillMaxSize()) {
        // Always-visible Material 3 SearchBar
        SearchBar(
            query = searchQuery,
            onQueryChange = { searchQuery = it },
            onSearch = {},
            active = false,
            onActiveChange = {},
            placeholder = { Text("Search chapters, modules, units...") },
            leadingIcon = { Icon(Icons.Default.Search, contentDescription = "Search") },
            trailingIcon = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (searchQuery.isNotEmpty()) {
                        IconButton(onClick = { searchQuery = "" }) {
                            Icon(Icons.Default.Close, contentDescription = "Clear")
                        }
                    } else {
                        IconButton(onClick = onRefresh) {
                            Icon(Icons.Default.Refresh, contentDescription = "Refresh")
                        }
                    }
                    IconButton(onClick = onOpenLibrary) {
                        Icon(Icons.Default.LibraryBooks, contentDescription = "Reference Library")
                    }
                    IconButton(onClick = onOpenSettings) {
                        Icon(Icons.Default.Settings, contentDescription = "Settings")
                    }
                }
            },
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp)
        ) {}

        if (fromCache) {
            AssistChip(
                onClick = onRefresh,
                label = { Text("Offline cache mode — tap to sync") },
                leadingIcon = { Icon(Icons.Default.CloudOff, contentDescription = null, modifier = Modifier.size(16.dp)) },
                modifier = Modifier.padding(horizontal = 16.dp)
            )
        }

        // Animated Greeting & Reinforcement Banner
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

        AnimatedVisibility(
            visible = bannerVisible,
            enter = fadeIn() + expandVertically()
        ) {
            ElevatedCard(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp)
                    .animateContentSize(),
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.elevatedCardColors(
                    containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
                )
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
                            color = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = reinforcementMessages[msgIndex],
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.85f)
                        )
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.85f)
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

        // Top Class Dropdown
        var classMenuExpanded by remember { mutableStateOf(false) }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp)
        ) {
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

        if (isLoading && chapters.isEmpty()) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
        } else if (filteredChapters.isEmpty()) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text("No matching study materials found.", style = MaterialTheme.typography.bodyLarge)
            }
        } else {
            val groupedByModule = remember(filteredChapters) {
                filteredChapters.groupBy { "${it.programme} • ${it.module}" }
            }
            LazyColumn(
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                groupedByModule.forEach { (groupKey, modChapters) ->
                    val allSaved = modChapters.all { offlineIds.contains(it.id) }
                    val savedCount = modChapters.count { offlineIds.contains(it.id) }
                    val modTitle = modChapters.firstOrNull()?.module ?: groupKey
                    item(key = "hdr_$groupKey") {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                            modifier = Modifier.fillMaxWidth()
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
                            onOpenLectureNotes = { onOpenLectureNotes(chapter) }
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
    onOpenLectureNotes: () -> Unit = {}
) {
    ElevatedCard(
        modifier = Modifier
            .fillMaxWidth()
            .animateContentSize()
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(16.dp)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "${chapter.programme} • ${chapter.module}",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                IconButton(onClick = onToggleOffline) {
                    Icon(
                        imageVector = if (isSavedOffline) Icons.Default.DownloadDone else Icons.Default.DownloadForOffline,
                        contentDescription = if (isSavedOffline) "Saved Offline" else "Save Offline",
                        tint = if (isSavedOffline) Color(0xFF2E7D32) else MaterialTheme.colorScheme.onSurfaceVariant
                    )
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
                SuggestionChip(
                    onClick = onClick,
                    label = { Text(chapter.unit) }
                )
                SuggestionChip(
                    onClick = onClick,
                    label = { Text("$masteryPercent% mastery") }
                )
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
                IconButton(onClick = onShareDocx) {
                    Icon(Icons.Default.Share, contentDescription = "Share DOCX")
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
                isLoading -> {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator()
                    }
                }
                error != null -> {
                    Box(modifier = Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                        Text(
                            text = "Could not load chapter: $error",
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodyLarge
                        )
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

fun PracticeScreen(
    mcqs: List<McqQuestion>,
    chapters: List<CatalogChapter> = emptyList(),
    onChapterMasteryUpdate: (String, Int) -> Unit = { _, _ -> }
) {
    val haptic = LocalHapticFeedback.current
    var currentIndex by remember { mutableIntStateOf(0) }
    val answersByIndex = remember { mutableStateMapOf<Int, Int>() }
    val selectedOption = answersByIndex[currentIndex]
    var correctCount by remember { mutableIntStateOf(0) }
    var answeredCount by remember { mutableIntStateOf(0) }
    var streak by remember { mutableIntStateOf(0) }
    var timedExamMode by remember { mutableStateOf(false) }
    var secondsLeft by remember { mutableIntStateOf(300) }
    var autoNextEnabled by remember { mutableStateOf(false) }
    var autoNextSecondsLeft by remember { mutableIntStateOf(10) }
    var questionLimit by remember { mutableStateOf<Int?>(10) }
    var selectedProg by remember { mutableStateOf("All") }
    var selectedModule by remember { mutableStateOf("All") }
    var selectedChapter by remember { mutableStateOf("All") }
    var showSetupDialog by remember { mutableStateOf(true) }
    val mistakeIds = remember { mutableStateListOf<String>() }
    var retryMistakesOnly by remember { mutableStateOf(false) }
    var showSummary by remember { mutableStateOf(false) }

    val programmes = remember(chapters) {
        listOf("All") + chapters.map { it.programme }.distinct()
    }
    val modules = remember(chapters, selectedProg) {
        val pool = if (selectedProg == "All") chapters else chapters.filter { it.programme == selectedProg }
        listOf("All") + pool.map { it.module }.distinct()
    }
    val chapterTitles = remember(chapters, mcqs, selectedProg, selectedModule) {
        if (chapters.isEmpty()) {
            listOf("All") + mcqs.map { it.chapterTitle }.distinct()
        } else {
            val pool = chapters.filter {
                (selectedProg == "All" || it.programme == selectedProg) &&
                    (selectedModule == "All" || it.module == selectedModule)
            }
            listOf("All") + pool.map { it.title }.distinct()
        }
    }
    val filteredByChapter = remember(mcqs, selectedChapter, chapterTitles) {
        when {
            selectedChapter != "All" -> mcqs.filter { it.chapterTitle == selectedChapter }
            selectedProg != "All" || selectedModule != "All" -> mcqs.filter { it.chapterTitle in chapterTitles }
            else -> mcqs
        }
    }
    val activeMcqs = remember(filteredByChapter, questionLimit, retryMistakesOnly, mistakeIds.size, showSetupDialog) {
        val pool = if (retryMistakesOnly) {
            mcqs.filter { it.id in mistakeIds }
        } else {
            val shuffled = filteredByChapter.shuffled()
            if (questionLimit == null) shuffled else shuffled.take(questionLimit!!)
        }
        pool.map { q ->
            val indexed = q.options.mapIndexed { idx, opt -> idx to opt }.shuffled()
            val newCorrect = indexed.indexOfFirst { it.first == q.correctIndex }.coerceAtLeast(0)
            q.copy(options = indexed.map { it.second }, correctIndex = newCorrect)
        }
    }

    LaunchedEffect(timedExamMode, secondsLeft) {
        if (timedExamMode && secondsLeft > 0) {
            delay(1000L)
            secondsLeft -= 1
        }
    }

    LaunchedEffect(autoNextEnabled, currentIndex, selectedOption, showSummary, showSetupDialog) {
        if (autoNextEnabled && selectedOption != null && !showSummary && !showSetupDialog) {
            autoNextSecondsLeft = 10
            while (autoNextSecondsLeft > 0) {
                delay(1000L)
                autoNextSecondsLeft -= 1
            }
            if (currentIndex >= activeMcqs.lastIndex) {
                showSummary = true
            } else {
                currentIndex += 1
            }
        } else {
            autoNextSecondsLeft = 10
        }
    }

    if (mcqs.isEmpty()) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text("No practice questions available.")
        }
        return
    }

    if (showSetupDialog) {
        val limits: List<Pair<String, Int?>> = remember {
            listOf("5" to 5, "10" to 10, "15" to 15, "25" to 25, "All" to null)
        }
        AlertDialog(
            onDismissRequest = { showSetupDialog = false },
            title = { Text("Setup Practice") },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    PracticeDropdown(
                        label = "Class / Programme",
                        selectedText = if (selectedProg == "All") "All Classes" else selectedProg,
                        options = programmes.map { if (it == "All") "All Classes" else it },
                        onSelect = { idx ->
                            selectedProg = programmes[idx]
                            selectedModule = "All"
                            selectedChapter = "All"
                            currentIndex = 0
                            answersByIndex.clear()
                        }
                    )
                    PracticeDropdown(
                        label = "Module / Subject",
                        selectedText = if (selectedModule == "All") "All Modules" else selectedModule,
                        options = modules.map { if (it == "All") "All Modules" else it },
                        onSelect = { idx ->
                            selectedModule = modules[idx]
                            selectedChapter = "All"
                            currentIndex = 0
                            answersByIndex.clear()
                        }
                    )
                    PracticeDropdown(
                        label = "Unit / Chapter",
                        selectedText = if (selectedChapter == "All") "All Units" else selectedChapter,
                        options = chapterTitles.map { if (it == "All") "All Units" else it },
                        onSelect = { idx ->
                            selectedChapter = chapterTitles[idx]
                            currentIndex = 0
                            answersByIndex.clear()
                        }
                    )
                    PracticeDropdown(
                        label = "Number of MCQs",
                        selectedText = limits.firstOrNull { it.second == questionLimit }?.first ?: "10",
                        options = limits.map { it.first },
                        onSelect = { idx ->
                            questionLimit = limits[idx].second
                            currentIndex = 0
                            answersByIndex.clear()
                        }
                    )
                    Text(
                        text = "${filteredByChapter.size} questions available",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(top = 4.dp)
                    )
                }
            },
            confirmButton = {
                Button(onClick = { showSetupDialog = false }) { Text("Start Practice") }
            }
        )
    }

    val currentQ = activeMcqs[currentIndex % activeMcqs.size]
    val accuracy = if (answeredCount == 0) 0 else (correctCount * 100) / answeredCount

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        OutlinedButton(onClick = { showSetupDialog = true }) {
            Text(if (selectedChapter == "All") "Topic: All Chapters · Change" else "Topic: ${selectedChapter.take(24)} · Change")
        }
        // Chapter Filter
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(chapterTitles) { ch ->
                FilterChip(
                    selected = selectedChapter == ch,
                    onClick = {
                        selectedChapter = ch
                        currentIndex = 0
                        answersByIndex.clear()
                        correctCount = 0
                        answeredCount = 0
                        streak = 0
                        retryMistakesOnly = false
                        showSummary = false
                        mistakeIds.clear()
                    },
                    label = { Text(if (ch == "All") "All Chapters" else ch.take(28), maxLines = 1) }
                )
            }
        }

        // MCQ Count Selector (5, 10, 15, 25, All)
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val limits: List<Pair<String, Int?>> = listOf("5 MCQs" to 5, "10 MCQs" to 10, "15 MCQs" to 15, "25 MCQs" to 25, "All (${mcqs.size})" to null)
            items(limits) { (label, lim) ->
                FilterChip(
                    selected = questionLimit == lim,
                    onClick = {
                        questionLimit = lim
                        currentIndex = 0
                        answersByIndex.clear()
                        correctCount = 0
                        answeredCount = 0
                        streak = 0
                        retryMistakesOnly = false
                        showSummary = false
                        mistakeIds.clear()
                    },
                    label = { Text(label) }
                )
            }
        }

        // Stats + Timed Exam + Auto-Next toggles
        LazyRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            item { AssistChip(onClick = {}, label = { Text("Accuracy: $accuracy%") }) }
            item { AssistChip(onClick = {}, label = { Text("Streak: $streak") }) }
            item {
                FilterChip(
                    selected = timedExamMode,
                    onClick = {
                        timedExamMode = !timedExamMode
                        if (timedExamMode) secondsLeft = 300
                    },
                    label = {
                        Text(
                            if (timedExamMode) "${secondsLeft / 60}:${(secondsLeft % 60).toString().padStart(2, '0')}"
                            else "Timed Exam"
                        )
                    },
                    leadingIcon = { Icon(Icons.Default.Timer, contentDescription = null, modifier = Modifier.size(16.dp)) }
                )
            }
            item {
                FilterChip(
                    selected = autoNextEnabled,
                    onClick = { autoNextEnabled = !autoNextEnabled },
                    label = {
                        Text(
                            if (autoNextEnabled && selectedOption != null && !showSummary) "Next in ${autoNextSecondsLeft}s"
                            else "Auto-Next (10s)"
                        )
                    },
                    leadingIcon = { Icon(Icons.Default.SkipNext, contentDescription = null, modifier = Modifier.size(16.dp)) }
                )
            }
        }

        if (showSummary) {
            ElevatedCard(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp)
            ) {
                Column(
                    modifier = Modifier.padding(24.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Icon(
                        imageVector = Icons.Default.CheckCircle,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(48.dp)
                    )
                    Text(
                        text = "Quiz Complete!",
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceEvenly
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(
                                text = "$correctCount / ${activeMcqs.size}",
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary
                            )
                            Text("Score", style = MaterialTheme.typography.labelMedium)
                        }
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(
                                text = "$accuracy%",
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary
                            )
                            Text("Accuracy", style = MaterialTheme.typography.labelMedium)
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally)
                    ) {
                        if (mistakeIds.isNotEmpty()) {
                            OutlinedButton(
                                onClick = {
                                    retryMistakesOnly = true
                                    currentIndex = 0
                                    answersByIndex.clear()
                                    correctCount = 0
                                    answeredCount = 0
                                    streak = 0
                                    showSummary = false
                                }
                            ) {
                                Text("Retry Mistakes (${mistakeIds.size})")
                            }
                        }
                        Button(
                            onClick = {
                                retryMistakesOnly = false
                                mistakeIds.clear()
                                currentIndex = 0
                                answersByIndex.clear()
                                correctCount = 0
                                answeredCount = 0
                                streak = 0
                                showSummary = false
                            }
                        ) {
                            Text("Practice Again")
                        }
                    }
                }
            }
        } else {
        ElevatedCard(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp)
        ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                LinearProgressIndicator(
                    progress = { (currentIndex + 1f) / activeMcqs.size.coerceAtLeast(1) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(4.dp))
                )
                Text(
                    text = currentQ.chapterTitle,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary
                )
                Text(
                    text = "Q${(currentIndex % mcqs.size) + 1}. ${currentQ.question.replaceFirst(Regex("""^\d+\.\s*"""), "")}",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface
                )

                currentQ.options.forEachIndexed { idx, option ->
                    val isSelected = selectedOption == idx
                    val isCorrect = idx == currentQ.correctIndex
                    val bgColor = when {
                        selectedOption == null -> MaterialTheme.colorScheme.surfaceContainerHigh
                        isCorrect -> MaterialTheme.colorScheme.primaryContainer
                        isSelected -> MaterialTheme.colorScheme.errorContainer
                        else -> MaterialTheme.colorScheme.surfaceContainerHigh
                    }
                    val textColor = when {
                        selectedOption == null -> MaterialTheme.colorScheme.onSurface
                        isCorrect -> MaterialTheme.colorScheme.onPrimaryContainer
                        isSelected -> MaterialTheme.colorScheme.onErrorContainer
                        else -> MaterialTheme.colorScheme.onSurface
                    }
                    val borderColor = when {
                        selectedOption == null -> MaterialTheme.colorScheme.outlineVariant
                        isCorrect -> MaterialTheme.colorScheme.primary
                        isSelected -> MaterialTheme.colorScheme.error
                        else -> MaterialTheme.colorScheme.outlineVariant
                    }

                    Surface(
                        color = bgColor,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .border(1.5.dp, borderColor, RoundedCornerShape(12.dp))
                            .clickable(enabled = selectedOption == null) {
                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                answersByIndex[currentIndex] = idx
                                answeredCount += 1
                                if (idx == currentQ.correctIndex) {
                                    correctCount += 1
                                    streak += 1
                                    chapters.find { it.title == currentQ.chapterTitle }?.let { ch ->
                                        val pct = ((correctCount * 100) / answeredCount.coerceAtLeast(1)).coerceIn(50, 100)
                                        onChapterMasteryUpdate(ch.id, pct)
                                    }
                                } else {
                                    streak = 0
                                    if (currentQ.id !in mistakeIds) {
                                        mistakeIds.add(currentQ.id)
                                    }
                                }
                            }
                    ) {
                        Text(
                            text = option,
                            style = MaterialTheme.typography.bodyLarge,
                            color = textColor,
                            modifier = Modifier.padding(14.dp)
                        )
                    }
                }

                if (selectedOption != null) {
                    val explanationText = currentQ.explanation.ifBlank {
                        "Correct answer: ${currentQ.options.getOrNull(currentQ.correctIndex) ?: ""}. Review ${currentQ.chapterTitle} for full intuition."
                    }
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(12.dp))
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.Top
                        ) {
                            Icon(
                                imageVector = Icons.Default.Lightbulb,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(20.dp)
                            )
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(
                                    text = "Why this is right",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.primary
                                )
                                Text(
                                    text = explanationText,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }
                    }
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            OutlinedButton(
                onClick = {
                    if (currentIndex > 0) {
                        currentIndex -= 1
                    }
                },
                enabled = currentIndex > 0
            ) {
                Icon(Icons.Default.ArrowBack, contentDescription = null)
                Spacer(modifier = Modifier.width(6.dp))
                Text("Previous")
            }
            Button(
                onClick = {
                    if (currentIndex >= activeMcqs.lastIndex) {
                        showSummary = true
                    } else {
                        currentIndex += 1
                    }
                }
            ) {
                Text(if (currentIndex >= activeMcqs.lastIndex) "Finish Quiz" else "Next Question")
                Spacer(modifier = Modifier.width(6.dp))
                Icon(Icons.Default.ArrowForward, contentDescription = null)
            }
        }
        }
    }
}

@Composable
fun DiagramsScreen(diagrams: List<DiagramItem>) {
    var zoomedDiagram by remember { mutableStateOf<DiagramItem?>(null) }

    if (diagrams.isEmpty()) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text("No diagrams loaded yet.")
        }
        return
    }

    LazyVerticalGrid(
        columns = GridCells.Adaptive(minSize = 160.dp),
        contentPadding = PaddingValues(16.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        items(diagrams, key = { it.id }) { item ->
            ElevatedCard(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { zoomedDiagram = item },
                shape = RoundedCornerShape(16.dp)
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

    zoomedDiagram?.let { diagram ->
        Dialog(
            onDismissRequest = { zoomedDiagram = null },
            properties = DialogProperties(usePlatformDefaultWidth = false)
        ) {
            var scale by remember { mutableFloatStateOf(1f) }
            var offset by remember { mutableStateOf(Offset.Zero) }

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
                            .pointerInput(Unit) {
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
                            verticalArrangement = Arrangement.spacedBy(4.dp)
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
    onRemoveOffline: (CatalogChapter) -> Unit
) {
    val savedChapters = remember(chapters, offlineIds) {
        chapters.filter { offlineIds.contains(it.id) }
    }

    if (savedChapters.isEmpty()) {
        Box(modifier = Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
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
    } else {
        LazyColumn(
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            items(savedChapters, key = { it.id }) { chapter ->
                ChapterCard(
                    chapter = chapter,
                    isSavedOffline = true,
                    onToggleOffline = { onRemoveOffline(chapter) },
                    onClick = { onOpenChapter(chapter) }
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
