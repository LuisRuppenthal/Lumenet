[CmdletBinding()]
param(
    [Parameter(Mandatory = $true)] [string] $Package,
    [Parameter(Mandatory = $true)] [string] $Signature,
    [Parameter(Mandatory = $true)] [string] $PublisherSha256,
    [Parameter(Mandatory = $true)] [string] $Destination
)

$ErrorActionPreference = 'Stop'
. (Join-Path $PSScriptRoot 'PackageVerification.ps1')
. (Join-Path $PSScriptRoot 'Expand-AgentArchive.ps1')
$bytes = Read-VerifiedAgentPackage $Package $Signature $PublisherSha256
Expand-VerifiedAgentArchive $bytes $Destination
