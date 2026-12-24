# Scry

On-device crypto price prediction for Android (`org.daemonlogic.scry`, arm64-v8a).

## What it does

- **Start state:** a searchable active-coin selector. Choosing a coin starts inference.
- **Results tab:** PRICE PREDICTION with hit rate, Pend / Settled counts, horizon chips
  and the settlement ledger. Columns: ASSET, HORIZON, TARGET TIME, PREDICTED, REALIZED,
  DEVIATION, CONE STATUS, SGD LEARNING ACTION.
- **Chronos-3 Mini (ONNX):** downloaded once from the pinned GitHub release, verified by
  exact size (`50_081_177` bytes) and SHA-256
  (`6f9f2d01d3b11dea5729c497095fddf32a19dd36cdf6d2cfa1f62a5daa4510df`), stored in
  app-private storage (`files/models/chronos/chronos3-mini-c512-h64-int8.onnx`).
  Re-mounted files are re-verified; corrupt files never mount and inference fails closed.

## Build

```bash
./gradlew :app:testDebugUnitTest :app:assembleDebug
```

## CI

- `.github/workflows/android-ci.yml` runs the lint, unit-test and debug-build gate.
- `.github/workflows/android-release.yml` builds signed APK/AAB artifacts on `v*` tags
  and publishes them with a SHA-256 checksum to GitHub Releases.

## Release secrets

The release workflow needs these GitHub repository secrets (environment `release`):

- `ANDROID_KEYSTORE_BASE64` - base64-encoded release keystore.
- `ANDROID_KEYSTORE_PASSWORD` - keystore password.
- `ANDROID_KEY_ALIAS` - signing key alias.
- `ANDROID_KEY_PASSWORD` - signing key password.

## Offline guarantee

Network access is used only to download the pinned model artifact and market candles.
Inference runs on-device with no cloud credentials in the APK.
