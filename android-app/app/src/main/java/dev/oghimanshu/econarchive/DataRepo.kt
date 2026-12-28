package dev.oghimanshu.econarchive

import android.content.Context
import android.util.Xml
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import org.xmlpull.v1.XmlPullParser
import java.io.ByteArrayInputStream
import java.io.File
import java.util.concurrent.TimeUnit
import java.util.zip.ZipInputStream

data class CatalogChapter(
    val id: String,
    val title: String,
    val programme: String,
    val module: String,
    val unit: String,
    val docxUrl: String,
    val summary: String = "",
    val lectureUrl: String = "",
    val semester: String = ""
)

data class DiagramItem(
    val id: String,
    val title: String,
    val category: String,
    val imageUrl: String,
    val explanation: String = ""
)

data class McqQuestion(
    val id: String,
    val chapterTitle: String,
    val question: String,
    val options: List<String>,
    val correctIndex: Int,
    val explanation: String = "",
    val programme: String = "",
    val semester: String = "",
    val module: String = "",
    val unitId: String = "",
    val formulaHint: String = "",
    val wrongExplanations: List<String> = emptyList()
)

data class CatalogData(
    val chapters: List<CatalogChapter>,
    val diagrams: List<DiagramItem>,
    val mcqs: List<McqQuestion>,
    val fromCache: Boolean = false
)

data class ReleaseAsset(
    val name: String,
    val downloadUrl: String,
    val sizeBytes: Long = 0L
)

data class ReleaseInfo(
    val tagName: String,
    val htmlUrl: String,
    val body: String,
    val assets: List<ReleaseAsset> = emptyList(),
    val publishedAtMs: Long = 0L
)

data class ReferenceItem(
    val programme: String,
    val subject: String,
    val category: String,
    val title: String,
    val source: String,
    val description: String,
    val url: String
)

data class FormulaAid(
    val id: String = "",
    val name: String = "",
    val expression: String = "",
    val topic: String = "",
    val explanation: String = "",
    val unit: String = ""
)

data class GlossaryAid(
    val id: String = "",
    val term: String = "",
    val definition: String = "",
    val topic: String = "",
    val example: String = ""
)

data class RecapCardAid(
    val id: String = "",
    val title: String = "",
    val topic: String = "",
    val bullets: List<String> = emptyList(),
    val summary: String = ""
)

data class QuestionBankItem(
    val id: String = "",
    val question: String = "",
    val answer: String = "",
    val topic: String = "",
    val difficulty: String = "",
    val marks: String = ""
)

data class StudyAidsData(
    val formulas: List<FormulaAid> = emptyList(),
    val glossary: List<GlossaryAid> = emptyList(),
    val recaps: List<RecapCardAid> = emptyList(),
    val questionBank: List<QuestionBankItem> = emptyList()
)

sealed class DocxBlock {
    data class Heading(val level: Int, val text: String) : DocxBlock()
    data class Paragraph(val text: String, val isBold: Boolean = false) : DocxBlock()
    data class Table(val rows: List<List<String>>) : DocxBlock()
    data class Equation(val text: String) : DocxBlock()
    data class ImageBlock(val bytes: ByteArray, val name: String) : DocxBlock() {
        override fun equals(other: Any?): Boolean {
            if (this === other) return true
            if (other !is ImageBlock) return false
            return name == other.name && bytes.contentEquals(other.bytes)
        }
        override fun hashCode(): Int = 31 * bytes.contentHashCode() + name.hashCode()
    }
}

class DataRepo(private val context: Context) {

    companion object {
        const val BASE_URL = "https://oghimanshu.github.io/Study-Materials-for-Economics/"
        const val CATALOG_URL = "${BASE_URL}catalog.json"
        const val APP_RELEASE_JSON_URL = "https://raw.githubusercontent.com/oghimanshu/Study-Materials-for-Economics/main/app-release.json"
        const val GITHUB_RELEASE_API = "https://api.github.com/repos/oghimanshu/Study-Materials-for-Economics/releases/latest"
    }

    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build()

    private val catalogCacheFile: File
        get() = File(context.filesDir, "catalog_cache.json")

    private val offlineDocxDir: File
        get() = File(context.filesDir, "offline_docx").apply { mkdirs() }

    suspend fun fetchReferences(): List<ReferenceItem> = withContext(Dispatchers.IO) {
        runCatching {
            val req = Request.Builder()
                .url("${BASE_URL}references.json")
                .build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@runCatching emptyList()
                val body = resp.body?.string().orEmpty()
                val arr = JSONArray(body)
                val items = mutableListOf<ReferenceItem>()
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val title = obj.optString("title").takeIf { it.isNotBlank() } ?: continue
                    val url = obj.optString("url").takeIf { it.isNotBlank() } ?: continue
                    items.add(
                        ReferenceItem(
                            programme = obj.optString("programme"),
                            subject = obj.optString("subject"),
                            category = obj.optString("category"),
                            title = title,
                            source = obj.optString("source"),
                            description = obj.optString("description"),
                            url = url
                        )
                    )
                }
                items
            }
        }.getOrDefault(emptyList())
    }

    suspend fun fetchStudyAids(): StudyAidsData? = withContext(Dispatchers.IO) {
        runCatching {
            val req = Request.Builder()
                .url("${BASE_URL}study_aids.json")
                .build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@runCatching null
                val body = resp.body?.string().orEmpty()
                if (body.isBlank()) return@runCatching null
                val root = JSONObject(body)

                val formulas = mutableListOf<FormulaAid>()
                val formulasArr = root.optJSONArray("formulas") ?: JSONArray()
                for (i in 0 until formulasArr.length()) {
                    val obj = formulasArr.optJSONObject(i) ?: continue
                    val name = obj.optString("name", obj.optString("title", "")).trim()
                    val expr = formatMathText(obj.optString("expression", obj.optString("formula", obj.optString("latex", ""))))
                    if (name.isBlank() && expr.isBlank()) continue
                    formulas.add(
                        FormulaAid(
                            id = obj.optString("id", "formula_$i"),
                            name = name.ifBlank { "Formula ${i + 1}" },
                            expression = expr,
                            topic = obj.optString("topic", obj.optString("category", "")),
                            explanation = formatMathText(
                                obj.optString("note", obj.optString("explanation", obj.optString("description", "")))
                            ),
                            unit = obj.optString("programme", obj.optString("unit", ""))
                        )
                    )
                }

                val glossary = mutableListOf<GlossaryAid>()
                val glossaryArr = root.optJSONArray("glossary") ?: JSONArray()
                for (i in 0 until glossaryArr.length()) {
                    val obj = glossaryArr.optJSONObject(i) ?: continue
                    val term = obj.optString("term", obj.optString("title", "")).trim()
                    val definition = formatMathText(obj.optString("definition", obj.optString("meaning", "")))
                    if (term.isBlank() && definition.isBlank()) continue
                    val rawFormula = formatMathText(obj.optString("formula", "").trim())
                    val rawExample = formatMathText(obj.optString("example", "").trim())
                    val extraNote = when {
                        rawFormula.isNotBlank() -> "Formula: $rawFormula"
                        rawExample.isNotBlank() -> "Example: $rawExample"
                        else -> ""
                    }
                    val topicParts = listOf(
                        obj.optString("programme", "").trim(),
                        obj.optString("unit", "").trim()
                    ).filter { it.isNotBlank() }
                    val topicText = if (topicParts.isNotEmpty()) {
                        topicParts.joinToString(" • ")
                    } else {
                        obj.optString("topic", obj.optString("category", ""))
                    }
                    glossary.add(
                        GlossaryAid(
                            id = obj.optString("id", "glossary_$i"),
                            term = term.ifBlank { "Term ${i + 1}" },
                            definition = definition,
                            topic = topicText,
                            example = extraNote
                        )
                    )
                }

                val recaps = mutableListOf<RecapCardAid>()
                val recapsArr = root.optJSONArray("recapCards") ?: root.optJSONArray("recaps") ?: JSONArray()
                for (i in 0 until recapsArr.length()) {
                    val obj = recapsArr.optJSONObject(i) ?: continue
                    val title = obj.optString("unit", obj.optString("title", obj.optString("topic", ""))).trim()
                    val bullets = mutableListOf<String>()
                    val takeawaysArr = obj.optJSONArray("takeaways") ?: obj.optJSONArray("bullets") ?: obj.optJSONArray("points") ?: JSONArray()
                    for (j in 0 until takeawaysArr.length()) {
                        val b = takeawaysArr.optString(j).trim()
                        if (b.isNotBlank()) bullets.add(formatMathText(b))
                    }
                    val recapFormulasArr = obj.optJSONArray("formulas") ?: JSONArray()
                    for (j in 0 until recapFormulasArr.length()) {
                        val f = recapFormulasArr.optString(j).trim()
                        if (f.isNotBlank()) bullets.add("Formula: ${formatMathText(f)}")
                    }
                    val summary = formatMathText(obj.optString("examTip", obj.optString("summary", obj.optString("text", ""))))
                    if (title.isBlank() && bullets.isEmpty() && summary.isBlank()) continue
                    recaps.add(
                        RecapCardAid(
                            id = obj.optString("id", "recap_$i"),
                            title = title.ifBlank { "Recap ${i + 1}" },
                            topic = obj.optString("programme", obj.optString("topic", obj.optString("category", ""))),
                            bullets = bullets,
                            summary = if (summary.isNotBlank() && obj.has("examTip")) "Exam Tip: $summary" else summary
                        )
                    )
                }

                val questionBank = mutableListOf<QuestionBankItem>()
                val qArr = root.optJSONArray("questionBank") ?: root.optJSONArray("question_bank") ?: root.optJSONArray("questions") ?: JSONArray()
                for (i in 0 until qArr.length()) {
                    val obj = qArr.optJSONObject(i) ?: continue
                    val q = formatMathText(obj.optString("question", obj.optString("q", "")))
                    if (q.isBlank()) continue
                    val modelAns = formatMathText(
                        obj.optString("modelAnswer", obj.optString("answer", obj.optString("solution", obj.optString("a", ""))))
                    ).trim()
                    val rubricArr = obj.optJSONArray("rubric")
                    val rubricText = if (rubricArr != null && rubricArr.length() > 0) {
                        val lines = (0 until rubricArr.length())
                            .map { rubricArr.optString(it).trim() }
                            .filter { it.isNotBlank() }
                        if (lines.isNotEmpty()) {
                            "Marking Rubric:\n" + lines.joinToString("\n") { "• ${formatMathText(it)}" }
                        } else ""
                    } else ""
                    val fullAnswer = listOf(modelAns, rubricText).filter { it.isNotBlank() }.joinToString("\n\n")
                    val qTopicParts = listOf(
                        obj.optString("programme", "").trim(),
                        obj.optString("module", "").trim()
                    ).filter { it.isNotBlank() }
                    val qTopic = if (qTopicParts.isNotEmpty()) {
                        qTopicParts.joinToString(" • ")
                    } else {
                        obj.optString("topic", obj.optString("category", ""))
                    }
                    val rawMarks = obj.optString("marks", "").trim()
                    val marksText = if (rawMarks.isNotBlank() && rawMarks.all { it.isDigit() }) {
                        "$rawMarks marks"
                    } else {
                        rawMarks
                    }
                    questionBank.add(
                        QuestionBankItem(
                            id = obj.optString("id", "qbank_$i"),
                            question = q,
                            answer = fullAnswer,
                            topic = qTopic,
                            difficulty = obj.optString("difficulty", obj.optString("level", "")),
                            marks = marksText
                        )
                    )
                }

                StudyAidsData(
                    formulas = formulas,
                    glossary = glossary,
                    recaps = recaps,
                    questionBank = questionBank
                )
            }
        }.getOrNull()
    }

    suspend fun fetchCatalog(forceRefresh: Boolean = false): Result<CatalogData> = withContext(Dispatchers.IO) {
        try {
            val jsonText: String
            var fromCache = false

            if (!forceRefresh && catalogCacheFile.exists()) {
                // Try network first, fallback to cache on failure
                val netResult = runCatching { downloadText(CATALOG_URL) }
                if (netResult.isSuccess) {
                    jsonText = netResult.getOrThrow()
                    catalogCacheFile.writeText(jsonText)
                } else {
                    jsonText = catalogCacheFile.readText()
                    fromCache = true
                }
            } else {
                val netResult = runCatching { downloadText(CATALOG_URL) }
                if (netResult.isSuccess) {
                    jsonText = netResult.getOrThrow()
                    catalogCacheFile.writeText(jsonText)
                } else if (catalogCacheFile.exists()) {
                    jsonText = catalogCacheFile.readText()
                    fromCache = true
                } else {
                    return@withContext Result.failure(netResult.exceptionOrNull() ?: Exception("Unable to load catalog"))
                }
            }

            Result.success(parseCatalogJson(jsonText, fromCache))
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private fun downloadText(url: String): String {
        val request = Request.Builder().url(url).build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw Exception("HTTP ${response.code}")
            return response.body?.string() ?: throw Exception("Empty response")
        }
    }

    private fun resolveUrl(path: String): String {
        if (path.startsWith("http://") || path.startsWith("https://")) return path
        return BASE_URL + path.trimStart('/')
    }

    private fun parseCatalogJson(raw: String, fromCache: Boolean): CatalogData {
        val chapters = mutableListOf<CatalogChapter>()
        val diagrams = mutableListOf<DiagramItem>()
        val mcqs = mutableListOf<McqQuestion>()

        val trimmed = raw.trim()
        val root = if (trimmed.startsWith("[")) {
            JSONObject().put("programmes", JSONArray(trimmed))
        } else {
            JSONObject(trimmed)
        }

        // Parse programmes -> modules -> units/chapters
        val programmes = root.optJSONArray("programmes") ?: root.optJSONArray("programs")
        if (programmes != null) {
            for (i in 0 until programmes.length()) {
                val prog = programmes.optJSONObject(i) ?: continue
                val cls = prog.optString("className", "")
                val sem = prog.optString("semester", "")
                val progName = if (cls.isNotBlank() && sem.isNotBlank()) "$cls ($sem)" else prog.optString("name", prog.optString("title", "Economics"))
                val modules = prog.optJSONArray("modules") ?: prog.optJSONArray("courses") ?: JSONArray()
                for (j in 0 until modules.length()) {
                    val mod = modules.optJSONObject(j) ?: continue
                    val modName = mod.optString("module", mod.optString("name", mod.optString("title", "Module ${j + 1}")))
                    val units = mod.optJSONArray("units") ?: mod.optJSONArray("chapters") ?: mod.optJSONArray("items") ?: JSONArray()
                    for (k in 0 until units.length()) {
                        val unit = units.optJSONObject(k) ?: continue
                        val title = unit.optString("title", unit.optString("name", "Unit ${k + 1}"))
                        val rawUrl = unit.optString("url", unit.optString("studyFile", unit.optString("docx", unit.optString("file", unit.optString("path", "")))))
                        if (rawUrl.isNotBlank()) {
                            val fullUrl = resolveUrl(rawUrl)
                            val rawLectureUrl = unit.optString("lecture_url", unit.optString("lectureUrl", ""))
                            val fullLectureUrl = if (rawLectureUrl.isNotBlank()) resolveUrl(rawLectureUrl) else ""
                            chapters.add(
                                CatalogChapter(
                                    id = unit.optString("id", "${progName}_${modName}_$k".hashCode().toString()),
                                    title = title,
                                    programme = progName,
                                    module = modName,
                                    unit = unit.optString("unit", "Unit ${k + 1}"),
                                    docxUrl = fullUrl,
                                    summary = unit.optString("summary", unit.optString("description", "")),
                                    lectureUrl = fullLectureUrl,
                                    semester = sem
                                )
                            )
                            val figsArr = unit.optJSONArray("figures")
                            if (figsArr != null) {
                                for (f in 0 until figsArr.length()) {
                                    val fig = figsArr.optJSONObject(f) ?: continue
                                    val figUrl = fig.optString("url", "")
                                    if (figUrl.isNotBlank()) {
                                        diagrams.add(
                                            DiagramItem(
                                                id = "${progName}_${k}_fig$f".hashCode().toString(),
                                                title = fig.optString("title", fig.optString("caption", "Diagram")),
                                                imageUrl = resolveUrl(figUrl),
                                                category = progName,
                                                explanation = fig.optString("explain", fig.optString("explanation", fig.optString("caption", "")))
                                            )
                                        )
                                    }
                                }
                            }
                            val quizArr = unit.optJSONObject("preview")?.optJSONArray("quiz")
                            if (quizArr != null) {
                                val chapId = unit.optString("id", "${progName}_${modName}_$k".hashCode().toString())
                                val intuition = unit.optJSONObject("preview")?.optString("intuition", "") ?: ""
                                for (m in 0 until quizArr.length()) {
                                    val qObj = quizArr.optJSONObject(m) ?: continue
                                    val qText = qObj.optString("q", "")
                                    val optsArr = qObj.optJSONArray("options") ?: continue
                                    val opts = (0 until optsArr.length()).map { optsArr.optString(it) }
                                    val ansIdx = qObj.optInt("answer", 0)
                                    val wrongArr = qObj.optJSONArray("wrongExplanations")
                                    val wrongExps = if (wrongArr != null) {
                                        (0 until wrongArr.length()).map { formatMathText(wrongArr.optString(it)) }
                                    } else {
                                        emptyList()
                                    }
                                    val hintText = formatMathText(qObj.optString("formulaHint", qObj.optString("hint", "")))
                                    val expText = formatMathText(
                                        qObj.optString(
                                            "explanation",
                                            qObj.optString("whyRight", if (intuition.contains("|") || intuition.length < 20) "" else intuition)
                                        )
                                    )
                                    if (qText.isNotBlank() && opts.size >= 2) {
                                        mcqs.add(
                                            McqQuestion(
                                                id = "${chapId}_q$m",
                                                chapterTitle = title,
                                                question = formatMathText(qText),
                                                options = opts.map { formatMathText(it) },
                                                correctIndex = ansIdx,
                                                explanation = expText,
                                                programme = progName,
                                                semester = sem,
                                                module = modName,
                                                unitId = chapId,
                                                formulaHint = hintText,
                                                wrongExplanations = wrongExps
                                            )
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // Fallback if catalog.json has a flat "chapters" or "materials" array
        if (chapters.isEmpty()) {
            val flat = root.optJSONArray("chapters") ?: root.optJSONArray("materials") ?: JSONArray()
            for (i in 0 until flat.length()) {
                val item = flat.optJSONObject(i) ?: continue
                val rawUrl = item.optString("docx", item.optString("url", item.optString("path", "")))
                if (rawUrl.isNotBlank()) {
                    val rawLectureUrl = item.optString("lecture_url", item.optString("lectureUrl", ""))
                    chapters.add(
                        CatalogChapter(
                            id = item.optString("id", "ch_$i"),
                            title = item.optString("title", "Chapter ${i + 1}"),
                            programme = item.optString("programme", "Economics"),
                            module = item.optString("module", "Core"),
                            unit = item.optString("unit", "Unit ${i + 1}"),
                            docxUrl = resolveUrl(rawUrl),
                            summary = item.optString("summary", ""),
                            lectureUrl = if (rawLectureUrl.isNotBlank()) resolveUrl(rawLectureUrl) else ""
                        )
                    )
                }
            }
        }

        // Parse diagrams
        val diagArray = root.optJSONArray("diagrams") ?: JSONArray()
        for (i in 0 until diagArray.length()) {
            val d = diagArray.optJSONObject(i) ?: continue
            val img = d.optString("url", d.optString("path", d.optString("image", "")))
            if (img.isNotBlank()) {
                diagrams.add(
                    DiagramItem(
                        id = d.optString("id", "diag_$i"),
                        title = d.optString("title", d.optString("name", "Diagram ${i + 1}")),
                        category = d.optString("category", d.optString("topic", "Economics")),
                        imageUrl = resolveUrl(img),
                        explanation = d.optString("explanation", d.optString("explain", d.optString("caption", "")))
                    )
                )
            }
        }

        // Parse MCQs if present
        val mcqArray = root.optJSONArray("mcqs") ?: root.optJSONArray("questions") ?: JSONArray()
        for (i in 0 until mcqArray.length()) {
            val q = mcqArray.optJSONObject(i) ?: continue
            val opts = mutableListOf<String>()
            val optArr = q.optJSONArray("options") ?: JSONArray()
            for (o in 0 until optArr.length()) {
                opts.add(optArr.optString(o))
            }
            if (opts.isNotEmpty()) {
                mcqs.add(
                    McqQuestion(
                        id = q.optString("id", "mcq_$i"),
                        chapterTitle = q.optString("chapter", "General Economics"),
                        question = formatMathText(q.optString("question", "")),
                        options = opts.map { formatMathText(it) },
                        correctIndex = q.optInt("answer", q.optInt("correctIndex", 0)),
                        explanation = formatMathText(q.optString("explanation", "")),
                        programme = q.optString("programme", ""),
                        semester = q.optString("semester", ""),
                        module = q.optString("module", ""),
                        unitId = q.optString("unitId", ""),
                        formulaHint = formatMathText(q.optString("formulaHint", q.optString("hint", ""))),
                        wrongExplanations = q.optJSONArray("wrongExplanations")?.let { arr ->
                            (0 until arr.length()).map { formatMathText(arr.optString(it)) }
                        } ?: emptyList()
                    )
                )
            }
        }

        return CatalogData(
            chapters = chapters,
            diagrams = diagrams,
            mcqs = if (mcqs.isNotEmpty()) mcqs else defaultPracticeMcqs(),
            fromCache = fromCache
        )
    }

    fun getOfflineFile(chapter: CatalogChapter): File {
        val safeName = chapter.id.replace(Regex("[^a-zA-Z0-9._-]"), "_") + ".docx"
        return File(offlineDocxDir, safeName)
    }

    fun isChapterSavedOffline(chapter: CatalogChapter): Boolean {
        val f = getOfflineFile(chapter)
        return f.exists() && f.length() > 0
    }

    fun listOfflineFiles(): List<File> {
        return offlineDocxDir.listFiles()?.filter { it.isFile && it.extension == "docx" } ?: emptyList()
    }

    fun deleteOfflineChapter(chapter: CatalogChapter): Boolean {
        val f = getOfflineFile(chapter)
        return if (f.exists()) f.delete() else false
    }

    suspend fun downloadChapterForOffline(chapter: CatalogChapter): Result<File> = withContext(Dispatchers.IO) {
        try {
            val target = getOfflineFile(chapter)
            val request = Request.Builder().url(chapter.docxUrl).build()
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) throw Exception("Download failed: HTTP ${response.code}")
                val bytes = response.body?.bytes() ?: throw Exception("Empty file")
                target.writeBytes(bytes)
            }
            Result.success(target)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun getShareableDocxFile(chapter: CatalogChapter, useLectureNotes: Boolean = false): Result<File> = withContext(Dispatchers.IO) {
        try {
            val isLecture = useLectureNotes && chapter.lectureUrl.isNotBlank()
            if (!isLecture) {
                val offline = getOfflineFile(chapter)
                if (offline.exists() && offline.length() > 0) {
                    return@withContext Result.success(offline)
                }
            }
            val url = if (isLecture) chapter.lectureUrl else chapter.docxUrl
            val safeName = chapter.title.replace(Regex("[^a-zA-Z0-9._-]"), "_").take(48) +
                (if (isLecture) "_LectureNotes.docx" else ".docx")
            val cacheFile = File(context.cacheDir, safeName)
            val request = Request.Builder().url(url).build()
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) throw Exception("HTTP ${response.code}")
                val bytes = response.body?.bytes() ?: throw Exception("Empty DOCX")
                cacheFile.writeBytes(bytes)
            }
            Result.success(cacheFile)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun fetchChapterPdf(context: Context, pdfUrl: String): File? = withContext(Dispatchers.IO) {
        try {
            val resolvedUrl = resolveUrl(pdfUrl)
            val cacheFile = File(context.cacheDir, "current_chapter.pdf")
            val request = Request.Builder().url(resolvedUrl).build()
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return@withContext null
                val bytes = response.body?.bytes() ?: return@withContext null
                cacheFile.writeBytes(bytes)
            }
            cacheFile
        } catch (e: Exception) {
            null
        }
    }

    suspend fun loadAndParseDocx(chapter: CatalogChapter, useLectureNotes: Boolean = false): Result<List<DocxBlock>> = withContext(Dispatchers.IO) {
        try {
            val isLecture = useLectureNotes && chapter.lectureUrl.isNotBlank()
            val file = if (!isLecture) getOfflineFile(chapter) else null
            val bytes = if (file != null && file.exists() && file.length() > 0) {
                file.readBytes()
            } else {
                val targetUrl = if (isLecture) chapter.lectureUrl else chapter.docxUrl
                val request = Request.Builder().url(targetUrl).build()
                client.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) throw Exception("HTTP ${response.code}")
                    response.body?.bytes() ?: throw Exception("Empty DOCX")
                }
            }
            Result.success(parseDocxBytes(bytes))
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private fun parseDocxBytes(docxBytes: ByteArray): List<DocxBlock> {
        var documentXml: ByteArray? = null
        val mediaMap = mutableMapOf<String, ByteArray>()

        ZipInputStream(ByteArrayInputStream(docxBytes)).use { zis ->
            var entry = zis.nextEntry
            while (entry != null) {
                if (!entry.isDirectory) {
                    when {
                        entry.name == "word/document.xml" -> documentXml = zis.readBytes()
                        entry.name.startsWith("word/media/") -> {
                            val name = entry.name.substringAfterLast('/')
                            mediaMap[name] = zis.readBytes()
                        }
                    }
                }
                entry = zis.nextEntry
            }
        }

        val blocks = mutableListOf<DocxBlock>()
        val xmlBytes = documentXml ?: return blocks

        val parser = Xml.newPullParser()
        parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
        parser.setInput(ByteArrayInputStream(xmlBytes), "UTF-8")

        var inParagraph = false
        var inTable = false
        var inTableRow = false
        var inTableCell = false
        var currentStyle = ""
        var isBold = false
        val paraText = StringBuilder()
        val cellText = StringBuilder()
        var currentRow = mutableListOf<String>()
        var currentTable = mutableListOf<List<String>>()

        var eventType = parser.eventType
        while (eventType != XmlPullParser.END_DOCUMENT) {
            val tag = parser.name
            when (eventType) {
                XmlPullParser.START_TAG -> {
                    when (tag) {
                        "w:tbl" -> {
                            inTable = true
                            currentTable = mutableListOf()
                        }
                        "w:tr" -> if (inTable) {
                            inTableRow = true
                            currentRow = mutableListOf()
                        }
                        "w:tc" -> if (inTableRow) {
                            inTableCell = true
                            cellText.clear()
                        }
                        "w:p" -> if (!inTable) {
                            inParagraph = true
                            paraText.clear()
                            currentStyle = ""
                            isBold = false
                        }
                        "w:pStyle" -> if (inParagraph) {
                            currentStyle = parser.getAttributeValue(null, "w:val") ?: ""
                        }
                        "w:b" -> if (inParagraph) {
                            isBold = true
                        }
                        "w:t", "m:t" -> {
                            val text = parser.nextText()
                            if (inTableCell) cellText.append(text)
                            else if (inParagraph) paraText.append(text)
                        }
                        "w:br" -> {
                            if (inTableCell) cellText.append("\n")
                            else if (inParagraph) paraText.append("\n")
                        }
                    }
                }
                XmlPullParser.END_TAG -> {
                    when (tag) {
                        "w:p" -> if (inParagraph && !inTable) {
                            val text = formatMathText(paraText.toString().trim())
                            if (text.isNotEmpty()) {
                                val headingLevel = when {
                                    currentStyle.contains("Heading1", ignoreCase = true) || currentStyle == "Title" -> 1
                                    currentStyle.contains("Heading2", ignoreCase = true) -> 2
                                    currentStyle.contains("Heading3", ignoreCase = true) -> 3
                                    else -> 0
                                }
                                if (headingLevel > 0) {
                                    blocks.add(DocxBlock.Heading(headingLevel, text))
                                } else if (text.startsWith("$$") && text.endsWith("$$") && text.length > 4) {
                                    blocks.add(DocxBlock.Equation(text.removeSurrounding("$$").trim()))
                                } else {
                                    blocks.add(DocxBlock.Paragraph(text, isBold))
                                }
                            }
                            inParagraph = false
                        }
                        "w:tc" -> if (inTableCell) {
                            currentRow.add(formatMathText(cellText.toString().trim()))
                            inTableCell = false
                        }
                        "w:tr" -> if (inTableRow) {
                            if (currentRow.any { it.isNotBlank() }) currentTable.add(currentRow.toList())
                            inTableRow = false
                        }
                        "w:tbl" -> if (inTable) {
                            if (currentTable.isNotEmpty()) {
                                val maxCols = currentTable.maxOf { it.size }
                                val padded = currentTable.map { row ->
                                    if (row.size < maxCols) row + List(maxCols - row.size) { "" } else row
                                }
                                val nonEmptyColIndices = (0 until maxCols).filter { col ->
                                    padded.any { row -> row[col].isNotBlank() }
                                }
                                val normalized = if (nonEmptyColIndices.isNotEmpty()) {
                                    padded.map { row -> nonEmptyColIndices.map { col -> row[col] } }
                                } else {
                                    emptyList()
                                }
                                if (normalized.isNotEmpty()) {
                                    blocks.add(DocxBlock.Table(normalized))
                                }
                            }
                            inTable = false
                        }
                    }
                }
            }
            eventType = parser.next()
        }

        // Append embedded media images at the end if any were extracted
        mediaMap.forEach { (name, imgBytes) ->
            blocks.add(DocxBlock.ImageBlock(imgBytes, name))
        }

        return blocks
    }

    suspend fun checkLatestRelease(): ReleaseInfo? = withContext(Dispatchers.IO) {
        val fromAppReleaseJson = runCatching {
            val json = JSONObject(downloadText(APP_RELEASE_JSON_URL))
            val version = json.optString("version", "")
            val versionCode = json.optInt("versionCode", 0)
            val downloadUrl = json.optString("downloadUrl", "")
            val changelog = json.optString("changelog", "")
            val publishedAt = json.optString("publishedAt", "")

            val isNewer = if (versionCode > 0) {
                versionCode > BuildConfig.VERSION_CODE
            } else {
                version.isNotBlank() && version != BuildConfig.VERSION_NAME
            }
            if (!isNewer) return@withContext null

            val pubMs = try {
                java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", java.util.Locale.US).apply {
                    timeZone = java.util.TimeZone.getTimeZone("UTC")
                }.parse(publishedAt)?.time ?: 0L
            } catch (_: Exception) { 0L }

            val assets = if (downloadUrl.isNotBlank()) {
                listOf(ReleaseAsset(name = "app-release.apk", downloadUrl = downloadUrl))
            } else {
                emptyList()
            }

            ReleaseInfo(
                tagName = version,
                htmlUrl = downloadUrl,
                body = changelog,
                assets = assets,
                publishedAtMs = pubMs
            )
        }.getOrNull()

        if (fromAppReleaseJson != null) return@withContext fromAppReleaseJson

        runCatching {
            val json = JSONObject(downloadText(GITHUB_RELEASE_API))
            val assetsArr = json.optJSONArray("assets")
            val assets = mutableListOf<ReleaseAsset>()
            if (assetsArr != null) {
                for (i in 0 until assetsArr.length()) {
                    val assetObj = assetsArr.optJSONObject(i) ?: continue
                    val name = assetObj.optString("name", "")
                    val downloadUrl = assetObj.optString("browser_download_url", "")
                    if (name.isNotBlank() && downloadUrl.isNotBlank()) {
                        assets.add(
                            ReleaseAsset(
                                name = name,
                                downloadUrl = downloadUrl,
                                sizeBytes = assetObj.optLong("size", 0L)
                            )
                        )
                    }
                }
            }
            val pubStr = json.optString("published_at", json.optString("created_at", ""))
            val pubMs = try {
                java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", java.util.Locale.US).apply {
                    timeZone = java.util.TimeZone.getTimeZone("UTC")
                }.parse(pubStr)?.time ?: 0L
            } catch (_: Exception) { 0L }
            ReleaseInfo(
                tagName = json.optString("name", json.optString("tag_name", "")),
                htmlUrl = json.optString("html_url", ""),
                body = json.optString("body", ""),
                assets = assets,
                publishedAtMs = pubMs
            )
        }.getOrNull()
    }

    private val updateApkFile: File
        get() = File(context.cacheDir, "update.apk")

    fun getCachedUpdateApk(): File? {
        val file = updateApkFile
        return if (file.exists() && file.length() > 0L) file else null
    }

    fun deleteCachedUpdateApk(): Boolean {
        val file = updateApkFile
        return if (file.exists()) file.delete() else false
    }

    suspend fun downloadUpdateApk(
        url: String,
        onProgress: (bytesRead: Long, totalBytes: Long, speedMbps: Double) -> Unit
    ): File = withContext(Dispatchers.IO) {
        val tempFile = File(context.cacheDir, "update.apk.tmp")
        if (tempFile.exists()) tempFile.delete()

        val request = Request.Builder().url(url).build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw Exception("HTTP ${response.code}")
            val body = response.body ?: throw Exception("Empty response body")
            val totalBytes = body.contentLength()

            try {
                body.byteStream().use { input ->
                    tempFile.outputStream().use { output ->
                        val buffer = ByteArray(16 * 1024)
                        var bytesRead = 0L
                        var lastReportTime = System.currentTimeMillis()
                        var lastReportBytes = 0L
                        var currentSpeedMbps = 0.0

                        onProgress(0L, totalBytes, 0.0)

                        while (true) {
                            val read = input.read(buffer)
                            if (read == -1) break
                            output.write(buffer, 0, read)
                            bytesRead += read

                            val now = System.currentTimeMillis()
                            val elapsedMs = now - lastReportTime
                            if (elapsedMs >= 250L) {
                                val deltaBytes = bytesRead - lastReportBytes
                                currentSpeedMbps = (deltaBytes / (1024.0 * 1024.0)) / (elapsedMs / 1000.0)
                                lastReportTime = now
                                lastReportBytes = bytesRead
                                onProgress(bytesRead, totalBytes, currentSpeedMbps)
                            }
                        }

                        output.flush()
                        onProgress(bytesRead, totalBytes, currentSpeedMbps)
                    }
                }

                val targetFile = updateApkFile
                if (targetFile.exists()) targetFile.delete()
                if (!tempFile.renameTo(targetFile)) {
                    tempFile.copyTo(targetFile, overwrite = true)
                    tempFile.delete()
                }
                targetFile
            } catch (e: Exception) {
                if (tempFile.exists()) tempFile.delete()
                throw e
            }
        }
    }

    private fun formatMathText(raw: String): String {
        return formatMathUnicode(raw)
    }

    private fun defaultPracticeMcqs(): List<McqQuestion> = listOf(
        McqQuestion(
            id = "mcq_1",
            chapterTitle = "Microeconomics: Demand & Supply",
            question = "When the price of a substitute good increases, what happens to the demand curve for the original good?",
            options = listOf(
                "Shifts to the right",
                "Shifts to the left",
                "Movement along the same curve",
                "Becomes perfectly inelastic"
            ),
            correctIndex = 0,
            explanation = "Higher price of a substitute makes the original good relatively cheaper, increasing its demand (rightward shift)."
        ),
        McqQuestion(
            id = "mcq_2",
            chapterTitle = "Macroeconomics: National Income",
            question = "Which of the following is included in GDP at Market Price?",
            options = listOf(
                "Transfer payments",
                "Intermediate goods",
                "Final goods and services produced domestically",
                "Sale of second-hand goods"
            ),
            correctIndex = 2,
            explanation = "GDP measures the market value of all final goods and services produced within domestic territory in a given period."
        ),
        McqQuestion(
            id = "mcq_3",
            chapterTitle = "Monetary Economics",
            question = "An increase in the Cash Reserve Ratio (CRR) by the central bank leads to:",
            options = listOf(
                "Increase in money supply",
                "Decrease in commercial banks' lending capacity",
                "Decrease in interest rates",
                "Higher fiscal deficit"
            ),
            correctIndex = 1,
            explanation = "Higher CRR requires banks to hold more reserves, reducing funds available for credit creation."
        )
    )
}

fun formatMathUnicode(raw: String): String {
    if (raw.isBlank()) return raw
    var s = raw
        .replace("$$", "")
        .replace("$", "")
        .replace("\\(", "")
        .replace("\\)", "")
        .replace("\\[", "")
        .replace("\\]", "")
        .replace("\\alpha", "α")
        .replace("\\beta", "β")
        .replace("\\gamma", "γ")
        .replace("\\delta", "δ")
        .replace("\\Delta", "Δ")
        .replace("\\epsilon", "ε")
        .replace("\\varepsilon", "ε")
        .replace("\\eta", "η")
        .replace("\\theta", "θ")
        .replace("\\lambda", "λ")
        .replace("\\mu", "μ")
        .replace("\\pi", "π")
        .replace("\\rho", "ρ")
        .replace("\\sigma", "σ")
        .replace("\\Sigma", "Σ")
        .replace("\\tau", "τ")
        .replace("\\phi", "φ")
        .replace("\\omega", "ω")
        .replace("\\Omega", "Ω")
        .replace("\\sum", "∑")
        .replace("\\prod", "∏")
        .replace("\\int", "∫")
        .replace("\\times", "×")
        .replace("\\cdot", "·")
        .replace("\\div", "÷")
        .replace("\\pm", "±")
        .replace("\\leq", "≤")
        .replace("\\le", "≤")
        .replace("\\geq", "≥")
        .replace("\\ge", "≥")
        .replace("\\neq", "≠")
        .replace("\\ne", "≠")
        .replace("\\approx", "≈")
        .replace("\\equiv", "≡")
        .replace("\\propto", "∝")
        .replace("\\rightarrow", "→")
        .replace("\\to", "→")
        .replace("\\leftarrow", "←")
        .replace("\\Rightarrow", "⇒")
        .replace("\\infty", "∞")
        .replace("\\partial", "∂")
        .replace("\\in", "∈")
        .replace("\\forall", "∀")
        .replace("\\exists", "∃")
        .replace(Regex("""\\(?:text|mathrm|mathbf|mathit)\{([^}]+)\}"""), "$1")
        .replace(Regex("""\\frac\{([^}]+)\}\{([^}]+)\}"""), "($1) / ($2)")
        .replace(Regex("""\\sqrt\{([^}]+)\}"""), "√($1)")
        .replace(Regex("""\\(?:overline|bar)\{([^}]+)\}"""), "$1\u0304")
        .replace(Regex("""\^\{([^}]+)\}""")) { match ->
            match.groupValues[1].map { ch ->
                when (ch) {
                    '0' -> '⁰'; '1' -> '¹'; '2' -> '²'; '3' -> '³'; '4' -> '⁴'
                    '5' -> '⁵'; '6' -> '⁶'; '7' -> '⁷'; '8' -> '⁸'; '9' -> '⁹'
                    '+' -> '⁺'; '-' -> '⁻'; 'n' -> 'ⁿ'; 'i' -> 'ⁱ'
                    else -> ch
                }
            }.joinToString("")
        }
        .replace(Regex("""_\{([^}]+)\}""")) { match ->
            match.groupValues[1].map { ch ->
                when (ch) {
                    '0' -> '₀'; '1' -> '₁'; '2' -> '₂'; '3' -> '₃'; '4' -> '₄'
                    '5' -> '₅'; '6' -> '₆'; '7' -> '₇'; '8' -> '₈'; '9' -> '₉'
                    '+' -> '₊'; '-' -> '₋'; 'p' -> 'ₚ'; 'i' -> 'ᵢ'; 'j' -> 'ⱼ'
                    else -> ch
                }
            }.joinToString("")
        }
        .replace("^0", "⁰").replace("^1", "¹").replace("^2", "²").replace("^3", "³")
        .replace("^4", "⁴").replace("^5", "⁵").replace("^6", "⁶").replace("^7", "⁷")
        .replace("^8", "⁸").replace("^9", "⁹").replace("^*", "*")
        .replace("_0", "₀").replace("_1", "₁").replace("_2", "₂").replace("_3", "₃")
        .replace("_4", "₄").replace("_5", "₅").replace("_6", "₆").replace("_7", "₇")
        .replace("_8", "₈").replace("_9", "₉").replace("_p", "ₚ")
    return s
}
