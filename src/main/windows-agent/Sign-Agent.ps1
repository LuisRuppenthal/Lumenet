[CmdletBinding()]
param(
    [Parameter(Mandatory = $true)] [string] $Package,
    [Parameter(Mandatory = $true)] [string] $CertificateThumbprint
)

$ErrorActionPreference = 'Stop'
Add-Type -AssemblyName System.Security
if ($CertificateThumbprint -notmatch '^[a-fA-F0-9]{40}$') {
    throw 'A impressão digital do certificado é inválida.'
}
$packagePath = (Resolve-Path -LiteralPath $Package).Path
$signaturePath = $packagePath + '.p7s'
if (Test-Path -LiteralPath $signaturePath) { throw 'A assinatura já existe.' }
$certificate = Get-Item -LiteralPath ("Cert:\CurrentUser\My\" + $CertificateThumbprint)
if (-not $certificate.HasPrivateKey) { throw 'O certificado não possui chave privada acessível.' }
$bytes = [IO.File]::ReadAllBytes($packagePath)
$content = New-Object Security.Cryptography.Pkcs.ContentInfo -ArgumentList (, $bytes)
$cms = New-Object Security.Cryptography.Pkcs.SignedCms -ArgumentList $content, $true
$signer = New-Object Security.Cryptography.Pkcs.CmsSigner -ArgumentList $certificate
$signer.IncludeOption = [Security.Cryptography.X509Certificates.X509IncludeOption]::EndCertOnly
$signer.DigestAlgorithm = New-Object Security.Cryptography.Oid '2.16.840.1.101.3.4.2.1'
$cms.ComputeSignature($signer)
[IO.File]::WriteAllBytes($signaturePath, $cms.Encode())
Write-Output "Assinatura criada: $signaturePath"
