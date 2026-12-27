param([string]$ClientJar, [string]$LwjglRoot, [string]$LwjglVersion = '3.4.1')
$ErrorActionPreference = 'Stop'
if (-not $ClientJar) {
    $ClientJar = @(
        (Join-Path $env:APPDATA 'ModrinthApp/meta/versions/26.3/26.3.jar'),
        (Join-Path $env:APPDATA '.minecraft/versions/26.3/26.3.jar')
    ) | Where-Object { Test-Path -LiteralPath $_ } | Select-Object -First 1
}
if (-not $LwjglRoot) {
    $LwjglRoot = @(
        (Join-Path $env:APPDATA '.minecraft/libraries/org/lwjgl'),
        (Join-Path $env:APPDATA 'ModrinthApp/meta/libraries/org/lwjgl')
    ) | Where-Object {
        Test-Path -LiteralPath (Join-Path $_ "lwjgl-glfw/$LwjglVersion/lwjgl-glfw-$LwjglVersion.jar")
    } | Select-Object -First 1
}
if (-not $ClientJar -or -not $LwjglRoot) {
    throw 'Pass -ClientJar and -LwjglRoot for the cached Minecraft client and matching LWJGL/GLFW/OpenGL libraries. A working GPU is required.'
}
$libraries = foreach ($module in @('lwjgl', 'lwjgl-glfw', 'lwjgl-opengl')) {
    Get-ChildItem (Join-Path $LwjglRoot "$module/$LwjglVersion") -Filter '*.jar' | Where-Object {
        $_.Name -notmatch 'natives-(linux|macos|windows-x86|windows-arm64)'
    } | Select-Object -ExpandProperty FullName
}
$classpath = $libraries -join [System.IO.Path]::PathSeparator
Push-Location (Split-Path -Parent $PSScriptRoot)
try {
    & java --enable-native-access=ALL-UNNAMED -cp $classpath (Join-Path $PSScriptRoot 'TestHudOrientation.java') $ClientJar
    if ($LASTEXITCODE -ne 0) { throw "HUD orientation GPU check failed with exit code $LASTEXITCODE" }
} finally { Pop-Location }
