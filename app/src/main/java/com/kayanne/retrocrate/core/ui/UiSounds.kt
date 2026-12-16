package com.kayanne.retrocrate.core.ui

import android.content.Context
import android.media.AudioAttributes
import android.media.SoundPool
import android.os.SystemClock
import com.kayanne.retrocrate.R
import com.kayanne.retrocrate.data.persistence.SettingsStore
import kotlin.random.Random

/**
 * Console-style navigation sounds (DESIGN.md §1 Delight). Original synthesized blips — see
 * design/sounds/make_sounds.py. They're driven by controller key events (the analog stick arrives
 * as D-pad keys), so touch stays silent. Off entirely when Settings → Interface sounds is off. Played on the "sonification" usage so
 * they follow the system/notification volume, not the media volume.
 */
object UiSounds {
    enum class Sound(val res: Int, val volume: Float) {
        Move(R.raw.ui_move, 0.55f),
        Select(R.raw.ui_select, 0.7f),
        Back(R.raw.ui_back, 0.65f),
        Tab(R.raw.ui_tab, 0.65f),
        Install(R.raw.ui_install, 0.8f),
        Complete(R.raw.ui_complete, 0.8f),
        Error(R.raw.ui_error, 0.7f),
    }

    private const val MOVE_MIN_GAP_MS = 45L // holding the stick shouldn't machine-gun

    private var pool: SoundPool? = null
    private val ids = HashMap<Sound, Int>()
    private var lastMoveAt = 0L

    fun initialize(context: Context) {
        if (pool != null) return
        val attrs = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()
        val p = SoundPool.Builder().setMaxStreams(4).setAudioAttributes(attrs).build()
        Sound.entries.forEach { ids[it] = p.load(context.applicationContext, it.res, 1) }
        pool = p
    }

    fun play(sound: Sound) {
        if (!SettingsStore.uiSounds.value) return
        val p = pool ?: return
        val id = ids[sound] ?: return
        // A hair of pitch variation keeps repeated ticks from feeling mechanical.
        val rate = if (sound == Sound.Move) 1f + Random.nextFloat() * 0.04f - 0.02f else 1f
        p.play(id, sound.volume, sound.volume, 1, 0, rate)
    }

    /** D-pad / stick step. Throttled so a held direction doesn't machine-gun. */
    fun onNavigate() {
        val now = SystemClock.uptimeMillis()
        if (now - lastMoveAt < MOVE_MIN_GAP_MS) return
        lastMoveAt = now
        play(Sound.Move)
    }
}
