# Scry

On-device crypto price prediction for Android (`org.daemonlogic.scry`, arm64-v8a).

## What it does

- **Start state:** a searchable active-coin selector. Choosing a coin starts inference.
- **Results tab:** PRICE PREDICTION with hit rate, Pend / Settled counts, horizon chips
  and the settlement ledger. Columns: ASSET, HORIZON, TARGET TIME, PREDICTED, REALIZED,
  DEVIATION, CONE STATUS, SGD LEARNING ACTION.
- **Chronos-3 Mini (covariate ONNX):** downloaded once from the pinned GitHub release
  `Hakim3691/scry` / `model-chronos3-mini-cov-v1`, verified by exact size
  (`54_219_796` bytes) and SHA-256
  (`8db2ad7143630f1635880f16ca297d4bfa1cea712d2bd83b4ed18ab69ef0524d`), stored in
  app-private storage (`files/models/chronos/chronos3-mini-c512-h64-cov-int8.onnx`).
  The active mode switches to `COVARIATE` only after hash verification and a successful
  ONNX session open; only then is the legacy univariate file removed. Re-mounted files
  are re-verified; corrupt files never mount and inference fails closed.

## Build

```bash
./gradlew :app:testDebugUnitTest :app:assembleDebug
```

## CI

- `.github/workflows/android-ci.yml` runs the lint, unit-test and debug-build gate.
- `.github/workflows/android-release.yml` builds signed APK/AAB artifacts on `v*` tags
  and publishes them with a SHA-256 checksum to GitHub Releases.

## Release secrets

The release workflow can use these GitHub repository secrets (environment `release`):

- `ANDROID_KEYSTORE_BASE64` - base64-encoded release keystore.
- `ANDROID_KEYSTORE_PASSWORD` - keystore password.
- `ANDROID_KEY_ALIAS` - signing key alias.
- `ANDROID_KEY_PASSWORD` - signing key password.
- `RELEASE_CERT_SHA256` - expected certificate SHA-256 fingerprint.

When `ANDROID_KEYSTORE_BASE64` is not set, the workflow restores the committed
`debug.keystore.base64`. That is the same identity every published Scry APK uses,
so each new release installs in place over the previous one.

`versionCode` comes from the highest `v*` tag plus the commits since that tag,
starting at `20_000_000`, so it only ever rises and never falls behind a
published build.

## Offline guarantee

Network access is used only to download the pinned model artifact and market candles.
Inference runs on-device with no cloud credentials in the APK.

## Releases

All published releases:

- [v1.2.3](https://github.com/Hakim3691/scry/releases/tag/v1.2.3) (2027-01-01)
- [v1.2.2](https://github.com/Hakim3691/scry/releases/tag/v1.2.2) (2026-12-31)
- [v1.2.1](https://github.com/Hakim3691/scry/releases/tag/v1.2.1) (2026-12-31)
- [v1.2.0](https://github.com/Hakim3691/scry/releases/tag/v1.2.0) (2026-12-31)
- [v1.1.25](https://github.com/Hakim3691/scry/releases/tag/v1.1.25) (2026-12-31)
- [v1.1.24](https://github.com/Hakim3691/scry/releases/tag/v1.1.24) (2026-12-31)
- [v1.1.23](https://github.com/Hakim3691/scry/releases/tag/v1.1.23) (2026-12-31)
- [model-chronos3-mini-cov-v1](https://github.com/Hakim3691/scry/releases/tag/model-chronos3-mini-cov-v1) (2026-12-31)
- [v1.1.22](https://github.com/Hakim3691/scry/releases/tag/v1.1.22) (2026-12-30)
- [v1.1.21](https://github.com/Hakim3691/scry/releases/tag/v1.1.21) (2026-12-30)
- [v1.1.20](https://github.com/Hakim3691/scry/releases/tag/v1.1.20) (2026-12-30)
- [v1.1.19](https://github.com/Hakim3691/scry/releases/tag/v1.1.19) (2026-12-30)
- [v1.1.18](https://github.com/Hakim3691/scry/releases/tag/v1.1.18) (2026-12-30)
- [v1.1.17](https://github.com/Hakim3691/scry/releases/tag/v1.1.17) (2026-12-29)
- [v1.1.16](https://github.com/Hakim3691/scry/releases/tag/v1.1.16) (2026-12-29)
- [v1.1.15](https://github.com/Hakim3691/scry/releases/tag/v1.1.15) (2026-12-29)
- [v1.1.14](https://github.com/Hakim3691/scry/releases/tag/v1.1.14) (2026-12-29)
- [v1.1.13](https://github.com/Hakim3691/scry/releases/tag/v1.1.13) (2026-12-28)
- [v1.1.12](https://github.com/Hakim3691/scry/releases/tag/v1.1.12) (2026-12-28)
- [v1.1.11](https://github.com/Hakim3691/scry/releases/tag/v1.1.11) (2026-12-28)
- [v1.1.10](https://github.com/Hakim3691/scry/releases/tag/v1.1.10) (2026-12-28)
- [v1.1.9](https://github.com/Hakim3691/scry/releases/tag/v1.1.9) (2026-12-28)
- [v1.1.8](https://github.com/Hakim3691/scry/releases/tag/v1.1.8) (2026-12-28)
- [v1.1.7](https://github.com/Hakim3691/scry/releases/tag/v1.1.7) (2026-12-28)
- [v1.1.6](https://github.com/Hakim3691/scry/releases/tag/v1.1.6) (2026-12-28)
- [v1.1.5](https://github.com/Hakim3691/scry/releases/tag/v1.1.5) (2026-12-27)
- [v1.1.4](https://github.com/Hakim3691/scry/releases/tag/v1.1.4) (2026-12-27)
- [v1.1.3](https://github.com/Hakim3691/scry/releases/tag/v1.1.3) (2026-12-27)
- [v1.1.2](https://github.com/Hakim3691/scry/releases/tag/v1.1.2) (2026-12-27)
- [v1.1.1](https://github.com/Hakim3691/scry/releases/tag/v1.1.1) (2026-12-27)
- [v1.1.0](https://github.com/Hakim3691/scry/releases/tag/v1.1.0) (2026-12-27)
- [v1.0.24](https://github.com/Hakim3691/scry/releases/tag/v1.0.24) (2026-12-27)
- [v1.0.23](https://github.com/Hakim3691/scry/releases/tag/v1.0.23) (2026-12-26)
- [v1.0.22](https://github.com/Hakim3691/scry/releases/tag/v1.0.22) (2026-12-26)
- [v1.0.21](https://github.com/Hakim3691/scry/releases/tag/v1.0.21) (2026-12-26)
- [v1.0.20](https://github.com/Hakim3691/scry/releases/tag/v1.0.20) (2026-12-26)
- [v1.0.19](https://github.com/Hakim3691/scry/releases/tag/v1.0.19) (2026-12-26)
- [v1.0.18](https://github.com/Hakim3691/scry/releases/tag/v1.0.18) (2026-12-26)
- [v1.0.17](https://github.com/Hakim3691/scry/releases/tag/v1.0.17) (2026-12-26)
- [v1.0.16](https://github.com/Hakim3691/scry/releases/tag/v1.0.16) (2026-12-25)
- [v1.0.15](https://github.com/Hakim3691/scry/releases/tag/v1.0.15) (2026-12-25)
- [v1.0.14](https://github.com/Hakim3691/scry/releases/tag/v1.0.14) (2026-12-25)
- [v1.0.13](https://github.com/Hakim3691/scry/releases/tag/v1.0.13) (2026-12-25)
- [v1.0.12](https://github.com/Hakim3691/scry/releases/tag/v1.0.12) (2026-12-25)
- [v1.0.11](https://github.com/Hakim3691/scry/releases/tag/v1.0.11) (2026-12-25)
- [v1.0.10](https://github.com/Hakim3691/scry/releases/tag/v1.0.10) (2026-12-25)
- [v1.0.9](https://github.com/Hakim3691/scry/releases/tag/v1.0.9) (2026-12-25)
- [v1.0.8](https://github.com/Hakim3691/scry/releases/tag/v1.0.8) (2026-12-25)
- [v1.0.7](https://github.com/Hakim3691/scry/releases/tag/v1.0.7) (2026-12-25)
- [v1.0.6](https://github.com/Hakim3691/scry/releases/tag/v1.0.6) (2026-12-25)
- [v1.0.5](https://github.com/Hakim3691/scry/releases/tag/v1.0.5) (2026-12-25)
- [v1.0.4](https://github.com/Hakim3691/scry/releases/tag/v1.0.4) (2026-12-25)
- [v1.0.3](https://github.com/Hakim3691/scry/releases/tag/v1.0.3) (2026-12-25)
- [v1.0.2](https://github.com/Hakim3691/scry/releases/tag/v1.0.2) (2026-12-24)
- [v1.0.1](https://github.com/Hakim3691/scry/releases/tag/v1.0.1) (2026-12-24)
- [v1.0.0](https://github.com/Hakim3691/scry/releases/tag/v1.0.0) (2026-12-24)
