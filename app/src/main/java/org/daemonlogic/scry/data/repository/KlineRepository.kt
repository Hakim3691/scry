package org.daemonlogic.scry.data.repository

import org.daemonlogic.scry.data.local.CandleDao

/** Alias for [KlinesCache]. */
class KlineRepository(
    dao: CandleDao? = null,
) : KlinesCache(dao)
