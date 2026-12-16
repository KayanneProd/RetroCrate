package com.kayanne.retrocrate.core.ui

import android.content.Context
import android.media.AudioAttributes
import android.media.SoundPool
import android.os.Build
import android.os.SystemClock
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import com.kayanne.retrocrate.R
import com.kayanne.retrocrate.data.persistence.SettingsStore
import kotlin.random.Random

/**
 * Console-style navigation sounds (DESIGN.md §1 Delight). Original synthesized blips — see
 * design/sounds/make_sounds.py. They're driven by controller key events (the analog stick arrives
 * as D-pad keys), so touch stays silent. Off entirely when Settings → Interface sounds is off.
 * Played on the game usage, so they follow the media volume — the volume rocker a handheld player
 * actually uses — and aren't silenced by Do Not Disturb the way system sounds are.
 */
object UiSounds {
    // Played at full strength: the balance between sounds is baked into the files (make_sounds.py),
    // and the media volume is the one control. Handheld speakers are small — quieter was inaudible.
    enum class Sound(val res: Int, val volume: Float = 1f) {
        Move(R.raw.ui_move),
        Select(R.raw.ui_select),
        Back(R.raw.ui_back),
        Tab(R.raw.ui_tab),
        Install(R.raw.ui_install),
        Complete(R.raw.ui_complete),
        Error(R.raw.ui_error),
    }

    private const val MOVE_MIN_GAP_MS = 45L // holding the stick shouldn't machine-gun

    private var pool: SoundPool? = null
    private var vibrator: Vibrator? = null
    private val ids = HashMap<Sound, Int>()
    private var lastMoveAt = 0L

    fun initialize(context: Context) {
        if (pool != null) return
        val attrs = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_GAME)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()
        val p = SoundPool.Builder().setMaxStreams(4).setAudioAttributes(attrs).build()
        Sound.entries.forEach { ids[it] = p.load(context.applicationContext, it.res, 1) }
        pool = p
        vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            context.getSystemService(VibratorManager::class.java)?.defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
        }
    }

    fun play(sound: Sound) {
        if (!SettingsStore.uiSounds.value) return
        val p = pool ?: return
        val id = ids[sound] ?: return
        // A hair of pitch variation keeps repeated ticks from feeling mechanical.
        val rate = if (sound == Sound.Move) 1f + Random.nextFloat() * 0.04f - 0.02f else 1f
        p.play(id, sound.volume, sound.volume, 1, 0, rate)
    }

    /** D-pad / stick step: tick sound, plus vibration if opted in. Throttled for held directions. */
    fun onNavigate() {
        val now = SystemClock.uptimeMillis()
        if (now - lastMoveAt < MOVE_MIN_GAP_MS) return
        lastMoveAt = now
        play(Sound.Move)
        tick()
    }

    /**
     * The opt-in scroll vibration: the lightest predefined tick, on the touch usage so it follows
     * the system's touch-vibration strength. [force] plays it regardless of the setting (preview).
     */
    fun tick(force: Boolean = false) {
        if (!force && !SettingsStore.scrollHaptics.value) return
        val v = vibrator?.takeIf { it.hasVibrator() } ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val attrs = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                VibrationAttributes.createForUsage(VibrationAttributes.USAGE_TOUCH)
            } else null
            val effect = VibrationEffect.createPredefined(VibrationEffect.EFFECT_TICK)
            if (attrs != null) v.vibrate(effect, attrs) else v.vibrate(effect)
        } else {
            @Suppress("DEPRECATION")
            v.vibrate(8)
        }
    }
}
