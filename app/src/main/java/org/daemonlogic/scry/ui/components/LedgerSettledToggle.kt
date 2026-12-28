package org.daemonlogic.scry.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import org.daemonlogic.scry.ui.theme.BrandAccent
import org.daemonlogic.scry.ui.theme.BrandBearish
import org.daemonlogic.scry.ui.theme.BrandBorder
import org.daemonlogic.scry.ui.theme.SpaceGrotesk
import org.daemonlogic.scry.ui.theme.SpaceMono
import org.daemonlogic.scry.ui.theme.SurfaceContainerTone
import org.daemonlogic.scry.ui.theme.TextPrimary
import org.daemonlogic.scry.ui.theme.TextSecondary

/**
 * The settled-rows switch the ledgers share.
 *
 * The ledger is a working list: what still awaits its settlement is the actionable
 * part, so settled rows are hidden by default and this button is the only way to
 * review them.
 *
 * Ported from AlphaPulse (§21 Prediction Audit Ledger).
 */
@Composable
fun LedgerSettledToggle(
    showSettled: Boolean,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(8.dp)
    Box(
        modifier =
            modifier
                .clip(shape)
                .background(SurfaceContainerTone)
                .border(1.dp, BrandBorder, shape)
                .clickable { onToggle() }
                .padding(horizontal = 12.dp, vertical = 4.dp),
    ) {
        Text(
            text = if (showSettled) "Show Pending" else "Show All",
            color = if (showSettled) BrandAccent else TextPrimary,
            style = MaterialTheme.typography.labelSmall,
            maxLines = 1,
            softWrap = false,
        )
    }
}

/**
 * One ledger action: export or clear.
 *
 * Ported from AlphaPulse (§21 Prediction Audit Ledger).
 */
@Composable
fun LedgerActionButton(
    label: String,
    icon: ImageVector,
    tint: Color,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(8.dp)
    Box(
        modifier =
            Modifier
                .clip(shape)
                .background(SurfaceContainerTone)
                .border(1.dp, BrandBorder, shape)
                .clickable { onClick() }
                .padding(horizontal = 12.dp, vertical = 4.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = tint,
                modifier = Modifier.size(14.dp),
            )
            Text(
                text = label,
                color = tint,
                style = MaterialTheme.typography.labelSmall,
                maxLines = 1,
                softWrap = false,
            )
        }
    }
}

/**
 * The header the ledgers share: title with check icon, Pend / Settled counters,
 * a filter-scoped summary line and the settled toggle plus reset action.
 *
 * Ported from AlphaPulse (§21 Prediction Audit Ledger).
 */
@Composable
fun LedgerHeader(
    title: String,
    pendingCount: Int,
    settledCount: Int,
    summary: String,
    summaryColor: Color,
    showSettled: Boolean,
    onToggleSettled: () -> Unit,
    onClearClick: () -> Unit,
    onInfoClick: (() -> Unit)? = null,
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                modifier = Modifier.weight(1f),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = Icons.Outlined.CheckCircle,
                    contentDescription = null,
                    tint = BrandAccent,
                    modifier = Modifier.size(18.dp),
                )
                Text(
                    text = title,
                    color = TextPrimary,
                    style =
                        MaterialTheme.typography.titleMedium.copy(
                            fontFamily = SpaceGrotesk,
                            fontWeight = FontWeight.SemiBold,
                        ),
                    maxLines = 1,
                )
                if (onInfoClick != null) {
                    Icon(
                        imageVector = Icons.Outlined.Info,
                        contentDescription = "Trade ideas behind this ledger",
                        tint = BrandAccent,
                        modifier =
                            Modifier
                                .size(14.dp)
                                .clickable { onInfoClick() }
                                .testTag("ledger_info_button"),
                    )
                }
            }

            Text(
                text = "Pend: $pendingCount \u00b7 Settled: $settledCount",
                color = TextSecondary,
                style =
                    MaterialTheme.typography.labelSmall.copy(
                        fontFamily = SpaceMono,
                        fontFeatureSettings = "tnum",
                    ),
                textAlign = TextAlign.End,
                maxLines = 2,
                modifier = Modifier.padding(start = 8.dp).weight(1f, fill = false),
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = summary,
                color = summaryColor,
                style =
                    MaterialTheme.typography.labelSmall.copy(
                        fontFamily = SpaceMono,
                        fontFeatureSettings = "tnum",
                    ),
                fontWeight = FontWeight.SemiBold,
                maxLines = 2,
                modifier =
                    Modifier
                        .weight(1f)
                        .padding(end = 8.dp)
                        .testTag("ledger_summary"),
            )
            Row(
                modifier = Modifier.testTag("ledger_actions"),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                LedgerSettledToggle(showSettled = showSettled, onToggle = onToggleSettled)
                LedgerActionButton("Reset", Icons.Outlined.Refresh, BrandBearish, onClearClick)
            }
        }
    }
}
