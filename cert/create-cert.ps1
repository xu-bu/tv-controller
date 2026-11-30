$ErrorActionPreference = 'Stop'

$passwordText = $env:TV_MSIX_CERT_PASSWORD
if (-not $passwordText) {
    $passwordText = 'tvcontroller-msix'
}
$password = ConvertTo-SecureString -String $passwordText -Force -AsPlainText

$subject = 'CN=TvController Publisher'
$store = 'Cert:\CurrentUser\My'

$existing = Get-ChildItem $store | Where-Object { $_.Subject -eq $subject -and $_.FriendlyName -eq 'TvController MSIX Signing' } | Select-Object -First 1
if ($existing) {
    $cert = $existing
} else {
    $cert = New-SelfSignedCertificate -Type Custom -KeyUsage DigitalSignature `
        -Subject $subject `
        -CertStoreLocation $store `
        -TextExtension @('2.5.29.37={text}1.3.6.1.5.5.7.3.3', '2.5.29.19={text}') `
        -FriendlyName 'TvController MSIX Signing' `
        -NotAfter (Get-Date).AddYears(10)
}

$dir = Split-Path -Parent $MyInvocation.MyCommand.Path
Export-PfxCertificate -Cert "$store\$($cert.Thumbprint)" -FilePath (Join-Path $dir 'TvController.pfx') -Password $password -Force | Out-Null
Export-Certificate -Cert "$store\$($cert.Thumbprint)" -FilePath (Join-Path $dir 'TvController.cer') -Force | Out-Null

"Thumbprint: $($cert.Thumbprint)"
"Subject: $($cert.Subject)"
"Expires: $($cert.NotAfter)"
