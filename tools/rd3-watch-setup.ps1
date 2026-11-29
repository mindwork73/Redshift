# One-time setup for rd3-watch (run once, as the normal Windows user):
#   powershell -ExecutionPolicy Bypass -File D:\rd3\tools\rd3-watch-setup.ps1
# Asks for the keystore password (hidden input), checks it against D:\rd3\my-upload-key.jks,
# stores it DPAPI-encrypted for this Windows user only, registers and starts the background task.

$ErrorActionPreference = "Stop"
$dir    = Join-Path $env:USERPROFILE ".redshift"
$secret = Join-Path $dir "keystore.dpapi"
$ks     = "D:\rd3\my-upload-key.jks"
$watch  = "D:\rd3\tools\rd3-watch.ps1"
$task   = "RedShift rd3-watch"

New-Item -ItemType Directory -Force $dir | Out-Null
$pw = Read-Host "RedShift keystore password" -AsSecureString

# Check the password before saving it: keytool must be able to open the keystore.
$keytool = $null
foreach ($c in @("$env:ProgramFiles\Android\Android Studio\jbr\bin\keytool.exe",
                 "$env:LOCALAPPDATA\Programs\Android Studio\jbr\bin\keytool.exe")) {
    if (Test-Path $c) { $keytool = $c; break }
}
if (-not $keytool) { $k = Get-Command keytool -ErrorAction SilentlyContinue; if ($k) { $keytool = $k.Source } }
if ($keytool) {
    $bstr = [Runtime.InteropServices.Marshal]::SecureStringToBSTR($pw)
    try { $env:RS_KS_PW = [Runtime.InteropServices.Marshal]::PtrToStringBSTR($bstr) }
    finally { [Runtime.InteropServices.Marshal]::ZeroFreeBSTR($bstr) }
    & $keytool -list -keystore $ks -storepass:env RS_KS_PW -alias upload *> $null
    $ok = ($LASTEXITCODE -eq 0)
    Remove-Item Env:RS_KS_PW -ErrorAction SilentlyContinue
    if (-not $ok) { throw "Wrong password: keytool could not open $ks. Nothing was saved." }
    Write-Host "Password checked against the keystore."
} else {
    Write-Warning "keytool not found - password not checked; a wrong password will show up as SIGN-FAILED in D:\rd3\releases\rd3-watch.log"
}

$pw | ConvertFrom-SecureString | Set-Content $secret
Write-Host "Saved (DPAPI, this Windows user only): $secret"

$a = New-ScheduledTaskAction -Execute "powershell.exe" -Argument "-NoProfile -WindowStyle Hidden -ExecutionPolicy Bypass -File `"$watch`""
$t = New-ScheduledTaskTrigger -AtLogOn -User $env:USERNAME
$s = New-ScheduledTaskSettingsSet -ExecutionTimeLimit 0 -AllowStartIfOnBatteries -DontStopIfGoingOnBatteries -MultipleInstances IgnoreNew
Register-ScheduledTask -TaskName $task -Action $a -Trigger $t -Settings $s -Force | Out-Null
Start-ScheduledTask -TaskName $task
Write-Host "Task '$task' registered and started. Log: D:\rd3\releases\rd3-watch.log"
