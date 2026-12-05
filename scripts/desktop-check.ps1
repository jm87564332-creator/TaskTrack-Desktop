param([string]$JavaHome = $env:JAVA_HOME)
$ErrorActionPreference = 'Stop'
& "$PSScriptRoot/build.ps1" -JavaHome $JavaHome
$javacCommand = if ($JavaHome) { Join-Path $JavaHome 'bin/javac.exe' } else { (Get-Command javac -ErrorAction Stop).Source }
$javaCommand = Join-Path (Split-Path -Parent $javacCommand) 'java.exe'
& $javacCommand -encoding UTF-8 -source 8 -target 8 -cp build/classes -d build/test-classes src/test/java/tasktrack/DesktopAcceptanceCheck.java
if ($LASTEXITCODE -ne 0) { throw 'Desktop check compilation failed' }
& $javaCommand -cp 'build/classes;build/test-classes' tasktrack.DesktopAcceptanceCheck
if ($LASTEXITCODE -ne 0) { throw 'Desktop checks failed' }
