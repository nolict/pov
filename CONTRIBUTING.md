# Contributing

Thanks for helping improve Pov. For larger changes, open an issue first so the direction is clear before writing code.

## Workflow

1. Fork the repo and create a branch from `main`.
2. Make your change and add tests when touching pure logic.
3. Make sure the Rust tests pass:

   ```bash
   cd core
   cargo fmt -- --check
   cargo clippy --all-targets -- -D warnings
   cargo test
   ```

4. Make sure the release APK builds (full steps in [README.md](README.md#build-it-yourself)):

   ```bash
   ./gradlew :app:assembleRelease
   ```

5. Commit using Conventional Commits: English, one line, no scope, no trailing period, at most 72 characters, no body. Example: `fix: keep video playing when the tab is pinned`.
6. Push the branch and open a pull request against `main`. Describe what changed and why.

## Rules

- Do not commit build artifacts: `app/src/main/jniLibs/`, `app/build/`, `core/target/`, `dist/`, `local.properties`.
- Do not add dependencies without a real need.
- Keep the WebView security defaults: file/content access off, mixed content blocked, http/https only.
- Keep the JNI symbol name matching: `Java_com_pov_browser_core_PovCore_resolveAddress`.
- Do not overwrite other people's commits or force-push to `main`.

By submitting a contribution, you agree that your work is released under the same GPLv3 license as this repository.
