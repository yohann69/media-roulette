package com.yohann69.mediaroulette

import android.app.Application
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.video.VideoFrameDecoder
import com.yohann69.mediaroulette.data.Prefs
import com.yohann69.mediaroulette.game.GameClient
import com.yohann69.mediaroulette.media.MediaLibrary
import com.yohann69.mediaroulette.media.MediaPrep
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import okhttp3.OkHttpClient

class App : Application(), SingletonImageLoader.Factory {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    val prefs by lazy { Prefs(this) }
    val library by lazy { MediaLibrary(this, prefs) }
    val game by lazy { GameClient(scope, cacheDir, MediaPrep(this), BuildConfig.SERVER_URL, OkHttpClient()) }

    override fun onCreate() {
        super.onCreate()
        ProcessLifecycleOwner.get().lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onStart(owner: LifecycleOwner) = game.onForeground()
            override fun onStop(owner: LifecycleOwner) = game.onBackground()
        })
    }

    override fun newImageLoader(context: PlatformContext): ImageLoader =
        ImageLoader.Builder(context).components { add(VideoFrameDecoder.Factory()) }.build()
}
