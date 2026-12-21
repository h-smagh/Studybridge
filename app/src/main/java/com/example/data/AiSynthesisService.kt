package com.example.data

import android.graphics.Bitmap
import android.util.Log
import com.example.model.ExtractedNote
import com.example.model.Flashcard
import com.example.model.GeneratedSynthesis
import com.example.model.KeyConcept
import com.example.model.OutlineSection
import com.example.model.QuizQuestion
import com.example.model.StudyNote
import com.example.model.SynthesisFocus
import com.example.model.SynthesisGuide
import com.google.firebase.Firebase
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.Content
import com.google.firebase.ai.type.QuotaExceededException
import com.google.firebase.ai.type.RequestTimeoutException
import com.google.firebase.ai.type.Schema
import com.google.firebase.ai.type.ServerException
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.thinkingConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withTimeout
import org.json.JSONObject

private const val TAG = "AiSynthesisService"
private const val PRIMARY_MODEL = "gemini-4-hydrogen"
private const val FALLBACK_MODEL = "gemini-3.5-flash-lite"
private const val PRIMARY_TIMEOUT_MS = 25_000L
private const val FALLBACK_TIMEOUT_MS = 35_000L

private val TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:429|503|504)\\b")
private val NON_TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:400|401|403)\\b")
private val TRANSIENT_ERROR_PHRASES = listOf(
    "unavailable",
    "overloaded",
    "high demand",
    "resource exhausted",
    "resource_exhausted",
    "quota",
    "rate limit",
    "too many requests",
    "deadline exceeded",
)

class AiSynthesisService {

    private val synthesisSchema = Schema.obj(
        properties = mapOf(
            "title" to Schema.string(description = "Crisp synthesized study guide title"),
            "topic" to Schema.string(description = "Concise subject or course tag, e.g. Biology 101"),
            "executiveSummary" to Schema.string(
                description = "Cohesive 2-4 sentence overview synthesizing all imported sources"
            ),
            "keyConcepts" to Schema.array(
                description = "Key concepts mapped across Samsung Notes and NotebookLM",
                items = Schema.obj(
                    properties = mapOf(
                        "term" to Schema.string(),
                        "explanation" to Schema.string(),
                        "sourceTag" to Schema.enumeration(
                            values = listOf("Samsung Notes", "NotebookLM", "Both", "Other"),
                            description = "Which source app contributed this concept"
                        )
                    )
                )
            ),
            "gapsAndInsights" to Schema.array(
                description = "Discrepancies, missing steps, exam hints, or unique insights revealed by comparing the sources",
                items = Schema.string()
            ),
            "outlineSections" to Schema.array(
                description = "Logical study outline sections",
                items = Schema.obj(
                    properties = mapOf(
                        "heading" to Schema.string(),
                        "bullets" to Schema.array(items = Schema.string())
                    )
                )
            ),
            "flashcards" to Schema.array(
                description = "High-yield active-recall flashcards",
                items = Schema.obj(
                    properties = mapOf(
                        "question" to Schema.string(),
                        "answer" to Schema.string(),
                        "hint" to Schema.string()
                    )
                )
            ),
            "quizQuestions" to Schema.array(
                description = "Multiple-choice practice questions with exactly 4 options",
                items = Schema.obj(
                    properties = mapOf(
                        "question" to Schema.string(),
                        "options" to Schema.array(items = Schema.string()),
                        "correctIndex" to Schema.integer(description = "0-based index of the correct option"),
                        "explanation" to Schema.string()
                    )
                )
            ),
            "audioRecapScript" to Schema.string(
                description = "Friendly, natural 120-200 word spoken audio study recap script suitable for Text-to-Speech"
            )
        )
    )

    private val extractionSchema = Schema.obj(
        properties = mapOf(
            "title" to Schema.string(description = "Short descriptive title for the extracted note"),
            "topic" to Schema.string(description = "Subject or course name"),
            "content" to Schema.string(description = "Clean, faithful structured text transcribed from the document or photo")
        )
    )

    private val synthesisSystemInstruction = content {
        text(
            "You are StudyBridge, an expert academic synthesis coach. You unite a student's personal " +
                "Samsung Notes (lecture thoughts, handwritten S-Pen notes, exam hints) with their NotebookLM " +
                "research outputs (briefing docs, grounded source extracts, FAQs). Always highlight where " +
                "the two sources reinforce each other, resolve contradictions transparently, surface missing " +
                "steps or nuances, and produce clear, exam-ready study materials."
        )
    }

    private val primarySynthesisModel by lazy {
        Firebase.ai.generativeModel(
            modelName = PRIMARY_MODEL,
            systemInstruction = synthesisSystemInstruction,
            generationConfig = generationConfig {
                responseMimeType = "application/json"
                responseSchema = synthesisSchema
                maxOutputTokens = 8192
                thinkingConfig = thinkingConfig { thinkingLevel = ThinkingLevel.LOW }
            }
        )
    }

    private val fallbackSynthesisModel by lazy {
        Firebase.ai.generativeModel(
            modelName = FALLBACK_MODEL,
            systemInstruction = synthesisSystemInstruction,
            generationConfig = generationConfig {
                responseMimeType = "application/json"
                responseSchema = synthesisSchema
                maxOutputTokens = 8192
                thinkingConfig = thinkingConfig { thinkingLevel = ThinkingLevel.MINIMAL }
            }
        )
    }

    private val primaryExtractionModel by lazy {
        Firebase.ai.generativeModel(
            modelName = PRIMARY_MODEL,
            generationConfig = generationConfig {
                responseMimeType = "application/json"
                responseSchema = extractionSchema
                maxOutputTokens = 4096
                thinkingConfig = thinkingConfig { thinkingLevel = ThinkingLevel.LOW }
            }
        )
    }

    private val fallbackExtractionModel by lazy {
        Firebase.ai.generativeModel(
            modelName = FALLBACK_MODEL,
            generationConfig = generationConfig {
                responseMimeType = "application/json"
                responseSchema = extractionSchema
                maxOutputTokens = 4096
                thinkingConfig = thinkingConfig { thinkingLevel = ThinkingLevel.MINIMAL }
            }
        )
    }

    private fun buildTutorModel(modelName: String, level: ThinkingLevel, systemText: String): GenerativeModel =
        Firebase.ai.generativeModel(
            modelName = modelName,
            systemInstruction = content { text(systemText) },
            generationConfig = generationConfig {
                maxOutputTokens = 2048
                thinkingConfig = thinkingConfig { thinkingLevel = level }
            }
        )

    private fun isTransientFailure(e: Exception): Boolean {
        if (e is RequestTimeoutException || e is QuotaExceededException) return true
        if (e is ServerException) {
            val msg = e.message.orEmpty().lowercase()
            if ("app check" in msg || NON_TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(msg)) {
                return false
            }
            return TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(msg) ||
                TRANSIENT_ERROR_PHRASES.any { it in msg }
        }
        return false
    }

    private suspend fun <T> runWithFallback(
        primary: GenerativeModel,
        fallback: GenerativeModel,
        block: suspend (GenerativeModel) -> T
    ): T {
        try {
            return withTimeout(PRIMARY_TIMEOUT_MS) { block(primary) }
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            Log.w(TAG, "Primary model timed out after ${PRIMARY_TIMEOUT_MS}ms; failing over", e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!isTransientFailure(e)) throw e
            Log.w(TAG, "Primary model hit transient failure; failing over", e)
        }
        return withTimeout(FALLBACK_TIMEOUT_MS) { block(fallback) }
    }

    suspend fun synthesizeNotes(
        notes: List<StudyNote>,
        focus: SynthesisFocus,
        customInstruction: String,
        onStatus: (String) -> Unit
    ): GeneratedSynthesis {
        require(notes.isNotEmpty()) { "Select at least one note to synthesize." }

        val sourcesBlock = buildString {
            notes.forEachIndexed { index, note ->
                appendLine("=== SOURCE ${index + 1}: [${note.parsedSource.label}] ${note.title} (Topic: ${note.topic}) ===")
                appendLine(note.content.take(16_000))
                appendLine()
            }
        }

        val prompt = buildString {
            appendLine("Focus preset: ${focus.label}")
            appendLine("Directive: ${focus.promptDirective}")
            if (customInstruction.isNotBlank()) {
                appendLine("Student's custom request: ${customInstruction.trim()}")
            }
            appendLine()
            appendLine("Synthesize the following study notes into a single unified guide. Explicitly compare Samsung Notes vs NotebookLM where both exist. Tag each key concept with 'Samsung Notes', 'NotebookLM', 'Both', or 'Other'.")
            appendLine()
            append(sourcesBlock)
        }

        onStatus("Connecting notes across sources…")
        val rawJson = runWithFallback(primarySynthesisModel, fallbackSynthesisModel) { model ->
            val buffer = StringBuilder()
            var announcedDraft = false
            model.generateContentStream(prompt).collect { chunk ->
                val delta = chunk.text
                if (!delta.isNullOrEmpty()) {
                    buffer.append(delta)
                    if (!announcedDraft) {
                        announcedDraft = true
                        onStatus("Building guide, flashcards & quiz…")
                    }
                }
            }
            buffer.toString()
        }

        if (rawJson.isBlank()) {
            throw IllegalStateException("AI returned an empty synthesis response. Please try again.")
        }

        return parseSynthesisJson(rawJson, notes.first().topic)
    }

    suspend fun extractNoteFromImage(
        bitmap: Bitmap,
        sourceHint: String
    ): ExtractedNote {
        val prompt = content {
            image(bitmap)
            text(
                "Transcribe and structure this study page image (hint: $sourceHint). " +
                    "Preserve formulas, bullets, exam emphasis, and handwritten annotations faithfully. " +
                    "Provide a short descriptive title and subject topic."
            )
        }

        val rawJson = runWithFallback(primaryExtractionModel, fallbackExtractionModel) { model ->
            val buffer = StringBuilder()
            model.generateContentStream(prompt).collect { chunk ->
                buffer.append(chunk.text.orEmpty())
            }
            buffer.toString()
        }

        if (rawJson.isBlank()) {
            throw IllegalStateException("Could not extract text from this image.")
        }
        return parseExtractionJson(rawJson, "Scanned Note")
    }

    suspend fun extractNoteFromPdf(
        pdfBytes: ByteArray,
        fileName: String,
        sourceHint: String
    ): ExtractedNote {
        val prompt = content {
            inlineData(pdfBytes, "application/pdf")
            text(
                "Extract clean, study-ready structured notes from this PDF named '$fileName' " +
                    "(origin hint: $sourceHint). Preserve headings, key definitions, numbers, and " +
                    "conclusions accurately without inventing information. Suggest a concise title and topic."
            )
        }

        val rawJson = runWithFallback(primaryExtractionModel, fallbackExtractionModel) { model ->
            val buffer = StringBuilder()
            model.generateContentStream(prompt).collect { chunk ->
                buffer.append(chunk.text.orEmpty())
            }
            buffer.toString()
        }

        if (rawJson.isBlank()) {
            throw IllegalStateException("Could not extract text from this PDF.")
        }
        return parseExtractionJson(rawJson, fileName.removeSuffix(".pdf"))
    }

    suspend fun streamTutorReply(
        guide: SynthesisGuide,
        sourceNotes: List<StudyNote>,
        history: List<Content>,
        userMessage: String,
        onPartialText: (String) -> Unit
    ): String {
        val contextSummary = buildString {
            appendLine("You are StudyBridge Tutor answering a student's question using ONLY their synthesized guide and source notes.")
            appendLine("Be encouraging, concise, and clear. Reference whether a detail came from Samsung Notes or NotebookLM when relevant.")
            appendLine()
            appendLine("GUIDE TITLE: ${guide.title} (Topic: ${guide.topic})")
            appendLine("SUMMARY: ${guide.executiveSummary}")
            if (guide.gapsAndInsights.isNotEmpty()) {
                appendLine("GAPS & INSIGHTS:")
                guide.gapsAndInsights.forEach { appendLine("- $it") }
            }
            if (guide.keyConcepts.isNotEmpty()) {
                appendLine("KEY CONCEPTS:")
                guide.keyConcepts.take(20).forEach {
                    appendLine("- ${it.term} [${it.sourceTag}]: ${it.explanation}")
                }
            }
            if (sourceNotes.isNotEmpty()) {
                appendLine()
                appendLine("ORIGINAL SOURCE EXCERPTS:")
                sourceNotes.take(4).forEach { note ->
                    appendLine("[${note.parsedSource.label} — ${note.title}]: ${note.content.take(3000)}")
                }
            }
        }

        val primaryTutor = buildTutorModel(PRIMARY_MODEL, ThinkingLevel.LOW, contextSummary)
        val fallbackTutor = buildTutorModel(FALLBACK_MODEL, ThinkingLevel.MINIMAL, contextSummary)

        return runWithFallback(primaryTutor, fallbackTutor) { model ->
            val chat = model.startChat(history = history)
            val buffer = StringBuilder()
            chat.sendMessageStream(userMessage).collect { chunk ->
                val delta = chunk.text
                if (!delta.isNullOrEmpty()) {
                    buffer.append(delta)
                    onPartialText(buffer.toString())
                }
            }
            buffer.toString()
        }
    }

    private fun parseSynthesisJson(rawJson: String, fallbackTopic: String): GeneratedSynthesis {
        val json = JSONObject(rawJson)
        val title = json.optString("title", "Unified Study Guide").ifBlank { "Unified Study Guide" }
        val topic = json.optString("topic", fallbackTopic).ifBlank { fallbackTopic }
        val summary = json.optString("executiveSummary", "").ifBlank {
            "Unified study guide combining your selected notes."
        }

        val conceptsArr = json.optJSONArray("keyConcepts")
        val concepts = buildList {
            if (conceptsArr != null) {
                for (i in 0 until conceptsArr.length()) {
                    val obj = conceptsArr.optJSONObject(i) ?: continue
                    val term = obj.optString("term").trim()
                    val exp = obj.optString("explanation").trim()
                    if (term.isNotEmpty() && exp.isNotEmpty()) {
                        add(
                            KeyConcept(
                                term = term,
                                explanation = exp,
                                sourceTag = obj.optString("sourceTag", "Both")
                            )
                        )
                    }
                }
            }
        }

        val gapsArr = json.optJSONArray("gapsAndInsights")
        val gaps = buildList {
            if (gapsArr != null) {
                for (i in 0 until gapsArr.length()) {
                    val line = gapsArr.optString(i).trim()
                    if (line.isNotEmpty()) add(line)
                }
            }
        }

        val outlineArr = json.optJSONArray("outlineSections")
        val outline = buildList {
            if (outlineArr != null) {
                for (i in 0 until outlineArr.length()) {
                    val obj = outlineArr.optJSONObject(i) ?: continue
                    val heading = obj.optString("heading").trim()
                    val bulletsArr = obj.optJSONArray("bullets")
                    val bullets = buildList {
                        if (bulletsArr != null) {
                            for (j in 0 until bulletsArr.length()) {
                                val b = bulletsArr.optString(j).trim()
                                if (b.isNotEmpty()) add(b)
                            }
                        }
                    }
                    if (heading.isNotEmpty()) add(OutlineSection(heading, bullets))
                }
            }
        }

        val cardsArr = json.optJSONArray("flashcards")
        val flashcards = buildList {
            if (cardsArr != null) {
                for (i in 0 until cardsArr.length()) {
                    val obj = cardsArr.optJSONObject(i) ?: continue
                    val q = obj.optString("question").trim()
                    val a = obj.optString("answer").trim()
                    if (q.isNotEmpty() && a.isNotEmpty()) {
                        add(
                            Flashcard(
                                id = "fc_${i + 1}",
                                question = q,
                                answer = a,
                                hint = obj.optString("hint").trim(),
                                mastered = false
                            )
                        )
                    }
                }
            }
        }

        val quizArr = json.optJSONArray("quizQuestions")
        val quiz = buildList {
            if (quizArr != null) {
                for (i in 0 until quizArr.length()) {
                    val obj = quizArr.optJSONObject(i) ?: continue
                    val q = obj.optString("question").trim()
                    val optsArr = obj.optJSONArray("options")
                    val opts = buildList {
                        if (optsArr != null) {
                            for (j in 0 until optsArr.length()) {
                                val opt = optsArr.optString(j).trim()
                                if (opt.isNotEmpty()) add(opt)
                            }
                        }
                    }
                    if (q.isNotEmpty() && opts.size >= 2) {
                        val correct = obj.optInt("correctIndex", 0).coerceIn(0, opts.lastIndex)
                        add(
                            QuizQuestion(
                                question = q,
                                options = opts,
                                correctIndex = correct.toLong(),
                                explanation = obj.optString("explanation").trim()
                            )
                        )
                    }
                }
            }
        }

        val audioScript = json.optString("audioRecapScript", summary)

        return GeneratedSynthesis(
            title = title,
            topic = topic,
            executiveSummary = summary,
            keyConcepts = concepts,
            gapsAndInsights = gaps,
            outlineSections = outline,
            flashcards = flashcards,
            quizQuestions = quiz,
            audioRecapScript = audioScript
        )
    }

    private fun parseExtractionJson(rawJson: String, fallbackTitle: String): ExtractedNote {
        val json = JSONObject(rawJson)
        return ExtractedNote(
            title = json.optString("title", fallbackTitle).ifBlank { fallbackTitle },
            topic = json.optString("topic", "General").ifBlank { "General" },
            content = json.optString("content", "").trim()
        )
    }
}
