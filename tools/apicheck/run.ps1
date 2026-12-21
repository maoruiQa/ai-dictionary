# Runs apicheck over every module's compiled classes (build first). Usage: powershell -File tools\apicheck\run.ps1
$ErrorActionPreference = 'Stop'
$sdk = if ($env:ANDROID_HOME) { $env:ANDROID_HOME } else { "$env:LOCALAPPDATA\Android\Sdk" }
$root = Resolve-Path "$PSScriptRoot\..\.."
$minSdk = 29
$bt = Get-ChildItem "$sdk\build-tools" | Sort-Object { [version]($_.Name -replace '[^0-9.].*$','') } | Select-Object -Last 1
$platform = Get-ChildItem "$sdk\platforms" | ? { Test-Path "$($_.FullName)\data\api-versions.xml" } | Sort-Object { [version](($_.Name -replace 'android-','') + '.0') } | Select-Object -Last 1
New-Item -ItemType Directory -Force "$root\build" | Out-Null
$backports = "$root\build\backports-$minSdk.txt"
java -cp "$($bt.FullName)\lib\d8.jar" com.android.tools.r8.BackportedMethodList --min-api $minSdk | Set-Content -Encoding utf8 $backports
$dirs = @()
$dirs += Get-ChildItem "$root\core\*\build\classes\kotlin\main" -Directory -ErrorAction SilentlyContinue | % FullName
$dirs += Get-ChildItem "$root\app\build\intermediates\built_in_kotlinc\debug\compileDebugKotlin\classes", "$root\core\*\build\intermediates\built_in_kotlinc\debug\compileDebugKotlin\classes" -Directory -ErrorAction SilentlyContinue | % FullName
$env:PYTHONIOENCODING = 'utf-8'
python "$PSScriptRoot\apicheck.py" --api-xml "$($platform.FullName)\data\api-versions.xml" --min-sdk $minSdk --backports $backports --allow "$PSScriptRoot\allow.txt" @dirs
exit $LASTEXITCODE
