package org.daemonlogic.scry.ui.model

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Row-binding badge text so mixed-row states are immediately legible.
 *
 * Renders `Live: HH:mm` or `Locked: HH:mm` (device local time). A hovered row in the
 * unlocked chart adds the `hover` qualifier. Zero or negative timestamps render `--`.
 */
fun rowBindingLabel(
    isLocked: Boolean,
    targetTimestampMs: Long,
    isHover: Boolean = false,
): String {
    val state = if (isLocked) "Locked" else "Live"
    val qualifier = if (isHover) " hover" else ""
    val time =
        if (targetTimestampMs > 0L) {
            SimpleDateFormat("HH:mm", Locale.US).format(Date(targetTimestampMs))
        } else {
            "--"
        }
    return "$state$qualifier: $time"
}
