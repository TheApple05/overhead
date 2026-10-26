param([Parameter(ValueFromRemainingArguments=$true)][string[]]$Tasks = @('build'))
$ErrorActionPreference = 'Stop'
$taskCandidates = @($env:JAVA_HOME, (Join-Path $env:USERPROFILE '.jdks/temurin-25.0.3'))
$taskJdk = $taskCandidates | Where-Object {
    if (-not $_) { return $false }
    $taskCompiler = Join-Path $_ 'bin/javac.exe'
    if (-not (Test-Path -LiteralPath $taskCompiler)) { return $false }
    $taskVersion = & $taskCompiler -version 2>&1
    return "$taskVersion" -match '^javac 25(?:\.|\s|$)'
} | Select-Object -First 1
if (-not $taskJdk) { throw 'Set JAVA_HOME to a Java 25 JDK, then rerun this script.' }
$env:JAVA_HOME = $taskJdk
Push-Location (Split-Path $PSScriptRoot -Parent)
try {
    & .\gradlew.bat @Tasks --no-daemon
    if ($LASTEXITCODE -ne 0) { throw "Gradle failed with exit code $LASTEXITCODE" }
} finally { Pop-Location }
