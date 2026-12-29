# LaunchedEffect / Room lock contention audit

## Scope
Audit of the ~10s hang reported when clearing the price prediction ledger.

## Findings
- `AlphaPulseViewModel.clearLedger()` previously called `repository.clearLedger()` on the main dispatcher.
- `repository.clearLedger()` previously ran both `predictionDao().clearAll()` and `decisionRecordDao().clearAll()` (Room).
- Room writes on the main thread can block UI and trigger lock contention with active `Flow` collectors (`observePredictions`, `observeDecisionHistory`).
- `LaunchedEffect` loops in `PredictionScreen` (spot polling, WebSocket collection) keep running during reset and can contend for the same dispatcher.

## Changes
- DB work moved to `Dispatchers.IO` via `withContext`.
- Cancellation is rethrown and timing is logged.
- Reset exits historical lock immediately.
- Only the price prediction ledger is cleared. Decision history, kline/pattern caches and ONNX/network sync are untouched.

## Follow-ups
- Consider cancelling or pausing spot polling while reset runs.
- Consider batching DAO deletes in one transaction.

## Reset timing and cancellation (pre-merge)
- `AlphaPulseViewModel.clearLedger()` cancels `evaluationJob` and `assetCycleJob` before DB work, then restarts the live cycle and a fresh evaluation after the clear.
- DB work runs on `Dispatchers.IO`; timing is logged for cancellation and completion.
- `repository.clearLedger()` deletes only `predictions`; `decision_records` stay so Reset does not wipe decision history.
- `PredictionScreen` calls `predictionViewModel.clearPredictions()` on Reset so the readout empties immediately.
- Historical lock exits immediately via `settlementSnapshot = null`.
- LaunchedEffect re-emissions: prediction sync LaunchedEffect depends on selected symbol, predictions, and horizon filter; Reset clears predictions and exits lock to avoid stale re-emissions.

## Duplicate realized-price settlement investigation
- `auditAndSelfTrain` settles every pending row whose target time has passed in one evaluation cycle.
- All rows settled in that cycle receive the same `currentSpot` as `realizedPrice`, so identical realized prices across nearby horizons are expected when the market is flat.
- The guard `!it.settled` prevents re-settling the same row; no duplicate row inserts were found.
- `backfillTelemetry` only writes when restored telemetry differs from the stored row.
- Added a non-finite/non-positive `currentSpot` guard and a debug log with settled count and spot to diagnose stale writes.
