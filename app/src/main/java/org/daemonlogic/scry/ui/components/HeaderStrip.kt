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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import org.daemonlogic.scry.core.Formatters
import org.daemonlogic.scry.ui.theme.BrandAmber
import org.daemonlogic.scry.ui.theme.BrandBorder
import org.daemonlogic.scry.ui.theme.TextPrimary
import org.daemonlogic.scry.ui.theme.TextSecondary
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/** Compact dark-green header strip rendered between the coin selector and chart. */
@Composable
fun HeaderStrip(
    priceToBeat: Double?,
    spotPrice: Double,
    spotDeltaToTargetUsd: Double?,
    roundStartMs: Long,
    roundEndMs: Long,
    clockOffsetMs: Long = 0L,
    targetPrice: Double? = null,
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
            val mins = (total / 60_000L).toInt()
            val secs = ((total % 60_000L) / 1000L).toInt()
            String.format(Locale.US, "%02d:%02d", mins, secs)
        }
    val includeDate = dayKey(roundStartMs) != dayKey(syncedNow)
    val priceToBeatText = priceToBeat?.let { Formatters.formatPrice5Dec(it) } ?: "N/A"
    val spotText = if (spotPrice > 0.0) Formatters.formatPrice5Dec(spotPrice) else "N/A"
    val deltaText =
        spotDeltaToTargetUsd?.let { delta ->
            val sign = if (delta >= 0.0) "+" else "-"
            String.format(Locale.US, "%s$%.2f", sign, kotlin.math.abs(delta))
        } ?: "N/A"
    val targetText = (targetPrice ?: priceToBeat)?.let { Formatters.formatPriceDynamic(it) } ?: "N/A"

    Row(
        modifier =
            modifier
                .fillMaxWidth()
                .background(Color(0xFF0D2B1F), RoundedCornerShape(10.dp))
                .border(1.dp, BrandBorder, RoundedCornerShape(10.dp))
                .padding(8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = "Price to Beat: $priceToBeatText",
                color = TextSecondary,
                fontSize = 9.sp,
                fontFamily = org.daemonlogic.scry.ui.theme.SpaceMono,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = "Live: $spotText  $deltaText",
                color = TextPrimary,
                fontSize = 9.sp,
                fontFamily = org.daemonlogic.scry.ui.theme.SpaceMono,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Text(
            text = countdown,
            color = if (countdown == "ENDED") Color(0xFFFF5252) else TextPrimary,
            fontSize = 11.sp,
            fontFamily = org.daemonlogic.scry.ui.theme.SpaceMono,
            fontWeight = androidx.compose.ui.text.font.FontWeight.Bold,
            maxLines = 1,
            softWrap = false,
        )
        Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = "Target",
                color = BrandAmber,
                fontSize = 8.sp,
                fontFamily = org.daemonlogic.scry.ui.theme.SpaceMono,
                fontWeight = androidx.compose.ui.text.font.FontWeight.Bold,
                maxLines = 1,
                softWrap = false,
            )
            Text(
                text = targetText,
                color = TextPrimary,
                fontSize = 9.sp,
                fontFamily = org.daemonlogic.scry.ui.theme.SpaceMono,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

private fun dayKey(ms: Long): String {
    val sdf = SimpleDateFormat("yyyy-MM-dd", Locale.US)
    sdf.timeZone = TimeZone.getTimeZone("UTC")
    return sdf.format(Date(ms))
}
