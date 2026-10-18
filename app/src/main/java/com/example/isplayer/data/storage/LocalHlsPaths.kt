package com.example.isplayer.data.storage

import java.io.IOException

internal data class LocalHlsPath(val volume: String, val parts: List<String>)

internal object LocalHlsPaths {
    fun document(id: String): LocalHlsPath {
        val separator = id.indexOf(':')
        if (separator <= 0) invalid()
        return LocalHlsPath(id.substring(0, separator), normalize(id.substring(separator + 1)))
    }

    fun storage(path: String): LocalHlsPath {
        val parts = normalize(path)
        return when {
            parts.size >= 3 && parts[0] == "storage" && parts[1] == "emulated" &&
                parts[2].all(Char::isDigit) -> LocalHlsPath("primary", parts.drop(3))
            parts.firstOrNull() == "sdcard" -> LocalHlsPath("primary", parts.drop(1))
            parts.size >= 2 && parts[0] == "storage" && parts[1] != "emulated" ->
                LocalHlsPath(parts[1], parts.drop(2))
            else -> invalid()
        }
    }

    fun contains(root: LocalHlsPath, target: LocalHlsPath): Boolean =
        root.volume.equals(target.volume, ignoreCase = true) &&
            target.parts.take(root.parts.size) == root.parts

    fun relative(base: LocalHlsPath, reference: String, roots: List<LocalHlsPath>): LocalHlsPath {
        if (roots.none { contains(it, base) }) invalid()
        val target = LocalHlsPath(base.volume, normalize(reference, base.parts.dropLast(1)))
        if (roots.none { contains(it, target) }) invalid()
        return target
    }

    private fun normalize(path: String, initial: List<String> = emptyList()): List<String> {
        val parts = initial.toMutableList()
        path.split('/').forEach { part ->
            when (part) {
                "", "." -> Unit
                ".." -> {
                    if (parts.isEmpty()) invalid()
                    parts.removeAt(parts.lastIndex)
                }
                else -> parts += part
            }
        }
        return parts
    }

    private fun invalid(): Nothing = throw IOException(
        "清单路径超出授权范围或无法匹配，请重新授权包含清单、分片和密钥的完整下载文件夹"
    )
}
