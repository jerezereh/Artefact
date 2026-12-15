package com.chethan616.clearpdf.notes

import java.io.File
import java.io.RandomAccessFile

/** Reads native Artefact recordings as normalized Whisper-compatible PCM.
 * Call off the main thread. Reject unsupported or incomplete WAV files.
 */
internal object TranscriptionAudio {
    const val SAMPLE_RATE = 16000
    private const val MAX_SAMPLES = SAMPLE_RATE * 30 * 60

    fun read(file: File): FloatArray = RandomAccessFile(file, "r").use { input ->
        fun tag(): String = ByteArray(4).also { input.readFully(it) }.toString(Charsets.US_ASCII)
        fun u16(): Int = input.readUnsignedByte() or (input.readUnsignedByte() shl 8)
        fun u32(): Long = u16().toLong() or (u16().toLong() shl 16)
        require(tag() == "RIFF") { "Not a RIFF file" }
        val end = u32() + 8
        require(end <= input.length() && end >= 12 && tag() == "WAVE") { "Invalid WAV header" }
        var validFormat = false
        while (input.filePointer + 8 <= end) {
            val id = tag()
            val size = u32()
            val start = input.filePointer
            require(size <= end - start) { "Truncated WAV chunk" }
            when (id) {
                "fmt " -> {
                    require(size >= 16)
                    val format = u16()
                    val channels = u16()
                    val rate = u32()
                    val byteRate = u32()
                    val alignment = u16()
                    val bits = u16()
                    validFormat = format == 1 && channels == 1 &&
                        rate == SAMPLE_RATE.toLong() && byteRate == SAMPLE_RATE * 2L &&
                        alignment == 2 && bits == 16
                    require(validFormat) { "Expected 16 kHz mono PCM16" }
                }
                "data" -> {
                    require(validFormat && size > 0 && size % 2 == 0L && size / 2 <= MAX_SAMPLES) {
                        "Unsupported WAV data"
                    }
                    return@use FloatArray((size / 2).toInt()) { u16().toShort().toFloat() / 32768f }
                }
            }
            val next = start + size + (size and 1L)
            require(next <= end) { "Missing WAV padding" }
            input.seek(next)
        }
        throw IllegalArgumentException("Missing WAV data")
    }
}
