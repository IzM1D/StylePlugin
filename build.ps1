param()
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
    & $mavenExecutable -B -ntp verify
    if ($LASTEXITCODE -ne 0) { throw "Build failed with exit code $LASTEXITCODE" }
    $distDir = Join-Path $workspaceDir 'dist'
    New-Item -ItemType Directory -Force -Path $distDir | Out-Null
    Copy-Item -LiteralPath (Join-Path $workspaceDir 'target\DMCStyles-0.10.4-test.jar') -Destination $distDir -Force
    Copy-Item -LiteralPath (Join-Path $workspaceDir 'README.md'), (Join-Path $workspaceDir 'TESTING.md'), (Join-Path $workspaceDir 'RESEARCH.md'), (Join-Path $workspaceDir 'STUN_RESEARCH.md'), (Join-Path $workspaceDir 'CHANGELOG.md') -Destination $distDir -Force
    Copy-Item -LiteralPath (Join-Path $workspaceDir 'src\main\resources\config.yml') -Destination (Join-Path $distDir 'config-example.yml') -Force
    Write-Output "Ready: $distDir\DMCStyles-0.10.4-test.jar"
} finally {
    Pop-Location
}
