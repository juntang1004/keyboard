# Run after build_mod2.sh has compiled source/mod2/work/cls.
$ErrorActionPreference = 'Stop'
if (-not $env:JAVA_HOME -or -not $env:DEVTOOLS_HOME) { throw 'Set JAVA_HOME and DEVTOOLS_HOME first.' }
$source = Split-Path -Parent $PSScriptRoot
$classes = Join-Path $source 'mod2/work/cls'
$android = Join-Path $env:DEVTOOLS_HOME 'android-extra/android-all.jar'
$output = Join-Path $env:DEVTOOLS_HOME 'work/keyboard-boundary-tests'
New-Item -ItemType Directory -Force -Path $output | Out-Null
$cp = "$classes;$android"
$stubs = @(Get-ChildItem -LiteralPath (Join-Path $PSScriptRoot 'android-stubs') -Recurse -Filter '*.java' | ForEach-Object { $_.FullName })
& (Join-Path $env:JAVA_HOME 'bin/javac.exe') -encoding UTF-8 -cp $cp -d $output $stubs (Join-Path $PSScriptRoot 'BoundaryBatchTest.java') (Join-Path $PSScriptRoot 'CorrectionBatchTest.java') (Join-Path $PSScriptRoot 'FastDeleteTest.java') (Join-Path $PSScriptRoot 'FixLearnTest.java') (Join-Path $PSScriptRoot 'CursorDrag2DTest.java')
if ($LASTEXITCODE -ne 0) { throw 'Test compilation failed.' }
$testCp = "$output;$cp"
foreach ($name in @('CorrectionBatchTest', 'FastDeleteTest', 'FixLearnTest', 'CursorDrag2DTest')) {
    & (Join-Path $env:JAVA_HOME 'bin/java.exe') '-Dfile.encoding=UTF-8' -cp $testCp $name
    if ($LASTEXITCODE -ne 0) { throw "$name failed." }
}
& (Join-Path $env:JAVA_HOME 'bin/java.exe') '-Dfile.encoding=UTF-8' -cp $testCp com.thock.keyboard.BoundaryBatchTest (Join-Path $source 'mod2/typo_lm.bin')
if ($LASTEXITCODE -ne 0) { throw 'BoundaryBatchTest failed.' }
