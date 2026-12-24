package com.pulseplay.studio

import android.app.Application
import com.yausername.ffmpeg.FFmpeg
import com.yausername.youtubedl_android.YoutubeDL
import kotlin.concurrent.thread

class PulsePlayApp : Application() {
    override fun onCreate() {
        super.onCreate()
        try {
            YoutubeDL.getInstance().init(this)
            FFmpeg.getInstance().init(this)
            ytdlpInitialized = true

            // Silently keep yt-dlp nightly fresh at most once per day so YouTube 403s stay fixed!
            val prefs = getSharedPreferences("pulseplay_store", MODE_PRIVATE)
            val lastCheck = prefs.getLong("last_ytdlp_auto_update", 0L)
            val now = System.currentTimeMillis()
            if (now - lastCheck > 24L * 60L * 60L * 1000L) {
                thread(name = "ytdlp-auto-update") {
                    try {
                        YoutubeDL.getInstance().updateYoutubeDL(this, YoutubeDL.UpdateChannel._NIGHTLY)
                        prefs.edit().putLong("last_ytdlp_auto_update", now).apply()
                    } catch (_: Exception) {
                    }
                }
            }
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
