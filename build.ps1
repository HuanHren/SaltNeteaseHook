[CmdletBinding()]
param(
    [string]$Output,
    [ValidateSet('glass', 'legacy')]
    [string]$Flavor = 'glass',
    [string]$BuildTools = 'D:\Dev\Android\Sdk\build-tools\37.0.0',
    [switch]$Offline
)

Set-StrictMode -Version Latest
$ErrorActionPreference = 'Stop'

$workspace = Split-Path -Parent (Split-Path -Parent $PSScriptRoot)
$Flavor = $Flavor.ToLowerInvariant()
$variantTask = if ($Flavor -eq 'glass') { 'Glass' } else { 'Legacy' }
$versionName = if ($Flavor -eq 'glass') { '1.0.0-beta.15-test.5' } else { '1.0.0-beta.15-test.5-compat' }
if ([string]::IsNullOrWhiteSpace($Output)) {
    $Output = Join-Path $workspace "SaltNeteaseHook-$versionName.apk"
}
$env:GRADLE_USER_HOME = Join-Path $PSScriptRoot '.gradle-home'
$env:ANDROID_USER_HOME = Join-Path $PSScriptRoot '.android-home'
New-Item -ItemType Directory -Force -Path $env:GRADLE_USER_HOME, $env:ANDROID_USER_HOME | Out-Null
$unsigned = Join-Path $PSScriptRoot "app\build\outputs\apk\$Flavor\release\app-$Flavor-release-unsigned.apk"
$aligned = Join-Path $PSScriptRoot "app\build\outputs\apk\$Flavor\release\SaltNeteaseHook-aligned.apk"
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

if (-not (Test-Path -LiteralPath $keystore -PathType Leaf)) {
    throw 'Original signing keystore is missing; refusing to generate a different key for an existing package'
}

Push-Location $PSScriptRoot
try {
    $gradleArgs = @(":app:assemble${variantTask}Release", ":app:assemble${variantTask}Debug", '--stacktrace')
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

& (Join-Path $BuildTools 'zipalign.exe') -f -P 16 4 $unsigned $aligned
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
& (Join-Path $BuildTools 'zipalign.exe') -c -P 16 4 $Output
if ($LASTEXITCODE -ne 0) {
    throw 'Final APK alignment verification failed'
}

$hash = Get-FileHash -Algorithm SHA256 -LiteralPath $Output
$debugSource = Join-Path $PSScriptRoot "app\build\outputs\apk\$Flavor\debug\app-$Flavor-debug.apk"
$debugAligned = Join-Path $PSScriptRoot "app\build\outputs\apk\$Flavor\debug\SaltNeteaseHook-debug-aligned.apk"
$debugOutput = Join-Path (Split-Path -Parent $Output) "SaltNeteaseHook-$versionName-debug.apk"
if (-not (Test-Path -LiteralPath $debugSource -PathType Leaf)) {
    throw "Debug APK not found: $debugSource"
}
& (Join-Path $BuildTools 'zipalign.exe') -f -P 16 4 $debugSource $debugAligned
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
& (Join-Path $BuildTools 'zipalign.exe') -c -P 16 4 $debugOutput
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
