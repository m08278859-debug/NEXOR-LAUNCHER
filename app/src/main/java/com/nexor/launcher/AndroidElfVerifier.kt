package com.nexor.launcher

import java.io.File

/**
 * Rejects placeholder files, desktop natives, 32-bit objects and non-ARM64
 * libraries before the embedded runtime tries to load them.
 */
internal object AndroidElfVerifier {
    private const val ELF_HEADER_BYTES = 20
    private const val ELF_CLASS_64 = 2
    private const val ELF_DATA_LITTLE_ENDIAN = 1
    private const val ELF_VERSION_CURRENT = 1
    private const val ELF_TYPE_SHARED_OBJECT = 3
    private const val ELF_MACHINE_AARCH64 = 183

    fun requireArm64SharedLibrary(file: File) {
        require(file.isFile) { "Нативная библиотека не найдена: ${file.name}" }
        require(file.length() >= ELF_HEADER_BYTES) { "Файл слишком мал для ELF: ${file.name}" }
        val header = ByteArray(ELF_HEADER_BYTES)
        file.inputStream().use { input ->
            var offset = 0
            while (offset < header.size) {
                val count = input.read(header, offset, header.size - offset)
                require(count > 0) { "Не удалось прочитать ELF-заголовок: ${file.name}" }
                offset += count
            }
        }

        require(
            header[0] == 0x7f.toByte() &&
                header[1] == 'E'.code.toByte() &&
                header[2] == 'L'.code.toByte() &&
                header[3] == 'F'.code.toByte()
        ) { "Файл не является ELF-библиотекой: ${file.name}" }
        require((header[4].toInt() and 0xff) == ELF_CLASS_64) {
            "Нужна 64-битная библиотека: ${file.name}"
        }
        require((header[5].toInt() and 0xff) == ELF_DATA_LITTLE_ENDIAN) {
            "Нужен little-endian ELF: ${file.name}"
        }
        require((header[6].toInt() and 0xff) == ELF_VERSION_CURRENT) {
            "Неподдерживаемая версия ELF: ${file.name}"
        }
        val objectType = (header[16].toInt() and 0xff) or
            ((header[17].toInt() and 0xff) shl 8)
        require(objectType == ELF_TYPE_SHARED_OBJECT) {
            "Файл не является динамической библиотекой: ${file.name}"
        }
        val machine = (header[18].toInt() and 0xff) or
            ((header[19].toInt() and 0xff) shl 8)
        require(machine == ELF_MACHINE_AARCH64) {
            "Библиотека собрана не для ARM64 (e_machine=$machine): ${file.name}"
        }
    }
}
