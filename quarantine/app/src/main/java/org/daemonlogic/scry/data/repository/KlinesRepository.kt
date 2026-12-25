package org.daemonlogic.scry.data.repository

import org.daemonlogic.scry.data.local.CandleDao

/** Alias for [KlinesCache]. */
class KlinesRepository(
    dao: CandleDao? = null,
) : KlinesCache(dao)
