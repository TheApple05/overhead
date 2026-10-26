param()
$ErrorActionPreference = 'Stop'
$priorProfile = $env:OVERHEAD_PROFILE
try {
    $env:OVERHEAD_PROFILE = 'true'
    & (Join-Path $PSScriptRoot 'build.ps1') test --tests dev.overhead.render.SoakProfileTest --rerun
    if ($LASTEXITCODE -ne 0) { throw "Profile failed with exit code $LASTEXITCODE" }
    $profileReport = Join-Path (Split-Path $PSScriptRoot -Parent) 'build/reports/overhead-profile.json'
    Write-Output "CPU-only profile saved to $profileReport"
    Write-Output 'This accelerated simulation and geometry benchmark does not measure GPU time or in-game rendering performance.'
} finally {
    $env:OVERHEAD_PROFILE = $priorProfile
}
