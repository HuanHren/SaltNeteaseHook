[CmdletBinding()]
param(
    [string]$Output = (Join-Path (Split-Path -Parent (Split-Path -Parent $PSScriptRoot)) 'SaltNeteaseHook-1.0.0-beta.4.apk'),
    [string]$BuildTools = 'D:\Dev\Android\Sdk\build-tools\37.0.0',
    [switch]$Offline
)

Set-StrictMode -Version Latest
$ErrorActionPreference = 'Stop'

$workspace = Split-Path -Parent (Split-Path -Parent $PSScriptRoot)
$env:GRADLE_USER_HOME = Join-Path $PSScriptRoot '.gradle-home'
$env:ANDROID_USER_HOME = Join-Path $PSScriptRoot '.android-home'
New-Item -ItemType Directory -Force -Path $env:GRADLE_USER_HOME, $env:ANDROID_USER_HOME | Out-Null
$unsigned = Join-Path $PSScriptRoot 'app\build\outputs\apk\release\app-release-unsigned.apk'
$aligned = Join-Path $PSScriptRoot 'app\build\outputs\apk\release\SaltNeteaseHook-aligned.apk'
$keystoreDir = Join-Path $workspace '.keys'
$keystore = Join-Path $keystoreDir 'salt-netease.p12'
$keyAlias = 'salt-netease'
$keyPassword = $env:SALT_NETEASE_KEY_PASSWORD
if ([string]::IsNullOrWhiteSpace($keyPassword)) {
    $passwordFile = [System.IO.Path]::Combine($keystoreDir, 'salt-netease.password')
    if (Test-Path -LiteralPath $passwordFile -PathType Leaf) {
        $keyPassword = (Get-Content -LiteralPath $passwordFile -Raw).Trim()
    }
}
if ([string]::IsNullOrWhiteSpace($keyPassword)) {
    throw 'Set SALT_NETEASE_KEY_PASSWORD or create .keys/salt-netease.password outside the repository'
}

New-Item -ItemType Directory -Force -Path $keystoreDir | Out-Null
if (-not (Test-Path -LiteralPath $keystore -PathType Leaf)) {
    & keytool -genkeypair -v -storetype PKCS12 -keystore $keystore `
        -alias $keyAlias -keyalg RSA -keysize 2048 -validity 10000 `
        -storepass $keyPassword -keypass $keyPassword `
        -dname 'CN=Salt Netease Local, OU=Local Development, O=Salt Netease, C=CN'
    if ($LASTEXITCODE -ne 0) {
        throw 'Failed to create the local signing key'
    }
}

Push-Location $PSScriptRoot
try {
    $gradleArgs = @(':app:assembleRelease', ':app:assembleDebug', '--stacktrace')
    $localRepoInit = Join-Path $PSScriptRoot '.gradle-home\local-repo.init.gradle'
    if (Test-Path -LiteralPath $localRepoInit -PathType Leaf) {
        $gradleArgs += @('-I', $localRepoInit)
    }
    if ($Offline) {
        $gradleArgs += '--offline'
    }
    $gradleExecutable = Join-Path $PSScriptRoot 'gradlew.bat'
    $localGradle = 'D:\Dev\Gradle\wrapper\dists\gradle-9.9.1-bin\dol8b552jwt4yhd7ihm3iahwb\gradle-9.9.1\bin\gradle.bat'
    if (Test-Path -LiteralPath $localGradle -PathType Leaf) {
        $gradleExecutable = $localGradle
    }
    & $gradleExecutable @gradleArgs
    if ($LASTEXITCODE -ne 0) {
        throw "Gradle build failed with exit code $LASTEXITCODE"
    }
} finally {
    Pop-Location
}

foreach ($path in @($unsigned, (Join-Path $BuildTools 'zipalign.exe'), (Join-Path $BuildTools 'apksigner.bat'))) {
    if (-not (Test-Path -LiteralPath $path -PathType Leaf)) {
        throw "Required file not found: $path"
    }
}

& (Join-Path $BuildTools 'zipalign.exe') -f -p 4 $unsigned $aligned
if ($LASTEXITCODE -ne 0) {
    throw 'zipalign failed'
}

& (Join-Path $BuildTools 'apksigner.bat') sign `
    --ks $keystore `
    --ks-key-alias $keyAlias `
    --ks-pass "pass:$keyPassword" `
    --key-pass "pass:$keyPassword" `
    --v1-signing-enabled true `
    --v2-signing-enabled true `
    --v3-signing-enabled true `
    --v4-signing-enabled false `
    --out $Output $aligned
if ($LASTEXITCODE -ne 0) {
    throw 'APK signing failed'
}

& (Join-Path $BuildTools 'apksigner.bat') verify --verbose --print-certs $Output
if ($LASTEXITCODE -ne 0) {
    throw 'APK signature verification failed'
}
& (Join-Path $BuildTools 'zipalign.exe') -c -p 4 $Output
if ($LASTEXITCODE -ne 0) {
    throw 'Final APK alignment verification failed'
}

$hash = Get-FileHash -Algorithm SHA256 -LiteralPath $Output
$debugSource = Join-Path $PSScriptRoot 'app\build\outputs\apk\debug\app-debug.apk'
$debugAligned = Join-Path $PSScriptRoot 'app\build\outputs\apk\debug\SaltNeteaseHook-debug-aligned.apk'
$debugOutput = Join-Path (Split-Path -Parent $Output) 'SaltNeteaseHook-1.0.0-beta.4-debug.apk'
if (-not (Test-Path -LiteralPath $debugSource -PathType Leaf)) {
    throw "Debug APK not found: $debugSource"
}
& (Join-Path $BuildTools 'zipalign.exe') -f -p 4 $debugSource $debugAligned
if ($LASTEXITCODE -ne 0) {
    throw 'Debug zipalign failed'
}
& (Join-Path $BuildTools 'apksigner.bat') sign `
    --ks $keystore `
    --ks-key-alias $keyAlias `
    --ks-pass "pass:$keyPassword" `
    --key-pass "pass:$keyPassword" `
    --v1-signing-enabled true `
    --v2-signing-enabled true `
    --v3-signing-enabled true `
    --v4-signing-enabled false `
    --out $debugOutput $debugAligned
if ($LASTEXITCODE -ne 0) {
    throw 'Debug APK signing failed'
}
& (Join-Path $BuildTools 'apksigner.bat') verify --verbose --print-certs $debugOutput
if ($LASTEXITCODE -ne 0) {
    throw 'Debug APK signature verification failed'
}
& (Join-Path $BuildTools 'zipalign.exe') -c -p 4 $debugOutput
if ($LASTEXITCODE -ne 0) {
    throw 'Debug APK alignment verification failed'
}
$debugHash = Get-FileHash -Algorithm SHA256 -LiteralPath $debugOutput
[pscustomobject]@{
    Output = $Output
    DebugOutput = $debugOutput
    Length = (Get-Item -LiteralPath $Output).Length
    DebugLength = (Get-Item -LiteralPath $debugOutput).Length
    SHA256 = $hash.Hash.ToLowerInvariant()
    DebugSHA256 = $debugHash.Hash.ToLowerInvariant()
}
