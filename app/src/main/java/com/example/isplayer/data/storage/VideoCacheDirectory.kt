package com.example.isplayer.data.storage

private val cacheDirectoryName = Regex("\\.[0-9a-fA-F]{32}")

// QQ Browser stores HLS resources here; manifests resolve them directly without a directory scan.
internal fun isVideoCacheDirectory(name: String): Boolean = cacheDirectoryName.matches(name)
