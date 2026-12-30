[CmdletBinding()]
param(
    [ValidateSet('Release', 'Debug')]
    [string]$Configuration = 'Release',

    [switch]$Clean,
    [switch]$BuildOnly,
    [switch]$Install,
    [switch]$Launch,
    [switch]$Run,
    [switch]$NoLaunch,

    [string]$Device
)

Clear-Host

Set-StrictMode -Version Latest
$ErrorActionPreference = 'Stop'

$AppId = 'com.xconflictionx.weatherwatcher'
$MainActivity = "$AppId/.MainActivity"
$ProjectRoot = $PSScriptRoot
$GradleWrapper = Join-Path $ProjectRoot 'gradlew.bat'

function Write-Step {
    param([string]$Message)
    Write-Host "`n==> $Message" -ForegroundColor Cyan
}

function Write-Success {
    param([string]$Message)
    Write-Host "    $Message" -ForegroundColor Green
}

function Write-Info {
    param([string]$Message)
    Write-Host "    $Message" -ForegroundColor Gray
}

function Resolve-AdbPath {
    $cmd = Get-Command adb -ErrorAction SilentlyContinue
    if ($cmd) {
        return $cmd.Source
    }

    $candidates = @(
        $(if ($env:ANDROID_HOME) { Join-Path $env:ANDROID_HOME 'platform-tools\adb.exe' }),
        $(if ($env:ANDROID_SDK_ROOT) { Join-Path $env:ANDROID_SDK_ROOT 'platform-tools\adb.exe' }),
        $(if ($env:LOCALAPPDATA) { Join-Path $env:LOCALAPPDATA 'Android\Sdk\platform-tools\adb.exe' })
    ) | Where-Object { $_ -and (Test-Path $_) }

    if ($candidates.Count -gt 0) {
        return $candidates[0]
    }

    throw 'adb was not found in PATH or standard Android SDK locations. Install Android Platform-Tools or set ANDROID_HOME.'
}

function Get-ConnectedDevices {
    param([string]$AdbPath)

    $output = & $AdbPath devices 2>&1
    if ($LASTEXITCODE -ne 0) {
        throw "Failed to query ADB devices:`n$($output -join "`n")"
    }

    $devices = @()
    foreach ($line in $output) {
        if ($line -match '^\s*(\S+)\s+device\b') {
            $devices += $Matches[1]
        }
    }
    return $devices
}

function Select-TargetDevice {
    param(
        [string]$AdbPath,
        [string]$RequestedDevice
    )

    $devices = @(Get-ConnectedDevices -AdbPath $AdbPath)

    if ($RequestedDevice) {
        if ($devices -contains $RequestedDevice) {
            return $RequestedDevice
        }
        $available = if ($devices.Count -gt 0) { $devices -join ', ' } else { 'none' }
        throw "Requested device '$RequestedDevice' is not connected/online. Online devices: $available"
    }

    if ($devices.Count -eq 0) {
        throw 'No connected Android device or emulator found. Connect a device (or start an emulator), or pass -BuildOnly to only build the APK.'
    }

    if ($devices.Count -gt 1) {
        $list = $devices -join ', '
        throw "Multiple Android devices connected ($list). Specify one with -Device <serial>."
    }

    return $devices[0]
}

# Determine requested actions
# Default (no flags): build APK, and auto-install/launch if a device is connected (skip gracefully if none).
# Explicit -Install / -Launch / -Run / -Device: require a connected device.
$explicitDeviceAction = $Install -or $Launch -or $Run -or [bool]$Device
$doInstall = $true
$doLaunch = $true

if ($BuildOnly) {
    $doInstall = $false
    $doLaunch = $false
} elseif ($NoLaunch) {
    $doInstall = $true
    $doLaunch = $false
} elseif ($Install -and -not $Launch -and -not $Run) {
    $doInstall = $true
    $doLaunch = $false
}

Push-Location $ProjectRoot
try {
    if (-not (Test-Path $GradleWrapper)) {
        throw "Gradle wrapper not found at '$GradleWrapper'."
    }

    $gradleTasks = @()
    if ($Clean) {
        $gradleTasks += 'clean'
    }
    $gradleTasks += "assemble$Configuration"

    Write-Step "Building Weather Watcher ($Configuration)"
    Write-Info "Running: gradlew.bat $($gradleTasks -join ' ')"
    & $GradleWrapper @gradleTasks
    if ($LASTEXITCODE -ne 0) {
        throw "Gradle build failed with exit code $LASTEXITCODE."
    }

    $variantDir = $Configuration.ToLowerInvariant()
    $apkPath = Join-Path $ProjectRoot "app\build\outputs\apk\$variantDir\app-$variantDir.apk"
    if (-not (Test-Path $apkPath)) {
        throw "Expected APK artifact was not found at '$apkPath'."
    }

    $apkInfo = Get-Item $apkPath
    $apkSizeMb = [math]::Round($apkInfo.Length / 1MB, 2)
    Write-Success "APK ready: $($apkInfo.FullName) ($apkSizeMb MB)"

    $adbPath = $null
    $targetDevice = $null
    if ($doInstall -or $doLaunch) {
        Write-Step 'Checking connected Android device'
        try {
            $adbPath = Resolve-AdbPath
            $targetDevice = Select-TargetDevice -AdbPath $adbPath -RequestedDevice $Device
            Write-Success "Target device: $targetDevice"
        } catch {
            if ($explicitDeviceAction) {
                throw
            }
            Write-Host "    No Android device connected - skipping install/launch." -ForegroundColor Yellow
            $doInstall = $false
            $doLaunch = $false
        }
    }

    if ($doInstall) {
        Write-Step "Installing APK on $targetDevice"
        & $adbPath -s $targetDevice install -r $apkInfo.FullName
        if ($LASTEXITCODE -ne 0) {
            throw "adb install failed with exit code $LASTEXITCODE."
        }
        Write-Success 'Installed successfully.'
    }

    if ($doLaunch) {
        Write-Step "Launching $MainActivity on $targetDevice"
        & $adbPath -s $targetDevice shell am start -n $MainActivity -a android.intent.action.MAIN -c android.intent.category.LAUNCHER
        if ($LASTEXITCODE -ne 0) {
            throw "Failed to launch app with exit code $LASTEXITCODE."
        }
        Write-Success 'App launched.'
    }

    Write-Host "`nBuild workflow completed successfully." -ForegroundColor Green
    exit 0
} catch {
    Write-Host "`nERROR: $($_.Exception.Message)" -ForegroundColor Red
    exit 1
} finally {
    Pop-Location
}
