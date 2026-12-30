# Catan Offline (Android — Kotlin + Jetpack Compose)

Lean, fully offline 4-player Catan board game for Android: **You + 3 neutral AI players**.

## Features
- Standard 19-hex board (54 vertices, 72 edges, 9 harbors: `3:1` + `2:1`).
- Full core rules: Setup snake draft, 2d6 dice, Robber & discard (>7 cards), Road/Settlement/City building, Bank/Harbor trading, 25-card Dev Deck (Knight, VP, Road Building, Year of Plenty, Monopoly), Longest Road (5+), Largest Army (3+), First to 10 VP.
- 3 neutral, balanced AI players with zero bias or rubber-banding.
- Lean single-screen UI with live Canvas hit-testing and contextual dialogs.

## Build via GitHub Actions
Push this folder (`CatanOfflineAndroid/`) to your repository and run `.github/workflows/build-catan.yml` to download `CatanOffline-debug-apk`.
