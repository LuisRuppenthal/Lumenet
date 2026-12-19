function Expand-VerifiedAgentArchive {
param(
    [Parameter(Mandatory = $true)] [byte[]] $Bytes,
    [Parameter(Mandatory = $true)] [string] $Destination
)

$ErrorActionPreference = 'Stop'
Add-Type -AssemblyName System.IO.Compression
Add-Type -AssemblyName System.IO.Compression.FileSystem
$directory = Get-Item -LiteralPath $Destination
if (-not $directory.PSIsContainer -or
    ($directory.Attributes -band [IO.FileAttributes]::ReparsePoint) -or
    @(Get-ChildItem -LiteralPath $directory.FullName -Force).Count -ne 0) {
    throw 'O destino deve ser uma pasta vazia, protegida e sem redirecionamento.'
}
$stream = New-Object IO.MemoryStream -ArgumentList (, $Bytes)
$archive = New-Object IO.Compression.ZipArchive -ArgumentList $stream, ([IO.Compression.ZipArchiveMode]::Read)
try {
    $names = New-Object 'System.Collections.Generic.HashSet[string]' ([StringComparer]::OrdinalIgnoreCase)
    $total = 0L
    $files = 0
    foreach ($entry in $archive.Entries) {
        $name = $entry.FullName.Replace('\', '/')
        $parts = $name.TrimEnd('/').Split('/')
        if ($name.StartsWith('/') -or $parts.Count -eq 0) { throw 'Caminho inválido no pacote.' }
        foreach ($part in $parts) {
            if ($part -notmatch '^[A-Za-z0-9._ -]+$' -or $part -match '[. ]$' -or
                $part -match '^(?i:CON|PRN|AUX|NUL|COM[1-9]|LPT[1-9])(\..*)?$') {
                throw "Caminho inválido no pacote: $name"
            }
        }
        if (-not $names.Add($name.TrimEnd('/'))) { throw "Caminho repetido no pacote: $name" }
        $total += $entry.Length
        $files++
        if ($total -gt 536870912 -or $files -gt 10000) { throw 'O pacote excede os limites de extração.' }
    }
    foreach ($required in @('AgentService.exe', 'AgentControl.exe', 'LumenetAgent/LumenetAgent.exe', 'LumenetAgent/app/agent.jar')) {
        if (-not $names.Contains($required)) { throw "Arquivo obrigatório ausente: $required" }
    }
    foreach ($entry in $archive.Entries) {
        $name = $entry.FullName.Replace('\', '/')
        $path = Join-Path $directory.FullName ($name.Replace('/', '\'))
        if ($name.EndsWith('/')) {
            [IO.Directory]::CreateDirectory($path) | Out-Null
        } else {
            [IO.Directory]::CreateDirectory([IO.Path]::GetDirectoryName($path)) | Out-Null
            [IO.Compression.ZipFileExtensions]::ExtractToFile($entry, $path, $false)
        }
    }
    Write-Output 'Pacote verificado e extraído.'
} finally {
    $archive.Dispose()
    $stream.Dispose()
}
}
