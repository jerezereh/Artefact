package com.chethan616.clearpdf.notes

import java.io.File
import java.io.RandomAccessFile
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import com.chethan616.clearpdf.ui.viewer.VoiceRecorder

class TranscriptionAudioTest {
    @Test fun normalizesNativeRecording() {
        val file = File.createTempFile("voice", ".wav")
        try {
            RandomAccessFile(file, "rw").use {
                VoiceRecorder.writeWavHeader(it, 8, 16000)
                it.write(byteArrayOf(0, -128, 0, 0, 0, 64, -1, 127))
            }
            assertArrayEquals(floatArrayOf(-1f, 0f, .5f, 32767f / 32768f),
                TranscriptionAudio.read(file), 0.000001f)
        } finally { file.delete() }
    }

    @Test fun rejectsWrongSampleRate() {
        val file = File.createTempFile("voice", ".wav")
        try {
            RandomAccessFile(file, "rw").use {
                VoiceRecorder.writeWavHeader(it, 2, 8000)
                it.write(byteArrayOf(0, 0))
            }
            assertThrows(IllegalArgumentException::class.java) { TranscriptionAudio.read(file) }
        } finally { file.delete() }
    }

    @Test fun rejectsTruncatedRecording() {
        val file = File.createTempFile("voice", ".wav")
        try {
            RandomAccessFile(file, "rw").use {
                VoiceRecorder.writeWavHeader(it, 8, 16000)
                it.write(byteArrayOf(0, 0))
            }
            assertThrows(IllegalArgumentException::class.java) { TranscriptionAudio.read(file) }
        } finally { file.delete() }
    }
}
