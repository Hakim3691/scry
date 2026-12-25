package org.daemonlogic.scry.data.repository

import java.io.File
import org.daemonlogic.scry.data.db.AppDatabase

/**
 * Quarantine-trimmed orchestrator stub.
 *
 * The full inherited repository depended on quarantined modules (network
 * providers, adaptive engines, decision routers, pattern/strategy ledgers).
 * Those modules were quarantined; this stub preserves the type so the
 * remaining kept code and ServiceLocator compile. Functionality that relied
 * on quarantined modules is not available.
 */
class AlphaPulseRepository(
    val database: AppDatabase,
    val cacheDir: File? = null,
)
