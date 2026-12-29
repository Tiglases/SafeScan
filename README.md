# SafeScan Android App

SafeScan is a native Android app that scans QR codes, extracts a URL, runs the existing Random Forest model on-device, applies local Engine 2-style URL heuristics, and presents a five-level warning. The rules and the Random Forest run on the phone and need no backend or internet. An optional destination check (on by default, Settings > Link checking) uses the internet to follow redirects and look for warning signs. It never runs the page. Opening a link is handed off to the device browser.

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

The home screen opens directly to the live camera, and QR detection starts automatically inside the on-screen frame. Android camera permission is requested before the live preview is shown. The top-left menu contains the scan history, guide, image upload or manual link entry, About SafeScan, and Settings. The QR detector model is packaged with the app for offline scanning.

## Appearance and camera settings

Settings provides Light, Dark, and device-following appearance modes. Theme choice is stored on the device. The QR camera box can be switched off, and its frame can be Green, White, or Black. Safe links can optionally open in the browser automatically (off by default). The launcher and Android 12 splash icon use the full-size neon QR security artwork.

## Offline model updates

The app packages a compressed export of the same scikit-learn vectorizer and 100-tree Random Forest used by the Python prototype. The exporter checks predictions against scikit-learn before finishing.

When training with the default `dataset_model.joblib` in the parent project folder, `train_dataset.py` automatically regenerates the Android asset and verifies its predictions against scikit-learn. Then rebuild the APK:

```powershell
cd SafeScan
.\gradlew.bat assembleDebug
```

The generated asset is `app/src/main/assets/dataset_model.json.gz`. For a custom model path, run `export_android_model.py --model <path>`. Bump `versionCode` and `versionName` in `app/build.gradle.kts` before releasing an updated APK. Training refreshes the developer's asset; already-installed users receive the new model only when they install the new APK patch. No user training data is uploaded.

## Scoring and navigation

Every link goes through three checks:

1. **Address rules** give 0-100 points, for example for a shortened link, an IP address or a suspicious keyword.
2. **Random Forest** gives the chance (0-100%) that the address looks like a malicious one.
3. **Destination check** gives 0-100 points for redirects, a different final site, errors, password forms, iframes and downloads. It is skipped when it is switched off, when there is no internet, or when the address is already Dangerous.

```text
URL score   = 100 x (1 - (1 - rules/100) x (1 - 0.55 x forest))
final score = the higher of: URL score, or 75% URL score + 25% destination
```

Rules and Forest add risk on top of each other, so neither can hide a warning. The Forest alone can reach 55 (Suspicious); higher levels also need a rule or destination warning. If a link redirects to another website, that address is checked too and the higher URL score is used.

| Level | Score |
|---|---|
| Safe | 0-14 |
| Likely safe | 15-34 |
| Suspicious | 35-59 |
| Likely dangerous | 60-69 |
| Dangerous | 70-100 |

Safe and Likely safe show **Open link**. Suspicious and higher show **Cancel** and **Open anyway**. The Python Engine 3 uses the same formula.

Before the Forest check, the address is cleaned with the same rule used in training (`url_normalizer.py`): `http(s)://www.` is removed, only the first 34 characters are kept, and a country ending is made general (`.com.my` becomes `.com`). The rules still check the full address.

The destination check refuses private and local network addresses, follows at most 5 redirects and reads at most 100 KB. The website can see that someone contacted it.

The newest 100 results are saved in a private CSV file on the phone (`scan_history.csv`) and can be cleared from the Scan history page.

Scores are a warning aid, not proof that a link is safe. The command `.\run.bat e2` runs the address rules only.

## Data flow

```mermaid
flowchart TD
    A[Camera frame or selected QR image] --> B[Bundled ML Kit QR scanner]
    B --> C[QR payload text]
    C --> D[Extract HTTP or HTTPS URL]
    D --> E[Local Engine 2 heuristic rules]
    D --> N1[Clean the address the same way as in training]
    N1 --> F[Character n-gram TF-IDF plus numeric features]
    F --> G[Packaged 100-tree Random Forest]
    G --> H[Malicious-pattern score]
    E --> I[URL score]
    H --> I
    I --> X[Destination and redirect check, if switched on]
    X --> J[Five-level result and reasons]
    J --> Y[Scan history on the phone]
    J --> K[Safe or Likely safe shows Open link]
    J --> L[Higher risk shows Cancel or Open anyway]

    M[Benign and malicious QR image folders] --> N[Python offline dataset trainer]
    N --> O[Persistent cumulative URL labels]
    O --> P[Hostname-held-out evaluation]
    P --> Q[Updated dataset_model.joblib]
    Q --> R[export_android_model.py]
    R --> S[Compressed Android model asset]
    S --> T[New signed app release]
```
