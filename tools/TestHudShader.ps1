param([string]$MinecraftRoot)
$ErrorActionPreference = 'Stop'

# Both launchers use the same versions/<id> and libraries/ metadata layout.
if (-not $MinecraftRoot) {
    $candidates = @(
        (Join-Path $env:APPDATA 'ModrinthApp\meta'),
        (Join-Path $env:APPDATA '.minecraft')
    )
    $MinecraftRoot = $candidates | Where-Object {
        (Test-Path -LiteralPath (Join-Path $_ 'versions\26.3\26.3.json')) -and
        (Test-Path -LiteralPath (Join-Path $_ 'versions\26.3\26.3.jar'))
    } | Select-Object -First 1
}
if (-not $MinecraftRoot) {
    throw 'Minecraft 26.3 client metadata is required for HUD validation. Pass -MinecraftRoot with a directory containing versions/26.3 and libraries/.'
}

$clientJar = Join-Path $MinecraftRoot 'versions\26.3\26.3.jar'
$versionFile = Join-Path $MinecraftRoot 'versions\26.3\26.3.json'
$version = Get-Content -LiteralPath $versionFile -Raw | ConvertFrom-Json
if ($version.id -ne '26.3') { throw 'HUD validation requires the release Minecraft 26.3 client.' }
$libraries = @($version.libraries | Where-Object {
    $_.name -notmatch 'natives-(linux|macos|windows-arm64|windows-x86)'
} | ForEach-Object {
    if ($_.downloads.artifact.path) {
        $library = Join-Path $MinecraftRoot ('libraries/' + $_.downloads.artifact.path)
        if (Test-Path -LiteralPath $library) { $library }
    }
})
$classpath = (@($clientJar) + $libraries) -join [System.IO.Path]::PathSeparator
$workspace = Split-Path -Parent $PSScriptRoot
& java --enable-native-access=ALL-UNNAMED -cp $classpath (Join-Path $PSScriptRoot 'ValidateHudShader.java') $clientJar (Join-Path $workspace 'resource-pack')
if ($LASTEXITCODE -ne 0) { throw "Minecraft HUD shader validation failed with exit code $LASTEXITCODE" }
