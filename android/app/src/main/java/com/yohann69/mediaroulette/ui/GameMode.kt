package com.yohann69.mediaroulette.ui

import androidx.annotation.StringRes
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material.icons.rounded.Casino
import androidx.compose.material.icons.rounded.Grain
import androidx.compose.material.icons.rounded.HourglassTop
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.RateReview
import androidx.compose.material3.MaterialShapes
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.graphics.shapes.RoundedPolygon
import com.yohann69.mediaroulette.R
import com.yohann69.mediaroulette.media.MediaKind
import com.yohann69.mediaroulette.net.GameSettings

/** A way to play. Each has its own colour, shape and place on the wheel. */
enum class GameMode(
    val seed: Color,
    val icon: ImageVector,
    @param:StringRes val title: Int,
    val shape: RoundedPolygon,
    /** Wheel rotation that puts this mode's wedge under the pointer. */
    val wheelAngle: Float,
    /** Items needed to play, per kind. */
    val needs: Map<MediaKind, Int>,
) {
    Photo(Color(0xFFF97316), Icons.Rounded.PhotoCamera, R.string.game_settings_photo, MaterialShapes.Cookie9Sided, -30f, mapOf(MediaKind.Photo to 10)),
    Video(Color(0xFFD946EF), Icons.Rounded.PlayArrow, R.string.game_settings_video, MaterialShapes.Clover4Leaf, -90f, mapOf(MediaKind.Video to 10)),
    Mix(Color(0xFF3B82F6), Icons.Rounded.Casino, R.string.game_settings_mix, MaterialShapes.SoftBurst, -150f, mapOf(MediaKind.Photo to 20, MediaKind.Video to 20)),
    Blind(Color(0xFFEF4444), Icons.Rounded.VisibilityOff, R.string.game_settings_blind, MaterialShapes.Cookie4Sided, -210f, mapOf(MediaKind.Photo to 10)),
    TimeMachine(Color(0xFF14B8A6), Icons.Rounded.HourglassTop, R.string.game_settings_time_machine, MaterialShapes.Gem, -210f, mapOf(MediaKind.Photo to 10)),
    SlowReveal(Color(0xFF6366F1), Icons.Rounded.Grain, R.string.game_settings_slow_reveal, MaterialShapes.PixelCircle, -30f, mapOf(MediaKind.Photo to 10)),
    Caption(Color(0xFFEC4899), Icons.Rounded.RateReview, R.string.game_settings_caption_mode, MaterialShapes.Flower, -210f, mapOf(MediaKind.Photo to 10));

    /** A photo game with an extra rule: these have their own page. */
    val special: Boolean get() = this in setOf(Blind, TimeMachine, SlowReveal, Caption)
    val hasVideo: Boolean get() = MediaKind.Video in needs
    val roundChoices: List<Int> get() = if (this == Video) listOf(10) else listOf(10, 25, 50, 100)
    /** Answer times in seconds. None in Caption mode, which has its own pace. */
    val timerChoices: List<Int> get() = when {
        this == Caption -> emptyList()
        // Setting a date takes longer than tapping a name.
        this == TimeMachine -> listOf(15, 20, 30)
        else -> listOf(5, 6, 8, 10)
    }

    fun settings(rounds: Int, timer: Int, sound: Boolean) = GameSettings(
        rounds = rounds, timer = if (this == Caption) 5 else timer,
        mode = when (this) { Video -> "Video"; Mix -> "Mix"; else -> "Photo" },
        playVideoWithSound = sound, blindMode = this == Blind, timeMachine = this == TimeMachine,
        slowReveal = this == SlowReveal, captionMode = this == Caption,
    )

    companion object {
        fun of(s: GameSettings): GameMode = when {
            s.captionMode -> Caption
            s.slowReveal -> SlowReveal
            s.timeMachine -> TimeMachine
            s.blindMode -> Blind
            s.mode == "Video" -> Video
            s.mode == "Mix" -> Mix
            else -> Photo
        }
    }
}
