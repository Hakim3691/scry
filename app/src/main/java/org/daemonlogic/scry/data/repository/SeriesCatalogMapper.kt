package org.daemonlogic.scry.data.repository

import org.daemonlogic.scry.data.db.SeriesCatalogEntity
import org.daemonlogic.scry.data.network.SeriesDescriptor

/**
 * Explicit adapter between the Room-backed series catalog and Scry domain descriptors.
 */
object SeriesCatalogMapper {
    fun toDescriptor(entity: SeriesCatalogEntity): SeriesDescriptor =
        SeriesDescriptor(
            slug = entity.slug,
            symbol = entity.symbol,
            intervalSeconds = entity.intervalSeconds,
            isActive = entity.isActive,
        )

    fun toEntity(
        descriptor: SeriesDescriptor,
        fetchedAtMs: Long,
    ): SeriesCatalogEntity =
        SeriesCatalogEntity(
            slug = descriptor.slug,
            symbol = descriptor.symbol,
            intervalSeconds = descriptor.intervalSeconds,
            isActive = descriptor.isActive,
            fetchedAtMs = fetchedAtMs,
        )
}
