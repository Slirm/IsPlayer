package com.example.isplayer.data.storage

import java.io.IOException

internal object VideoFileName {
    fun rename(originalName: String, requestedName: String): String {
        val name = requestedName.trim()
        if (name.isBlank() || name == "." || name == ".." ||
            requestedName.any { it == '/' || it == '\\' || it.isISOControl() }) {
            throw IOException("文件名不能为空，也不能包含路径或控制字符")
        }
        val extension = originalName.lastIndexOf('.').takeIf { it > 0 }
            ?.let(originalName::substring).orEmpty()
        val base = if (extension.isNotEmpty() && name.endsWith(extension, ignoreCase = true)) {
            name.dropLast(extension.length)
        } else name
        if (base.isBlank() || base == "." || base == "..") throw IOException("请输入文件名")
        return base + extension
    }
}
