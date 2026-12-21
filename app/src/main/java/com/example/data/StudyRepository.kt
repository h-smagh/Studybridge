package com.example.data

import android.content.Context
import com.example.R
import com.example.core.OperationType
import com.example.core.handleFirestoreError
import com.example.model.Flashcard
import com.example.model.GeneratedSynthesis
import com.example.model.ImportMethod
import com.example.model.NoteSource
import com.example.model.StudyNote
import com.example.model.SynthesisFocus
import com.example.model.SynthesisGuide
import com.example.model.countWords
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await

class StudyRepository(private val db: FirebaseFirestore) {

    constructor(context: Context) : this(
        FirebaseFirestore.getInstance(
            context.applicationContext.getString(R.string.firestore_database_id)
        )
    )

    private val auth = Firebase.auth

    private fun requireUserId(): String =
        auth.currentUser?.uid
            ?: throw IllegalStateException("Please sign in with Google to sync your study notes.")

    fun observeNotes(): Flow<List<StudyNote>> = flow {
        val uid = requireUserId()
        val path = "users/$uid/notes"
        emitAll(
            db.collection("users").document(uid).collection("notes")
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        StudyNote::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    ).sortedByDescending { it.updatedAt?.seconds ?: 0L }
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val toLog = firestoreError ?: (error as? Exception)
                    if (toLog != null && auth.currentUser?.uid == uid) {
                        handleFirestoreError(toLog, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    fun observeSyntheses(): Flow<List<SynthesisGuide>> = flow {
        val uid = requireUserId()
        val path = "users/$uid/syntheses"
        emitAll(
            db.collection("users").document(uid).collection("syntheses")
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        SynthesisGuide::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    ).sortedByDescending { it.createdAt?.seconds ?: 0L }
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val toLog = firestoreError ?: (error as? Exception)
                    if (toLog != null && auth.currentUser?.uid == uid) {
                        handleFirestoreError(toLog, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    suspend fun addNote(
        title: String,
        content: String,
        source: NoteSource,
        topic: String,
        importMethod: ImportMethod
    ): Result<String> {
        var docPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}/notes"
        return try {
            val uid = requireUserId()
            val cleanTitle = title.trim().ifBlank { "Untitled Note" }.take(200)
            val cleanContent = content.trim().take(100_000)
            require(cleanContent.isNotEmpty()) { "Note content cannot be empty." }
            val cleanTopic = topic.trim().ifBlank { "General" }.take(80)
            val words = countWords(cleanContent).coerceIn(0, 200_000)

            val docRef = db.collection("users").document(uid).collection("notes").document()
            docPath = docRef.path
            val payload = mapOf(
                "userId" to uid,
                "title" to cleanTitle,
                "content" to cleanContent,
                "source" to source.name,
                "topic" to cleanTopic,
                "importMethod" to importMethod.name,
                "wordCount" to words,
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            docRef.set(payload).await()
            Result.success(docRef.id)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun updateNote(
        noteId: String,
        title: String,
        content: String,
        source: NoteSource,
        topic: String
    ): Result<Unit> {
        var docPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}/notes/$noteId"
        return try {
            val uid = requireUserId()
            require(noteId.isNotBlank()) { "Note ID is required." }
            val cleanTitle = title.trim().ifBlank { "Untitled Note" }.take(200)
            val cleanContent = content.trim().take(100_000)
            require(cleanContent.isNotEmpty()) { "Note content cannot be empty." }
            val cleanTopic = topic.trim().ifBlank { "General" }.take(80)
            val words = countWords(cleanContent).coerceIn(0, 200_000)

            val docRef = db.collection("users").document(uid).collection("notes").document(noteId)
            docPath = docRef.path
            docRef.update(
                mapOf(
                    "title" to cleanTitle,
                    "content" to cleanContent,
                    "source" to source.name,
                    "topic" to cleanTopic,
                    "wordCount" to words,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun deleteNote(noteId: String): Result<Unit> {
        var docPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}/notes/$noteId"
        return try {
            val uid = requireUserId()
            require(noteId.isNotBlank()) { "Note ID is required." }
            val docRef = db.collection("users").document(uid).collection("notes").document(noteId)
            docPath = docRef.path
            docRef.delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, docPath)
            Result.failure(e)
        }
    }

    suspend fun saveSynthesis(
        generated: GeneratedSynthesis,
        sourceNotes: List<StudyNote>,
        focus: SynthesisFocus
    ): Result<String> {
        var docPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}/syntheses"
        return try {
            val uid = requireUserId()
            val docRef = db.collection("users").document(uid).collection("syntheses").document()
            docPath = docRef.path

            val safeConcepts = generated.keyConcepts.take(40).map { concept ->
                mapOf(
                    "term" to concept.term.take(120),
                    "explanation" to concept.explanation.take(1000),
                    "sourceTag" to concept.sourceTag.take(40)
                )
            }
            val safeOutline = generated.outlineSections.take(30).map { section ->
                mapOf(
                    "heading" to section.heading.take(160),
                    "bullets" to section.bullets.take(20).map { it.take(500) }
                )
            }
            val safeFlashcards = generated.flashcards.take(40).mapIndexed { index, card ->
                mapOf(
                    "id" to card.id.ifBlank { "fc_${index + 1}" }.take(60),
                    "question" to card.question.take(600),
                    "answer" to card.answer.take(1200),
                    "hint" to card.hint.take(300),
                    "mastered" to false
                )
            }
            val safeQuiz = generated.quizQuestions.take(25).map { q ->
                val boundedOptions = q.options.take(6).map { it.take(300) }
                val safeCorrect = if (boundedOptions.isEmpty()) 0 else q.correctIndex.toInt()
                    .coerceIn(0, boundedOptions.lastIndex)
                mapOf(
                    "question" to q.question.take(600),
                    "options" to boundedOptions,
                    "correctIndex" to safeCorrect,
                    "explanation" to q.explanation.take(800)
                )
            }

            val payload = mapOf(
                "userId" to uid,
                "title" to generated.title.trim().ifBlank { "Unified Study Guide" }.take(200),
                "topic" to generated.topic.trim().ifBlank { "General" }.take(80),
                "focusMode" to focus.name,
                "sourceNoteIds" to sourceNotes.map { it.id }.take(30),
                "sourceNoteTitles" to sourceNotes.map { it.title.take(120) }.take(30),
                "hasSamsungSource" to sourceNotes.any { it.parsedSource == NoteSource.SAMSUNG_NOTES },
                "hasNotebookSource" to sourceNotes.any { it.parsedSource == NoteSource.NOTEBOOK_LM },
                "executiveSummary" to generated.executiveSummary.trim()
                    .ifBlank { "Synthesized summary generated from selected study notes." }
                    .take(10_000),
                "keyConcepts" to safeConcepts,
                "gapsAndInsights" to generated.gapsAndInsights.take(30).map { it.take(600) },
                "outlineSections" to safeOutline,
                "flashcards" to safeFlashcards,
                "quizQuestions" to safeQuiz,
                "audioRecapScript" to generated.audioRecapScript.take(10_000),
                "bestQuizScore" to 0,
                "quizAttempts" to 0,
                "masteredCardCount" to 0,
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            docRef.set(payload).await()
            Result.success(docRef.id)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun updateFlashcards(
        guideId: String,
        flashcards: List<Flashcard>
    ): Result<Unit> {
        var docPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}/syntheses/$guideId"
        return try {
            val uid = requireUserId()
            require(guideId.isNotBlank()) { "Guide ID is required." }
            val bounded = flashcards.take(40)
            val masteredCount = bounded.count { it.mastered }.coerceIn(0, 40)
            val serializedCards = bounded.map { card ->
                mapOf(
                    "id" to card.id.take(60),
                    "question" to card.question.take(600),
                    "answer" to card.answer.take(1200),
                    "hint" to card.hint.take(300),
                    "mastered" to card.mastered
                )
            }
            val docRef = db.collection("users").document(uid).collection("syntheses").document(guideId)
            docPath = docRef.path
            docRef.update(
                mapOf(
                    "flashcards" to serializedCards,
                    "masteredCardCount" to masteredCount,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun recordQuizAttempt(
        guideId: String,
        scorePercent: Int,
        previousBest: Long,
        previousAttempts: Long
    ): Result<Unit> {
        var docPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}/syntheses/$guideId"
        return try {
            val uid = requireUserId()
            require(guideId.isNotBlank()) { "Guide ID is required." }
            val newBest = maxOf(previousBest.toInt(), scorePercent.coerceIn(0, 100))
            val newAttempts = (previousAttempts.toInt() + 1).coerceIn(0, 10_000)
            val docRef = db.collection("users").document(uid).collection("syntheses").document(guideId)
            docPath = docRef.path
            docRef.update(
                mapOf(
                    "bestQuizScore" to newBest,
                    "quizAttempts" to newAttempts,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun renameSynthesis(
        guideId: String,
        title: String,
        topic: String
    ): Result<Unit> {
        var docPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}/syntheses/$guideId"
        return try {
            val uid = requireUserId()
            val cleanTitle = title.trim().ifBlank { "Unified Study Guide" }.take(200)
            val cleanTopic = topic.trim().ifBlank { "General" }.take(80)
            val docRef = db.collection("users").document(uid).collection("syntheses").document(guideId)
            docPath = docRef.path
            docRef.update(
                mapOf(
                    "title" to cleanTitle,
                    "topic" to cleanTopic,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun deleteSynthesis(guideId: String): Result<Unit> {
        var docPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}/syntheses/$guideId"
        return try {
            val uid = requireUserId()
            val docRef = db.collection("users").document(uid).collection("syntheses").document(guideId)
            docPath = docRef.path
            docRef.delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, docPath)
            Result.failure(e)
        }
    }

    suspend fun loadSampleStudyPack(): Result<Pair<String, String>> {
        val samsungResult = addNote(
            title = "Week 4 Lecture: Cellular Respiration (S-Pen Notes)",
            content = """
                Prof. Alvarez emphasized 3 main stages:
                1. Glycolysis -> happens in cytoplasm, DOES NOT need oxygen. Splits 6C glucose into two 3C pyruvate. Makes 2 net ATP (4 made, 2 spent).
                2. Citric Acid (Krebs) Cycle -> mitochondrial matrix. Each turn per pyruvate gives 1 ATP (2 total per glucose), lots of NADH and FADH2. Releases CO2 as waste.
                3. Oxidative Phosphorylation -> inner membrane cristae. ETC pumps H+ into intermembrane space. ATP synthase uses gradient to make ~28-30 ATP.
                
                Exam hint!! Know WHY oxygen is essential: it's the final electron acceptor at Complex IV forming H2O. Without O2, cells switch to fermentation (lactic acid in muscle, ethanol in yeast).
                Double check exact ATP total: lecture slide said "about 32", textbook sometimes says 36-38. Ask TA!
            """.trimIndent(),
            source = NoteSource.SAMSUNG_NOTES,
            topic = "Biology 101",
            importMethod = ImportMethod.SAMPLE
        )
        val samsungId = samsungResult.getOrElse { return Result.failure(it) }

        val notebookResult = addNote(
            title = "NotebookLM Briefing: Bioenergetics & ATP Yield",
            content = """
                # Briefing Doc: Aerobic Cellular Respiration
                Source Grounding: OpenStax Biology 2e Ch. 7 + Biochemistry Review Paper

                ## Core Thesis
                Modern revised stoichiometry places total eukaryotic ATP yield from one glucose molecule closer to **30–32 ATP**, revising the older textbook estimate of 36–38 ATP because proton leak across the inner mitochondrial membrane and active transport of pyruvate/NADH consume part of the electrochemical gradient.

                ## Key Quantitative Accounting
                - **Glycolysis**: 2 ATP (substrate-level phosphorylation), 2 NADH, 2 Pyruvate.
                - **Pyruvate Oxidation (Link Reaction)**: 0 ATP, 2 NADH, 2 CO2, 2 Acetyl-CoA (often overlooked in introductory summaries!).
                - **Citric Acid Cycle (2 turns)**: 2 ATP/GTP, 6 NADH, 2 FADH2, 4 CO2.
                - **Oxidative Phosphorylation**: ~26–28 ATP via chemiosmosis. Revised P/O ratios: ~2.5 ATP per NADH and ~1.5 ATP per FADH2.

                ## Notable Edge Case
                In brown adipose tissue, UCP1 (thermogenin) deliberately uncouples the proton gradient from ATP synthase, dissipating energy as heat (non-shivering thermogenesis).
            """.trimIndent(),
            source = NoteSource.NOTEBOOK_LM,
            topic = "Biology 101",
            importMethod = ImportMethod.SAMPLE
        )
        val notebookId = notebookResult.getOrElse { return Result.failure(it) }

        return Result.success(samsungId to notebookId)
    }
}
