# SafeScan Android App

SafeScan is a native Android app that scans QR codes, extracts a URL, runs the existing Random Forest model on-device, applies local Engine 2-style URL heuristics, and presents a five-level warning. Scanning and assessment do not require a backend or internet connection. The app does not fetch destination page content; opening a link is handed off to the device browser.

## Build and install

Open the `SafeScan` directory in Android Studio and let Gradle sync. Or, with Android SDK and Java configured:

```powershell
.\gradlew.bat assembleDebug
```

The debug APK is written to:

```text
app\build\outputs\apk\debug\app-debug.apk
```

## Testing releases and patches

This testing-phase APK is signed with this Windows account's Android debug key. Keep using the same account and machine-local key when making patches so Android accepts them as updates to existing test installations. Do not distribute this debug-signed build as a permanent production release.

To make a new testing APK after changing screens or after training/exporting a newer model, run these from the `SafeScan` directory in PowerShell. The policy bypass applies only to the current PowerShell process:

```powershell
Set-ExecutionPolicy -Scope Process -ExecutionPolicy Bypass -Force
.\release-testing.ps1
```

The script increments `VERSION_CODE` and the patch part of `VERSION_NAME`, builds the app, and copies the APK to `release\SafeScan-v<version>.apk`. Share that APK file with testers; Android may ask each person to allow installs from the app they used to open it. For model changes, finish the existing Python training/export step first, then run this script. If the debug signing key is lost or replaced, Android will refuse an in-place update and the test app must be uninstalled before installing the differently signed APK.

A public download URL requires uploading the APK to a GitHub Release. The script creates the local APK; publishing the release is a separate step.

The SafeScan logo is used as the launcher icon. Install or run the updated debug build to show it in the emulator's app list.

Install on a connected device or emulator:

```powershell
.\gradlew.bat installDebug
```

The home screen opens directly to the live camera, and QR detection starts automatically inside the on-screen frame. Android camera permission is requested before the live preview is shown. The top-left menu contains the guide, image upload or manual link entry, About SafeScan, and Settings. The QR detector model is packaged with the app for offline scanning.

## Appearance and camera settings

Settings provides Light, Dark, and device-following appearance modes. Theme choice is stored on the device. The QR camera box can be switched off, and its frame can be Green, White, or Black. Safe and Likely safe links can optionally open in the browser automatically. The launcher and Android 12 splash icon use the full-size neon QR security artwork.

## Offline model updates

The app packages a compressed export of the same scikit-learn vectorizer and 100-tree Random Forest used by the Python prototype. The exporter checks predictions against scikit-learn before finishing.

When training with the default `dataset_model.joblib` in the parent project folder, `train_dataset.py` automatically regenerates the Android asset and verifies its predictions against scikit-learn. Then rebuild the APK:

```powershell
cd SafeScan
.\gradlew.bat assembleDebug
```

The generated asset is `app/src/main/assets/dataset_model.json.gz`. For a custom model path, run `export_android_model.py --model <path>`. Bump `versionCode` and `versionName` in `app/build.gradle.kts` before releasing an updated APK. Training refreshes the developer's asset; already-installed users receive the new model only when they install the new APK patch. No user training data is uploaded.

## Scoring and navigation

Android assessment checks both URL patterns and the packaged Random Forest on every link. With no heuristic warning, the score uses 80% heuristics and 20% Forest. With a heuristic warning, the score uses 50% heuristics and 50% Forest and never falls below the heuristic score. Dangerous starts at 70, Likely dangerous at 60, Okay at 35, and Likely safe at 15. The five labels indicate increasing concern, not guaranteed classifications. A clean-looking URL can still be malicious, and SafeScan does not fetch page content or verify site reputation. The Python CLI may differ because Engine 3 can run destination checks when networking is available.

Levels are Safe, Likely safe, Okay, Likely dangerous, and Dangerous, with green, light green, amber, orange, and red styling. SafeScan opens a Safe URL in the external browser after showing the result briefly. Likely safe returns to scanning; Okay and higher show a red/orange Proceed anyway action. User-initiated link opening occurs outside SafeScan.

Model scores are not calibrated probabilities or guarantees. Clean-looking links still receive a Forest check, but its contribution is limited to reduce false positives, including the known YouTube Music case. This can miss deceptive links that look ordinary, so use the result as a warning aid rather than proof of safety. The command `.\run.bat e2` runs heuristics only, not the Random Forest. Use the project validator and independent test data before treating results as security decisions.

## Data flow

```mermaid
flowchart TD
    A[Camera frame or selected QR image] --> B[Bundled ML Kit QR scanner]
    B --> C[QR payload text]
    C --> D[Extract HTTP or HTTPS URL]
    D --> E[Local Engine 2 heuristic rules]
    D --> F[Character n-gram TF-IDF plus numeric features]
    F --> G[Packaged 100-tree Random Forest]
    G --> H[Malicious-pattern score]
    E --> I[Offline Engine 3 composition]
    H --> I
    I --> J[Five-level result]
    J --> K[Safe opens browser automatically]
    J --> L[Higher risk requires Proceed anyway]

    M[Benign and malicious QR image folders] --> N[Python offline dataset trainer]
    N --> O[Persistent cumulative URL labels]
    O --> P[Hostname-held-out evaluation]
    P --> Q[Updated dataset_model.joblib]
    Q --> R[export_android_model.py]
    R --> S[Compressed Android model asset]
    S --> T[New signed app release]
```
