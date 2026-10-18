package com.example.isplayer.data.storage

import java.io.IOException
import java.math.BigDecimal
import java.math.RoundingMode

data class HlsPlaylistInfo(val durationMs: Long, val isMaster: Boolean)

object LocalHlsPlaylist {
    fun parse(text: String): HlsPlaylistInfo {
        val lines = text.removePrefix("\uFEFF").lineSequence().map { it.trim() }.iterator()
        if (!lines.hasNext() || lines.next() != "#EXTM3U") {
            invalid("清单缺少 #EXTM3U 标记，请选择有效的本地 m3u8 文件")
        }
        var duration = BigDecimal.ZERO
        var pendingSegment = false
        var pendingVariant = false
        var segments = 0
        var variants = 0
        var isMaster = false
        for (line in lines) {
            if (line.isEmpty()) continue
            if (!line.startsWith('#')) {
                when {
                    pendingVariant -> { variants++; pendingVariant = false }
                    pendingSegment -> { segments++; pendingSegment = false }
                    else -> invalid("清单中的视频引用缺少时长或码率信息，请重新导出下载文件")
                }
                continue
            }
            val tag = line.substringBefore(':')
            val attributes = if (tag.startsWith("#EXT-X-")) attributes(line) else emptyList()
            attributes.filter { it.name == "URI" }.forEach {
                if (!it.quoted || it.value.isBlank() || it.value.any { char -> char == '"' || char.isISOControl() }) {
                    invalid("清单中的 URI 无效，请检查分片或密钥路径")
                }
            }
            when (tag) {
                "#EXTINF" -> {
                    if (pendingSegment || pendingVariant) invalid("清单缺少分片路径，请重新下载完整视频")
                    val seconds = line.substringAfter(':', "").substringBefore(',').trim()
                    if (seconds.length > 32 || !seconds.matches(Regex("[0-9]+(?:\\.[0-9]+)?"))) {
                        invalid("清单中的分片时长无效，请重新导出下载文件")
                    }
                    duration = duration.add(BigDecimal(seconds))
                    if (duration.multiply(thousand) > maxMillis) invalid("清单总时长超出支持范围，请检查文件是否损坏")
                    pendingSegment = true
                }
                "#EXT-X-STREAM-INF" -> {
                    if (pendingVariant || pendingSegment) invalid("清单缺少子清单路径，请重新下载完整视频")
                    isMaster = true
                    pendingVariant = true
                }
                "#EXT-X-I-FRAME-STREAM-INF" -> {
                    if (attributes.none { it.name == "URI" }) invalid("清单缺少子清单路径，请重新下载完整视频")
                    isMaster = true
                    variants++
                }
                "#EXT-X-KEY", "#EXT-X-SESSION-KEY" -> validateKey(attributes)
            }
        }
        if (pendingSegment || pendingVariant) invalid("清单末尾缺少分片或子清单路径，请重新下载完整视频")
        if ((isMaster && variants == 0) || (!isMaster && segments == 0)) {
            invalid("清单没有可播放的视频分片，请确认下载已完成")
        }
        if (isMaster && segments > 0) invalid("清单混合了视频分片和主清单，请重新导出下载文件")
        return HlsPlaylistInfo(duration.multiply(thousand).setScale(0, RoundingMode.HALF_UP).toLong(), isMaster)
    }

    fun rewrite(text: String, resolve: (String) -> String): String {
        parse(text)
        return Regex("[^\\r\\n]+|[\\r\\n]+").findAll(text).joinToString("") { match ->
            val raw = match.value
            if (raw.startsWith('\r') || raw.startsWith('\n')) raw else rewriteLine(raw, resolve)
        }
    }

    private fun rewriteLine(raw: String, resolve: (String) -> String): String {
        if (raw.startsWith('\uFEFF')) return "\uFEFF" + rewriteLine(raw.substring(1), resolve)
        val line = raw.trim()
        if (line.isEmpty()) return raw
        val start = raw.indexOf(line)
        val rewritten = if (!line.startsWith('#')) {
            resolveUri(line, false, resolve)
        } else if (line.startsWith("#EXT-X-")) {
            val references = attributes(line).filter { it.name == "URI" }
            buildString {
                var position = 0
                for (reference in references) {
                    append(line, position, reference.start)
                    append(resolveUri(reference.value, true, resolve))
                    position = reference.end
                }
                append(line, position, line.length)
            }
        } else line
        return raw.substring(0, start) + rewritten + raw.substring(start + line.length)
    }

    private fun resolveUri(uri: String, quoted: Boolean, resolve: (String) -> String): String {
        val result = resolve(uri)
        if (result.isBlank() || result.any { it == '\r' || it == '\n' || (quoted && it == '"') }) {
            invalid("本地文件路径无效，请重新选择已授权的下载文件夹")
        }
        return result
    }

    private fun validateKey(attributes: List<Attribute>) {
        val method = attributes.firstOrNull { it.name == "METHOD" }?.value
        if (method != "AES-128" && method != "NONE") {
            invalid("暂不支持此清单的加密方式，请使用标准 AES-128 或未加密的本地视频")
        }
        val keyFormat = attributes.firstOrNull { it.name == "KEYFORMAT" }?.value
        if (keyFormat != null && keyFormat != "identity") {
            invalid("暂不支持 DRM 或浏览器私有加密，请使用标准 AES-128 本地视频")
        }
        if (method == "AES-128" && attributes.none { it.name == "URI" && it.quoted && it.value.isNotBlank() }) {
            invalid("加密清单缺少有效的密钥路径，请重新下载完整视频并授权整个文件夹")
        }
    }

    private fun attributes(line: String): List<Attribute> {
        val colon = line.indexOf(':')
        if (colon < 0) return emptyList()
        val result = mutableListOf<Attribute>()
        var quoted = false
        var fieldStart = colon + 1
        for (index in fieldStart..line.length) {
            if (index < line.length && line[index] == '"') quoted = !quoted
            if (index == line.length || (line[index] == ',' && !quoted)) {
                val field = line.substring(fieldStart, index)
                val equals = field.indexOf('=')
                if (equals >= 0) {
                    val name = field.substring(0, equals).trim()
                    if (result.any { it.name == name }) invalid("清单包含重复属性，请重新导出下载文件")
                    val value = field.substring(equals + 1).trim()
                    val isQuoted = value.length >= 2 && value.startsWith('"') && value.endsWith('"')
                    val valueStart = fieldStart + equals + 1 + field.substring(equals + 1).indexOf(value)
                    result.add(Attribute(
                        name,
                        if (isQuoted) value.substring(1, value.length - 1) else value,
                        isQuoted,
                        valueStart + if (isQuoted) 1 else 0,
                        valueStart + value.length - if (isQuoted) 1 else 0
                    ))
                }
                fieldStart = index + 1
            }
        }
        if (quoted) invalid("清单中的引号不完整，请检查分片或密钥路径")
        return result
    }

    private data class Attribute(val name: String, val value: String, val quoted: Boolean, val start: Int, val end: Int)

    private fun invalid(message: String): Nothing = throw IOException(message)

    private val thousand = BigDecimal(1000)
    private val maxMillis = BigDecimal.valueOf(Long.MAX_VALUE)
}
