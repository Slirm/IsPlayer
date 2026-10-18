package com.example.isplayer.data.storage

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import androidx.annotation.OptIn
import androidx.annotation.WorkerThread
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.exoplayer.hls.HlsMediaSource
import androidx.media3.exoplayer.hls.playlist.DefaultHlsPlaylistParserFactory
import androidx.media3.exoplayer.hls.playlist.HlsMediaPlaylist
import androidx.media3.exoplayer.hls.playlist.HlsMultivariantPlaylist
import androidx.media3.exoplayer.hls.playlist.HlsPlaylist
import androidx.media3.exoplayer.hls.playlist.HlsPlaylistParserFactory
import androidx.media3.exoplayer.hls.playlist.HlsPlaylistParser
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.upstream.ParsingLoadable
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream

@OptIn(UnstableApi::class)
class LocalHlsSupport(context: Context) {
    private val context = context.applicationContext
    private val resolver = this.context.contentResolver

    @WorkerThread
    fun readInfo(uri: Uri): HlsPlaylistInfo? = readInfo(uri, grantedTrees(), 0)

    @WorkerThread
    fun referencedFiles(uri: Uri): List<Uri> {
        val trees = grantedTrees()
        val (source, text) = readRoot(uri, trees) ?: return emptyList()
        val base = resolve(source, source.toString(), trees)
        val references = linkedSetOf<Uri>()
        LocalHlsPlaylist.rewrite(text) { reference ->
            resolve(base, reference, trees).also { references.add(it) }.toString()
        }
        return references.toList()
    }

    @WorkerThread
    internal fun thumbnailPlaylist(uri: Uri): HlsMediaPlaylist {
        val trees = grantedTrees()
        var source = resolve(uri, uri.toString(), trees)
        repeat(5) {
            val (_, text) = readRoot(source, trees) ?: throw IOException("文件不是有效的本地 m3u8 清单")
            val rewritten = LocalHlsPlaylist.rewrite(text) { resolve(source, it, trees).toString() }
            val playlist = HlsPlaylistParser().parse(source, ByteArrayInputStream(rewritten.toByteArray(Charsets.UTF_8)))
            if (playlist is HlsMediaPlaylist) return playlist
            source = (playlist as HlsMultivariantPlaylist).variants.firstOrNull()?.url
                ?: throw IOException("清单没有可用于封面的视频流")
        }
        throw IOException("子播放清单层级过深")
    }

    fun createMediaSource(item: MediaItem): MediaSource {
        val trees = grantedTrees()
        val originalUri = item.localConfiguration?.uri ?: throw IOException("未找到本地播放清单")
        val root = resolve(originalUri, originalUri.toString(), trees)
        val defaultFactory = DefaultHlsPlaylistParserFactory()
        val parserFactory = object : HlsPlaylistParserFactory {
            override fun createPlaylistParser() = wrap(defaultFactory.createPlaylistParser(), trees)

            override fun createPlaylistParser(
                multivariantPlaylist: HlsMultivariantPlaylist,
                previousMediaPlaylist: HlsMediaPlaylist?
            ) = wrap(defaultFactory.createPlaylistParser(multivariantPlaylist, previousMediaPlaylist), trees)
        }
        return HlsMediaSource.Factory(DefaultDataSource.Factory(context))
            .setPlaylistParserFactory(parserFactory)
            .createMediaSource(item.buildUpon().setUri(root).build())
    }

    @WorkerThread
    fun createMediaSourceIfHls(item: MediaItem, displayName: String): MediaSource? {
        val uri = item.localConfiguration?.uri ?: return null
        val namedPlaylist = displayName.endsWith(".m3u8", ignoreCase = true) ||
            uri.lastPathSegment.orEmpty().endsWith(".m3u8", ignoreCase = true)
        // Import already probes resources. At playback, the playlist parser validates them as loaded.
        if (!namedPlaylist && readRoot(uri, grantedTrees()) == null) return null
        return createMediaSource(item)
    }

    fun resolve(baseUri: Uri, reference: String): Uri = resolve(baseUri, reference, grantedTrees())

    private fun wrap(
        delegate: ParsingLoadable.Parser<HlsPlaylist>,
        trees: List<GrantedTree>
    ) = ParsingLoadable.Parser<HlsPlaylist> { uri, input ->
        val text = readPlaylist(input) ?: throw IOException("文件不是有效的本地 m3u8 清单")
        val rewritten = LocalHlsPlaylist.rewrite(text) { resolve(uri, it, trees).toString() }
        delegate.parse(uri, ByteArrayInputStream(rewritten.toByteArray(Charsets.UTF_8)))
    }

    private fun readInfo(uri: Uri, trees: List<GrantedTree>, depth: Int): HlsPlaylistInfo? {
        val (source, text) = readRoot(uri, trees) ?: return null
        val info = LocalHlsPlaylist.parse(text)
        val base = resolve(source, source.toString(), trees)
        LocalHlsPlaylist.rewrite(text) { resolve(base, it, trees).toString() }

        val firstEntry = text.lineSequence().map(String::trim)
            .firstOrNull { it.isNotEmpty() && !it.startsWith('#') && !it.startsWith('\uFEFF') }
        // Probe only the keys and first segment; playback reports any later missing segment.
        val checkedKeys = mutableSetOf<Uri>()
        text.lineSequence().map(String::trim).filter {
            it.startsWith("#EXT-X-KEY:") || it.startsWith("#EXT-X-SESSION-KEY:")
        }.forEach { line ->
            if (Regex("(?:^|,)\\s*METHOD\\s*=\\s*NONE\\s*(?:,|$)").containsMatchIn(line.substringAfter(':'))) return@forEach
            val reference = Regex("(?:^|,)\\s*URI\\s*=\\s*\"([^\"]+)\"")
                .find(line.substringAfter(':'))?.groupValues?.get(1) ?: return@forEach
            val key = resolve(base, reference, trees)
            if (checkedKeys.add(key)) {
                open(key).use { input ->
                    var count = 0
                    while (count <= 16 && input.read() != -1) count++
                    if (count != 16) throw IOException("AES-128 密钥必须是 16 字节，请重新下载视频或检查密钥文件")
                }
            }
        }
        if (info.isMaster) {
            if (depth >= 4 || firstEntry == null) return info
            val child = readInfo(resolve(base, firstEntry, trees), trees, depth + 1)
                ?: throw IOException("子播放清单不是有效的 m3u8 文件")
            return info.copy(durationMs = child.durationMs)
        }
        firstEntry?.let { reference ->
            open(resolve(base, reference, trees)).use { input ->
                if (input.read() == -1) throw IOException("首个视频分片为空，请检查下载是否完整")
            }
        }
        return info
    }

    private fun readRoot(uri: Uri, trees: List<GrantedTree>): Pair<Uri, String>? {
        val source = when (uri.scheme) {
            "content", "file" -> uri
            null -> Uri.fromFile(File(uri.toString()))
            else -> throw IOException("只支持本地离线清单，不能访问网络或浏览器私有地址")
        }
        val input = try {
            open(source)
        } catch (exception: IOException) {
            if (source.scheme != "file") throw exception
            open(resolve(source, source.toString(), trees))
        }
        val text = input.use(::readPlaylist) ?: return null
        return source to text
    }

    private fun open(uri: Uri): InputStream = try {
        resolver.openInputStream(uri) ?: throw IOException("无法读取本地文件，请重新授权视频所在的完整文件夹")
    } catch (exception: SecurityException) {
        throw IOException("无法读取本地文件，请重新授权包含清单、分片和密钥的完整文件夹", exception)
    } catch (exception: java.io.FileNotFoundException) {
        throw IOException("本地清单、分片或密钥不存在，请检查下载是否完整并重新授权文件夹", exception)
    }

    private fun readPlaylist(input: InputStream): String? {
        val prefix = ByteArray(10)
        var length = 0
        while (length < prefix.size) {
            val count = input.read(prefix, length, prefix.size - length)
            if (count == -1) break
            length += count
        }
        if (!String(prefix, 0, length, Charsets.UTF_8).removePrefix("\uFEFF").startsWith("#EXTM3U")) return null
        val output = ByteArrayOutputStream()
        output.write(prefix, 0, length)
        val buffer = ByteArray(8192)
        while (true) {
            val count = input.read(buffer)
            if (count == -1) break
            if (output.size() + count > MAX_PLAYLIST_BYTES) throw IOException("播放清单超过 2 MiB，暂不支持导入")
            output.write(buffer, 0, count)
        }
        return output.toString("UTF-8").removePrefix("\uFEFF")
    }

    private fun resolve(baseUri: Uri, reference: String, trees: List<GrantedTree>): Uri {
        val uri = Uri.parse(reference)
        if (uri.query != null || uri.fragment != null) throw IOException("本地清单引用不能包含查询参数或片段")
        val target = when (uri.scheme?.lowercase()) {
            "content" -> documentPath(uri)
            "file" -> {
                if (!uri.authority.isNullOrEmpty()) throw IOException("不支持此本地文件地址")
                LocalHlsPaths.storage(uri.path.orEmpty())
            }
            null -> {
                if (uri.authority != null) throw IOException("只支持本地离线清单，不能访问网络地址")
                val path = uri.path.orEmpty()
                if (path.startsWith('/')) LocalHlsPaths.storage(path) else {
                    val base = documentPath(baseUri)
                    LocalHlsPaths.relative(base, path, trees.map { it.path })
                }
            }
            else -> throw IOException("只支持本地离线清单，不能访问网络或浏览器私有地址")
        }
        val tree = matchingTree(target, trees) ?: throw folderPermissionError()
        return DocumentsContract.buildDocumentUriUsingTree(
            tree.uri, "${tree.path.volume}:${target.parts.joinToString("/")}"
        )
    }

    private fun documentPath(uri: Uri): LocalHlsPath {
        if (uri.scheme != "content" || uri.authority != EXTERNAL_STORAGE_AUTHORITY) throw folderPermissionError()
        val id = try {
            DocumentsContract.getDocumentId(uri)
        } catch (_: IllegalArgumentException) {
            throw folderPermissionError()
        }
        return LocalHlsPaths.document(id)
    }

    private fun grantedTrees(): List<GrantedTree> = resolver.persistedUriPermissions.mapNotNull { permission ->
        if (!permission.isReadPermission || permission.uri.authority != EXTERNAL_STORAGE_AUTHORITY ||
            !DocumentsContract.isTreeUri(permission.uri)) return@mapNotNull null
        try {
            GrantedTree(permission.uri, LocalHlsPaths.document(DocumentsContract.getTreeDocumentId(permission.uri)))
        } catch (_: IllegalArgumentException) {
            null
        } catch (_: IOException) {
            null
        }
    }

    private fun matchingTree(path: LocalHlsPath, trees: List<GrantedTree>): GrantedTree? = trees
        .filter { tree -> LocalHlsPaths.contains(tree.path, path) }
        .maxByOrNull { it.path.parts.size }

    private fun folderPermissionError() = IOException(
        "请通过“添加文件夹”授权包含清单、分片和密钥的完整下载文件夹；仅选择清单文件不足以读取离线视频"
    )

    private data class GrantedTree(val uri: Uri, val path: LocalHlsPath)

    private companion object {
        const val EXTERNAL_STORAGE_AUTHORITY = "com.android.externalstorage.documents"
        const val MAX_PLAYLIST_BYTES = 2 * 1024 * 1024
    }
}
