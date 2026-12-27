package org.daemonlogic.scry.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import org.daemonlogic.scry.core.Formatters
import org.daemonlogic.scry.ui.theme.BrandBorder
import org.daemonlogic.scry.ui.theme.TextPrimary
import org.daemonlogic.scry.ui.theme.TextSecondary
import org.daemonlogic.scry.ui.theme.TextTertiary
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Compact round strip rendered between the live spot price and the chart.
 *
 * Shows the round window, the price to beat, the live Spot price and the
 * countdown to the round close. Times use the device's local time zone, and the
 * countdown follows the server clock offset.
 */
@Composable
fun HeaderStrip(
    priceToBeat: Double?,
    spotPrice: Double,
    roundStartMs: Long,
    roundEndMs: Long,
    clockOffsetMs: Long = 0L,
    modifier: Modifier = Modifier,
) {
    var nowMs by remember(roundEndMs, clockOffsetMs) { mutableStateOf(System.currentTimeMillis()) }
    LaunchedEffect(roundEndMs, clockOffsetMs) {
        while (true) {
            nowMs = System.currentTimeMillis()
            delay(1000L)
        }
    }
    val syncedNow = nowMs + clockOffsetMs
    val remainingMs = roundEndMs - syncedNow
    val countdown =
        if (roundEndMs <= 0L || remainingMs <= 0L) {
            "ENDED"
        } else {
            val total = if (remainingMs < 0L) 0L else remainingMs
            val periodMs = if (roundEndMs - roundStartMs < 3_600_000L) 3_600_000L else 86_400_000L
            val totalSecs = (total / 1000L).toInt()
            val hrs = totalSecs / 3600
            val mins = (totalSecs % 3600) / 60
            val secs = totalSecs % 60
            if (periodMs > 3_600_000L && hrs > 0) {
                String.format(Locale.US, "%02d:%02d:%02d", hrs, mins, secs)
            } else {
                String.format(Locale.US, "%02d:%02d", (totalSecs / 60), secs)
            }
        }
    val includeDate = dayKey(roundStartMs) != dayKey(syncedNow)
    val windowFmt = SimpleDateFormat(if (includeDate) "MMM dd HH:mm" else "HH:mm", Locale.US)
    val roundWindow =
        if (roundStartMs > 0L && roundEndMs > 0L) {
            "${windowFmt.format(Date(roundStartMs))}\u2013${windowFmt.format(Date(roundEndMs))}"
        } else {
            "--"
        }
    val priceToBeatText = priceToBeat?.let { Formatters.formatPrice5Dec(it) } ?: "N/A"
    val spotText = if (spotPrice > 0.0) Formatters.formatPrice5Dec(spotPrice) else "N/A"

    Row(
        modifier =
            modifier
                .fillMaxWidth()
                .background(org.daemonlogic.scry.ui.theme.BrandCard, RoundedCornerShape(10.dp))
                .border(1.dp, BrandBorder, RoundedCornerShape(10.dp))
                .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = "Round $roundWindow \u00b7 Price to Beat $priceToBeatText",
                color = TextPrimary,
                fontSize = 9.sp,
                fontFamily = org.daemonlogic.scry.ui.theme.SpaceMono,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = "Spot $spotText",
                color = TextTertiary,
                fontSize = 9.sp,
                fontFamily = org.daemonlogic.scry.ui.theme.SpaceMono,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Text(
            text = countdown,
            color = if (countdown == "ENDED") org.daemonlogic.scry.ui.theme.BrandBearish else TextSecondary,
            fontSize = 10.sp,
            fontFamily = org.daemonlogic.scry.ui.theme.SpaceMono,
            fontWeight = androidx.compose.ui.text.font.FontWeight.Bold,
            maxLines = 1,
            softWrap = false,
        )
    }
}

private fun dayKey(ms: Long): String = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(ms))
