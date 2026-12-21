package com.example.model

import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp

enum class NoteSource(val label: String, val shortLabel: String) {
    SAMSUNG_NOTES("Samsung Notes", "Samsung"),
    NOTEBOOK_LM("NotebookLM", "NotebookLM"),
    OTHER("Other", "Other");

    companion object {
        fun fromRaw(raw: String): NoteSource =
            enumValues<NoteSource>().firstOrNull { it.name == raw } ?: OTHER
    }
}

enum class ImportMethod(val label: String) {
    PASTE("Pasted"),
    FILE("File"),
    SHARE("Shared"),
    PHOTO_SCAN("Photo scan"),
    PDF_EXTRACT("PDF"),
    SAMPLE("Sample");

    companion object {
        fun fromRaw(raw: String): ImportMethod =
            enumValues<ImportMethod>().firstOrNull { it.name == raw } ?: PASTE
    }
}

enum class SynthesisFocus(val label: String, val description: String, val promptDirective: String) {
    BALANCED(
        label = "Balanced Guide",
        description = "Summary, outline, gaps, cards & quiz",
        promptDirective = "Create a balanced exam study guide uniting lecture notes and research briefings with clear structure, 8 flashcards, and 5 quiz questions."
    ),
    COMPARE_GAPS(
        label = "Compare & Gaps",
        description = "Highlight differences & missing details",
        promptDirective = "Emphasize comparing sources side by side: pinpoint contradictions, omissions, unique insights from Samsung Notes vs NotebookLM, and 6 probing flashcards."
    ),
    CHEAT_SHEET(
        label = "Cheat Sheet",
        description = "Ultra-concise cram reference",
        promptDirective = "Produce a high-density rapid-review cheat sheet: crisp formulas, definitions, key takeaways, 6 fast flashcards, and 4 quick self-check questions."
    ),
    FLASHCARDS(
        label = "Flashcard Heavy",
        description = "Maximum active-recall deck",
        promptDirective = "Prioritize active recall: produce 12 distinct, high-yield flashcards covering nuanced facts across all sources, plus a concise summary and 5 tricky quiz questions."
    );

    companion object {
        fun fromRaw(raw: String): SynthesisFocus =
            enumValues<SynthesisFocus>().firstOrNull { it.name == raw } ?: BALANCED
    }
}

@Keep
@IgnoreExtraProperties
data class StudyNote(
    @DocumentId val id: String = "",
    val userId: String = "",
    val title: String = "",
    val content: String = "",
    val source: String = NoteSource.SAMSUNG_NOTES.name,
    val topic: String = "General",
    val importMethod: String = ImportMethod.PASTE.name,
    val wordCount: Long = 0L,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    val parsedSource: NoteSource get() = NoteSource.fromRaw(source)
    val parsedImportMethod: ImportMethod get() = ImportMethod.fromRaw(importMethod)
}

@Keep
@IgnoreExtraProperties
data class KeyConcept(
    val term: String = "",
    val explanation: String = "",
    val sourceTag: String = "Both"
)

@Keep
@IgnoreExtraProperties
data class OutlineSection(
    val heading: String = "",
    val bullets: List<String> = emptyList()
)

@Keep
@IgnoreExtraProperties
data class Flashcard(
    val id: String = "",
    val question: String = "",
    val answer: String = "",
    val hint: String = "",
    val mastered: Boolean = false
)

@Keep
@IgnoreExtraProperties
data class QuizQuestion(
    val question: String = "",
    val options: List<String> = emptyList(),
    val correctIndex: Long = 0L,
    val explanation: String = ""
)

@Keep
@IgnoreExtraProperties
data class SynthesisGuide(
    @DocumentId val id: String = "",
    val userId: String = "",
    val title: String = "",
    val topic: String = "General",
    val focusMode: String = SynthesisFocus.BALANCED.name,
    val sourceNoteIds: List<String> = emptyList(),
    val sourceNoteTitles: List<String> = emptyList(),
    val hasSamsungSource: Boolean = false,
    val hasNotebookSource: Boolean = false,
    val executiveSummary: String = "",
    val keyConcepts: List<KeyConcept> = emptyList(),
    val gapsAndInsights: List<String> = emptyList(),
    val outlineSections: List<OutlineSection> = emptyList(),
    val flashcards: List<Flashcard> = emptyList(),
    val quizQuestions: List<QuizQuestion> = emptyList(),
    val audioRecapScript: String = "",
    val bestQuizScore: Long = 0L,
    val quizAttempts: Long = 0L,
    val masteredCardCount: Long = 0L,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    val parsedFocus: SynthesisFocus get() = SynthesisFocus.fromRaw(focusMode)
}

data class GeneratedSynthesis(
    val title: String,
    val topic: String,
    val executiveSummary: String,
    val keyConcepts: List<KeyConcept>,
    val gapsAndInsights: List<String>,
    val outlineSections: List<OutlineSection>,
    val flashcards: List<Flashcard>,
    val quizQuestions: List<QuizQuestion>,
    val audioRecapScript: String
)

data class ExtractedNote(
    val title: String,
    val topic: String,
    val content: String
)

data class ChatMessage(
    val id: String,
    val isUser: Boolean,
    val text: String,
    val isStreaming: Boolean = false
)

data class PendingSharedImport(
    val title: String = "",
    val text: String = "",
    val suggestedSource: NoteSource = NoteSource.SAMSUNG_NOTES,
    val importMethod: ImportMethod = ImportMethod.SHARE
)

sealed interface UiState<out T> {
    data object Loading : UiState<Nothing>
    data class Success<T>(val data: T) : UiState<T>
    data class Error(val message: String) : UiState<Nothing>
}

sealed interface SynthesisJobState {
    data object Idle : SynthesisJobState
    data class Working(val statusMessage: String) : SynthesisJobState
    data class Success(val guideId: String) : SynthesisJobState
    data class Error(val message: String) : SynthesisJobState
}

fun countWords(text: String): Int =
    text.trim().split(Regex("\\s+")).count { it.isNotBlank() }

fun detectSourceHint(text: String, fileName: String = ""): NoteSource {
    val combined = "$fileName\n$text".lowercase()
    return when {
        combined.contains("notebooklm") ||
            combined.contains("briefing doc") ||
            combined.contains("audio overview") ||
            combined.contains("study guide") && combined.contains("sources") ||
            combined.contains("frequently asked questions") && combined.contains("glossary") -> NoteSource.NOTEBOOK_LM
        combined.contains("samsung notes") ||
            combined.contains("sdoc") ||
            combined.contains("lecture") ||
            combined.contains("week ") -> NoteSource.SAMSUNG_NOTES
        else -> NoteSource.SAMSUNG_NOTES
    }
}
