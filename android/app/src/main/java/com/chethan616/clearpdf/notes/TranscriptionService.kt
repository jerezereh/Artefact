package com.chethan616.clearpdf.notes

import android.app.*
import android.content.*
import android.content.pm.ServiceInfo
import android.os.*
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import com.chethan616.clearpdf.R
import com.chethan616.clearpdf.MainActivity

class TranscriptionService : Service() {
    companion object {
        internal val status = mutableStateMapOf<String, String>()
        internal fun prefs(context: Context) = context.getSharedPreferences("transcription", 0)
        internal fun enqueue(context: Context, id: String) {
            val p = prefs(context)
            p.edit().putStringSet("pending", p.getStringSet("pending", emptySet()).orEmpty() + id).commit()
            status[id] = "processing"
            try {
                context.startForegroundService(Intent(context, TranscriptionService::class.java))
            } catch (e: Exception) {
                status[id] = "failed"
            }
        }
        internal fun resume(context: Context) {
            if (prefs(context).getStringSet("pending", emptySet()).orEmpty().isNotEmpty()) {
                runCatching { context.startForegroundService(Intent(context, TranscriptionService::class.java)) }
            }
        }
    }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var worker: Job? = null
    private var wake: PowerManager.WakeLock? = null
    override fun onBind(intent: Intent?): IBinder? = null
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val channel = "offline_transcription"
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(channel, "Offline transcription", NotificationManager.IMPORTANCE_LOW))
        val notification = Notification.Builder(this, channel)
            .setSmallIcon(R.drawable.ic_stat_read_aloud)
            .setContentTitle("Transcribing voice notes")
            .setContentText("Processing locally")
            .setProgress(0, 0, true).setOngoing(true)
            .setContentIntent(PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE))
            .build()
        if (Build.VERSION.SDK_INT >= 35) startForeground(7421, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROCESSING)
        else startForeground(7421, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        if (worker?.isActive != true) worker = scope.launch {
            wake = getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "Artefact:transcription").apply { acquire(60 * 60 * 1000L) }
            try {
                val notes = Notes.shared(this@TranscriptionService)
                snapshotFlow { notes.loaded }.first { it }
                val p = prefs(this@TranscriptionService)
                while (true) {
                    val id = p.getStringSet("pending", emptySet()).orEmpty().firstOrNull() ?: break
                    status[id] = "processing"
                    try {
                        val note = notes.get(id)
                        val audio = note?.audio
                        fun locked() = id in getSharedPreferences("app", 0).getStringSet("lockedNotes", emptySet()).orEmpty()
                        if (note != null && audio != null && !locked()) {
                            val result = if (note.transcript.isNotBlank()) note.transcript else WhisperTranscriber.transcribe(WhisperModelStore.model(this@TranscriptionService), notes.file(audio))
                            val current = notes.get(id)
                            if (current != null && current.audio == audio && !locked() && result.isNotBlank()) {
                                if (current.transcript.isBlank()) notes.put(current.copy(transcript = result))
                                if (p.getBoolean("createNote", true)) {
                                    val childId = java.util.UUID.nameUUIDFromBytes(("transcript:" + id).toByteArray()).toString()
                                    if (notes.get(childId) == null) notes.add(Note(childId, NoteKind.Text, title = current.title.ifBlank { "Voice transcript" }, body = result, folder = current.folder))
                                }
                                status[id] = "complete"
                            } else status[id] = "failed"
                        } else status[id] = "failed"
                    } catch (e: CancellationException) { throw e }
                    catch (e: Exception) { status[id] = "failed" }
                    catch (e: LinkageError) { status[id] = "failed" }
                    p.edit().putStringSet("pending", p.getStringSet("pending", emptySet()).orEmpty() - id).commit()
                }
            } finally {
                wake?.let { if (it.isHeld) it.release() }
                stopSelf()
            }
        }
        return START_STICKY
    }
    override fun onTimeout(startId: Int, fgsType: Int) { stopSelf() }
    override fun onDestroy() {
        scope.cancel()
        wake?.let { if (it.isHeld) it.release() }
        super.onDestroy()
    }
}
