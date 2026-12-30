# PCAPdroid 45-second smoke test for Scry v1.1.22

Run this check on a OnePlus 10 Pro with PCAPdroid before marking the caching fix complete.

## Setup
1. Force-stop Scry.
2. Start PCAPdroid capture.
3. Open Scry and wait for the first live round to load.
4. Let the app run for about 45 seconds.
5. Stop capture and review the traffic and the on-screen UI.

## Pass criteria

### Network traffic
- Total transfer for `data-api.binance.vision` is well below the earlier 1.96 MB warm-reload value.
- No repeated `endTime=` history pages appear after the first load.
- Only one `stream.binance.com:9443` socket is open.

### UI price and round match
- Header price and selected-point readout price match for the active round.
- Crosshair readout uses the active round's strip price.
- Historical mode keeps the locked snapshot until "Return to Live".

### Spot tick guard
- Outlier ticks above 0.5% in one step are rejected.
- `SPOT_TICK_REJECT` appears in logs for rejected ticks.
- The app does not freeze polling after a rejected tick.
- After two clustered ticks within 0.5%, the fast move is accepted.

### Predict.fun quote behavior
- Only LIVE quotes with verified, non-stale, two-sided round-bound data are shown.
- Unbound, stale, partial, or round-mismatched quotes fail closed.
- `PARTIAL_QUOTE` or `round_mismatch` appears when a quote is unavailable or mismatched.
- Market shows `--` and Net Edge shows `--` when no bound quote exists.

### Round settlement
- Settlement grading at `17:10` still works.
- DecisionStrip gate highlighting still works.

## Fail if
- `data-api.binance.vision` traffic is close to 1.96 MB or 2.64 MB.
- More than one Binance stream socket is open.
- Header price and readout price differ for the active round.
- An outlier tick changes the displayed spot price.
- A partial or mismatched Predict.fun quote is shown as LIVE.
- The app freezes after a rejected tick.