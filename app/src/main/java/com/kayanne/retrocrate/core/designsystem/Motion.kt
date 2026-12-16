package com.kayanne.retrocrate.core.designsystem

import android.provider.Settings
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext

// Motion rules — DESIGN.md §1 Delight: springs, interruptible, 200–350 ms feel.
object CrateMotion {
    const val FocusScale = 1.06f
    const val PressScale = 0.97f

    fun <T> standard(): AnimationSpec<T> =
        spring(dampingRatio = 0.8f, stiffness = Spring.StiffnessMedium)

    fun <T> gentle(): AnimationSpec<T> =
        spring(dampingRatio = 0.9f, stiffness = Spring.StiffnessMediumLow)
}

/** True when the user turned on "Remove animations" (animator scale 0): motion must step, not move. */
@Composable
fun reduceMotion(): Boolean {
    val context = LocalContext.current
    return remember(context) {
        Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
    }
}

/** The standard spring, or an instant change when motion is reduced. */
@Composable
fun <T> crateSpring(): AnimationSpec<T> = if (reduceMotion()) snap() else CrateMotion.standard()
