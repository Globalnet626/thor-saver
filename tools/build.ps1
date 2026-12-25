param(
    [Parameter(Mandatory=$true)] [string]$AndroidJar,
    [Parameter(Mandatory=$true)] [string]$BuildTools,
    [Parameter(Mandatory=$true)] [string]$JavaHome,
    [Parameter(Mandatory=$true)] [string]$XposedApiJar,
    [Parameter(Mandatory=$true)] [string]$Keystore,
    [Parameter(Mandatory=$true)] [string]$OutputApk,
    [ValidateSet('Thor','Odin3')] [string]$Device = 'Thor'
)

$ErrorActionPreference = 'Stop'
$Root = Split-Path -Parent $PSScriptRoot
$Build = Join-Path $Root "build\$Device"
$Resources = "$Root\res"
$Assets = "$Root\assets"
$Odin = $Device -eq 'Odin3'
if ($Odin) {
    $Resources = "$Root\odin3\res"
    $Assets = "$Build\assets"
    New-Item -ItemType Directory -Force $Assets | Out-Null
    Get-ChildItem "$Root\assets" -Exclude '*-lower.frames.gz' | Copy-Item -Destination $Assets -Recurse -Force
}
$env:JAVA_HOME = $JavaHome
$Javac = Join-Path $JavaHome 'bin\javac.exe'
$Aapt = Join-Path $BuildTools 'aapt2.exe'

function Invoke-Checked {
    param([string]$Tool, [string[]]$ToolArgs)
    & $Tool @ToolArgs
    if ($LASTEXITCODE -ne 0) { throw "$Tool exited with $LASTEXITCODE" }
}

New-Item -ItemType Directory -Force -Path $Build, "$Build\gen", "$Build\classes", "$Build\dex" | Out-Null
Invoke-Checked $Aapt @('compile', '--dir', $Resources, '-o', "$Build\resources.zip")
Invoke-Checked $Aapt @('link', '-I', $AndroidJar, '--manifest', "$Root\AndroidManifest.xml", '-A', $Assets, '--java', "$Build\gen", '-o', "$Build\resources.apk", "$Build\resources.zip")
$Flag = $Odin.ToString().ToLowerInvariant()
"package app.thorsaver; final class Target { static final boolean ODIN = $Flag; }" |
    Set-Content -Encoding ascii "$Build\gen\Target.java"
$Sources = @(Get-ChildItem "$Root\src", "$Build\gen" -Recurse -Filter '*.java' | ForEach-Object FullName)
$CompilerArgs = @('--release', '17', '-encoding', 'UTF-8', '-proc:none', '-classpath', "$AndroidJar;$XposedApiJar", '-d', "$Build\classes") + $Sources
& $Javac @CompilerArgs
if ($LASTEXITCODE -ne 0) { throw "Java compilation failed (exit $LASTEXITCODE)" }

$ClassFiles = @(Get-ChildItem "$Build\classes" -Recurse -Filter '*.class' | ForEach-Object FullName)
$DexArgs = @('--release', '--lib', $AndroidJar, '--classpath', $XposedApiJar, '--min-api', '33', '--output', "$Build\dex") + $ClassFiles
& "$BuildTools\d8.bat" @DexArgs
if ($LASTEXITCODE -ne 0) { throw "DEX compilation failed (exit $LASTEXITCODE)" }

Copy-Item "$Build\resources.apk" "$Build\unsigned.apk" -Force
Add-Type -AssemblyName System.IO.Compression, System.IO.Compression.FileSystem
$Zip = [IO.Compression.ZipFile]::Open("$Build\unsigned.apk", [IO.Compression.ZipArchiveMode]::Update)
try {
    foreach ($Dex in Get-ChildItem "$Build\dex" -Filter 'classes*.dex') {
        [IO.Compression.ZipFileExtensions]::CreateEntryFromFile($Zip, $Dex.FullName, $Dex.Name) | Out-Null
    }
    [IO.Compression.ZipFileExtensions]::CreateEntryFromFile(
        $Zip, "$Root\native\arm64-v8a\libttfx.so", 'lib/arm64-v8a/libttfx.so') | Out-Null
} finally {
    $Zip.Dispose()
}
Invoke-Checked "$BuildTools\zipalign.exe" @('-f', '4', "$Build\unsigned.apk", "$Build\aligned.apk")
$Password = if ($env:SAVER_STORE_PASS) { 'env:SAVER_STORE_PASS' } else { 'pass:thor-test' }
Invoke-Checked "$BuildTools\apksigner.bat" @('sign', '--ks', $Keystore, '--ks-key-alias', 'thor', '--ks-pass', $Password, '--key-pass', $Password, '--v4-signing-enabled', 'false', '--out', $OutputApk, "$Build\aligned.apk")
Invoke-Checked "$BuildTools\apksigner.bat" @('verify', '--verbose', $OutputApk)
