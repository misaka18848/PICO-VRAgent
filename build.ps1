param([string]$Keystore = "")
$ErrorActionPreference = 'Continue'

# Build the VR Agent LSPosed module + overlay app.
# Requirements: JDK, Android SDK (build-tools + platform).
$proj = $PSScriptRoot

$Sdk = $env:ANDROID_HOME
if (-not $Sdk) { $Sdk = $env:ANDROID_SDK_ROOT }
if (-not $Sdk) { $Sdk = Join-Path $env:LOCALAPPDATA 'Android\Sdk' }
if (-not (Test-Path $Sdk)) { throw "Android SDK not found. Set ANDROID_HOME." }

$bt = Get-ChildItem (Join-Path $Sdk 'build-tools') -Directory |
    Where-Object { (Test-Path (Join-Path $_.FullName 'aapt.exe')) -and (Test-Path (Join-Path $_.FullName 'lib\d8.jar')) } |
    Sort-Object Name -Descending | Select-Object -First 1
if (-not $bt) { throw "No usable build-tools found under $Sdk\build-tools" }
$bt = $bt.FullName

$androidJar = Join-Path $Sdk 'platforms\android-33\android.jar'
if (-not (Test-Path $androidJar)) {
    $platform = Get-ChildItem (Join-Path $Sdk 'platforms') -Directory |
        Sort-Object Name -Descending | Select-Object -First 1
    $androidJar = Join-Path $platform.FullName 'android.jar'
}
if (-not (Test-Path $androidJar)) { throw "android.jar not found" }

$apiJar = Join-Path $proj 'libs\api-82.jar'
$sherpaJar = Join-Path $proj 'libs\sherpa\classes.jar'
$kotlinJar = Join-Path $proj 'libs\kotlin-stdlib.jar'
foreach ($p in @($apiJar, $sherpaJar, $kotlinJar)) {
    if (-not (Test-Path $p)) { throw "missing $p" }
}

if (-not $Keystore) { $Keystore = Join-Path $env:USERPROFILE '.android\debug.keystore' }
if (-not (Test-Path $Keystore)) {
    New-Item -ItemType Directory -Force (Split-Path $Keystore) | Out-Null
    Write-Host "Generating debug keystore: $Keystore"
    & keytool -genkeypair -keystore $Keystore -storepass android -keypass android `
        -alias androiddebugkey -dname "CN=Android Debug,O=Android,C=US" `
        -keyalg RSA -keysize 2048 -validity 10000 | Out-Null
}

$gen = Join-Path $proj 'gen'
$classes = Join-Path $proj 'classes'
$dex = Join-Path $proj 'dex'
foreach ($d in @($gen, $classes, $dex)) {
    if (Test-Path $d) { Remove-Item -Recurse -Force $d }
    New-Item -ItemType Directory -Force $d | Out-Null
}

& (Join-Path $bt 'aapt.exe') package -f -m -J $gen -M (Join-Path $proj 'AndroidManifest.xml') `
    -S (Join-Path $proj 'res') -I $androidJar
if ($LASTEXITCODE -ne 0) { throw 'aapt gen failed' }

$javaFiles = @(Get-ChildItem (Join-Path $proj 'src') -Recurse -Filter *.java | ForEach-Object { $_.FullName })
& javac -encoding UTF-8 -source 8 -target 8 -bootclasspath $androidJar `
    -cp "$apiJar;$sherpaJar;$kotlinJar" -d $classes @javaFiles
if ($LASTEXITCODE -ne 0) { throw 'javac failed' }

$classFiles = @(Get-ChildItem $classes -Recurse -Filter *.class | ForEach-Object { $_.FullName })
& java -cp (Join-Path $bt 'lib\d8.jar') com.android.tools.r8.D8 --min-api 29 --lib $androidJar `
    --output $dex @classFiles $sherpaJar $kotlinJar
if ($LASTEXITCODE -ne 0) { throw 'd8 failed' }

$unaligned = Join-Path $proj 'app.unaligned.apk'
if (Test-Path $unaligned) { Remove-Item $unaligned -Force }
& (Join-Path $bt 'aapt.exe') package -f -M (Join-Path $proj 'AndroidManifest.xml') `
    -S (Join-Path $proj 'res') -A (Join-Path $proj 'assets') -I $androidJar -F $unaligned
if ($LASTEXITCODE -ne 0) { throw 'aapt package failed' }

Push-Location $dex
& (Join-Path $bt 'aapt.exe') add $unaligned classes.dex
Pop-Location
if ($LASTEXITCODE -ne 0) { throw 'aapt add failed' }

Push-Location $proj
foreach ($so in @(
        'lib/arm64-v8a/libonnxruntime.so',
        'lib/arm64-v8a/libsherpa-onnx-c-api.so',
        'lib/arm64-v8a/libsherpa-onnx-cxx-api.so',
        'lib/arm64-v8a/libsherpa-onnx-jni.so')) {
    if (-not (Test-Path $so)) { throw "missing native lib $so" }
    & (Join-Path $bt 'aapt.exe') add $unaligned $so
    if ($LASTEXITCODE -ne 0) { throw "aapt add $so failed" }
}
Pop-Location

$aligned = Join-Path $proj 'app.apk'
& (Join-Path $bt 'zipalign.exe') -f 4 $unaligned $aligned
if ($LASTEXITCODE -ne 0) { throw 'zipalign failed' }

$signed = Join-Path $proj 'VrAgent.apk'
if (Test-Path $signed) { Remove-Item $signed -Force }
& java -jar (Join-Path $bt 'lib\apksigner.jar') sign `
    --ks $Keystore --ks-pass pass:android --key-pass pass:android --out $signed $aligned
if ($LASTEXITCODE -ne 0) { throw 'apksigner failed' }

Get-Item $signed | Select-Object FullName, Length
