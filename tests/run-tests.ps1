# Compiles and runs the PC-side checks for Tony's command parser (needs a JDK on PATH).
$root = Split-Path $PSScriptRoot -Parent
$out = Join-Path $env:TEMP "tony-checks"
New-Item -Type Directory -Force $out | Out-Null
$src = Join-Path $root "app\src\main\java\com\tony\assistant"
javac -encoding UTF-8 -d $out "$src\Parser.java" "$src\Match.java" "$PSScriptRoot\Checks.java"
if ($LASTEXITCODE) { throw "Compilation failed" }
java -cp $out com.tony.assistant.Checks
if ($LASTEXITCODE) { throw "Tests failed" }
