param([switch]$PhoneOnly)
$ErrorActionPreference = 'Stop'
Set-Location -LiteralPath $PSScriptRoot

if (-not $env:JAVA_HOME) {
    $candidate = @(
        "$env:ProgramFiles\Android\Android Studio\jbr"
        "$HOME\.jdks\openjdk-25.0.2"
    ) | Where-Object { Test-Path -LiteralPath "$_\bin\java.exe" } | Select-Object -First 1
    if ($candidate) { $env:JAVA_HOME = $candidate }
}
if (-not $env:ANDROID_HOME -and (Test-Path -LiteralPath "$env:LOCALAPPDATA\Android\Sdk")) {
    $env:ANDROID_HOME = "$env:LOCALAPPDATA\Android\Sdk"
}
$core = Get-FileHash -LiteralPath 'app\src\main\res\raw\ytdlp' -Algorithm SHA256
if ($core.Hash -ne '72dc239eb5d7706361f166198753981d5353ef2d44672d0a5034a57ce595b26d') {
    throw 'Unexpected hash for the bundled yt-dlp core. Verify the upstream release before rebuilding.'
}

$tasks = @(':app:testDebugUnitTest', ':app:assembleDebug', '--console=plain')
if ($PhoneOnly) {
    $tasks += '-PphoneOnly=true'
    $arch = 'arm64'
} else {
    $tasks += ':app:assembleDebugAndroidTest'
    $arch = 'universal'
}
& .\gradlew.bat @tasks
if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
$metadata = Get-Content -LiteralPath 'app\build\outputs\apk\debug\output-metadata.json' -Raw | ConvertFrom-Json
$version = $metadata.elements[0].versionName
New-Item -ItemType Directory -Path 'dist' -Force | Out-Null
$apk = "dist\LinkCatch-$version-$arch.apk"
Copy-Item -LiteralPath 'app\build\outputs\apk\debug\app-debug.apk' -Destination $apk -Force
Get-FileHash -LiteralPath $apk -Algorithm SHA256 | Format-List Hash, Path
