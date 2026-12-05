param([string]$JavaHome = $env:JAVA_HOME)
$ErrorActionPreference = 'Stop'
$projectRoot = Split-Path -Parent $PSScriptRoot
Set-Location -LiteralPath $projectRoot
$javacCommand = if ($JavaHome) { Join-Path $JavaHome 'bin/javac.exe' } else { (Get-Command javac -ErrorAction Stop).Source }
$jarCommand = Join-Path (Split-Path -Parent $javacCommand) 'jar.exe'
New-Item -ItemType Directory -Force -Path 'build/classes','build/test-classes','dist' | Out-Null
$sources = @(Get-ChildItem -LiteralPath 'src/main/java' -Filter '*.java' -Recurse | ForEach-Object {$_.FullName})
& $javacCommand -encoding UTF-8 -source 8 -target 8 -d build/classes @sources
if ($LASTEXITCODE -ne 0) { throw 'Java compilation failed' }
& $jarCommand cfe dist/TaskTrack.jar tasktrack.TaskTrackApp -C build/classes .
if ($LASTEXITCODE -ne 0) { throw 'JAR packaging failed' }
Write-Output 'Built dist/TaskTrack.jar'
