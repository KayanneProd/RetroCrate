package com.kayanne.retrocrate.core.ui

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.text.format.DateFormat
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Battery1Bar
import androidx.compose.material.icons.rounded.Battery3Bar
import androidx.compose.material.icons.rounded.Battery5Bar
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material.icons.rounded.BatteryFull
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.kayanne.retrocrate.core.designsystem.CrateColors
import kotlinx.coroutines.delay
import java.util.Date

private data class Battery(val percent: Int, val charging: Boolean)

/**
 * Clock and battery for the top bar. The app runs fullscreen (no system status bar), so it shows
 * these itself — the two things a handheld player glances for. Low battery turns the readout red.
 */
@Composable
fun StatusCluster(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val time by produceState(formatTime(context)) {
        while (true) {
            value = formatTime(context)
            delay(60_000 - System.currentTimeMillis() % 60_000) // tick on the minute
        }
    }
    val battery by produceState<Battery?>(null) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(c: Context, intent: Intent) {
                value = intent.toBattery()
            }
        }
        // Sticky broadcast: registering returns the current state straight away.
        val sticky = ContextCompat.registerReceiver(
            context, receiver, IntentFilter(Intent.ACTION_BATTERY_CHANGED), ContextCompat.RECEIVER_NOT_EXPORTED,
        )
        value = sticky?.toBattery()
        awaitDispose { context.unregisterReceiver(receiver) }
    }

    val b = battery
    val low = b != null && b.percent <= 15 && !b.charging
    Row(
        modifier = modifier.semantics {
            contentDescription = listOfNotNull(time, b?.let { "Battery ${it.percent} percent" + if (it.charging) ", charging" else "" }).joinToString(", ")
        },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        if (b != null) {
            Icon(
                imageVector = when {
                    b.charging -> Icons.Rounded.BatteryChargingFull
                    b.percent >= 90 -> Icons.Rounded.BatteryFull
                    b.percent >= 55 -> Icons.Rounded.Battery5Bar
                    b.percent >= 25 -> Icons.Rounded.Battery3Bar
                    else -> Icons.Rounded.Battery1Bar
                },
                contentDescription = null,
                tint = if (low) CrateColors.Danger else CrateColors.TextSecondary,
                modifier = Modifier.size(18.dp),
            )
            Text(
                "${b.percent}%",
                style = MaterialTheme.typography.labelMedium,
                color = if (low) CrateColors.Danger else CrateColors.TextSecondary,
                modifier = Modifier.opticalCenter(MaterialTheme.typography.labelMedium),
            )
        }
        Text(
            time,
            style = MaterialTheme.typography.labelLarge,
            color = CrateColors.Text,
            modifier = Modifier.opticalCenter(MaterialTheme.typography.labelLarge),
        )
    }
}

private fun formatTime(context: Context): String = DateFormat.getTimeFormat(context).format(Date())

private fun Intent.toBattery(): Battery? {
    val level = getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
    val scale = getIntExtra(BatteryManager.EXTRA_SCALE, -1)
    if (level < 0 || scale <= 0) return null
    val status = getIntExtra(BatteryManager.EXTRA_STATUS, -1)
    val charging = status == BatteryManager.BATTERY_STATUS_CHARGING || status == BatteryManager.BATTERY_STATUS_FULL
    return Battery(level * 100 / scale, charging)
}
