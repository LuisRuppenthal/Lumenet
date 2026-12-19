function Assert-AgentCertificateTrust {
    param([Security.Cryptography.X509Certificates.X509Certificate2] $Certificate)
    $extensions = @($Certificate.Extensions | Where-Object { $_.Oid.Value -eq '2.5.29.37' })
    if ($extensions.Count -ne 1 -or
        -not ($extensions[0].EnhancedKeyUsages | Where-Object { $_.Value -eq '1.3.6.1.5.5.7.3.3' })) {
        throw 'O certificado não autoriza assinatura de código.'
    }
    $chain = New-Object Security.Cryptography.X509Certificates.X509Chain
    try {
        $chain.ChainPolicy.RevocationMode = [Security.Cryptography.X509Certificates.X509RevocationMode]::Online
        $chain.ChainPolicy.ApplicationPolicy.Add(
            (New-Object Security.Cryptography.Oid '1.3.6.1.5.5.7.3.3')) | Out-Null
        if (-not $chain.Build($Certificate)) {
            $details = ($chain.ChainStatus | ForEach-Object { $_.Status.ToString() }) -join ', '
            throw "A cadeia do certificado de publicação não é confiável: $details"
        }
    } finally { $chain.Dispose() }
}

function Read-BoundedAgentFile {
    param([string] $Path, [int] $MaximumLength)
    $stream = [IO.File]::Open((Resolve-Path -LiteralPath $Path).Path,
        [IO.FileMode]::Open, [IO.FileAccess]::Read, [IO.FileShare]::Read)
    try {
        if ($stream.Length -le 0 -or $stream.Length -gt $MaximumLength) {
            throw 'O tamanho do arquivo é inválido.'
        }
        $reader = New-Object IO.BinaryReader $stream
        $bytes = $reader.ReadBytes([int]$stream.Length)
        if ($bytes.Length -ne $stream.Length) { throw 'A leitura do arquivo ficou incompleta.' }
        return ,$bytes
    } finally { $stream.Dispose() }
}

function Read-VerifiedAgentPackage {
    param(
        [Parameter(Mandatory = $true)] [string] $Package,
        [Parameter(Mandatory = $true)] [string] $Signature,
        [Parameter(Mandatory = $true)] [string] $PublisherSha256
    )

    if ($PublisherSha256 -notmatch '^[a-fA-F0-9]{64}$') {
        throw 'A impressão digital SHA-256 do certificado é inválida.'
    }
    Add-Type -AssemblyName System.Security
    $bytes = Read-BoundedAgentFile $Package 536870912
    $signatureBytes = Read-BoundedAgentFile $Signature 1048576
    $content = New-Object Security.Cryptography.Pkcs.ContentInfo -ArgumentList (, $bytes)
    $cms = New-Object Security.Cryptography.Pkcs.SignedCms -ArgumentList $content, $true
    $cms.Decode($signatureBytes)
    if (-not $cms.Detached) { throw 'A assinatura deve ser separada do pacote.' }
    if ($cms.SignerInfos.Count -ne 1 -or $null -eq $cms.SignerInfos[0].Certificate) {
        throw 'A assinatura deve identificar um único certificado de publicação.'
    }
    if ($cms.SignerInfos[0].DigestAlgorithm.Value -notin @(
        '2.16.840.1.101.3.4.2.1', '2.16.840.1.101.3.4.2.2', '2.16.840.1.101.3.4.2.3')) {
        throw 'O algoritmo de resumo da assinatura não é permitido.'
    }
    $cms.CheckSignature($true)
    $certificate = $cms.SignerInfos[0].Certificate
    $sha = [Security.Cryptography.SHA256]::Create()
    try {
        $actual = ([BitConverter]::ToString($sha.ComputeHash($certificate.RawData))).Replace('-', '')
    } finally { $sha.Dispose() }
    if (-not [string]::Equals($actual, $PublisherSha256, [StringComparison]::OrdinalIgnoreCase)) {
        throw 'O certificado de publicação não corresponde à impressão digital confirmada.'
    }
    Assert-AgentCertificateTrust $certificate
    return ,$bytes
}
