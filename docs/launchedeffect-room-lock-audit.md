# LaunchedEffect / Room lock contention audit

## Scope
Audit of the ~10s hang reported when clearing the price prediction ledger.

## Findings
- `AlphaPulseViewModel.clearLedger()` previously called `repository.clearLedger()` on the main dispatcher.
- `repository.clearLedger()` runs `predictionDao().clearAll()` and `decisionRecordDao().clearAll()` (Room).
- Room writes on the main thread can block UI and trigger lock contention with active `Flow` collectors (`observePredictions`, `observeDecisionHistory`).
- `LaunchedEffect` loops in `PredictionScreen` (spot polling, WebSocket collection) keep running during reset and can contend for the same dispatcher.

## Changes
- DB work moved to `Dispatchers.IO` via `withContext`.
- Cancellation is rethrown and timing is logged.
- Reset exits historical lock immediately.
- Only price prediction ledger is cleared; kline/pattern caches and ONNX/network sync are untouched.

## Follow-ups
- Consider cancelling or pausing spot polling while reset runs.
- Consider batching DAO deletes in one transaction.

## Reset timing and cancellation (pre-merge)
- `AlphaPulseViewModel.clearLedger()` now cancels `evaluationJob` and `assetCycleJob` before DB work.
- DB work runs on `Dispatchers.IO`; timing logged from `resetStart` to `dbCleared` and completion.
- `PredictionScreen` calls `predictionViewModel.clearPredictions()` on Reset so the readout empties immediately.
- Historical lock exits immediately via `settlementSnapshot = null`.
- LaunchedEffect re-emissions: prediction sync LaunchedEffect depends on selected symbol, predictions, and horizon filter; Reset clears predictions and exits lock to avoid stale re-emissions.
