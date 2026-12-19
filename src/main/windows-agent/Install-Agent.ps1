[CmdletBinding()]
param(
    [Parameter(Mandatory = $true)] [string] $Package,
    [Parameter(Mandatory = $true)] [string] $Signature,
    [Parameter(Mandatory = $true)] [string] $PublisherSha256,
    [switch] $Update
)

$ErrorActionPreference = 'Stop'
. (Join-Path $PSScriptRoot 'PackageVerification.ps1')
. (Join-Path $PSScriptRoot 'Expand-AgentArchive.ps1')
$identity = [Security.Principal.WindowsIdentity]::GetCurrent()
$principal = New-Object Security.Principal.WindowsPrincipal $identity
if (-not $principal.IsInRole([Security.Principal.WindowsBuiltInRole]::Administrator)) {
    throw 'A instalação exige uma sessão de administrador local.'
}
$bytes = Read-VerifiedAgentPackage $Package $Signature $PublisherSha256
$root = Join-Path $env:ProgramFiles 'LumenetAgent'
$current = Join-Path $root 'current'
$staging = Join-Path $root 'staging'
$backup = Join-Path $root 'backup'
$failed = Join-Path $root 'failed'
$data = Join-Path $root 'agent-data'
$image = Join-Path $current 'AgentService.exe'
$service = Get-CimInstance Win32_Service -Filter "Name='LumenetAgent'"

if ($Update) {
    if (-not $service -or -not (Test-Path -LiteralPath $current -PathType Container)) {
        throw 'A instalação anterior não foi encontrada.'
    }
    if ($service.StartName -ne 'NT SERVICE\LumenetAgent' -or
        $service.PathName -ne ('"' + $image + '"')) {
        throw 'O serviço existente não corresponde à instalação esperada.'
    }
} elseif ($service -or (Test-Path -LiteralPath $root)) {
    throw 'Já existe um serviço ou diretório LumenetAgent; instalação recusada.'
}
foreach ($path in @($root, $current, $staging, $backup, $failed, $data)) {
    if (Test-Path -LiteralPath $path) {
        $item = Get-Item -LiteralPath $path -Force
        if ($item.Attributes -band [IO.FileAttributes]::ReparsePoint) {
            throw "Redirecionamento não permitido: $path"
        }
    }
}
if ((Test-Path -LiteralPath $staging) -or (Test-Path -LiteralPath $backup) -or
    (Test-Path -LiteralPath $failed)) {
    throw 'Há arquivos de atualização ou recuperação pendentes; consulte a documentação.'
}
if ([Diagnostics.EventLog]::SourceExists('LumenetAgent') -and
    [Diagnostics.EventLog]::LogNameFromSourceName('LumenetAgent', '.') -ne 'Application') {
    throw 'A origem de eventos LumenetAgent pertence a outro log.'
}

if (-not $Update) {
    [IO.Directory]::CreateDirectory($root) | Out-Null
}

function Set-AgentPermissions([string] $Directory, [Security.Principal.SecurityIdentifier] $ServiceSid) {
    $acl = New-Object Security.AccessControl.DirectorySecurity
    $acl.SetAccessRuleProtection($true, $false)
    $inherit = [Security.AccessControl.InheritanceFlags]'ContainerInherit, ObjectInherit'
    $propagation = [Security.AccessControl.PropagationFlags]::None
    foreach ($sid in @('S-1-5-18', 'S-1-5-32-544')) {
        $rule = New-Object Security.AccessControl.FileSystemAccessRule(
            (New-Object Security.Principal.SecurityIdentifier $sid),
            [Security.AccessControl.FileSystemRights]::FullControl, $inherit, $propagation,
            [Security.AccessControl.AccessControlType]::Allow)
        $acl.AddAccessRule($rule)
    }
    if ($ServiceSid) {
        $rule = New-Object Security.AccessControl.FileSystemAccessRule(
            $ServiceSid, [Security.AccessControl.FileSystemRights]::ReadAndExecute,
            $inherit, $propagation, [Security.AccessControl.AccessControlType]::Allow)
        $acl.AddAccessRule($rule)
    }
    Set-Acl -LiteralPath $Directory -AclObject $acl
}

function Get-AgentServiceSid {
    $account = New-Object Security.Principal.NTAccount('NT SERVICE', 'LumenetAgent')
    return $account.Translate([Security.Principal.SecurityIdentifier])
}

function Set-AgentDataPermissions([string] $Directory, [Security.Principal.SecurityIdentifier] $ServiceSid) {
    $adminSid = New-Object Security.Principal.SecurityIdentifier 'S-1-5-32-544'
    $systemSid = New-Object Security.Principal.SecurityIdentifier 'S-1-5-18'
    $acl = New-Object Security.AccessControl.DirectorySecurity
    $acl.SetOwner($adminSid)
    $acl.SetAccessRuleProtection($true, $false)
    $inherit = [Security.AccessControl.InheritanceFlags]'ContainerInherit, ObjectInherit'
    foreach ($sid in @($adminSid, $systemSid, $ServiceSid)) {
        $acl.AddAccessRule((New-Object Security.AccessControl.FileSystemAccessRule(
            $sid, [Security.AccessControl.FileSystemRights]::FullControl, $inherit,
            [Security.AccessControl.PropagationFlags]::None, [Security.AccessControl.AccessControlType]::Allow)))
    }
    Set-Acl -LiteralPath $Directory -AclObject $acl
}

if ($Update) {
    Set-AgentPermissions $root (Get-AgentServiceSid)
    [IO.Directory]::CreateDirectory($data) | Out-Null
    Set-AgentDataPermissions $data (Get-AgentServiceSid)
} else {
    Set-AgentPermissions $root $null
}
[IO.Directory]::CreateDirectory($staging) | Out-Null
Expand-VerifiedAgentArchive $bytes $staging

if (-not $Update) {
    [IO.Directory]::Move($staging, $current)
    if (-not [Diagnostics.EventLog]::SourceExists('LumenetAgent')) {
        New-EventLog -LogName Application -Source LumenetAgent
    }
    $result = Invoke-CimMethod -ClassName Win32_Service -MethodName Create -Arguments @{
        Name = 'LumenetAgent'
        DisplayName = 'Lumenet Agent'
        PathName = '"' + $image + '"'
        ServiceType = [byte]16
        ErrorControl = [byte]1
        StartMode = 'Automatic'
        DesktopInteract = $false
        StartName = 'NT SERVICE\LumenetAgent'
    }
    if ($result.ReturnValue -ne 0) { throw "Falha ao criar o serviço: código $($result.ReturnValue)." }
    Set-AgentPermissions $root (Get-AgentServiceSid)
    [IO.Directory]::CreateDirectory($data) | Out-Null
    Set-AgentDataPermissions $data (Get-AgentServiceSid)
    Start-Service -Name LumenetAgent
    (Get-Service -Name LumenetAgent).WaitForStatus('Running', [TimeSpan]::FromSeconds(30))
    Write-Output 'Serviço instalado e iniciado.'
    return
}

$wasRunning = $service.State -eq 'Running'
if ($service.State -notin @('Running', 'Stopped')) {
    throw "O serviço está em estado transitório: $($service.State)."
}
if ($wasRunning) {
    Stop-Service -Name LumenetAgent
    (Get-Service -Name LumenetAgent).WaitForStatus('Stopped', [TimeSpan]::FromSeconds(30))
}
$oldMoved = $false
$newMoved = $false
try {
    [IO.Directory]::Move($current, $backup)
    $oldMoved = $true
    [IO.Directory]::Move($staging, $current)
    $newMoved = $true
    if ($wasRunning) {
        Start-Service -Name LumenetAgent
        (Get-Service -Name LumenetAgent).WaitForStatus('Running', [TimeSpan]::FromSeconds(30))
    }
} catch {
    $failure = $_
    try {
        if ($newMoved) {
            $status = Get-Service -Name LumenetAgent
            if ($status.Status -ne 'Stopped') {
                Stop-Service -Name LumenetAgent
                $status.WaitForStatus('Stopped', [TimeSpan]::FromSeconds(30))
            }
            [IO.Directory]::Move($current, $failed)
        }
        if ($oldMoved) { [IO.Directory]::Move($backup, $current) }
        if ($wasRunning) {
            Start-Service -Name LumenetAgent
            (Get-Service -Name LumenetAgent).WaitForStatus('Running', [TimeSpan]::FromSeconds(30))
        }
    } catch {
        throw "Falha na atualização: $failure. Falha também na recuperação: $_"
    }
    throw "Falha na atualização; versão anterior restaurada: $failure"
}
Write-Output 'Atualização concluída; a versão anterior está em backup para recuperação.'
