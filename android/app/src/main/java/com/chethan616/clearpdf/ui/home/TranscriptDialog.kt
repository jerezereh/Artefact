package com.chethan616.clearpdf.ui.home

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.chethan616.clearpdf.R
import com.chethan616.clearpdf.notes.NoteKind
import com.chethan616.clearpdf.notes.WhisperModelStore
import com.chethan616.clearpdf.notes.WhisperTranscriber
import com.chethan616.clearpdf.ui.AppViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@Composable
internal fun TranscriptDialog(vm: AppViewModel, id: String, onDismiss: () -> Unit) {
    val note = vm.notes.get(id)
    if (note == null || note.audio == null || id in vm.lockedNotes) {
        LaunchedEffect(id) { onDismiss() }
        return
    }
    val context = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    var draft by remember(id) { mutableStateOf(note.transcript) }
    val automaticStatus = vm.transcriptionStatus(id)
    val automaticBusy = automaticStatus == "processing"
    LaunchedEffect(note.transcript) {
        if (draft.isBlank()) draft = note.transcript
    }
    var busy by remember(id) { mutableStateOf(false) }
    var error by remember(id) { mutableStateOf(false) }
    var modelReady by remember { mutableStateOf(WhisperModelStore.model(context).isFile) }
    fun runTask(task: suspend () -> Unit) {
        if (busy || automaticBusy) return
        busy = true
        error = false
        scope.launch {
            try { task() }
            catch (e: CancellationException) { throw e }
            catch (e: Exception) { error = true }
            catch (e: LinkageError) { error = true }
            finally { busy = false }
        }
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) runTask {
            WhisperModelStore.import(context, uri)
            modelReady = true
        }
    }
    fun save() {
        vm.notes.get(id)?.takeIf { it.audio == note.audio && id !in vm.lockedNotes }
            ?.let { vm.notes.put(it.copy(transcript = draft)) }
    }
    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        title = { Text(stringResource(R.string.transcript_title)) },
        text = {
            Column {
                TextButton(enabled = !busy && !automaticBusy, onClick = { picker.launch(arrayOf("*/*")) }) {
                    Text(stringResource(R.string.transcript_import_model))
                }
                TextButton(enabled = !busy && !automaticBusy && modelReady && draft.isBlank(), onClick = {
                    runTask {
                        draft = WhisperTranscriber.transcribe(
                            WhisperModelStore.model(context), vm.notes.file(note.audio)
                        )
                        save()
                    }
                }) { Text(stringResource(R.string.transcript_generate)) }
                if (busy || automaticBusy) Text(stringResource(R.string.transcript_busy))
                if (error || automaticStatus == "failed") Text(stringResource(R.string.transcript_failed))
                OutlinedTextField(
                    value = draft, onValueChange = { draft = it }, enabled = !busy && !automaticBusy,
                    modifier = Modifier.fillMaxWidth(), minLines = 3, maxLines = 8
                )
                TextButton(enabled = !busy && !automaticBusy && draft.isNotBlank(), onClick = {
                    save()
                    vm.copyText(draft)
                }) { Text(stringResource(R.string.transcript_copy)) }
                TextButton(enabled = !busy && !automaticBusy && draft.isNotBlank(), onClick = {
                    save()
                    vm.notes.create(NoteKind.Text, title = note.title, body = draft, folder = note.folder)
                    onDismiss()
                }) { Text(stringResource(R.string.transcript_create_note)) }
            }
        },
        confirmButton = {
            TextButton(enabled = !busy && !automaticBusy, onClick = { save(); onDismiss() }) {
                Text(stringResource(R.string.transcript_save))
            }
        },
        dismissButton = {
            TextButton(enabled = !busy && !automaticBusy, onClick = onDismiss) {
                Text(stringResource(android.R.string.cancel))
            }
        }
    )
}
