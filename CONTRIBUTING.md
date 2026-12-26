# Contributing to REALFIT

Start with [the roadmap](ROADMAP.md) and [open issues](https://github.com/saftman/realfit/issues). Check whether someone is working on the same change. A short reproduction or test is a useful first contribution.

1. Fork, clone and create a topic branch from main. Set up JDK 17 and Android SDK 36 as described in README.
2. Keep changes focused. Prefer platform APIs and short, bounded radio work. Explain why any new permission or dependency is necessary.
3. Add deterministic tests for parsing and calculations. Use invented fixtures in tests only. Never commit device captures, tokens, location traces, health records or screenshots of private data.
4. For database changes export the new Room schema and supply a migration that preserves existing records.
5. Run `./gradlew assembleDebug testDebugUnitTest lintDebug`. Describe tests, device model and firmware without identifiers. Label any unverified protocol or metric as experimental.
6. Open a pull request linking the issue. Include expected behavior for missing permissions, interruptions and missing measurements.

By submitting, you confirm you have the right to contribute under GPL-3.0-only. Preserve third-party license notices. For private reports follow [SECURITY.md](SECURITY.md).
