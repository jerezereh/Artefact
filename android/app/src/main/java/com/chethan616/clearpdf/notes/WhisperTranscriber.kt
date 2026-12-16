package com.chethan616.clearpdf.notes

import androidx.annotation.Keep
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

/** Serializes native inference to limit memory and CPU pressure. */
@Keep
internal object WhisperTranscriber {
    private val mutex = Mutex()
    private val loaded by lazy {
        System.loadLibrary("artefact_whisper")
        true
    }

    suspend fun transcribe(model: File, recording: File): String = mutex.withLock {
        withContext(Dispatchers.IO) {
            require(model.isFile && model.length() > 0) { "Import a Whisper model first" }
            check(loaded)
            val samples = TranscriptionAudio.read(recording)
            val threads = Runtime.getRuntime().availableProcessors().coerceIn(1, 6)
            // Native returns UTF-8 bytes rather than JNI modified UTF-8 strings.
            infer(model.absolutePath, samples, threads).toString(Charsets.UTF_8).trim()
        }
    }

    private external fun infer(modelPath: String, samples: FloatArray, threads: Int): ByteArray
}
