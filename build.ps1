param([string]$MinecraftRoot)
$ErrorActionPreference = 'Stop'
$ProgressPreference = 'SilentlyContinue'
$workspaceDir = $PSScriptRoot
$mavenVersion = '3.9.12'
$mavenCommand = Get-Command mvn.cmd -ErrorAction SilentlyContinue
if ($mavenCommand) {
    $mavenExecutable = $mavenCommand.Source
} else {
    $toolsDir = Join-Path $workspaceDir '.tools'
    $mavenExecutable = Join-Path $toolsDir "apache-maven-$mavenVersion\bin\mvn.cmd"
    if (-not (Test-Path -LiteralPath $mavenExecutable)) {
        New-Item -ItemType Directory -Force -Path $toolsDir | Out-Null
        $archivePath = Join-Path $toolsDir "apache-maven-$mavenVersion-bin.zip"
        $archiveUrl = "https://archive.apache.org/dist/maven/maven-3/$mavenVersion/binaries/apache-maven-$mavenVersion-bin.zip"
        Invoke-WebRequest -Uri $archiveUrl -OutFile $archivePath -UseBasicParsing
        $publishedHash = ((Invoke-WebRequest -Uri "$archiveUrl.sha512" -UseBasicParsing).Content.Trim() -split '\s+')[0]
        $actualHash = (Get-FileHash -LiteralPath $archivePath -Algorithm SHA512).Hash
        if ($actualHash -ne $publishedHash) { throw 'Maven SHA-512 verification failed.' }
        Expand-Archive -LiteralPath $archivePath -DestinationPath $toolsDir -Force
    }
}
Push-Location $workspaceDir
try {
    & java '-Djava.awt.headless=true' (Join-Path $workspaceDir 'tools\GenerateHudAssets.java') $workspaceDir
    if ($LASTEXITCODE -ne 0) { throw 'HUD asset generation failed.' }
    & (Join-Path $workspaceDir 'tools\TestHudShader.ps1') -MinecraftRoot $MinecraftRoot
    & $mavenExecutable -B -ntp verify
    if ($LASTEXITCODE -ne 0) { throw "Build failed with exit code $LASTEXITCODE" }
    $distDir = Join-Path $workspaceDir 'dist'
    New-Item -ItemType Directory -Force -Path $distDir | Out-Null
    $jarName = 'DMCStyles-0.12.2-test.jar'
    Copy-Item -LiteralPath (Join-Path $workspaceDir "target\$jarName") -Destination $distDir -Force
    Copy-Item -LiteralPath (Join-Path $workspaceDir 'README.md'), (Join-Path $workspaceDir 'HUD.md'), (Join-Path $workspaceDir 'TESTING.md'), (Join-Path $workspaceDir 'RESEARCH.md'), (Join-Path $workspaceDir 'STUN_RESEARCH.md'), (Join-Path $workspaceDir 'CHANGELOG.md') -Destination $distDir -Force
    Copy-Item -LiteralPath (Join-Path $workspaceDir 'docs\hud-preview.png') -Destination $distDir -Force
    $distDocsDir = Join-Path $distDir 'docs'
    New-Item -ItemType Directory -Force -Path $distDocsDir | Out-Null
    Copy-Item -LiteralPath (Join-Path $workspaceDir 'docs\hud-preview.png') -Destination $distDocsDir -Force
    Copy-Item -LiteralPath (Join-Path $workspaceDir 'docs\hud-transition.gif') -Destination $distDocsDir -Force
    Copy-Item -LiteralPath (Join-Path $workspaceDir 'src\main\resources\config.yml') -Destination (Join-Path $distDir 'config-example.yml') -Force
    Add-Type -AssemblyName System.IO.Compression.FileSystem
    $packName = 'DMCStyles-HUD-26.3.zip'
    $packPath = Join-Path $distDir $packName
    if (Test-Path -LiteralPath $packPath) { Remove-Item -LiteralPath $packPath }
    [System.IO.Compression.ZipFile]::CreateFromDirectory((Join-Path $workspaceDir 'resource-pack'), $packPath)
    $packHash = (Get-FileHash -LiteralPath $packPath -Algorithm SHA1).Hash.ToLowerInvariant()
    [System.IO.File]::WriteAllText((Join-Path $distDir 'DMCStyles-HUD-26.3.sha1.txt'), $packHash)
    $bundlePath = Join-Path $distDir 'DMCStyles-0.12.2-test-bundle.zip'
    if (Test-Path -LiteralPath $bundlePath) { Remove-Item -LiteralPath $bundlePath }
    $bundle = [System.IO.Compression.ZipFile]::Open($bundlePath, [System.IO.Compression.ZipArchiveMode]::Create)
    try {
        foreach ($fileName in @($jarName, $packName, 'DMCStyles-HUD-26.3.sha1.txt', 'hud-preview.png', 'README.md', 'HUD.md', 'TESTING.md', 'RESEARCH.md', 'STUN_RESEARCH.md', 'CHANGELOG.md', 'config-example.yml')) {
            [System.IO.Compression.ZipFileExtensions]::CreateEntryFromFile($bundle, (Join-Path $distDir $fileName), $fileName) | Out-Null
        }
        [System.IO.Compression.ZipFileExtensions]::CreateEntryFromFile($bundle, (Join-Path $distDocsDir 'hud-preview.png'), 'docs/hud-preview.png') | Out-Null
        [System.IO.Compression.ZipFileExtensions]::CreateEntryFromFile($bundle, (Join-Path $distDocsDir 'hud-transition.gif'), 'docs/hud-transition.gif') | Out-Null
    } finally { $bundle.Dispose() }
    Write-Output "Ready: $distDir\$jarName and $packPath"
} finally {
    Pop-Location
}
