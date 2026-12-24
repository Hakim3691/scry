package org.daemonlogic.scry.data.local

import org.daemonlogic.scry.data.repository.KlinesCache as RepoKlinesCache

/** Alias for [org.daemonlogic.scry.data.repository.KlinesCache]. */
class KlinesCache(
    dao: CandleDao? = null,
) : RepoKlinesCache(dao)
