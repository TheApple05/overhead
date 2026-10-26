param(
    [Parameter(Mandatory=$true)][string]$Instance,
    [string[]]$ShaderFiles,
    [string]$ModsDir,
    [string]$ProfilePrefix = 'prism'
)
$ErrorActionPreference = 'Stop'
$taskRoot = Split-Path $PSScriptRoot -Parent
$taskInstance = (Resolve-Path -LiteralPath $Instance).Path
$taskPack = Get-Content -Raw -LiteralPath (Join-Path $taskInstance 'mmc-pack.json') | ConvertFrom-Json
$taskLoader = ($taskPack.components | Where-Object uid -eq 'net.fabricmc.fabric-loader').version
if (-not $taskLoader) { throw 'The selected Prism instance needs Fabric Loader.' }
$taskPython = Join-Path $env:LOCALAPPDATA 'Programs/Python/Python314/python.exe'
if (-not (Test-Path -LiteralPath $taskPython)) { $taskPython = (Get-Command python -ErrorAction Stop).Source }
if (-not $ShaderFiles) {
    $ShaderFiles = @(Get-ChildItem -LiteralPath (Join-Path $taskInstance 'minecraft/shaderpacks') -Filter '*.zip' | Sort-Object Name | Select-Object -ExpandProperty Name)
}
$taskResults = @()
if (-not $ModsDir) { $ModsDir = Join-Path $taskInstance 'minecraft/mods' }
$taskMods = (Resolve-Path -LiteralPath $ModsDir).Path
Push-Location $taskRoot
try {
    foreach ($taskShader in $ShaderFiles) {
        $taskLabel = $ProfilePrefix + '-' + ([IO.Path]::GetFileNameWithoutExtension($taskShader).ToLowerInvariant() -replace '[^a-z0-9]+','-').Trim('-')
        if ($taskLabel.Length -gt 48) { $taskLabel = $taskLabel.Substring(0,48).TrimEnd('-') }
        & $taskPython (Join-Path $PSScriptRoot 'prepare_prism_qa.py') $taskInstance --profile $taskLabel --shader $taskShader --mods-dir $taskMods | Out-Null
        if ($LASTEXITCODE -ne 0) { throw "Preparation failed: $taskShader" }
        $taskLog = Join-Path $taskRoot "build/qa-$taskLabel-console.log"
        $taskArguments = @('runClientGameTest', "-PqaProfile=$taskLabel", "-Ploader_version=$taskLoader",
            "-PqaModsDir=$taskMods", "-PqaShaderPack=$taskShader", '-PqaSoakTicks=0')
        $taskCode = 0
        try { & (Join-Path $PSScriptRoot 'build.ps1') @taskArguments *> $taskLog }
        catch { $taskCode = 1; $_.ToString() | Add-Content -LiteralPath $taskLog }
        $taskResult = [pscustomobject]@{shader=$taskShader;profile=$taskLabel;exitCode=$taskCode;log=$taskLog}
        $taskResults += $taskResult
        $taskResult | ConvertTo-Json -Compress
        $taskResults | ConvertTo-Json -Depth 5 | Set-Content -LiteralPath (Join-Path $taskRoot "build/reports/visual/$ProfilePrefix-shader-batch.json")
    }
} finally { Pop-Location }
