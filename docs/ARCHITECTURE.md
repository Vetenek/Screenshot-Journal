# Architecture Overview

## Layers
1. **Capture Layer (`capture`, `mixin`):** `ScreenshotMixin` wraps the message consumer in `Screenshot.grab` to capture a thread-safe `WorldSnapshot` at the exact moment a screenshot is triggered and resolves the completed PNG file on a background thread.
2. **Storage & Thumbnail Layer (`metadata`, `storage`, `thumbnail`):** `JournalRepository` maintains an in-memory index backed by atomic UTF-8 JSON writes (`journal.json` + `journal.json.bak`). `ThumbnailCache` generates scaled previews asynchronously.
3. **Domain & UI Layer (`gallery`, `timeline`, `locations`, `gui`):** Pure-Java query, timeline, and coordinate clustering services power `JournalScreen` and `ScreenshotDetailScreen`.
