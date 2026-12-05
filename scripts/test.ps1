param([string]$JavaHome = $env:JAVA_HOME)
$ErrorActionPreference = 'Stop'
& "$PSScriptRoot/build.ps1" -JavaHome $JavaHome
$javacCommand = if ($JavaHome) { Join-Path $JavaHome 'bin/javac.exe' } else { (Get-Command javac -ErrorAction Stop).Source }
$javaCommand = Join-Path (Split-Path -Parent $javacCommand) 'java.exe'
$tests = @(Get-ChildItem -LiteralPath 'src/test/java' -Filter '*.java' -Recurse | ForEach-Object {$_.FullName})
& $javacCommand -encoding UTF-8 -source 8 -target 8 -cp build/classes -d build/test-classes @tests
if ($LASTEXITCODE -ne 0) { throw 'Test compilation failed' }
& $javaCommand '-Djava.awt.headless=true' -cp 'build/classes;build/test-classes' tasktrack.CoreTests
if ($LASTEXITCODE -ne 0) { throw 'Core tests failed' }
& $javaCommand -cp 'build/classes;build/test-classes' tasktrack.UiSmokeTest
if ($LASTEXITCODE -ne 0) { throw 'UI smoke test failed' }
