# Builds only. No signing, device commands, account access or network changes.
param(
    [string]$Sdk = $env:ANDROID_HOME,
    [string]$Platform = "android-37.2",
    [string]$BuildTools = "37.0.0",
    [string]$Output = (Join-Path $PSScriptRoot "../artifacts/qa")
)
$ErrorActionPreference = "Stop"
$android = Join-Path $Sdk "platforms/$Platform/android.jar"
$toolsDir = Join-Path $Sdk "build-tools/$BuildTools"
$release = Join-Path $PSScriptRoot "../app/build/intermediates/javac/glassRelease/compileGlassReleaseJavaWithJavac/classes"
if (!(Test-Path -LiteralPath "$release/local/salt/netease/audio/AudioProviderRuntime.class")) {
    throw "Build :app:assembleGlassRelease first."
}
function Assert-ProbeExit {
    if ($LASTEXITCODE -ne 0) { throw "Probe build failed ($LASTEXITCODE)" }
}
$root = (New-Item -ItemType Directory -Path (Join-Path $Output ([guid]::NewGuid().ToString("N"))) -Force).FullName
foreach ($kind in "proxy", "host") {
    $dir = Join-Path $root $kind
    $classes = (New-Item -ItemType Directory -Path "$dir/classes" -Force).FullName
    if ($kind -eq "proxy") {
        $sources = "$PSScriptRoot/../app/src/main/java;$PSScriptRoot/../app/src/test/java"
        javac -encoding UTF-8 -cp $android -sourcepath $sources -d $classes "$PSScriptRoot/SyntheticProxyProbe.java"
    } else {
        javac -encoding UTF-8 -cp "$android;$release" -d $classes "$PSScriptRoot/host-fixture/HostFixture.java"
    }
    Assert-ProbeExit
    jar cf "$dir/fixture.jar" -C $classes .
    Assert-ProbeExit
    & "$toolsDir/d8.bat" --min-api 31 --lib $android --classpath $release --output $dir "$dir/fixture.jar"
    Assert-ProbeExit
    if ($kind -eq "host") {
        & "$toolsDir/aapt2.exe" link -I $android --manifest "$PSScriptRoot/host-fixture/AndroidManifest.xml" -o "$dir/base.apk"
        Assert-ProbeExit
        jar uf "$dir/base.apk" -C $dir classes.dex
        Assert-ProbeExit
        & "$toolsDir/zipalign.exe" -P 16 4 "$dir/base.apk" "$dir/host-unsigned.apk"
        Assert-ProbeExit
    }
}
Write-Output $root
