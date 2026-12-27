# Contributing to LinuxBox Android

Thanks for your interest in contributing to **LinuxBox Android**!

## Development Setup

1. Install **JDK 17+**, **Node.js 20+**, and the **Android SDK** (API 36/37).
2. Build and test the web runtime:
   ```bash
   cd web-runtime
   npm install
   npm test
   npm run build
   ```
3. Build and test the Android app:
   ```bash
   ./gradlew :app:assembleDebug :app:testDebugUnitTest
   ```

## Guidelines

- Keep `web-runtime/` TypeScript strictly typed and covered by Vitest unit/integration tests.
- Keep Android business logic testable in pure JVM JUnit tests (`app/src/test/`) without requiring a device.
- Keep all debug-only telemetry, crash triggers, and local routers strictly gated behind `BuildConfig.DEBUG`.
- Do not commit generated artifacts (`web-runtime/dist/`, `app/src/main/assets/web-runtime/`, `app/build/`, `local.properties`).
- Run `npm test` and `./gradlew :app:testDebugUnitTest` before opening a pull request.
