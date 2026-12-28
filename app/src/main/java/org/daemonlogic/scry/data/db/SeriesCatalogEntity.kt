package org.daemonlogic.scry.data.db

import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * One row per Predict.fun series in the cached catalog.
 *
 * The catalog is refreshed on a short TTL, so a row also records when it was
 * fetched; stale rows are replaced wholesale on the next successful fetch.
 */
@Entity(tableName = "series_catalog")
data class SeriesCatalogEntity(
    @PrimaryKey val slug: String,
    val symbol: String,
    val intervalSeconds: Int,
    val isActive: Boolean = true,
    val fetchedAtMs: Long = 0L,
)
