package org.daemonlogic.scry.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import org.daemonlogic.scry.data.model.ModelArtifacts
import org.daemonlogic.scry.data.model.ModelLoadStatus
import org.daemonlogic.scry.ui.theme.BrandAccent
import org.daemonlogic.scry.ui.theme.BrandBorder
import org.daemonlogic.scry.ui.theme.BrandCard
import org.daemonlogic.scry.ui.theme.BrandDark
import org.daemonlogic.scry.ui.theme.BrandSurface
import org.daemonlogic.scry.ui.theme.TextSecondary
import org.daemonlogic.scry.ui.viewmodel.AlphaPulseUiState

/**
 * Non-blocking Chronos-3 download banner (Scry PRD Feature 1 + NFRs).
 *
 * Hidden once the verified artifact is mounted. Shows download progress while
 * the first-load transfer runs, and a retry action when the transfer failed.
 */
@Composable
fun ChronosDownloadBanner(
    uiState: AlphaPulseUiState?,
    onRetry: () -> Unit,
) {
    if (uiState == null) return
    val state = uiState.modelDownloads[ModelArtifacts.CHRONOS.modelId] ?: return
    if (state.status == ModelLoadStatus.READY) return

    val downloading = state.status == ModelLoadStatus.DOWNLOADING
    Column(
        modifier =
            Modifier
                .fillMaxWidth()
                .padding(bottom = 10.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(BrandCard)
                .border(BorderStroke(1.dp, BrandBorder), RoundedCornerShape(8.dp))
                .padding(horizontal = 10.dp, vertical = 8.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text =
                    if (downloading) {
                        "Chronos-3 Mini: downloading ${(state.progress * 100).toInt()}%"
                    } else {
                        "Chronos-3 Mini: not downloaded" +
                            (uiState.chronosDownloadError?.let { " — ${it.take(60)}" } ?: "")
                    },
                color = TextSecondary,
                style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                modifier = Modifier.weight(1f),
            )
            if (!downloading) {
                Box(
                    modifier =
                        Modifier
                            .clip(RoundedCornerShape(4.dp))
                            .background(BrandSurface)
                            .border(BorderStroke(1.dp, BrandBorder), RoundedCornerShape(4.dp))
                            .clickable { onRetry() }
                            .padding(horizontal = 10.dp, vertical = 4.dp),
                ) {
                    Text(
                        text = "RETRY",
                        color = BrandAccent,
                        fontWeight = FontWeight.Bold,
                        style = MaterialTheme.typography.labelSmall,
                    )
                }
            }
        }
        if (downloading) {
            LinearProgressIndicator(
                progress = { state.progress },
                color = BrandAccent,
                trackColor = BrandDark,
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .padding(top = 6.dp)
                        .height(3.dp),
            )
        }
    }
}
