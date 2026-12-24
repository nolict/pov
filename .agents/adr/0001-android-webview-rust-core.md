# 0001. Android System WebView + Rust core

- Status: accepted
- Date: 2026-12-23
- Reference: permintaan awal "Pov Browser" (Rust + Chromium, Android-only, referensi Ardia)

## Context
Pov Browser khusus Android. Butuh engine Chromium dengan jendela browser dasar (omnibox, navigasi, render halaman) dan logika inti di Rust. Build harus masuk akal di mesin pengembang biasa maupun CI.

## Options considered
1. Fork/build Chromium sendiri (cara desktop Ardia) - pros: kontrol penuh engine; cons: butuh puluhan GB disk, puluhan GB RAM, jam build, infra CI besar; tidak praktis untuk proyek ini.
2. CEF (Chromium Embedded Framework) via `cef-rs` - pros: embedding Chromium di proses Rust; cons: CEF tidak mendukung Android secara resmi; distribusi Android tidak tersedia.
3. Android System WebView + UI Compose + Rust core via JNI (cara Ardia Android) - pros: engine Chromium yang tersedia di semua perangkat Android, build cepat dan ringan, Rust tetap memegang logika inti; cons: versi Chromium mengikuti WebView perangkat, bukan bundle sendiri.

## Decision
Opsi 3. UI Jetpack Compose, konten halaman di Android System WebView (Chromium), logika alamat/pencarian di crate Rust `pov-core` yang diekspor lewat JNI (`libpov_core.so`).

## Consequences
- APK kecil dan build cepat di mesin pengembang.
- Versi engine bergantung pada Android System WebView perangkat; tidak bisa mem-patch Chromium.
- Jika suatu saat butuh engine sendiri, batasnya ada di `BrowserScreen.kt` (bagian WebView) dan `core/`.
- JNI menambah satu lapisan native; simbol Java harus cocok dengan nama paket `com.pov.browser.core.PovCore`.
