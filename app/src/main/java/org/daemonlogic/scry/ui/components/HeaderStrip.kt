package org.daemonlogic.scry.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import org.daemonlogic.scry.ui.theme.BrandAmber
import org.daemonlogic.scry.ui.theme.BrandBearish
import org.daemonlogic.scry.ui.theme.BrandBullish
import org.daemonlogic.scry.ui.theme.SpaceMono
import org.daemonlogic.scry.ui.theme.TextPrimary
import org.daemonlogic.scry.ui.theme.TextSecondary
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs

/**
 * Binance-aligned round line plus a three-column glanceable price strip:
 * Price to Beat, Spot with delta, and the round countdown.
 *
 * Times use the device's local time zone, and the countdown follows the server
 * clock offset.
 */
@Composable
fun HeaderStrip(
    priceToBeat: Double?,
    roundStartMs: Long,
    roundEndMs: Long,
    spotPrice: Double = 0.0,
    spotDeltaToTargetUsd: Double? = null,
    horizon: String = "",
    clockOffsetMs: Long = 0L,
    /** Explicit row provenance badge, for example `Live: 20:50` or `Locked: 20:40`. */
    rowBindingLabel: String? = null,
    modifier: Modifier = Modifier,
) {
    var nowMs by remember(roundEndMs, clockOffsetMs) { mutableStateOf(System.currentTimeMillis()) }
    LaunchedEffect(roundEndMs, clockOffsetMs) {
        while (true) {
            nowMs = maxOf(nowMs, System.currentTimeMillis())
            delay(1000L)
        }
    }
    val syncedNow = nowMs + clockOffsetMs
    val remainingMs = roundEndMs - syncedNow
    val countdown =
        if (roundEndMs <= 0L) {
            "--"
        } else if (remainingMs <= 0L) {
            "Ended"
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
    val priceToBeatText = priceToBeat?.let { String.format(Locale.US, "$%.2f", it) } ?: "--"
    val spotText = if (spotPrice > 0.0) String.format(Locale.US, "$%.2f", spotPrice) else "--"
    val deltaText =
        spotDeltaToTargetUsd?.let { delta ->
            String.format(Locale.US, "%s$%.2f", if (delta >= 0.0) "+" else "-", abs(delta))
        }
    val deltaColor = if ((spotDeltaToTargetUsd ?: 0.0) >= 0.0) BrandBullish else BrandBearish

    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "Round: ",
                    color = TextSecondary,
                    style = MaterialTheme.typography.bodySmall,
                )
                Text(
                    text = roundWindow,
                    color = TextPrimary,
                    style = MaterialTheme.typography.labelMedium.copy(fontFamily = SpaceMono, fontFeatureSettings = "tnum"),
                )
                if (rowBindingLabel != null) {
                    Text(
                        text = " \u00b7 $rowBindingLabel",
                        color = BrandAmber,
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = SpaceMono, fontFeatureSettings = "tnum"),
                        maxLines = 1,
                        softWrap = false,
                    )
                }
            }
            Text(
                text = horizon.ifBlank { "--" },
                color = TextSecondary,
                style = MaterialTheme.typography.labelMedium.copy(fontFamily = SpaceMono, fontFeatureSettings = "tnum"),
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.Bottom,
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                GlanceLabel("Price to Beat")
                GlanceValue(priceToBeatText, TextPrimary)
            }
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    GlanceLabel("Spot")
                    if (deltaText != null) {
                        Text(
                            text = deltaText,
                            color = deltaColor,
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = SpaceMono, fontFeatureSettings = "tnum"),
                            maxLines = 1,
                            softWrap = false,
                        )
                    }
                }
                GlanceValue(spotText, BrandAmber)
            }
            Column(
                modifier = Modifier.weight(1f),
                horizontalAlignment = Alignment.End,
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                GlanceLabel("Countdown")
                GlanceValue(countdown, BrandBearish, alignEnd = true)
            }
        }
    }
}

@Composable
private fun GlanceLabel(text: String) {
    Text(text = text, color = TextSecondary, style = MaterialTheme.typography.labelSmall)
}

@Composable
private fun GlanceValue(
    text: String,
    color: Color,
    alignEnd: Boolean = false,
) {
    Text(
        text = text,
        color = color,
        style = MaterialTheme.typography.headlineMedium.copy(fontFeatureSettings = "tnum"),
        fontWeight = FontWeight.Bold,
        maxLines = 1,
        softWrap = false,
        overflow = TextOverflow.Ellipsis,
        textAlign = if (alignEnd) TextAlign.End else TextAlign.Start,
    )
}

private fun dayKey(ms: Long): String = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(ms))
