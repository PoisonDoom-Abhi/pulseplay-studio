package com.pulseplay.studio

import android.app.Application
import com.yausername.ffmpeg.FFmpeg
import com.yausername.youtubedl_android.YoutubeDL

class PulsePlayApp : Application() {
    override fun onCreate() {
        super.onCreate()
        try {
            YoutubeDL.getInstance().init(this)
            FFmpeg.getInstance().init(this)
            ytdlpInitialized = true
        } catch (e: Exception) {
            ytdlpInitialized = false
            initError = e.message
        }
    }

    companion object {
        @Volatile
        var ytdlpInitialized: Boolean = false
            private set

        @Volatile
        var initError: String? = null
            private set
    }
}
