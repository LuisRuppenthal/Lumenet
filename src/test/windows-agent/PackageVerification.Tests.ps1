param([string] $Directory, [string] $CertificatePath)
$ErrorActionPreference = 'Stop'
Add-Type -AssemblyName System.Security
Add-Type -AssemblyName System.IO.Compression.FileSystem
. (Join-Path $PSScriptRoot '..\..\main\windows-agent\PackageVerification.ps1')
. (Join-Path $PSScriptRoot '..\..\main\windows-agent\Expand-AgentArchive.ps1')

function Assert-Fails([scriptblock] $Action) {
    $failed = $false
    try { & $Action | Out-Null } catch { $failed = $true }
    if (-not $failed) { throw 'Uma operação inválida foi aceita.' }
}

$cert = New-Object Security.Cryptography.X509Certificates.X509Certificate2 `
    -ArgumentList $CertificatePath, 'changeit', ([Security.Cryptography.X509Certificates.X509KeyStorageFlags]::Exportable)
$sha = [Security.Cryptography.SHA256]::Create()
try { $pin = [BitConverter]::ToString($sha.ComputeHash($cert.RawData)).Replace('-', '') }
finally { $sha.Dispose() }
try {
    Assert-AgentCertificateTrust $cert
    throw 'Certificado de teste não confiável foi aceito.'
} catch {
    if ($_.Exception.Message -notlike '*cadeia*') { throw }
}

$package = Join-Path $Directory 'package.zip'
$signature = Join-Path $Directory 'package.p7s'
$source = Join-Path $Directory 'source'
New-Item -ItemType Directory -Path $source | Out-Null
New-Item -ItemType Directory -Path (Join-Path $source 'LumenetAgent\app') -Force | Out-Null
[IO.File]::WriteAllText((Join-Path $source 'AgentService.exe'), 'service')
[IO.File]::WriteAllText((Join-Path $source 'AgentControl.exe'), 'control')
[IO.File]::WriteAllText((Join-Path $source 'LumenetAgent\LumenetAgent.exe'), 'launcher')
[IO.File]::WriteAllText((Join-Path $source 'LumenetAgent\app\agent.jar'), 'jar')
Compress-Archive -Path (Join-Path $source '*') -DestinationPath $package
$original = [IO.File]::ReadAllBytes($package)
$content = New-Object Security.Cryptography.Pkcs.ContentInfo -ArgumentList (, $original)
$cms = New-Object Security.Cryptography.Pkcs.SignedCms -ArgumentList $content, $true
$signer = New-Object Security.Cryptography.Pkcs.CmsSigner -ArgumentList $cert
$signer.IncludeOption = [Security.Cryptography.X509Certificates.X509IncludeOption]::EndCertOnly
$signer.DigestAlgorithm = New-Object Security.Cryptography.Oid '2.16.840.1.101.3.4.2.1'
$cms.ComputeSignature($signer)
[IO.File]::WriteAllBytes($signature, $cms.Encode())

function Assert-AgentCertificateTrust { param($Certificate) }
$verified = Read-VerifiedAgentPackage $package $signature $pin
if ($verified.Length -ne $original.Length) { throw 'Conteúdo verificado incorreto.' }
Assert-Fails { Read-VerifiedAgentPackage $package $signature ('0' * 64) }
$attached = New-Object Security.Cryptography.Pkcs.SignedCms -ArgumentList $content, $false
$attached.ComputeSignature($signer)
[IO.File]::WriteAllBytes($signature, $attached.Encode())
Assert-Fails { Read-VerifiedAgentPackage $package $signature $pin }
[IO.File]::WriteAllBytes($signature, $cms.Encode())
$altered = [byte[]]$original.Clone()
$altered[0] = $altered[0] -bxor 1
[IO.File]::WriteAllBytes($package, $altered)
Assert-Fails { Read-VerifiedAgentPackage $package $signature $pin }

$destination = Join-Path $Directory 'destination'
New-Item -ItemType Directory -Path $destination | Out-Null
Expand-VerifiedAgentArchive $verified $destination | Out-Null
if (-not (Test-Path -LiteralPath (Join-Path $destination 'AgentService.exe'))) {
    throw 'Pacote válido não foi extraído.'
}
Assert-Fails { Expand-VerifiedAgentArchive $verified $destination }

$missingStream = New-Object IO.MemoryStream
$missingZip = New-Object IO.Compression.ZipArchive -ArgumentList $missingStream, ([IO.Compression.ZipArchiveMode]::Create), $true
try {
    foreach ($name in @('AgentService.exe', 'LumenetAgent/LumenetAgent.exe', 'LumenetAgent/app/agent.jar')) {
        $missingZip.CreateEntry($name) | Out-Null
    }
} finally { $missingZip.Dispose() }
$missingDestination = Join-Path $Directory 'missing-control'
New-Item -ItemType Directory -Path $missingDestination | Out-Null
Assert-Fails { Expand-VerifiedAgentArchive $missingStream.ToArray() $missingDestination }
$missingStream.Dispose()

$badStream = New-Object IO.MemoryStream
$badZip = New-Object IO.Compression.ZipArchive -ArgumentList $badStream, ([IO.Compression.ZipArchiveMode]::Create), $true
try { $badZip.CreateEntry('../escape.txt') | Out-Null } finally { $badZip.Dispose() }
$badDestination = Join-Path $Directory 'bad'
New-Item -ItemType Directory -Path $badDestination | Out-Null
Assert-Fails { Expand-VerifiedAgentArchive $badStream.ToArray() $badDestination }
if (@(Get-ChildItem -LiteralPath $badDestination -Force).Count -ne 0) {
    throw 'Pacote inválido escreveu arquivos.'
}
$badStream.Dispose()
