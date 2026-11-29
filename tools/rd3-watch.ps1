# RedShift release helper - runs on the owner's Windows account (scheduled task at logon).
#
# 1) Signing: any  D:\rd3\releases\<ver>\*-unsigned.apk  is signed with D:\rd3\my-upload-key.jks.
#    The keystore password is stored DPAPI-encrypted in %USERPROFILE%\.redshift\keystore.dpapi:
#    only this Windows user can decrypt it; it is never written in plain text or logged.
#    The result is checked against the upload certificate fingerprint before it is kept.
# 2) Git: if  D:\rd3\releases\push-request.txt  exists, all changes in D:\rd3 are committed with
#    that file's text as the message and pushed with this user's git credentials.
# Log: D:\rd3\releases\rd3-watch.log

$ErrorActionPreference = "Stop"
$repo         = "D:\rd3"
$releases     = Join-Path $repo "releases"
$keystore     = Join-Path $repo "my-upload-key.jks"
$secretFile   = Join-Path $env:USERPROFILE ".redshift\keystore.dpapi"
$expectedCert = "16418ea20444d831d20570c4da5965cb4ce4004292510d324380e5be0cd2e552"
$log          = Join-Path $releases "rd3-watch.log"

function Log($text) { Add-Content -Path $log -Value ("{0} {1}" -f (Get-Date -Format s), $text) }

function Get-KeystorePassword {
    $secure = Get-Content $secretFile | ConvertTo-SecureString
    $bstr = [Runtime.InteropServices.Marshal]::SecureStringToBSTR($secure)
    try { [Runtime.InteropServices.Marshal]::PtrToStringBSTR($bstr) }
    finally { [Runtime.InteropServices.Marshal]::ZeroFreeBSTR($bstr) }
}

function Sign-Pending {
    $pending = Get-ChildItem (Join-Path $releases "*\*-unsigned.apk") -ErrorAction SilentlyContinue
    if (-not $pending) { return }
    $bt = Get-ChildItem (Join-Path $env:LOCALAPPDATA "Android\Sdk\build-tools") | Sort-Object Name -Descending | Select-Object -First 1
    $apksigner = Join-Path $bt.FullName "apksigner.bat"
    foreach ($file in $pending) {
        $out = $file.FullName -replace '-unsigned\.apk$', '.apk'
        try {
            $env:RS_KS_PW = Get-KeystorePassword
            & $apksigner sign --ks $keystore --ks-key-alias upload --ks-pass env:RS_KS_PW --key-pass env:RS_KS_PW --out $out $file.FullName 2>&1 | Out-Null
            Remove-Item Env:RS_KS_PW -ErrorAction SilentlyContinue
            if ($LASTEXITCODE -ne 0) { throw "apksigner sign exit $LASTEXITCODE" }
            $certs = & $apksigner verify --print-certs $out 2>&1 | Out-String
            $sha = if ($certs -match "SHA-256 digest:\s*([0-9a-f]+)") { $matches[1] } else { "?" }
            if ($sha -ne $expectedCert) { throw "wrong signing certificate: $sha" }
            $hash = (Get-FileHash $out -Algorithm SHA256).Hash.ToLower()
            "$hash  $(Split-Path $out -Leaf)" | Out-File -Encoding ascii "$out.sha256"
            Rename-Item $file.FullName ($file.Name + ".signed-done")
            Log "SIGNED $out sha256=$hash size=$((Get-Item $out).Length)"
        } catch {
            Remove-Item Env:RS_KS_PW -ErrorAction SilentlyContinue
            if (Test-Path $out) { Remove-Item $out -ErrorAction SilentlyContinue }
            Rename-Item $file.FullName ($file.Name + ".failed") -ErrorAction SilentlyContinue
            Log "SIGN-FAILED $($file.FullName): $($_.Exception.Message)"
        }
    }
}

function Push-Requested {
    $request = Join-Path $releases "push-request.txt"
    if (-not (Test-Path $request)) { return }
    $msgFile = Join-Path $releases "push-request.processing.txt"
    Move-Item $request $msgFile -Force
    try {
        Push-Location $repo
        $env:GIT_TERMINAL_PROMPT = "0"
        $o1 = git add -A 2>&1 | Out-String
        $o2 = git commit -F $msgFile 2>&1 | Out-String
        $o3 = git push 2>&1 | Out-String
        $code = $LASTEXITCODE
        $head = git log -1 --oneline 2>&1 | Out-String
        Log ("GIT commit/push exit={0} head={1}`n{2}{3}" -f $code, $head.Trim(), $o2, $o3)
    } catch {
        Log "GIT-FAILED $($_.Exception.Message)"
    } finally {
        Pop-Location
        Move-Item $msgFile (Join-Path $releases ("push-done-{0}.txt" -f (Get-Date -Format yyyyMMdd_HHmmss))) -Force
    }
}

Log "rd3-watch started"
while ($true) {
    try { Sign-Pending; Push-Requested } catch { Log "LOOP-ERROR $($_.Exception.Message)" }
    Start-Sleep -Seconds 20
}
