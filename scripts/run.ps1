# Build, test and launch on the specified PICO OS 6 target. Does not clear application data.
param(
    [Parameter(Mandatory)][ValidatePattern('^[A-Za-z0-9.:_-]+$')][string]$Serial,
    [ValidateRange(1,65535)][int]$Port = 5037,
    [switch]$Offline
)
$ErrorActionPreference = 'Stop'
Push-Location (Split-Path -Parent $PSScriptRoot)
try {
    $arguments = @('testDebugUnitTest', 'assembleDebug', '--max-workers=2', '--console=plain')
    if ($Offline) { $arguments += '--offline' }
    & .\gradlew.bat @arguments
    if ($LASTEXITCODE) { throw 'Build or unit tests failed' }
    & adb -P $Port -s $Serial install -r app/build/outputs/apk/debug/app-debug.apk
    if ($LASTEXITCODE) { throw 'Installation failed. Verify the target and existing package signature.' }
    & adb -P $Port -s $Serial shell am start -W -n com.bykite.lastrow/.LaunchActivity
    if ($LASTEXITCODE) { throw 'Launch failed' }
} finally {
    Pop-Location
}
