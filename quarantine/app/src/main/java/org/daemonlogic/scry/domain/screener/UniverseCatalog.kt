package org.daemonlogic.scry.domain.screener

import org.daemonlogic.scry.data.model.ScreenedCoin

/**
 * Single source of truth for which coins the universe selector offers.
 *
 * Why this exists
 * ---------------
 * The default (`showAllActive = false`) list is the quant-screened universe: the four
 * institutional filters, then Calmar > 0 and Sharpe > 0. The `ALL ACTIVE` list is the full
 * active universe returned by [ActiveUniverse], including coins the quant screen
 * rejected. Both switches are plain predicates over those two inputs; they do not mutate
 * or cache a third list, so toggling either one cannot leave stale rows behind.
 *
 * Order of operations:
 * 1. choose the base list (`ALL ACTIVE` on -> active universe, off -> quant screen);
 * 2. apply `<= $10 Only` when it is on;
 * 3. keep the inspected coin reachable (C-99);
 * 4. apply the dropdown's type-to-filter query.
 *
 * Spec Ref: §2 Screening & Universe Discovery, §39 workspace panels, C-99
 */
object UniverseCatalog {
    /**
     * Rows after the two switches, before the selected-coin safety rule and search.
     *
     * When `showAllActive` is true and no active snapshot has loaded yet, the screened
     * rows are used as a safe fallback so the dropdown is never empty while the venue
     * fetch is still in flight. Once [activeCoins] is non-empty it replaces that fallback
     * completely (no merge with stale screened-only rows).
     */
    fun candidates(
        screenedCoins: List<ScreenedCoin>,
        activeCoins: List<ScreenedCoin>,
        showAllActive: Boolean,
        under10Only: Boolean,
    ): List<ScreenedCoin> {
        // Scry keeps only the active-coin universe: no screening, cap, rank or secondary filters.
        val source = if (activeCoins.isNotEmpty()) activeCoins else screenedCoins
        return source.distinctBy { it.symbol }
    }

    /**
     * Rows the chooser actually shows for [query].
     *
     * The selected coin is kept ahead of the list only while it passes the query: a
     * search for "b" must not pin an unrelated selected symbol into the matches. The
     * quant screen and the ten-dollar cap never hide the inspected coin (C-99).
     */
    fun visible(
        screenedCoins: List<ScreenedCoin>,
        activeCoins: List<ScreenedCoin>,
        selectedSymbol: String,
        under10Only: Boolean,
        showAllActive: Boolean,
        query: String = "",
    ): List<ScreenedCoin> {
        val capped =
            candidates(
                screenedCoins = screenedCoins,
                activeCoins = activeCoins,
                showAllActive = showAllActive,
                under10Only = under10Only,
            )
        // Scry PRD Feature 2: the start-state combo must offer coins immediately.
        // Before the venue answers (or offline), fall back to the active universe,
        // then to the pinned reference list, instead of an empty dropdown.
        val base =
            when {
                capped.isNotEmpty() -> capped
                activeCoins.isNotEmpty() -> activeCoins
                screenedCoins.isEmpty() && activeCoins.isEmpty() -> ReferenceCoins.ALL
                else -> capped
            }
        val withSelected =
            if (selectedSymbol.isBlank() || base.any { it.symbol == selectedSymbol }) {
                base
            } else {
                val selectedRow =
                    screenedCoins.firstOrNull { it.symbol == selectedSymbol }
                        ?: activeCoins.firstOrNull { it.symbol == selectedSymbol }
                        ?: ReferenceCoins.find(selectedSymbol)
                if (selectedRow != null) listOf(selectedRow) + base else base
            }
        val term = query.trim()
        return if (term.isEmpty()) {
            withSelected
        } else {
            withSelected.filter { it.symbol.contains(term, ignoreCase = true) }
        }
    }
}
