$ErrorActionPreference = "Stop"

. "$PSScriptRoot\avd-harness-monitor.ps1" -LibraryOnly

function Assert-True {
    param([bool]$Cond, [string]$Msg)
    if (-not $Cond) { throw "ASSERTION FAILED: $Msg" }
}

$e1 = Classify-LogcatLine -Line "I/ActivityTaskManager( 1234): Displayed dev.linuxbox.android/.MainActivity for user 0: +412ms"
Assert-True ($null -ne $e1 -and $e1.Label -eq "android:app-started") "Should classify Displayed as android:app-started"

$e2 = Classify-LogcatLine -Line "E/AndroidRuntime( 5678): FATAL EXCEPTION: debug-controlled-crash"
Assert-True ($null -ne $e2 -and $e2.Label -eq "android:crash-fatal") "Should classify FATAL EXCEPTION as android:crash-fatal"

$e3 = Classify-LogcatLine -Line "F/libc    ( 5678): Fatal signal 11 (SIGSEGV), code 1 in dev.linuxbox.android"
Assert-True ($null -ne $e3 -and $e3.Label -eq "android:crash-fatal") "Should classify native SIGSEGV as android:crash-fatal"

$e4 = Classify-LogcatLine -Line "E/ActivityManager( 1234): ANR in dev.linuxbox.android"
Assert-True ($null -ne $e4 -and $e4.Label -eq "android:crash-fatal") "Should classify ANR as android:crash-fatal"

$e5 = Classify-LogcatLine -Line "W/cr_AwContents( 5678): RenderProcessGone: didCrash=true"
Assert-True ($null -ne $e5 -and $e5.Label -eq "android:crash-fatal") "Should classify RenderProcessGone as android:crash-fatal"

$noise = Classify-LogcatLine -Line "D/OpenGLRenderer( 1234): Frame rendered normally"
Assert-True ($null -eq $noise) "Should ignore normal noise lines"

$dedup = @{}
$t0 = Get-Date "2026-12-26T16:00:00Z"
Assert-True (Should-EmitDedup -LastSentByLabel $dedup -Label "android:crash-fatal" -WindowSeconds 5 -Now $t0) "First emit allowed"
Assert-True (-not (Should-EmitDedup -LastSentByLabel $dedup -Label "android:crash-fatal" -WindowSeconds 5 -Now $t0.AddSeconds(2))) "Duplicate within 5s suppressed"
Assert-True (Should-EmitDedup -LastSentByLabel $dedup -Label "android:crash-fatal" -WindowSeconds 5 -Now $t0.AddSeconds(6)) "Emit after 5s allowed"

if (-not [string]::IsNullOrWhiteSpace($env:MULTITOOL_CALLBACK_URL)) {
    Assert-True (Send-HarnessCallback -Label "android:boot-ready" -Text "Self-test: AVD boot-ready parser ok" -Url $env:MULTITOOL_CALLBACK_URL) "boot-ready callback"
    Assert-True (Send-HarnessCallback -Label "android:app-started" -Text "Self-test: $($e1.Text)" -Url $env:MULTITOOL_CALLBACK_URL) "app-started callback"
    Assert-True (Send-HarnessCallback -Label "android:crash-fatal" -Text "Self-test: $($e2.Text)" -Url $env:MULTITOOL_CALLBACK_URL) "crash-fatal callback"
}

Write-Output "ALL AVD MONITOR SELF-TESTS PASSED"
