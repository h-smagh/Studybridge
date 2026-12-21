package com.example.viewmodel

import android.content.Context
import android.net.Uri
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.AiSynthesisService
import com.example.data.StudyRepository
import com.example.model.ChatMessage
import com.example.model.Flashcard
import com.example.model.ImportMethod
import com.example.model.NoteSource
import com.example.model.StudyNote
import com.example.model.SynthesisFocus
import com.example.model.SynthesisGuide
import com.example.model.SynthesisJobState
import com.example.model.UiState
import com.example.model.detectSourceHint
import com.example.util.decodeScaledBitmapFromUri
import com.example.util.getFileDisplayName
import com.example.util.readPdfBytesFromUri
import com.example.util.readTextFromUri
import com.google.firebase.ai.type.Content
import com.google.firebase.ai.type.content
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.util.UUID

private const val TAG = "StudyViewModel"

class StudyViewModel(
    private val repository: StudyRepository,
    private val aiService: AiSynthesisService
) : ViewModel() {

    val notesState: StateFlow<UiState<List<StudyNote>>> = repository.observeNotes()
        .map<List<StudyNote>, UiState<List<StudyNote>>> { UiState.Success(it) }
        .catch { error ->
            val firestoreError = generateSequence(error) { it.cause }
                .filterIsInstance<FirebaseFirestoreException>()
                .firstOrNull()
            if (firestoreError == null && error is CancellationException) throw error
            val rootError = firestoreError ?: error
            emit(UiState.Error(rootError.message ?: "Failed to sync study notes."))
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000L),
            initialValue = UiState.Loading
        )

    val synthesesState: StateFlow<UiState<List<SynthesisGuide>>> = repository.observeSyntheses()
        .map<List<SynthesisGuide>, UiState<List<SynthesisGuide>>> { UiState.Success(it) }
        .catch { error ->
            val firestoreError = generateSequence(error) { it.cause }
                .filterIsInstance<FirebaseFirestoreException>()
                .firstOrNull()
            if (firestoreError == null && error is CancellationException) throw error
            val rootError = firestoreError ?: error
            emit(UiState.Error(rootError.message ?: "Failed to sync synthesis guides."))
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000L),
            initialValue = UiState.Loading
        )

    private val _selectedNoteIds = MutableStateFlow<Set<String>>(emptySet())
    val selectedNoteIds: StateFlow<Set<String>> = _selectedNoteIds.asStateFlow()

    private val _sourceFilter = MutableStateFlow<NoteSource?>(null)
    val sourceFilter: StateFlow<NoteSource?> = _sourceFilter.asStateFlow()

    private val _searchQuery = MutableStateFlow("")
    val searchQuery: StateFlow<String> = _searchQuery.asStateFlow()

    private val _synthesisFocus = MutableStateFlow(SynthesisFocus.BALANCED)
    val synthesisFocus: StateFlow<SynthesisFocus> = _synthesisFocus.asStateFlow()

    private val _customInstruction = MutableStateFlow("")
    val customInstruction: StateFlow<String> = _customInstruction.asStateFlow()

    private val _synthesisJob = MutableStateFlow<SynthesisJobState>(SynthesisJobState.Idle)
    val synthesisJob: StateFlow<SynthesisJobState> = _synthesisJob.asStateFlow()

    private val _importBusyMessage = MutableStateFlow<String?>(null)
    val importBusyMessage: StateFlow<String?> = _importBusyMessage.asStateFlow()

    private val _snackbarMessage = MutableStateFlow<String?>(null)
    val snackbarMessage: StateFlow<String?> = _snackbarMessage.asStateFlow()

    // Per-guide tutor chat state
    private val _activeChatGuideId = MutableStateFlow<String?>(null)
    private val _chatMessages = MutableStateFlow<List<ChatMessage>>(emptyList())
    val chatMessages: StateFlow<List<ChatMessage>> = _chatMessages.asStateFlow()
    private val _chatBusy = MutableStateFlow(false)
    val chatBusy: StateFlow<Boolean> = _chatBusy.asStateFlow()
    private val _chatError = MutableStateFlow<String?>(null)
    val chatError: StateFlow<String?> = _chatError.asStateFlow()
    private val chatHistory = mutableListOf<Content>()

    fun clearSnackbar() {
        _snackbarMessage.value = null
    }

    fun showMessage(message: String) {
        _snackbarMessage.value = message
    }

    fun setSourceFilter(source: NoteSource?) {
        _sourceFilter.value = source
    }

    fun setSearchQuery(query: String) {
        _searchQuery.value = query
    }

    fun toggleNoteSelection(noteId: String) {
        _selectedNoteIds.value = _selectedNoteIds.value.toMutableSet().apply {
            if (contains(noteId)) remove(noteId) else add(noteId)
        }
    }

    fun selectNotes(ids: Set<String>) {
        _selectedNoteIds.value = ids
    }

    fun clearSelection() {
        _selectedNoteIds.value = emptySet()
    }

    fun setSynthesisFocus(focus: SynthesisFocus) {
        _synthesisFocus.value = focus
    }

    fun setCustomInstruction(text: String) {
        _customInstruction.value = text
    }

    fun resetSynthesisJob() {
        _synthesisJob.value = SynthesisJobState.Idle
    }

    fun saveNewNote(
        title: String,
        content: String,
        source: NoteSource,
        topic: String,
        importMethod: ImportMethod,
        onSaved: (String) -> Unit = {}
    ) {
        viewModelScope.launch {
            if (content.isBlank()) {
                _snackbarMessage.value = "Please enter or paste some note text."
                return@launch
            }
            val result = repository.addNote(
                title = title,
                content = content,
                source = source,
                topic = topic,
                importMethod = importMethod
            )
            result.onSuccess { id ->
                _snackbarMessage.value = "Imported into ${source.label}."
                _selectedNoteIds.value = _selectedNoteIds.value + id
                onSaved(id)
            }.onFailure { err ->
                _snackbarMessage.value = err.localizedMessage ?: "Could not save note."
            }
        }
    }

    fun updateExistingNote(
        noteId: String,
        title: String,
        content: String,
        source: NoteSource,
        topic: String,
        onDone: () -> Unit = {}
    ) {
        viewModelScope.launch {
            val result = repository.updateNote(noteId, title, content, source, topic)
            result.onSuccess {
                _snackbarMessage.value = "Note updated."
                onDone()
            }.onFailure { err ->
                _snackbarMessage.value = err.localizedMessage ?: "Failed to update note."
            }
        }
    }

    fun deleteNote(noteId: String) {
        viewModelScope.launch {
            val result = repository.deleteNote(noteId)
            result.onSuccess {
                _selectedNoteIds.value = _selectedNoteIds.value - noteId
                _snackbarMessage.value = "Note deleted."
            }.onFailure { err ->
                _snackbarMessage.value = err.localizedMessage ?: "Failed to delete note."
            }
        }
    }

    fun loadSamplePack() {
        viewModelScope.launch {
            _importBusyMessage.value = "Adding sample Samsung Notes & NotebookLM pack…"
            val result = repository.loadSampleStudyPack()
            _importBusyMessage.value = null
            result.onSuccess { (samsungId, notebookId) ->
                _selectedNoteIds.value = setOf(samsungId, notebookId)
                _snackbarMessage.value = "Loaded 2 sample notes — ready to synthesize!"
            }.onFailure { err ->
                _snackbarMessage.value = err.localizedMessage ?: "Could not load sample notes."
            }
        }
    }

    fun importFilesFromUris(
        context: Context,
        uris: List<Uri>,
        overrideSource: NoteSource? = null,
        topic: String = "General"
    ) {
        if (uris.isEmpty()) return
        val appContext = context.applicationContext
        viewModelScope.launch {
            var importedCount = 0
            val newlyAddedIds = mutableSetOf<String>()
            try {
                for ((index, uri) in uris.withIndex()) {
                    val fileName = getFileDisplayName(appContext, uri)
                    val mime = appContext.contentResolver.getType(uri).orEmpty().lowercase()
                    val label = if (uris.size > 1) "(${index + 1}/${uris.size}) " else ""

                    when {
                        mime.startsWith("image/") -> {
                            _importBusyMessage.value = "${label}Transcribing handwritten page with AI…"
                            val bitmap = decodeScaledBitmapFromUri(appContext, uri)
                            val source = overrideSource ?: NoteSource.SAMSUNG_NOTES
                            val extracted = aiService.extractNoteFromImage(bitmap, source.label)
                            if (extracted.content.isBlank()) {
                                throw IllegalStateException("No readable text found in $fileName.")
                            }
                            repository.addNote(
                                title = extracted.title.ifBlank { fileName },
                                content = extracted.content,
                                source = source,
                                topic = if (topic == "General") extracted.topic else topic,
                                importMethod = ImportMethod.PHOTO_SCAN
                            ).onSuccess {
                                newlyAddedIds.add(it)
                                importedCount++
                            }.getOrThrow()
                        }

                        mime == "application/pdf" || fileName.endsWith(".pdf", ignoreCase = true) -> {
                            _importBusyMessage.value = "${label}Reading PDF with AI…"
                            val pdfBytes = readPdfBytesFromUri(appContext, uri)
                            val source = overrideSource ?: detectSourceHint("", fileName)
                            val extracted = aiService.extractNoteFromPdf(pdfBytes, fileName, source.label)
                            if (extracted.content.isBlank()) {
                                throw IllegalStateException("Could not extract study text from $fileName.")
                            }
                            repository.addNote(
                                title = extracted.title.ifBlank { fileName.removeSuffix(".pdf") },
                                content = extracted.content,
                                source = source,
                                topic = if (topic == "General") extracted.topic else topic,
                                importMethod = ImportMethod.PDF_EXTRACT
                            ).onSuccess {
                                newlyAddedIds.add(it)
                                importedCount++
                            }.getOrThrow()
                        }

                        else -> {
                            _importBusyMessage.value = "${label}Importing $fileName…"
                            val text = readTextFromUri(appContext, uri, mime)
                            if (text.isBlank()) {
                                throw IllegalStateException("$fileName is empty.")
                            }
                            val source = overrideSource ?: detectSourceHint(text, fileName)
                            repository.addNote(
                                title = fileName.substringBeforeLast(".").ifBlank { fileName },
                                content = text,
                                source = source,
                                topic = topic,
                                importMethod = ImportMethod.FILE
                            ).onSuccess {
                                newlyAddedIds.add(it)
                                importedCount++
                            }.getOrThrow()
                        }
                    }
                }
                if (newlyAddedIds.isNotEmpty()) {
                    _selectedNoteIds.value = _selectedNoteIds.value + newlyAddedIds
                }
                _snackbarMessage.value = if (importedCount == 1) {
                    "Imported 1 note successfully."
                } else {
                    "Imported $importedCount notes successfully."
                }
            } catch (e: TimeoutCancellationException) {
                Log.e(TAG, "File extraction timed out", e)
                _snackbarMessage.value = "AI file extraction timed out. Try a smaller file or page."
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Import failed", e)
                _snackbarMessage.value = e.localizedMessage ?: "Failed to import file."
            } finally {
                _importBusyMessage.value = null
            }
        }
    }

    fun synthesizeSelectedNotes(allNotes: List<StudyNote>, onGuideCreated: (String) -> Unit) {
        val chosen = allNotes.filter { it.id in _selectedNoteIds.value }
        if (chosen.isEmpty()) {
            _synthesisJob.value = SynthesisJobState.Error("Select at least one note from your Library.")
            return
        }
        viewModelScope.launch {
            _synthesisJob.value = SynthesisJobState.Working("Preparing ${chosen.size} source notes…")
            try {
                val generated = aiService.synthesizeNotes(
                    notes = chosen,
                    focus = _synthesisFocus.value,
                    customInstruction = _customInstruction.value,
                    onStatus = { status ->
                        _synthesisJob.value = SynthesisJobState.Working(status)
                    }
                )
                _synthesisJob.value = SynthesisJobState.Working("Saving unified study guide…")
                val saveResult = repository.saveSynthesis(
                    generated = generated,
                    sourceNotes = chosen,
                    focus = _synthesisFocus.value
                )
                saveResult.onSuccess { guideId ->
                    _customInstruction.value = ""
                    _synthesisJob.value = SynthesisJobState.Success(guideId)
                    onGuideCreated(guideId)
                }.onFailure { err ->
                    _synthesisJob.value = SynthesisJobState.Error(
                        err.localizedMessage ?: "Generated guide, but saving to cloud failed."
                    )
                }
            } catch (e: TimeoutCancellationException) {
                Log.e(TAG, "Synthesis timed out", e)
                _synthesisJob.value = SynthesisJobState.Error(
                    "Synthesis timed out. Try selecting fewer notes or shorter excerpts."
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Synthesis failed", e)
                _synthesisJob.value = SynthesisJobState.Error(
                    e.localizedMessage ?: "AI synthesis failed. Check your connection and try again."
                )
            }
        }
    }

    fun setFlashcardMastered(guide: SynthesisGuide, cardId: String, mastered: Boolean) {
        val updated = guide.flashcards.map { card ->
            if (card.id == cardId) card.copy(mastered = mastered) else card
        }
        viewModelScope.launch {
            repository.updateFlashcards(guide.id, updated).onFailure { err ->
                _snackbarMessage.value = err.localizedMessage ?: "Could not save flashcard progress."
            }
        }
    }

    fun resetAllFlashcards(guide: SynthesisGuide) {
        val reset = guide.flashcards.map { it.copy(mastered = false) }
        viewModelScope.launch {
            repository.updateFlashcards(guide.id, reset).onFailure { err ->
                _snackbarMessage.value = err.localizedMessage ?: "Could not reset flashcards."
            }
        }
    }

    fun recordQuizScore(guide: SynthesisGuide, scorePercent: Int) {
        viewModelScope.launch {
            repository.recordQuizAttempt(
                guideId = guide.id,
                scorePercent = scorePercent,
                previousBest = guide.bestQuizScore,
                previousAttempts = guide.quizAttempts
            ).onFailure { err ->
                _snackbarMessage.value = err.localizedMessage ?: "Could not save quiz score."
            }
        }
    }

    fun renameGuide(guideId: String, newTitle: String, newTopic: String) {
        viewModelScope.launch {
            repository.renameSynthesis(guideId, newTitle, newTopic)
                .onSuccess { _snackbarMessage.value = "Guide renamed." }
                .onFailure { err -> _snackbarMessage.value = err.localizedMessage ?: "Rename failed." }
        }
    }

    fun deleteGuide(guideId: String, onDeleted: () -> Unit = {}) {
        viewModelScope.launch {
            repository.deleteSynthesis(guideId)
                .onSuccess {
                    _snackbarMessage.value = "Study guide deleted."
                    onDeleted()
                }
                .onFailure { err ->
                    _snackbarMessage.value = err.localizedMessage ?: "Failed to delete guide."
                }
        }
    }

    fun bindTutorToGuide(guideId: String) {
        if (_activeChatGuideId.value != guideId) {
            _activeChatGuideId.value = guideId
            _chatMessages.value = emptyList()
            _chatError.value = null
            chatHistory.clear()
        }
    }

    fun sendTutorQuestion(
        guide: SynthesisGuide,
        allNotes: List<StudyNote>,
        question: String
    ) {
        val cleanQuestion = question.trim()
        if (cleanQuestion.isEmpty() || _chatBusy.value) return
        bindTutorToGuide(guide.id)

        val userMsg = ChatMessage(
            id = UUID.randomUUID().toString(),
            isUser = true,
            text = cleanQuestion
        )
        val assistantId = UUID.randomUUID().toString()
        val pendingAssistant = ChatMessage(
            id = assistantId,
            isUser = false,
            text = "",
            isStreaming = true
        )

        _chatMessages.value = _chatMessages.value + userMsg + pendingAssistant
        _chatBusy.value = true
        _chatError.value = null

        val sourceNotes = allNotes.filter { it.id in guide.sourceNoteIds }

        viewModelScope.launch {
            try {
                val reply = aiService.streamTutorReply(
                    guide = guide,
                    sourceNotes = sourceNotes,
                    history = chatHistory.toList(),
                    userMessage = cleanQuestion,
                    onPartialText = { partial ->
                        _chatMessages.value = _chatMessages.value.map { msg ->
                            if (msg.id == assistantId) msg.copy(text = partial, isStreaming = true)
                            else msg
                        }
                    }
                )
                if (reply.isNotBlank()) {
                    chatHistory.add(content("user") { text(cleanQuestion) })
                    chatHistory.add(content("model") { text(reply) })
                    _chatMessages.value = _chatMessages.value.map { msg ->
                        if (msg.id == assistantId) msg.copy(text = reply, isStreaming = false)
                        else msg
                    }
                } else {
                    _chatMessages.value = _chatMessages.value.filterNot { it.id == assistantId }
                    _chatError.value = "Tutor returned an empty reply. Please try again."
                }
            } catch (e: TimeoutCancellationException) {
                Log.e(TAG, "Tutor chat timed out", e)
                _chatMessages.value = _chatMessages.value.filterNot { it.id == assistantId }
                _chatError.value = "Reply timed out. Please ask again."
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Tutor chat failed", e)
                _chatMessages.value = _chatMessages.value.filterNot { it.id == assistantId }
                _chatError.value = e.localizedMessage ?: "Failed to reach AI tutor."
            } finally {
                _chatBusy.value = false
            }
        }
    }
}
