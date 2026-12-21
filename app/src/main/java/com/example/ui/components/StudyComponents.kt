package com.example.ui.components

import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.ContentPaste
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.EditNote
import androidx.compose.material.icons.outlined.MenuBook
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.model.ImportMethod
import com.example.model.NoteSource
import com.example.model.StudyNote

@Composable
fun sourceContainerColor(source: NoteSource): Color = when (source) {
    NoteSource.SAMSUNG_NOTES -> MaterialTheme.colorScheme.tertiaryContainer
    NoteSource.NOTEBOOK_LM -> MaterialTheme.colorScheme.secondaryContainer
    NoteSource.OTHER -> MaterialTheme.colorScheme.surfaceContainerHigh
}

@Composable
fun sourceAccentColor(source: NoteSource): Color = when (source) {
    NoteSource.SAMSUNG_NOTES -> MaterialTheme.colorScheme.tertiary
    NoteSource.NOTEBOOK_LM -> MaterialTheme.colorScheme.secondary
    NoteSource.OTHER -> MaterialTheme.colorScheme.onSurfaceVariant
}

@Composable
fun sourceOnContainerColor(source: NoteSource): Color = when (source) {
    NoteSource.SAMSUNG_NOTES -> MaterialTheme.colorScheme.onTertiaryContainer
    NoteSource.NOTEBOOK_LM -> MaterialTheme.colorScheme.onSecondaryContainer
    NoteSource.OTHER -> MaterialTheme.colorScheme.onSurface
}

@Composable
fun SourceBadge(
    source: NoteSource,
    modifier: Modifier = Modifier,
    compact: Boolean = false
) {
    val icon = when (source) {
        NoteSource.SAMSUNG_NOTES -> Icons.Outlined.EditNote
        NoteSource.NOTEBOOK_LM -> Icons.Outlined.MenuBook
        NoteSource.OTHER -> Icons.Outlined.Description
    }
    Surface(
        modifier = modifier,
        color = sourceContainerColor(source),
        contentColor = sourceOnContainerColor(source),
        shape = RoundedCornerShape(999.dp)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = if (compact) 8.dp else 10.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                modifier = Modifier.size(13.dp)
            )
            Text(
                text = if (compact) source.shortLabel else source.label,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Medium
            )
        }
    }
}

@Composable
fun SourceSelectorRow(
    selected: NoteSource,
    onSelect: (NoteSource) -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        NoteSource.entries.forEach { source ->
            val isSelected = selected == source
            val bg = if (isSelected) sourceContainerColor(source) else MaterialTheme.colorScheme.surfaceContainerLow
            val border = if (isSelected) sourceAccentColor(source) else MaterialTheme.colorScheme.outlineVariant
            val fg = if (isSelected) sourceOnContainerColor(source) else MaterialTheme.colorScheme.onSurfaceVariant

            Surface(
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .clickable { onSelect(source) }
                    .testTag("source_option_${source.name.lowercase()}"),
                shape = RoundedCornerShape(12.dp),
                color = bg,
                border = BorderStroke(if (isSelected) 1.5.dp else 1.dp, border)
            ) {
                Box(
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 10.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = source.shortLabel,
                        style = MaterialTheme.typography.labelMedium,
                        color = fg,
                        fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                        textAlign = TextAlign.Center
                    )
                }
            }
        }
    }
}

@Composable
fun EditorialEmptyLibrary(
    onImportClick: () -> Unit,
    onLoadSampleClick: () -> Unit,
    isLoadingSample: Boolean,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 24.dp, vertical = 20.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Image(
            painter = painterResource(id = R.drawable.img_empty_library),
            contentDescription = "Open notebook with floating study cards",
            modifier = Modifier
                .fillMaxWidth()
                .height(190.dp)
                .clip(RoundedCornerShape(20.dp)),
            contentScale = ContentScale.Crop
        )
        Spacer(Modifier.height(20.dp))
        Text(
            text = "Your study desk is ready",
            style = MaterialTheme.typography.headlineSmall,
            color = MaterialTheme.colorScheme.onBackground,
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text = "Paste notes, pick exported PDFs or text files, scan handwritten pages, or share directly from Samsung Notes and NotebookLM.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(20.dp))
        Button(
            onClick = onImportClick,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .testTag("empty_import_button")
        ) {
            Text("Import your first note")
        }
        Spacer(Modifier.height(8.dp))
        OutlinedButton(
            onClick = onLoadSampleClick,
            enabled = !isLoadingSample,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .testTag("load_sample_notes_button")
        ) {
            Icon(
                imageVector = Icons.Outlined.AutoAwesome,
                contentDescription = null,
                modifier = Modifier.size(18.dp)
            )
            Spacer(Modifier.width(8.dp))
            Text(if (isLoadingSample) "Loading sample notes…" else "Try with sample bio notes")
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NoteEditorBottomSheet(
    existingNote: StudyNote? = null,
    initialTitle: String = "",
    initialContent: String = "",
    initialSource: NoteSource = NoteSource.SAMSUNG_NOTES,
    importMethod: ImportMethod = ImportMethod.PASTE,
    isSharedPreview: Boolean = false,
    onDismiss: () -> Unit,
    onSave: (title: String, content: String, source: NoteSource, topic: String, method: ImportMethod) -> Unit,
    onDelete: (() -> Unit)? = null
) {
    val context = LocalContext.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    var title by remember { mutableStateOf(existingNote?.title ?: initialTitle) }
    var content by remember { mutableStateOf(existingNote?.content ?: initialContent) }
    var topic by remember { mutableStateOf(existingNote?.topic ?: "General") }
    var source by remember { mutableStateOf(existingNote?.parsedSource ?: initialSource) }
    var showDeleteConfirm by remember { mutableStateOf(false) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = when {
                            existingNote != null -> "Edit study note"
                            isSharedPreview -> "Save shared note"
                            else -> "Import study note"
                        },
                        style = MaterialTheme.typography.headlineSmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = when {
                            isSharedPreview -> "Shared directly into StudyBridge"
                            else -> "Tag the origin app so AI compares sources accurately"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (existingNote != null && onDelete != null) {
                    TextButton(
                        onClick = { showDeleteConfirm = !showDeleteConfirm },
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("delete_note_button")
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Delete,
                            contentDescription = "Delete note",
                            tint = MaterialTheme.colorScheme.error,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }

            if (showDeleteConfirm && onDelete != null) {
                Surface(
                    color = MaterialTheme.colorScheme.errorContainer,
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Delete this note?",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onErrorContainer
                        )
                        Row {
                            TextButton(onClick = { showDeleteConfirm = false }) {
                                Text("Cancel")
                            }
                            TextButton(
                                onClick = {
                                    onDelete()
                                    onDismiss()
                                },
                                modifier = Modifier.testTag("confirm_delete_note_button")
                            ) {
                                Text(
                                    "Delete",
                                    color = MaterialTheme.colorScheme.error,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                    }
                }
            }

            Text(
                text = "ORIGIN APP",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            SourceSelectorRow(
                selected = source,
                onSelect = { source = it }
            )

            OutlinedTextField(
                value = title,
                onValueChange = { if (it.length <= 200) title = it },
                label = { Text("Note title") },
                placeholder = { Text("e.g., Week 4 Lecture: Cellular Respiration") },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("note_title_input")
            )

            OutlinedTextField(
                value = topic,
                onValueChange = { if (it.length <= 80) topic = it },
                label = { Text("Course or topic") },
                placeholder = { Text("e.g., Biology 101") },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("note_topic_input")
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "NOTE CONTENT",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                TextButton(
                    onClick = {
                        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                        val clip = clipboard?.primaryClip?.getItemAt(0)?.text?.toString().orEmpty()
                        if (clip.isNotBlank()) {
                            content = if (content.isBlank()) clip else "$content\n\n$clip"
                        }
                    },
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("paste_clipboard_button")
                ) {
                    Icon(
                        imageVector = Icons.Outlined.ContentPaste,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text("Paste clipboard")
                }
            }

            OutlinedTextField(
                value = content,
                onValueChange = { if (it.length <= 100_000) content = it },
                placeholder = { Text("Paste text exported from Samsung Notes or NotebookLM…") },
                minLines = 6,
                maxLines = 12,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("note_content_input")
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                OutlinedButton(
                    onClick = onDismiss,
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                ) {
                    Text("Cancel")
                }
                Button(
                    onClick = {
                        onSave(
                            title.ifBlank { content.lineSequence().firstOrNull()?.take(60) ?: "Untitled Note" },
                            content,
                            source,
                            topic.ifBlank { "General" },
                            existingNote?.parsedImportMethod ?: importMethod
                        )
                    },
                    enabled = content.isNotBlank(),
                    modifier = Modifier
                        .weight(1.4f)
                        .heightIn(min = 48.dp)
                        .testTag("save_note_button")
                ) {
                    Text(if (existingNote != null) "Save changes" else "Import note")
                }
            }
        }
    }
}

@Composable
fun BridgeSourceDot(color: Color, label: String) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Box(
            modifier = Modifier
                .size(8.dp)
                .background(color, CircleShape)
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}
