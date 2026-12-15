package com.chethan616.clearpdf.notes

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

internal object WhisperModelStore {
    private val mutex = Mutex()
    private const val MAX_BYTES = 512L * 1024 * 1024

    fun model(context: Context): File = File(context.filesDir, "whisper/model.bin")

    suspend fun import(context: Context, uri: Uri): File = mutex.withLock {
        withContext(Dispatchers.IO) {
            val target = model(context)
            check(target.parentFile!!.isDirectory || target.parentFile!!.mkdirs())
            val temp = File.createTempFile("model-", ".tmp", target.parentFile)
            try {
                val input = context.contentResolver.openInputStream(uri)
                    ?: error("Cannot open model")
                input.use {
                    FileOutputStream(temp).use { output ->
                        val header = ByteArray(4)
                        java.io.DataInputStream(it).readFully(header)
                        require(header.contentEquals(byteArrayOf(0x6c, 0x6d, 0x67, 0x67))) {
                            "Expected a Whisper GGML model"
                        }
                        output.write(header)
                        var total = 4L
                        val buffer = ByteArray(65536)
                        while (true) {
                            ensureActive()
                            val n = it.read(buffer)
                            if (n < 0) break
                            total += n
                            require(total <= MAX_BYTES) { "Model exceeds 512 MiB" }
                            output.write(buffer, 0, n)
                        }
                        require(total > 1024) { "Incomplete model" }
                        output.fd.sync()
                    }
                }
                ensureActive()
                android.system.Os.rename(temp.absolutePath, target.absolutePath)
                target
            } finally {
                temp.delete()
            }
        }
    }
}
