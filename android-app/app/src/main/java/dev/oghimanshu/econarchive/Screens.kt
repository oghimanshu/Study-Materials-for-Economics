package dev.oghimanshu.econarchive

import android.graphics.BitmapFactory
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
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.AsyncImage
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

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
    onOpenSettings: () -> Unit = {}
) {
    var searchQuery by remember { mutableStateOf("") }

    val programmes = remember(chapters) {
        listOf("All") + chapters.map { it.programme }.distinct()
    }

    val filteredChapters = remember(chapters, searchQuery, selectedProgramme) {
        chapters.filter { ch ->
            val matchesProg = selectedProgramme == "All" || ch.programme == selectedProgramme
            val q = searchQuery.trim().lowercase()
            val matchesQuery = q.isEmpty() ||
                ch.title.lowercase().contains(q) ||
                ch.module.lowercase().contains(q) ||
                ch.programme.lowercase().contains(q) ||
                ch.unit.lowercase().contains(q)
            matchesProg && matchesQuery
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

        // Programme filter chips
        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(programmes) { prog ->
                FilterChip(
                    selected = selectedProgramme == prog,
                    onClick = { onProgrammeSelected(prog) },
                    label = { Text(prog) }
                )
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
            LazyColumn(
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                items(filteredChapters, key = { it.id }) { chapter ->
                    val isSaved = offlineIds.contains(chapter.id)
                    ChapterCard(
                        chapter = chapter,
                        isSavedOffline = isSaved,
                        onToggleOffline = { onToggleOffline(chapter) },
                        onClick = { onOpenChapter(chapter) }
                    )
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
    onClick: () -> Unit
) {
    ElevatedCard(
        modifier = Modifier
            .fillMaxWidth()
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
            Row(verticalAlignment = Alignment.CenterVertically) {
                SuggestionChip(
                    onClick = onClick,
                    label = { Text(chapter.unit) }
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = if (isSavedOffline) "Available offline" else "Tap to read",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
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
    onDismiss: () -> Unit
) {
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
                        text = chapter.title,
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "${chapter.programme} • ${chapter.module}",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Default.Close, contentDescription = "Close Reader")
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
                        items(blocks) { block ->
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
                                    Text(
                                        text = block.text,
                                        style = MaterialTheme.typography.bodyLarge,
                                        fontWeight = if (block.isBold) FontWeight.SemiBold else FontWeight.Normal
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

@Composable
fun PracticeScreen(mcqs: List<McqQuestion>) {
    val haptic = LocalHapticFeedback.current
    var currentIndex by remember { mutableIntStateOf(0) }
    var selectedOption by remember { mutableStateOf<Int?>(null) }
    var correctCount by remember { mutableIntStateOf(0) }
    var answeredCount by remember { mutableIntStateOf(0) }
    var streak by remember { mutableIntStateOf(0) }
    var timedExamMode by remember { mutableStateOf(false) }
    var secondsLeft by remember { mutableIntStateOf(300) }
    var questionLimit by remember { mutableStateOf<Int?>(10) }
    var selectedChapter by remember { mutableStateOf("All") }
    var showSetupDialog by remember { mutableStateOf(true) }
    val mistakeIds = remember { mutableStateListOf<String>() }
    var retryMistakesOnly by remember { mutableStateOf(false) }
    var showSummary by remember { mutableStateOf(false) }

    val chapterTitles = remember(mcqs) {
        listOf("All") + mcqs.map { it.chapterTitle }.distinct()
    }
    val filteredByChapter = remember(mcqs, selectedChapter) {
        if (selectedChapter == "All") mcqs else mcqs.filter { it.chapterTitle == selectedChapter }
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

    if (mcqs.isEmpty()) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text("No practice questions available.")
        }
        return
    }

    if (showSetupDialog) {
        AlertDialog(
            onDismissRequest = { showSetupDialog = false },
            title = { Text("Setup Practice") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Select Chapter / Unit", style = MaterialTheme.typography.labelMedium)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(chapterTitles) { ch ->
                            FilterChip(
                                selected = selectedChapter == ch,
                                onClick = { selectedChapter = ch; currentIndex = 0; selectedOption = null },
                                label = { Text(if (ch == "All") "All Chapters" else ch.take(28), maxLines = 1) }
                            )
                        }
                    }
                    Text("Number of MCQs", style = MaterialTheme.typography.labelMedium)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        val limits: List<Pair<String, Int?>> = listOf("5" to 5, "10" to 10, "15" to 15, "25" to 25, "All" to null)
                        items(limits) { (label, lim) ->
                            FilterChip(
                                selected = questionLimit == lim,
                                onClick = { questionLimit = lim; currentIndex = 0; selectedOption = null },
                                label = { Text(label) }
                            )
                        }
                    }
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
                        selectedOption = null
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
                        selectedOption = null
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

        // Stats + Timed Exam toggle
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                AssistChip(onClick = {}, label = { Text("Accuracy: $accuracy%") })
                AssistChip(onClick = {}, label = { Text("Streak: $streak") })
            }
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
                                    selectedOption = null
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
                                selectedOption = null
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
                    text = "Q${(currentIndex % mcqs.size) + 1}. ${currentQ.question}",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )

                currentQ.options.forEachIndexed { idx, option ->
                    val isSelected = selectedOption == idx
                    val isCorrect = idx == currentQ.correctIndex
                    val bgColor = when {
                        selectedOption == null -> MaterialTheme.colorScheme.surfaceVariant
                        isCorrect -> Color(0xFF2E7D32).copy(alpha = 0.2f)
                        isSelected -> Color(0xFFC62828).copy(alpha = 0.2f)
                        else -> MaterialTheme.colorScheme.surfaceVariant
                    }
                    val borderColor = when {
                        selectedOption == null -> Color.Transparent
                        isCorrect -> Color(0xFF2E7D32)
                        isSelected -> Color(0xFFC62828)
                        else -> Color.Transparent
                    }

                    Surface(
                        color = bgColor,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .border(1.5.dp, borderColor, RoundedCornerShape(12.dp))
                            .clickable(enabled = selectedOption == null) {
                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                selectedOption = idx
                                answeredCount += 1
                                if (idx == currentQ.correctIndex) {
                                    correctCount += 1
                                    streak += 1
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
                            modifier = Modifier.padding(14.dp)
                        )
                    }
                }

                if (selectedOption != null && currentQ.explanation.isNotBlank()) {
                    Surface(
                        color = MaterialTheme.colorScheme.secondaryContainer,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.Top
                        ) {
                            Icon(
                                imageVector = Icons.Default.Lightbulb,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier.size(20.dp)
                            )
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(
                                    text = "Why this is right",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSecondaryContainer
                                )
                                Text(
                                    text = currentQ.explanation,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSecondaryContainer
                                )
                            }
                        }
                    }
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.End
        ) {
            Button(
                onClick = {
                    if (currentIndex >= activeMcqs.lastIndex) {
                        showSummary = true
                    } else {
                        selectedOption = null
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

                    Text(
                        text = diagram.title,
                        color = Color.White,
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .padding(20.dp)
                    )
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
