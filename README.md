# Smart Gallery Finder (Android)

Find a photo on your phone by describing it ("black car next to a tree", "screenshot of a bank transfer",
"image with a phone number"). Kotlin · Jetpack Compose · Room · WorkManager · ML Kit · ONNX Runtime (CLIP).
Free, no ads, no login, no analytics.

> **Status:** this source was written without access to the Android SDK, so it has NOT been compiled or run yet.
> The first GitHub build may show a few compile errors; paste the log to Claude and they get fixed quickly.

## 1. Get the APK (no Android Studio needed)
1. Create a free GitHub account → **New repository** (private is fine).
2. Unzip this project and upload ALL files, including the hidden `.github` folder
   (drag the unzipped folder's contents into *Add file → Upload files*). Check that `.github/workflows/build-apk.yml` appears in the repo.
3. Open the **Actions** tab → **Build APK** → **Run workflow**. Takes ~5–10 min.
4. Open the finished run → **Artifacts → SmartGalleryFinder-APK** → download, unzip → `app-debug.apk`.
5. Copy it to the phone, tap it, allow "Install unknown apps" for your file manager/browser when asked.

(Alternative: open the folder in Android Studio, let it sync, press ▶ with the phone connected by USB debugging.)

## 2. First run
1. **Grant access** to photos. On Android 14+ you can choose "Select photos" too; the app only sees what you allow.
2. Settings opens: tick the folders to include → **Save folders & index**. Indexing runs in the background with a small progress notice
   (about 0.3–1 s per photo; thousands of photos take a while, only once).
3. Type a description on the home screen → **Search**. Tap a result to open full screen; Share / Folder / Open buttons are at the bottom.

## 3. Better matching: install the smart model (optional, recommended)
Download once (needs internet), then everything runs offline. Put these 4 files in ONE folder on the phone, e.g. `Download/clip`:
- `vision_model.onnx` – CLIP image encoder *with projection* (output `image_embeds`)
- `text_model.onnx` – CLIP text encoder *with projection* (output `text_embeds`)
- `vocab.json` and `merges.txt` – CLIP tokenizer

The Hugging Face repo **Xenova/clip-vit-base-patch32** (folder `onnx/` + tokenizer files in the repo root) is designed to match.
The `_quantized` versions are smaller and faster. I could not test these files here, so if import says the embeddings don't match, tell Claude.
Then Settings → **Import model folder**. The app re-indexes to add visual embeddings.

## 4. Offline vs online
| Feature | Needs internet? |
|---|---|
| Indexing (labels, OCR, colours, CLIP) and all searching | No |
| Date / type filters ("yesterday", "screenshots", "March 2024") | No |
| Voice search | Depends on your phone's speech service (often online) |
| Downloading the CLIP files (once) | Yes |
| "Improve with online AI" (Gemini re-ranking) | Yes, optional, asks every time |

Online AI: create a free API key in Google AI Studio, paste it in Settings → Online AI. It is stored encrypted on the phone and never in the code.
Only the top 12 thumbnails (512 px) and your text are sent, only after you confirm. Free-tier limits and model names change; edit the model name in Settings if needed.

## 5. How search works
- Index per photo: ML Kit labels (objects/scenes), ML Kit OCR (Latin text), dominant colours, filename/folder, date, optional CLIP embedding.
- Score: with CLIP = 65 % visual similarity + 35 % keyword match; without = keyword match. Results are sorted by score.
- If the best score is low the app says "No confident match… closest images, not exact matches".
- Percentages are relative relevance, not probabilities. Constants are in `search/SearchEngine.kt` (CLIP range 0.17–0.31) if you want to tune.

## 6. Limits to know
- Queries should be in English. OCR reads Latin script only (no Arabic text recognition in ML Kit's on-device model).
- Without the CLIP model, "white car parked outside" is weak: colour is for the whole picture, not the car.
- Only images known to Android's MediaStore are found (folders with a `.nomedia` file are skipped). Videos are not searched.
- Debug APK is signed with a debug key: fine for personal use; Play Protect may ask to scan it.

## 7. Permissions
READ_MEDIA_IMAGES / READ_MEDIA_VISUAL_USER_SELECTED (read photos), POST_NOTIFICATIONS + FOREGROUND_SERVICE_DATA_SYNC (indexing progress),
ACCESS_NETWORK_STATE (Online/Offline badge), INTERNET (only the optional online re-ranking).

## 8. Project structure
```
app/src/main/java/com/smartgallery/finder/
  App.kt                  Room + prefs + CLIP singletons
  data/    Db.kt, Prefs.kt                    index schema, encrypted key storage
  index/   MediaScanner, ImageAnalyzer, IndexWorker   MediaStore scan, ML Kit, background indexing
  clip/    ClipEngine, ClipTokenizer          ONNX CLIP (optional)
  search/  QueryParser, SearchEngine          language → filters/keywords, ranking
  online/  GeminiReranker                     opt-in cloud re-rank
  ui/      MainActivity, AppViewModel, Screens, Actions
.github/workflows/build-apk.yml               cloud APK build
```
