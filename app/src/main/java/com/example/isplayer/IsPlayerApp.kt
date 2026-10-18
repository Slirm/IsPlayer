package com.example.isplayer

import android.app.Application
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.decode.VideoFrameDecoder
import com.example.isplayer.data.storage.VideoThumbnail
import com.example.isplayer.data.storage.VideoThumbnailFetcherFactory
import dagger.hilt.android.HiltAndroidApp

@HiltAndroidApp
class IsPlayerApp : Application(), ImageLoaderFactory {
    override fun newImageLoader(): ImageLoader {
        return ImageLoader.Builder(this)
            .components {
                add(VideoThumbnail.Keyer)
                add(VideoThumbnailFetcherFactory(this@IsPlayerApp))
                add(VideoFrameDecoder.Factory())
            }
            .crossfade(true)
            .build()
    }
}
