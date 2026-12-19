package com.nexor.launcher

import android.graphics.Bitmap
import java.io.Closeable
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteOrder
import java.nio.channels.FileChannel

/**
 * File-backed shared framebuffer between the Android UI process and the
 * standalone HotSpot game process. The native GLFW shim writes RGBA frames
 * into a three-slot ring; the Android SurfaceView copies the newest frame.
 */
internal class SharedGameFrameBuffer private constructor(
    val file: File,
    private val randomAccessFile: RandomAccessFile,
    private val channel: FileChannel,
    private val memory: java.nio.MappedByteBuffer
) : Closeable {
    private val slotBytes = MAX_WIDTH * MAX_HEIGHT * BYTES_PER_PIXEL
    private var lastSequence = 0L
    private var bitmap: Bitmap? = null
    private var pixels = IntArray(MAX_WIDTH * MAX_HEIGHT)

    init {
        memory.order(ByteOrder.nativeOrder())
    }

    @Synchronized
    fun readLatestFrame(): Bitmap? {
        val sequence = memory.getLong(OFFSET_SEQUENCE)
        if (sequence <= lastSequence) return null

        val width = memory.getInt(OFFSET_WIDTH)
        val height = memory.getInt(OFFSET_HEIGHT)
        val activeSlot = memory.getInt(OFFSET_ACTIVE_SLOT)
        if (width !in 1..MAX_WIDTH || height !in 1..MAX_HEIGHT ||
            activeSlot !in 0 until SLOT_COUNT
        ) return null

        val count = width * height
        if (pixels.size < count) pixels = IntArray(count)
        val byteOffset = HEADER_BYTES + activeSlot * slotBytes
        val source = memory.duplicate().order(ByteOrder.nativeOrder())
        for (y in 0 until height) {
            val sourceRow = height - 1 - y // OpenGL's first row is the bottom row.
            var offset = byteOffset + sourceRow * width * BYTES_PER_PIXEL
            for (x in 0 until width) {
                val red = source.get(offset++).toInt() and 0xff
                val green = source.get(offset++).toInt() and 0xff
                val blue = source.get(offset++).toInt() and 0xff
                val alpha = source.get(offset++).toInt() and 0xff
                pixels[y * width + x] =
                    (alpha shl 24) or (red shl 16) or (green shl 8) or blue
            }
        }

        val current = bitmap
        val output = if (current == null || current.width != width || current.height != height) {
            Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).also { bitmap = it }
        } else current
        output.setPixels(pixels, 0, width, 0, 0, width, height)
        lastSequence = sequence
        return output
    }

    override fun close() {
        runCatching { channel.close() }
        runCatching { randomAccessFile.close() }
        runCatching { file.delete() }
    }

    companion object {
        const val MAX_WIDTH = 640
        const val MAX_HEIGHT = 360
        const val SLOT_COUNT = 3
        private const val BYTES_PER_PIXEL = 4
        private const val HEADER_BYTES = 64
        private const val OFFSET_WIDTH = 4
        private const val OFFSET_HEIGHT = 8
        private const val OFFSET_SEQUENCE = 16
        private const val OFFSET_ACTIVE_SLOT = 24
        private const val OFFSET_MAX_WIDTH = 28
        private const val OFFSET_MAX_HEIGHT = 32
        private const val OFFSET_SLOT_COUNT = 36
        private const val MAGIC = 0x4e584652 // NXFR

        fun create(filesDir: File): SharedGameFrameBuffer {
            val directory = File(filesDir, "game-process")
            check(directory.mkdirs() || directory.isDirectory) {
                "Не удалось создать каталог игрового процесса"
            }
            val file = File.createTempFile("frame-", ".bin", directory)
            val raf = RandomAccessFile(file, "rw")
            val channel = raf.channel
            val slotBytes = MAX_WIDTH * MAX_HEIGHT * BYTES_PER_PIXEL
            val size = HEADER_BYTES.toLong() + slotBytes.toLong() * SLOT_COUNT
            raf.setLength(size)
            val mapped = channel.map(FileChannel.MapMode.READ_WRITE, 0L, size)
            mapped.order(ByteOrder.nativeOrder())
            mapped.putInt(0, MAGIC)
            mapped.putInt(OFFSET_WIDTH, 0)
            mapped.putInt(OFFSET_HEIGHT, 0)
            mapped.putInt(12, 0)
            mapped.putLong(OFFSET_SEQUENCE, 0L)
            mapped.putInt(OFFSET_ACTIVE_SLOT, 0)
            mapped.putInt(OFFSET_MAX_WIDTH, MAX_WIDTH)
            mapped.putInt(OFFSET_MAX_HEIGHT, MAX_HEIGHT)
            mapped.putInt(OFFSET_SLOT_COUNT, SLOT_COUNT)
            mapped.force()
            return SharedGameFrameBuffer(file, raf, channel, mapped)
        }
    }
}
