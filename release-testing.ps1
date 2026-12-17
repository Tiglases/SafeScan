$ErrorActionPreference = 'Stop'

$versionFile = Join-Path $PSScriptRoot 'version.properties'
$version = ConvertFrom-StringData (Get-Content -Raw $versionFile)
$versionCode = [int]$version.VERSION_CODE + 1

if ($version.VERSION_NAME -notmatch '^\d+\.\d+\.\d+$') {
    throw 'VERSION_NAME must use the format major.minor.patch.'
}

$versionParts = $version.VERSION_NAME.Split('.')
$versionParts[2] = ([int]$versionParts[2] + 1).ToString()
$versionName = $versionParts -join '.'
"VERSION_CODE=$versionCode`nVERSION_NAME=$versionName" | Set-Content -Path $versionFile -Encoding ascii

Push-Location $PSScriptRoot
try {
    & .\gradlew.bat assembleDebug
    if ($LASTEXITCODE -ne 0) {
        throw 'Gradle failed to build the testing APK.'
    }

    $apkPath = Join-Path $PSScriptRoot 'app\build\outputs\apk\debug\app-debug.apk'
    $releaseDirectory = Join-Path $PSScriptRoot 'release'
    New-Item -ItemType Directory -Path $releaseDirectory -Force | Out-Null
    $releasePath = Join-Path $releaseDirectory "SafeScan-v$versionName.apk"
    Copy-Item -Path $apkPath -Destination $releasePath -Force

    Write-Output "Created $releasePath"
    Get-FileHash -Path $releasePath -Algorithm SHA256
}
finally {
    Pop-Location
}