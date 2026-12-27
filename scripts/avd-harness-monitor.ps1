param(
    [string]$Serial = "emulator-5554",
    [string]$CallbackUrl = $env:MULTITOOL_CALLBACK_URL,
    [string]$Package = "dev.linuxbox.android",
    [string]$AdbPath = "C:\Users\madwh\AppData\Local\Android\Sdk\platform-tools\adb.exe",
    [int]$DedupSeconds = 5,
    [switch]$LibraryOnly
)

$ErrorActionPreference = "Continue"

function Send-HarnessCallback {
    param(
        [Parameter(Mandatory = $true)][string]$Label,
        [Parameter(Mandatory = $true)][string]$Text,
        [string]$Url = $CallbackUrl
    )
    [Console]::WriteLine("[$Label] $Text")
    if ([string]::IsNullOrWhiteSpace($Url)) { return $false }
    try {
        $payload = @{
            uuid  = [guid]::NewGuid().ToString()
            type  = "notification"
            label = $Label
            text  = $Text
        } | ConvertTo-Json -Compress
        $null = Invoke-RestMethod -Method Post -Uri $Url -ContentType "application/json" -Body $payload -TimeoutSec 5
        return $true
    } catch {
        return $false
    }
}

function Classify-LogcatLine {
    param(
        [Parameter(Mandatory = $true)][string]$Line,
        [string]$TargetPackage = "dev.linuxbox.android"
    )
    $pkgEsc = [regex]::Escape($TargetPackage)

    if ($Line -match "Displayed\s+$pkgEsc/") {
        return @{ Label = "android:app-started"; Text = $Line.Trim() }
    }
    if ($Line -match "FATAL EXCEPTION:") {
        return @{ Label = "android:crash-fatal"; Text = $Line.Trim() }
    }
    if ($Line -match "Fatal signal\s+\d+" -and ($Line -match $pkgEsc -or $Line -match "webview|chromium")) {
        return @{ Label = "android:crash-fatal"; Text = $Line.Trim() }
    }
    if ($Line -match "ANR in\s+$pkgEsc") {
        return @{ Label = "android:crash-fatal"; Text = $Line.Trim() }
    }
    if ($Line -match "lowmemorykiller.*$pkgEsc" -or $Line -match "Process\s+$pkgEsc.*has died") {
        return @{ Label = "android:crash-fatal"; Text = $Line.Trim() }
    }
    if ($Line -match "RenderProcessGone") {
        return @{ Label = "android:crash-fatal"; Text = $Line.Trim() }
    }
    return $null
}

function Should-EmitDedup {
    param(
        [Parameter(Mandatory = $true)][hashtable]$LastSentByLabel,
        [Parameter(Mandatory = $true)][string]$Label,
        [int]$WindowSeconds = 5,
        [datetime]$Now = (Get-Date)
    )
    if ($LastSentByLabel.ContainsKey($Label)) {
        $elapsed = ($Now - $LastSentByLabel[$Label]).TotalSeconds
        if ($elapsed -lt $WindowSeconds) {
            return $false
        }
    }
    $LastSentByLabel[$Label] = $Now
    return $true
}

if ($LibraryOnly) {
    return
}

# Wait for target Android device/AVD boot
& $AdbPath -s $Serial wait-for-device | Out-Null
for ($i = 0; $i -lt 90; $i++) {
    $boot = (& $AdbPath -s $Serial shell getprop sys.boot_completed 2>$null)
    if ($boot -and $boot.Trim() -eq "1") { break }
    Start-Sleep -Seconds 2
}

# Auto-configure adb reverse for callback port
if (-not [string]::IsNullOrWhiteSpace($CallbackUrl) -and $CallbackUrl -match ":(\d+)/") {
    $port = $Matches[1]
    & $AdbPath -s $Serial reverse "tcp:$port" "tcp:$port" | Out-Null
}

$model = ((& $AdbPath -s $Serial shell getprop ro.product.model 2>$null) | Out-String).Trim()
$sdk = ((& $AdbPath -s $Serial shell getprop ro.build.version.sdk 2>$null) | Out-String).Trim()
$abi = ((& $AdbPath -s $Serial shell getprop ro.product.cpu.abi 2>$null) | Out-String).Trim()
$memLine = ((& $AdbPath -s $Serial shell "grep -m1 MemTotal /proc/meminfo" 2>$null) | Out-String).Trim()

Send-HarnessCallback -Label "android:boot-ready" -Text "Device $Serial ($model, API $sdk, $abi, $memLine) ready for $Package" | Out-Null

# Clear stale logcat and stream live events
& $AdbPath -s $Serial logcat -c 2>$null
$lastSent = @{}

& $AdbPath -s $Serial logcat -v brief | ForEach-Object {
    $line = $_
    if ([string]::IsNullOrWhiteSpace($line)) { return }
    $evt = Classify-LogcatLine -Line $line -TargetPackage $Package
    if ($null -ne $evt) {
        if (Should-EmitDedup -LastSentByLabel $lastSent -Label $evt.Label -WindowSeconds $DedupSeconds) {
            Send-HarnessCallback -Label $evt.Label -Text $evt.Text | Out-Null
        }
    }
}
