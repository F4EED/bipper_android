# Build GerMaCrise AppImage via Docker (Windows / Linux host).
# Requires Docker Desktop running (linux engine).
param(
    [switch]$SkipImageBuild
)

$ErrorActionPreference = "Stop"
$Root = Resolve-Path (Join-Path $PSScriptRoot "..")
Set-Location $Root

$Image = "germacrise-appimage:local"
if (-not $SkipImageBuild) {
    Write-Host ">> docker build $Image"
    docker build -f scripts/Dockerfile.appimage -t $Image .
}

Write-Host ">> docker run packageReleaseAppImage"
# Mount repo; keep Gradle cache in a named volume for speed.
docker run --rm `
    -v "${Root}:/src" `
    -v germacrise-gradle-cache:/root/.gradle `
    -w /src `
    $Image

$outDir = Join-Path $Root "desktopApp\build\compose\binaries\main-release\appimage"
Write-Host ">> Looking for AppImage in $outDir"
Get-ChildItem -Path $outDir -Filter "*.AppImage" -Recurse -ErrorAction SilentlyContinue |
    ForEach-Object {
        $dest = Join-Path $Root "GerMaCrise.AppImage"
        Copy-Item $_.FullName $dest -Force
        Write-Host "OK -> $dest ($([math]::Round($_.Length/1MB,1)) MB)"
    }
