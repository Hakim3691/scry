# Scry Keep-vs-Delete Manifest

Date: December 25, 2026
Project: Scry (`org.daemonlogic.scry`)
Mode: READ-ONLY scoping. No files deleted or modified.

## 1. Summary Counts

| Category | Current | Projected |
|---|---:|---:|
| source (Kotlin main) | 146 | 38 |
| test | 33 | 0 (see phased notes) |
| ui_resource | 27 | 27 |
| native | 6 | 0 (see notes) |
| build/config/other/docs/script/asset | 21 | 20 (minus deleted png) |
| Total audited entries | 234 | ~85 |

Note: `1798101781154.png` already deleted in commit c731499.

## 2. KEEP Manifest (38 source files)

| # | Path | Role |
|---:|---|---|
| 1 | `app/src/main/java/org/daemonlogic/scry/MainActivity.kt` | App entry point; hosts AlphaPulse + Prediction view models. |
| 2 | `app/src/main/java/org/daemonlogic/scry/ScryApplication.kt` | Application class; crash-log handler. |
| 3 | `app/src/main/java/org/daemonlogic/scry/core/Formatters.kt` | Price/number formatting helpers used by UI. |
| 4 | `app/src/main/java/org/daemonlogic/scry/data/db/AppDatabase.kt` | Room database + migrations. |
| 5 | `app/src/main/java/org/daemonlogic/scry/data/db/Daos.kt` | Room DAOs (Prediction, ActiveCoins, ...). |
| 6 | `app/src/main/java/org/daemonlogic/scry/data/db/Entities.kt` | Room entities (Prediction, ScreenedCoin, ActiveCoins, ...). |
| 7 | `app/src/main/java/org/daemonlogic/scry/data/local/CandleDao.kt` | HTF candle DAO (Room-first delta sync). |
| 8 | `app/src/main/java/org/daemonlogic/scry/data/local/CandleEntity.kt` | HTF candle (klines) entity. |
| 9 | `app/src/main/java/org/daemonlogic/scry/data/model/BundledModelInstaller.kt` | In-place APK-bundled model install (upgrade persistence). |
| 10 | `app/src/main/java/org/daemonlogic/scry/data/model/ModelArtifactInstaller.kt` | HTTPS download + SHA-256 verify + atomic promote. |
| 11 | `app/src/main/java/org/daemonlogic/scry/data/model/ModelArtifactSource.kt` | Artifact URLs/sizes/sha256 (incl. Chronos). |
| 12 | `app/src/main/java/org/daemonlogic/scry/data/model/ModelArtifactsVerifier.kt` | SHA-256 verification of on-disk artifacts. |
| 13 | `app/src/main/java/org/daemonlogic/scry/data/model/ModelDownloadManager.kt` | Facade over ModelDownloadStore. |
| 14 | `app/src/main/java/org/daemonlogic/scry/data/model/ModelDownloadStore.kt` | Download/mount state of truth + READY persistence. |
| 15 | `app/src/main/java/org/daemonlogic/scry/data/repository/AlphaPulseRepository.kt` | Central prediction orchestrator (inherited; to be trimmed). |
| 16 | `app/src/main/java/org/daemonlogic/scry/data/repository/KlinesCache.kt` | Klines cache over CandleDao. |
| 17 | `app/src/main/java/org/daemonlogic/scry/di/ServiceLocator.kt` | DI graph (to be trimmed). |
| 18 | `app/src/main/java/org/daemonlogic/scry/domain/BucketClockScheduler.kt` | Prediction-market core: bucket clock. |
| 19 | `app/src/main/java/org/daemonlogic/scry/domain/HorizonFeedRouter.kt` | Prediction-market core: horizon feed routing. |
| 20 | `app/src/main/java/org/daemonlogic/scry/domain/MarketEdgeEvaluator.kt` | Prediction-market core: edge evaluation. |
| 21 | `app/src/main/java/org/daemonlogic/scry/domain/QuantileProbabilityEstimator.kt` | Prediction-market core: quantile probability. |
| 22 | `app/src/main/java/org/daemonlogic/scry/domain/ml/onnx/Chronos3Adapter.kt` | Chronos-3 input/output adapter. |
| 23 | `app/src/main/java/org/daemonlogic/scry/domain/ml/onnx/OnnxChronosEngine.kt` | ONNX runtime wrapper for Chronos-3. |
| 24 | `app/src/main/java/org/daemonlogic/scry/engine/BackgroundEvaluationEngine.kt` | Background eval loop (used by view model). |
| 25 | `app/src/main/java/org/daemonlogic/scry/engine/EvaluationContinuity.kt` | Eval continuity label helper. |
| 26 | `app/src/main/java/org/daemonlogic/scry/ui/components/CoinDropdown.kt` | Coin selector dropdown. |
| 27 | `app/src/main/java/org/daemonlogic/scry/ui/components/LedgerSettledToggle.kt` | Settled toggle (used by ledger section). |
| 28 | `app/src/main/java/org/daemonlogic/scry/ui/components/PinnedLedgerTable.kt` | Pinned ledger table (used by ledger section). |
| 29 | `app/src/main/java/org/daemonlogic/scry/ui/components/PredictionLedgerSection.kt` | Settlement ledger section + filters. |
| 30 | `app/src/main/java/org/daemonlogic/scry/ui/model/AppMode.kt` | App mode enum. |
| 31 | `app/src/main/java/org/daemonlogic/scry/ui/screens/ChronosDownloadBanner.kt` | Non-blocking Chronos-3 download/verify banner. |
| 32 | `app/src/main/java/org/daemonlogic/scry/ui/screens/PredictionScreen.kt` | Results tab: horizons, ledger, coin selector. |
| 33 | `app/src/main/java/org/daemonlogic/scry/ui/screens/ScryStartScreen.kt` | Coin selector (Feature 2). |
| 34 | `app/src/main/java/org/daemonlogic/scry/ui/theme/Color.kt` | Color palette (incl. AlphaPulse palette aliases). |
| 35 | `app/src/main/java/org/daemonlogic/scry/ui/theme/Theme.kt` | Compose theme (MyApplicationTheme). |
| 36 | `app/src/main/java/org/daemonlogic/scry/ui/theme/Type.kt` | Typography. |
| 37 | `app/src/main/java/org/daemonlogic/scry/ui/viewmodel/AlphaPulseViewModel.kt` | Central state orchestrator (inherited; to be trimmed). |
| 38 | `app/src/main/java/org/daemonlogic/scry/ui/viewmodel/PredictionViewModel.kt` | Prediction UI state holder. |

## 3. DELETE / QUARANTINE Manifest (108 source files)

Grouped by package. Impact notes follow each group.

### ScryAliases.kt (1 files)

Impact: Review before deletion.

- `app/src/main/java/org/daemonlogic/scry/ScryAliases.kt`

### data/db (6 files)

Impact: Room: remove unused entities/DAOs; keep migrations that touch kept tables (predictions, active_coins, htf_candles).

- `app/src/main/java/org/daemonlogic/scry/data/db/Catalogue.kt`
- `app/src/main/java/org/daemonlogic/scry/data/db/PatternLedger.kt`
- `app/src/main/java/org/daemonlogic/scry/data/db/ProactiveAuditLedger.kt`
- `app/src/main/java/org/daemonlogic/scry/data/db/StrategySignalLedger.kt`
- `app/src/main/java/org/daemonlogic/scry/data/db/UniverseCache.kt`
- `app/src/main/java/org/daemonlogic/scry/data/db/WorkspaceSchema.kt`

### data/local (5 files)

Impact: Remove inherited workspace entities/DAOs and alias classes; keep CandleEntity/CandleDao.

- `app/src/main/java/org/daemonlogic/scry/data/local/Daos.kt`
- `app/src/main/java/org/daemonlogic/scry/data/local/Entities.kt`
- `app/src/main/java/org/daemonlogic/scry/data/local/KlinesCache.kt`
- `app/src/main/java/org/daemonlogic/scry/data/local/SessionStartStore.kt`
- `app/src/main/java/org/daemonlogic/scry/data/local/ThresholdStore.kt`

### data/model (6 files)

Impact: Remove inherited model/asset model classes; keep Chronos download/verify/install pipeline.

- `app/src/main/java/org/daemonlogic/scry/data/model/AssetModels.kt`
- `app/src/main/java/org/daemonlogic/scry/data/model/CampaignModels.kt`
- `app/src/main/java/org/daemonlogic/scry/data/model/ChartPoint.kt`
- `app/src/main/java/org/daemonlogic/scry/data/model/MarketModels.kt`
- `app/src/main/java/org/daemonlogic/scry/data/model/ModelManager.kt`
- `app/src/main/java/org/daemonlogic/scry/data/model/RiskAndVenueModels.kt`

### data/network (7 files)

Impact: Remove all exchange providers except what BinanceKlines needs; BinanceKlinesRepository does not exist yet (add if needed).

- `app/src/main/java/org/daemonlogic/scry/data/network/BinanceProvider.kt`
- `app/src/main/java/org/daemonlogic/scry/data/network/BinanceWebSocketManager.kt`
- `app/src/main/java/org/daemonlogic/scry/data/network/BybitProvider.kt`
- `app/src/main/java/org/daemonlogic/scry/data/network/CycleNetworkBudget.kt`
- `app/src/main/java/org/daemonlogic/scry/data/network/FailoverExchangeProvider.kt`
- `app/src/main/java/org/daemonlogic/scry/data/network/HyperliquidProvider.kt`
- `app/src/main/java/org/daemonlogic/scry/data/network/ResilientBinanceClient.kt`

### data/remote (1 files)

Impact: Remove NewsTickerFetcher (news feature dropped).

- `app/src/main/java/org/daemonlogic/scry/data/remote/NewsTickerFetcher.kt`

### data/repository (10 files)

Impact: Remove inherited repositories/aliases; keep KlinesCache + AlphaPulseRepository (orchestrator, to be trimmed).

- `app/src/main/java/org/daemonlogic/scry/data/repository/CatalogueRepository.kt`
- `app/src/main/java/org/daemonlogic/scry/data/repository/DecisionAuditJoin.kt`
- `app/src/main/java/org/daemonlogic/scry/data/repository/DecisionCoalescing.kt`
- `app/src/main/java/org/daemonlogic/scry/data/repository/DecisionLedgerJoin.kt`
- `app/src/main/java/org/daemonlogic/scry/data/repository/FetchThrottle.kt`
- `app/src/main/java/org/daemonlogic/scry/data/repository/KlineCache.kt`
- `app/src/main/java/org/daemonlogic/scry/data/repository/KlineRepository.kt`
- `app/src/main/java/org/daemonlogic/scry/data/repository/KlinesRepository.kt`
- `app/src/main/java/org/daemonlogic/scry/data/repository/RoomKlinesCache.kt`
- `app/src/main/java/org/daemonlogic/scry/data/repository/ThresholdConfigService.kt`

### domain/adaptive (10 files)

Impact: Drop all adaptive engines incl. News Catalyst/Ticker; AlphaPulseRepository must stop calling them.

- `app/src/main/java/org/daemonlogic/scry/domain/adaptive/AdaptiveConfig.kt`
- `app/src/main/java/org/daemonlogic/scry/domain/adaptive/AdaptiveDecisionEngine.kt`
- `app/src/main/java/org/daemonlogic/scry/domain/adaptive/AdaptiveStateStore.kt`
- `app/src/main/java/org/daemonlogic/scry/domain/adaptive/DecisionMetaLabeler.kt`
- `app/src/main/java/org/daemonlogic/scry/domain/adaptive/LiquidityExecutionEngine.kt`
- `app/src/main/java/org/daemonlogic/scry/domain/adaptive/MarketRegimeEngine.kt`
- `app/src/main/java/org/daemonlogic/scry/domain/adaptive/MidnightTraining.kt`
- `app/src/main/java/org/daemonlogic/scry/domain/adaptive/ModelHealth.kt`
- `app/src/main/java/org/daemonlogic/scry/domain/adaptive/NewsCatalystEngine.kt`
- `app/src/main/java/org/daemonlogic/scry/domain/adaptive/NewsTickerEngine.kt`

### domain/agent (1 files)

Impact: Drop Agent (inherited).

- `app/src/main/java/org/daemonlogic/scry/domain/agent/Agent.kt`

### domain/campaign (7 files)

Impact: Drop campaign module.

- `app/src/main/java/org/daemonlogic/scry/domain/campaign/CampaignReadinessGate.kt`
- `app/src/main/java/org/daemonlogic/scry/domain/campaign/EvidenceInForce.kt`
- `app/src/main/java/org/daemonlogic/scry/domain/campaign/LayeredEvidence.kt`
- `app/src/main/java/org/daemonlogic/scry/domain/campaign/PredictionCampaignBuilder.kt`
- `app/src/main/java/org/daemonlogic/scry/domain/campaign/SignalEvidence.kt`
- `app/src/main/java/org/daemonlogic/scry/domain/campaign/StagingPrecondition.kt`
- `app/src/main/java/org/daemonlogic/scry/domain/campaign/ThresholdConfig.kt`

### domain/catalogue (1 files)

Impact: Drop TradeIdeasCatalog.

- `app/src/main/java/org/daemonlogic/scry/domain/catalogue/TradeIdeasCatalog.kt`

### domain/data (1 files)

Impact: Drop ExchangeDataProvider (if unused by kept klines path).

- `app/src/main/java/org/daemonlogic/scry/domain/data/ExchangeDataProvider.kt`

### domain/decision (6 files)

Impact: Drop decision routers except what prediction core needs; keep Needle3 only if native kept.

- `app/src/main/java/org/daemonlogic/scry/domain/decision/CoinCalibrationOrchestrator.kt`
- `app/src/main/java/org/daemonlogic/scry/domain/decision/DecisionModelCatalog.kt`
- `app/src/main/java/org/daemonlogic/scry/domain/decision/DecisionRouter.kt`
- `app/src/main/java/org/daemonlogic/scry/domain/decision/Needle3DecisionRouter.kt`
- `app/src/main/java/org/daemonlogic/scry/domain/decision/Needle3Engine.kt`
- `app/src/main/java/org/daemonlogic/scry/domain/decision/Needle3Jni.kt`

### domain/ensemble (4 files)

Impact: Drop ensemble weighting/calibration (Chronos/TimesFM/Kronos members).

- `app/src/main/java/org/daemonlogic/scry/domain/ensemble/CoinCalibration.kt`
- `app/src/main/java/org/daemonlogic/scry/domain/ensemble/CoinCalibrationPipeline.kt`
- `app/src/main/java/org/daemonlogic/scry/domain/ensemble/EnsembleWeighting.kt`
- `app/src/main/java/org/daemonlogic/scry/domain/ensemble/ThirtyDayBinanceCalibration.kt`

### domain/ml (12 files)

Impact: Drop Kronos/TimesFM/UqLob/legacy; keep only onnx/Chronos files listed in KEEP.

- `app/src/main/java/org/daemonlogic/scry/domain/ml/CandlestickPatternEngine.kt`
- `app/src/main/java/org/daemonlogic/scry/domain/ml/KronosProvider.kt`
- `app/src/main/java/org/daemonlogic/scry/domain/ml/ModelRuntime.kt`
- `app/src/main/java/org/daemonlogic/scry/domain/ml/OnnxChronosEngine.kt`
- `app/src/main/java/org/daemonlogic/scry/domain/ml/TsfmPrediction.kt`
- `app/src/main/java/org/daemonlogic/scry/domain/ml/TsfmProvider.kt`
- `app/src/main/java/org/daemonlogic/scry/domain/ml/UqLobEngine.kt`
- `app/src/main/java/org/daemonlogic/scry/domain/ml/UqLobModel.kt`
- `app/src/main/java/org/daemonlogic/scry/domain/ml/onnx/ChronosCovariateHook.kt`
- `app/src/main/java/org/daemonlogic/scry/domain/ml/onnx/TimesFmAdapter.kt`
- `app/src/main/java/org/daemonlogic/scry/domain/ml/onnx/TsfmForecast.kt`
- `app/src/main/java/org/daemonlogic/scry/domain/ml/onnx/TsfmForecaster.kt`

### domain/pattern (9 files)

Impact: Drop pattern module.

- `app/src/main/java/org/daemonlogic/scry/domain/pattern/PatternClassifier.kt`
- `app/src/main/java/org/daemonlogic/scry/domain/pattern/PatternComposite.kt`
- `app/src/main/java/org/daemonlogic/scry/domain/pattern/PatternForecastEvidence.kt`
- `app/src/main/java/org/daemonlogic/scry/domain/pattern/PatternLedgerEngine.kt`
- `app/src/main/java/org/daemonlogic/scry/domain/pattern/PatternSequence.kt`
- `app/src/main/java/org/daemonlogic/scry/domain/pattern/PatternSgdLearner.kt`
- `app/src/main/java/org/daemonlogic/scry/domain/pattern/PatternSkipAudit.kt`
- `app/src/main/java/org/daemonlogic/scry/domain/pattern/PatternTaxonomy.kt`
- `app/src/main/java/org/daemonlogic/scry/domain/pattern/PatternTrajectory.kt`

### domain/presentation (2 files)

Impact: Drop presentation helpers.

- `app/src/main/java/org/daemonlogic/scry/domain/presentation/ForecastAvailability.kt`
- `app/src/main/java/org/daemonlogic/scry/domain/presentation/LedgerPresentation.kt`

### domain/quality (1 files)

Impact: Drop MicrostructureGuard.

- `app/src/main/java/org/daemonlogic/scry/domain/quality/MicrostructureGuard.kt`

### domain/quant (5 files)

Impact: Drop quant helpers not in prediction core.

- `app/src/main/java/org/daemonlogic/scry/domain/quant/PredictionStateMachine.kt`
- `app/src/main/java/org/daemonlogic/scry/domain/quant/QuantMath.kt`
- `app/src/main/java/org/daemonlogic/scry/domain/quant/QuantModels.kt`
- `app/src/main/java/org/daemonlogic/scry/domain/quant/QuantNarrativeAgent.kt`
- `app/src/main/java/org/daemonlogic/scry/domain/quant/TradeTapeAnalyzer.kt`

### domain/screener (6 files)

Impact: Drop screener module (keep ReferenceCoins? used by PredictionScreen; check).

- `app/src/main/java/org/daemonlogic/scry/domain/screener/ActiveUniverse.kt`
- `app/src/main/java/org/daemonlogic/scry/domain/screener/ReferenceCoins.kt`
- `app/src/main/java/org/daemonlogic/scry/domain/screener/ScreenedUniverseCache.kt`
- `app/src/main/java/org/daemonlogic/scry/domain/screener/ScreenedUniverseFilter.kt`
- `app/src/main/java/org/daemonlogic/scry/domain/screener/UnifiedUniverseScreener.kt`
- `app/src/main/java/org/daemonlogic/scry/domain/screener/UniverseCatalog.kt`

### domain/strategy (4 files)

Impact: Drop strategy module.

- `app/src/main/java/org/daemonlogic/scry/domain/strategy/QuantSignals.kt`
- `app/src/main/java/org/daemonlogic/scry/domain/strategy/QuantStrategyEngine.kt`
- `app/src/main/java/org/daemonlogic/scry/domain/strategy/StrategyOutcomeGrader.kt`
- `app/src/main/java/org/daemonlogic/scry/domain/strategy/TechnicalScreeners.kt`

### ui/CoinDropdown.kt (1 files)

Impact: Review before deletion.

- `app/src/main/java/org/daemonlogic/scry/ui/CoinDropdown.kt`

### ui/WorkspaceSelection.kt (1 files)

Impact: Review before deletion.

- `app/src/main/java/org/daemonlogic/scry/ui/WorkspaceSelection.kt`

### ui/components (1 files)

Impact: Drop ScreenedUniverseCard.

- `app/src/main/java/org/daemonlogic/scry/ui/components/ScreenedUniverseCard.kt`

## 4. Phased Removal Order

Run `./gradlew ktlintCheck detekt testDebugUnitTest assembleDebug` after each batch. Commit each batch separately.

- **Batch 0:** Already done: deleted 1798101781154.png (commit c731499).
- **Batch 1:** Leaf aliases and unused helpers: ScryAliases.kt, ui/CoinDropdown.kt alias, KlineCache/KlineRepository/KlinesRepository/RoomKlinesCache aliases, local/KlinesCache alias, domain/ml/OnnxChronosEngine alias, ChronosCovariateHook.kt. (Low risk.)
- **Batch 2:** Inherited domain modules not on Chronos path: domain/campaign, domain/pattern, domain/strategy, domain/screener (except ReferenceCoins check), domain/quant (except BucketClock/Quantile/MarketEdge/ HorizonFeed are kept), domain/presentation, domain/quality, domain/catalogue, domain/agent, domain/data, domain/ensemble, domain/adaptive (all), domain/decision (except kept core). Trim AlphaPulseRepository/AlphaPulseViewModel calls into these modules first.
- **Batch 3:** Inherited ML legacy: domain/ml/KronosProvider, UqLob*, CandlestickPatternEngine, TsfmPrediction, TsfmProvider, ModelRuntime, TimesFmAdapter, TsfmForecast, TsfmForecaster (move Chronos-only). Remove Kronos/TimesFM from ensemble + repository.
- **Batch 4:** Inherited data layer: data/db (Catalogue, PatternLedger, ProactiveAuditLedger, StrategySignalLedger, UniverseCache, WorkspaceSchema), data/local (Asset/Campaign/Audit entities+DAOs, SessionStartStore, ThresholdStore, KlinesCache alias), data/model (Asset/Campaign/Chart/Market/ModelManager/Risk models), data/network (all providers), data/remote (NewsTickerFetcher), data/repository (Catalogue/Decision*/FetchThrottle/ThresholdConfigService + aliases).
- **Batch 5:** Native: remove native/ (CMakeLists, needle_jni.cpp, engine/*.a) after removing Needle3 usage from AlphaPulseRepository and deleting Needle3Engine/Needle3DecisionRouter/Needle3Jni. Drop onnxruntime native only if unused.
- **Batch 6:** Tests: delete obsolete test specs; rewrite WiringBddSpec or remove it (it asserts on deleted files); keep only tests for kept code. Target test count ~0-5.
- **Batch 7:** Trim orchestrators in place: AlphaPulseViewModel, AlphaPulseRepository, ServiceLocator to remove dead references; remove now-unused imports. Verify build green.

## Notes

- `Entities.kt` and `Daos.kt` are monolithic; keeping them retains unused entities/DAOs. Split or prune in a follow-up to reduce further.
- `AlphaPulseViewModel` and `AlphaPulseRepository` are retained as orchestrators (38-file budget) but are inherited; trim their News/Kronos/TimesFM/ensemble/needle calls before deleting those modules.
- `ReferenceCoins` (domain/screener) is used by PredictionScreen; verify before deleting the screener package.
- `ModelArtifactSource` (incl. non-Chronos sources) kept for URL/sha constants; prune non-Chronos entries later.
- Native deletion depends on removing Needle3; onnxruntime-android remains for Chronos ONNX.
