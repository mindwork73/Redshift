# Sign a RedShift release APK with D:\rd3\my-upload-key.jks - no password typing.
#   powershell -ExecutionPolicy Bypass -File D:\rd3\tools\sign-apk.ps1 D:\rd3\releases\0.3.26\RedShift-0.3.26-unsigned.apk
# The keystore password is read from %USERPROFILE%\.redshift\keystore.dpapi (saved earlier by
# rd3-watch-setup.ps1, encrypted for this Windows user only). It is never printed.
param([Parameter(Mandatory = $true)][string]$Unsigned)
$ErrorActionPreference = "Stop"

$keystore     = "D:\rd3\my-upload-key.jks"
$secretFile   = Join-Path $env:USERPROFILE ".redshift\keystore.dpapi"
$expectedCert = "16418ea20444d831d20570c4da5965cb4ce4004292510d324380e5be0cd2e552"

if (-not (Test-Path $Unsigned)) { throw "not found: $Unsigned" }
if (-not (Test-Path $secretFile)) { throw "no saved password: run D:\rd3\tools\rd3-watch-setup.ps1 -ResetPassword once" }
$signed = $Unsigned -replace '-unsigned\.apk$', '.apk'
if ($signed -eq $Unsigned) { throw "file name must end with -unsigned.apk" }

$bt = (Get-ChildItem (Join-Path $env:LOCALAPPDATA "Android\Sdk\build-tools") | Sort-Object Name -Descending | Select-Object -First 1).FullName
$apksigner = Join-Path $bt "apksigner.bat"

$secure = Get-Content $secretFile | ConvertTo-SecureString
$bstr = [Runtime.InteropServices.Marshal]::SecureStringToBSTR($secure)
try {
    $env:RS_KS_PW = [Runtime.InteropServices.Marshal]::PtrToStringBSTR($bstr)
    & $apksigner sign --ks $keystore --ks-key-alias upload --ks-pass env:RS_KS_PW --key-pass env:RS_KS_PW --out $signed $Unsigned
    if ($LASTEXITCODE -ne 0) { throw "apksigner sign failed ($LASTEXITCODE)" }
} finally {
    [Runtime.InteropServices.Marshal]::ZeroFreeBSTR($bstr)
    Remove-Item Env:RS_KS_PW -ErrorAction SilentlyContinue
}

$certs = & $apksigner verify --print-certs $signed 2>&1 | Out-String
$sha = if ($certs -match "SHA-256 digest:\s*([0-9a-f]+)") { $matches[1] } else { "?" }
if ($sha -ne $expectedCert) { Remove-Item $signed; throw "WRONG SIGNING CERTIFICATE: $sha" }
$hash = (Get-FileHash $signed -Algorithm SHA256).Hash.ToLower()
"$hash  $(Split-Path $signed -Leaf)" | Out-File -Encoding ascii "$signed.sha256"
Write-Host "OK signed: $signed"
Write-Host "sha256: $hash"
