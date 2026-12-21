package com.example

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.LibraryBooks
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.School
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.LibraryBooks
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.School
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.credentials.CredentialManager
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.core.configureAppCheck
import com.example.core.performSignOut
import com.example.data.AiSynthesisService
import com.example.data.StudyRepository
import com.example.model.ImportMethod
import com.example.model.NoteSource
import com.example.model.PendingSharedImport
import com.example.model.StudyNote
import com.example.model.UiState
import com.example.ui.components.NoteEditorBottomSheet
import com.example.ui.screens.AuthScreen
import com.example.ui.screens.LibraryScreen
import com.example.ui.screens.ProfileScreen
import com.example.ui.screens.StudyHubScreen
import com.example.ui.screens.SynthesisDetailScreen
import com.example.ui.screens.SynthesizeScreen
import com.example.ui.theme.StudyBridgeTheme
import com.example.util.ParsedShareIntent
import com.example.util.parseShareIntent
import com.example.viewmodel.StudyViewModel
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.FirebaseFirestore

private enum class StudyTab(
    val label: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector
) {
    LIBRARY("Library", Icons.Filled.LibraryBooks, Icons.Outlined.LibraryBooks),
    SYNTHESIZE("Synthesize", Icons.Filled.AutoAwesome, Icons.Outlined.AutoAwesome),
    STUDY("Study", Icons.Filled.School, Icons.Outlined.School),
    PROFILE("Profile", Icons.Filled.Person, Icons.Outlined.Person)
}

class MainActivity : ComponentActivity() {

    private var pendingShareState = mutableStateOf<ParsedShareIntent?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // Step 1: Configure App Check with launch intent before UI, ViewModels, or Firebase calls
        configureAppCheck(this, intent)

        enableEdgeToEdge()
        handleIncomingShareIntent(intent)

        setContent {
            StudyBridgeTheme {
                StudyBridgeRoot(
                    pendingShare = pendingShareState.value,
                    onConsumeShare = { pendingShareState.value = null }
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncomingShareIntent(intent)
    }

    private fun handleIncomingShareIntent(intent: Intent?) {
        val parsed = parseShareIntent(intent)
        if (parsed.pendingTextImport != null || parsed.sharedUris.isNotEmpty()) {
            pendingShareState.value = parsed
        }
    }
}

@Composable
private fun StudyBridgeRoot(
    pendingShare: ParsedShareIntent?,
    onConsumeShare: () -> Unit
) {
    var currentUser by remember { mutableStateOf(Firebase.auth.currentUser) }

    DisposableEffect(Unit) {
        val listener = FirebaseAuth.AuthStateListener { auth ->
            currentUser = auth.currentUser
        }
        Firebase.auth.addAuthStateListener(listener)
        onDispose { Firebase.auth.removeAuthStateListener(listener) }
    }

    if (currentUser == null) {
        AuthScreen(
            onAuthSuccess = { currentUser = Firebase.auth.currentUser }
        )
    } else {
        val user = currentUser!!
        val uid = user.uid
        val context = LocalContext.current
        key(uid) {
            val vm: StudyViewModel = viewModel(
                key = uid,
                factory = viewModelFactory {
                    initializer {
                        val db = FirebaseFirestore.getInstance(
                            context.applicationContext.getString(R.string.firestore_database_id)
                        )
                        StudyViewModel(
                            repository = StudyRepository(db),
                            aiService = AiSynthesisService()
                        )
                    }
                }
            )
            StudyBridgeMainShell(
                viewModel = vm,
                displayName = user.displayName.orEmpty(),
                email = user.email.orEmpty(),
                pendingShare = pendingShare,
                onConsumeShare = onConsumeShare
            )
        }
    }
}

@Composable
private fun StudyBridgeMainShell(
    viewModel: StudyViewModel,
    displayName: String,
    email: String,
    pendingShare: ParsedShareIntent?,
    onConsumeShare: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val credentialManager = remember { CredentialManager.create(context) }
    val snackbarHostState = remember { SnackbarHostState() }

    val notesState by viewModel.notesState.collectAsStateWithLifecycle()
    val synthesesState by viewModel.synthesesState.collectAsStateWithLifecycle()
    val selectedNoteIds by viewModel.selectedNoteIds.collectAsStateWithLifecycle()
    val sourceFilter by viewModel.sourceFilter.collectAsStateWithLifecycle()
    val searchQuery by viewModel.searchQuery.collectAsStateWithLifecycle()
    val synthesisFocus by viewModel.synthesisFocus.collectAsStateWithLifecycle()
    val customInstruction by viewModel.customInstruction.collectAsStateWithLifecycle()
    val synthesisJob by viewModel.synthesisJob.collectAsStateWithLifecycle()
    val importBusyMessage by viewModel.importBusyMessage.collectAsStateWithLifecycle()
    val snackbarMessage by viewModel.snackbarMessage.collectAsStateWithLifecycle()
    val chatMessages by viewModel.chatMessages.collectAsStateWithLifecycle()
    val chatBusy by viewModel.chatBusy.collectAsStateWithLifecycle()
    val chatError by viewModel.chatError.collectAsStateWithLifecycle()

    var currentTab by remember { mutableStateOf(StudyTab.LIBRARY) }
    var activeGuideId by remember { mutableStateOf<String?>(null) }
    var showImportSheet by remember { mutableStateOf(false) }
    var editingNote by remember { mutableStateOf<StudyNote?>(null) }
    var sharedDraft by remember { mutableStateOf<PendingSharedImport?>(null) }

    val allNotes = (notesState as? UiState.Success)?.data.orEmpty()
    val allGuides = (synthesesState as? UiState.Success)?.data.orEmpty()
    val activeGuide = activeGuideId?.let { id -> allGuides.firstOrNull { it.id == id } }

    // Zero-permission file & photo pickers (Play Policy compliant)
    val documentPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments()
    ) { uris: List<Uri> ->
        if (uris.isNotEmpty()) {
            viewModel.importFilesFromUris(context, uris)
        }
    }

    val photoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia(maxItems = 5)
    ) { uris: List<Uri> ->
        if (uris.isNotEmpty()) {
            viewModel.importFilesFromUris(
                context = context,
                uris = uris,
                overrideSource = NoteSource.SAMSUNG_NOTES
            )
        }
    }

    // Handle incoming share intents from Samsung Notes or NotebookLM
    LaunchedEffect(pendingShare) {
        if (pendingShare != null) {
            if (pendingShare.sharedUris.isNotEmpty()) {
                currentTab = StudyTab.LIBRARY
                viewModel.importFilesFromUris(context, pendingShare.sharedUris)
            } else if (pendingShare.pendingTextImport != null) {
                currentTab = StudyTab.LIBRARY
                sharedDraft = pendingShare.pendingTextImport
            }
            onConsumeShare()
        }
    }

    LaunchedEffect(snackbarMessage) {
        snackbarMessage?.let { msg ->
            snackbarHostState.showSnackbar(msg)
            viewModel.clearSnackbar()
        }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useRail = maxWidth >= 600.dp

        Scaffold(
            contentWindowInsets = WindowInsets.safeDrawing,
            snackbarHost = { SnackbarHost(snackbarHostState) },
            containerColor = MaterialTheme.colorScheme.background,
            bottomBar = {
                if (!useRail && activeGuide == null) {
                    NavigationBar(containerColor = MaterialTheme.colorScheme.surface) {
                        StudyTab.entries.forEach { tab ->
                            val selected = currentTab == tab
                            NavigationBarItem(
                                selected = selected,
                                onClick = {
                                    activeGuideId = null
                                    currentTab = tab
                                },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                        contentDescription = tab.label
                                    )
                                },
                                label = { Text(tab.label, style = MaterialTheme.typography.labelSmall) },
                                modifier = Modifier.testTag("nav_${tab.name.lowercase()}")
                            )
                        }
                    }
                }
            }
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                if (useRail && activeGuide == null) {
                    NavigationRail(
                        containerColor = MaterialTheme.colorScheme.surface,
                        modifier = Modifier.windowInsetsPadding(WindowInsets(0, 0, 0, 0))
                    ) {
                        StudyTab.entries.forEach { tab ->
                            val selected = currentTab == tab
                            NavigationRailItem(
                                selected = selected,
                                onClick = {
                                    activeGuideId = null
                                    currentTab = tab
                                },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                        contentDescription = tab.label
                                    )
                                },
                                label = { Text(tab.label) },
                                modifier = Modifier.testTag("rail_${tab.name.lowercase()}")
                            )
                        }
                    }
                }

                Box(modifier = Modifier.weight(1f).fillMaxSize()) {
                    if (activeGuide != null) {
                        SynthesisDetailScreen(
                            guide = activeGuide,
                            allNotes = allNotes,
                            chatMessages = chatMessages,
                            chatBusy = chatBusy,
                            chatError = chatError,
                            onBack = { activeGuideId = null },
                            onDeleteGuide = {
                                viewModel.deleteGuide(activeGuide.id) {
                                    activeGuideId = null
                                }
                            },
                            onToggleCardMastered = { cardId, mastered ->
                                viewModel.setFlashcardMastered(activeGuide, cardId, mastered)
                            },
                            onResetCards = { viewModel.resetAllFlashcards(activeGuide) },
                            onRecordQuizScore = { score ->
                                viewModel.recordQuizScore(activeGuide, score)
                            },
                            onBindTutor = { id -> viewModel.bindTutorToGuide(id) },
                            onSendTutorQuestion = { q ->
                                viewModel.sendTutorQuestion(activeGuide, allNotes, q)
                            }
                        )
                    } else {
                        when (currentTab) {
                            StudyTab.LIBRARY -> LibraryScreen(
                                notesState = notesState,
                                selectedNoteIds = selectedNoteIds,
                                sourceFilter = sourceFilter,
                                searchQuery = searchQuery,
                                importBusyMessage = importBusyMessage,
                                onSourceFilterChange = viewModel::setSourceFilter,
                                onSearchQueryChange = viewModel::setSearchQuery,
                                onToggleSelection = viewModel::toggleNoteSelection,
                                onClearSelection = viewModel::clearSelection,
                                onOpenPasteImport = { showImportSheet = true },
                                onPickFiles = {
                                    documentPicker.launch(
                                        arrayOf(
                                            "text/plain",
                                            "text/markdown",
                                            "text/html",
                                            "application/pdf"
                                        )
                                    )
                                },
                                onScanImage = {
                                    photoPicker.launch(
                                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                    )
                                },
                                onLoadSample = viewModel::loadSamplePack,
                                onNoteClick = { editingNote = it },
                                onProceedToSynthesize = { currentTab = StudyTab.SYNTHESIZE }
                            )

                            StudyTab.SYNTHESIZE -> SynthesizeScreen(
                                notesState = notesState,
                                selectedNoteIds = selectedNoteIds,
                                focus = synthesisFocus,
                                customInstruction = customInstruction,
                                jobState = synthesisJob,
                                onToggleNote = viewModel::toggleNoteSelection,
                                onSelectFocus = viewModel::setSynthesisFocus,
                                onCustomInstructionChange = viewModel::setCustomInstruction,
                                onStartSynthesis = {
                                    viewModel.synthesizeSelectedNotes(allNotes) { newGuideId ->
                                        viewModel.resetSynthesisJob()
                                        currentTab = StudyTab.STUDY
                                        activeGuideId = newGuideId
                                    }
                                },
                                onGoToLibrary = { currentTab = StudyTab.LIBRARY }
                            )

                            StudyTab.STUDY -> StudyHubScreen(
                                synthesesState = synthesesState,
                                onOpenGuide = { activeGuideId = it },
                                onGoToSynthesize = { currentTab = StudyTab.SYNTHESIZE }
                            )

                            StudyTab.PROFILE -> ProfileScreen(
                                displayName = displayName,
                                email = email,
                                notes = allNotes,
                                guides = allGuides,
                                onSignOut = {
                                    performSignOut(
                                        credentialManager = credentialManager,
                                        scope = scope
                                    )
                                }
                            )
                        }
                    }
                }
            }
        }
    }

    // Paste / manual import sheet
    if (showImportSheet) {
        NoteEditorBottomSheet(
            onDismiss = { showImportSheet = false },
            onSave = { title, content, source, topic, _ ->
                viewModel.saveNewNote(
                    title = title,
                    content = content,
                    source = source,
                    topic = topic,
                    importMethod = ImportMethod.PASTE,
                    onSaved = { showImportSheet = false }
                )
            }
        )
    }

    // Shared intent confirmation sheet
    sharedDraft?.let { draft ->
        NoteEditorBottomSheet(
            initialTitle = draft.title,
            initialContent = draft.text,
            initialSource = draft.suggestedSource,
            importMethod = draft.importMethod,
            isSharedPreview = true,
            onDismiss = { sharedDraft = null },
            onSave = { title, content, source, topic, method ->
                viewModel.saveNewNote(
                    title = title,
                    content = content,
                    source = source,
                    topic = topic,
                    importMethod = method,
                    onSaved = { sharedDraft = null }
                )
            }
        )
    }

    // Edit existing note sheet
    editingNote?.let { note ->
        NoteEditorBottomSheet(
            existingNote = note,
            onDismiss = { editingNote = null },
            onSave = { title, content, source, topic, _ ->
                viewModel.updateExistingNote(
                    noteId = note.id,
                    title = title,
                    content = content,
                    source = source,
                    topic = topic,
                    onDone = { editingNote = null }
                )
            },
            onDelete = {
                viewModel.deleteNote(note.id)
                editingNote = null
            }
        )
    }
}
