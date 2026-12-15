#Requires -Version 7.0
# Local signing. The private key and its password are never passed to Gradle.
param(
    [string]$KeyDirectory = (Join-Path $HOME '.android/ReiboLink'),
    [switch]$InitializeKey,
    [switch]$Offline
)
$ErrorActionPreference = 'Stop'
if (-not $IsWindows) { throw 'This helper uses Windows DPAPI. On other platforms sign assembleRelease with apksigner.' }
Set-Location -LiteralPath (Split-Path -Parent $PSScriptRoot)
if (-not $env:ANDROID_HOME) { $env:ANDROID_HOME = Join-Path $env:LOCALAPPDATA 'Android/Sdk' }
$tools = Join-Path $env:ANDROID_HOME 'build-tools/36.0.0'
$signer = Join-Path $tools 'apksigner.bat'
$keytool = if ($env:JAVA_HOME) { Join-Path $env:JAVA_HOME 'bin/keytool.exe' } else { (Get-Command keytool).Source }
if (!(Test-Path -LiteralPath $signer)) { throw 'Android SDK Build Tools 36.0.0 required.' }
$keyRoot = [IO.Path]::GetFullPath($KeyDirectory)
if (($keyRoot + '\').StartsWith($PWD.Path + '\',[StringComparison]::OrdinalIgnoreCase)) {
    throw 'Keep signing material outside the checkout.'
}
$key = Join-Path $keyRoot 'ReiboLink.p12'
$secret = Join-Path $keyRoot 'ReiboLink.secret.xml'
$aliasName = 'reibolink'
if ($InitializeKey) {
    if ((Test-Path -LiteralPath $key) -or (Test-Path -LiteralPath $secret)) { throw 'Refusing to replace a signing key.' }
    New-Item -Path $keyRoot -ItemType Directory -Force | Out-Null
    try {
        $random = [byte[]]::new(36)
        [Security.Cryptography.RandomNumberGenerator]::Fill($random)
        $env:REIBO_STORE_PASS = [Convert]::ToBase64String($random)
        $credential = [PSCredential]::new($aliasName, (ConvertTo-SecureString $env:REIBO_STORE_PASS -AsPlainText -Force))
        $credential | Export-Clixml -LiteralPath $secret -NoClobber
        & $keytool -genkeypair -keystore $key -storetype PKCS12 -alias $aliasName -keyalg RSA -keysize 3072 -sigalg SHA256withRSA -validity 12784 -dname 'CN=ReiboLink' -storepass:env REIBO_STORE_PASS -noprompt
        if ($LASTEXITCODE -ne 0) { throw 'Key generation failed.' }
    } finally {
        $env:REIBO_STORE_PASS = $null
    }
    Write-Output 'Created a local key. Back up the PKCS12 and its password securely before distribution.'
    return
}
if (!(Test-Path -LiteralPath $key) -or !(Test-Path -LiteralPath $secret)) {
    throw 'Signing material missing. Use -InitializeKey only for the first release of a new app.'
}
$credential = Import-Clixml -LiteralPath $secret
$core = Get-FileHash -LiteralPath 'app/src/main/res/raw/ytdlp' -Algorithm SHA256
if ($core.Hash -ne '72dc239eb5d7706361f166198753981d5353ef2d44672d0a5034a57ce595b26d') { throw 'Unexpected yt-dlp hash.' }
$output = 'app/build/outputs/apk/release'
$artifacts = foreach ($arch in 'arm64','universal') {
    $tasks = @(':app:testDebugUnitTest', ':app:assembleRelease','--console=plain')
    if ($arch -eq 'arm64') { $tasks += '-PphoneOnly=true' }
    if ($Offline) { $tasks += '--offline' }
    & .\gradlew.bat @tasks | Out-Host
    if ($LASTEXITCODE -ne 0) { throw 'Release build failed.' }
    $meta = Get-Content "$output/output-metadata.json" -Raw | ConvertFrom-Json
    if ($meta.applicationId -ne 'io.github.yuqiplus.reibolink') { throw 'Unexpected release package name.' }
    $version = $meta.elements[0].versionName
    $unsigned = Join-Path $output $meta.elements[0].outputFile
    $dir = "dist/v$version"
    New-Item -ItemType Directory -Path $dir -Force | Out-Null
    $apk = "$dir/ReiboLink-$version-$arch.apk"
    try {
        $env:REIBO_STORE_PASS = $credential.GetNetworkCredential().Password
        & $signer sign --ks $key --ks-key-alias $aliasName --ks-pass env:REIBO_STORE_PASS --v4-signing-enabled false --out $apk $unsigned | Out-Host
        if ($LASTEXITCODE -ne 0) { throw 'APK signing failed.' }
    } finally {
        $env:REIBO_STORE_PASS = $null
    }
    & $signer verify --verbose --print-certs $apk | Out-Host
    if ($LASTEXITCODE -ne 0) { throw 'Signature verification failed.' }
    & "$tools/zipalign.exe" -c -P 16 4 $apk | Out-Host
    if ($LASTEXITCODE -ne 0) { throw 'APK alignment check failed.' }
    $hash = Get-FileHash -LiteralPath $apk -Algorithm SHA256
    $hash.Hash.ToLowerInvariant() + '  ' + (Split-Path $apk -Leaf)
}
$artifacts | Set-Content -LiteralPath "$dir/SHA256SUMS.txt" -Encoding ascii
$artifacts
