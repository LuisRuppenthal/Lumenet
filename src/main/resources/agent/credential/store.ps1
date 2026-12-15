$ErrorActionPreference = 'Stop'
$ProgressPreference = 'SilentlyContinue'

# Emit P/Invoke declarations in memory; no compiler or script file is created.
$assembly = [AppDomain]::CurrentDomain.DefineDynamicAssembly(
    (New-Object Reflection.AssemblyName('CredentialNative')), [Reflection.Emit.AssemblyBuilderAccess]::Run)
$module = $assembly.DefineDynamicModule('CredentialNative')
$type = $module.DefineType('NativeMethods', 'Public, Abstract, Sealed')
$attributes = [Reflection.MethodAttributes]'Public, Static, PinvokeImpl'
$convention = [Runtime.InteropServices.CallingConvention]::Winapi
$charset = [Runtime.InteropServices.CharSet]::Unicode
function Add-NativeMethod($name, $returnType, $parameters) {
    $method = $type.DefinePInvokeMethod($name, 'kernel32.dll', $attributes,
        [Reflection.CallingConventions]::Standard, $returnType, $parameters, $convention, $charset)
    $method.SetImplementationFlags($method.GetMethodImplementationFlags() -bor
        [Reflection.MethodImplAttributes]::PreserveSig)
}
Add-NativeMethod 'CreateFileW' ([IntPtr]) @([string], [uint32], [uint32], [IntPtr], [uint32], [uint32], [IntPtr])
Add-NativeMethod 'GetFileInformationByHandle' ([bool]) @([IntPtr], [IntPtr])
Add-NativeMethod 'CloseHandle' ([bool]) @([IntPtr])
Add-NativeMethod 'MoveFileExW' ([bool]) @([string], [string], [uint32])
$native = $type.CreateType()

function Open-Checked($path, [uint32] $access, [uint32] $creation, [bool] $directory) {
    $flags = [uint32]0x00200000 # OPEN_REPARSE_POINT
    if ($directory) { $flags = $flags -bor [uint32]0x02000000 }
    $handle = $native::CreateFileW($path, $access, 3, [IntPtr]::Zero, $creation, $flags, [IntPtr]::Zero)
    if ($handle -eq [IntPtr](-1)) { throw 'open failed' }
    try {
        $info = [Runtime.InteropServices.Marshal]::AllocHGlobal(52)
        try {
            if (-not $native::GetFileInformationByHandle($handle, $info)) { throw 'information failed' }
            $fileAttributes = [Runtime.InteropServices.Marshal]::ReadInt32($info)
            if (($fileAttributes -band 0x400) -ne 0 -or
                (($fileAttributes -band 0x10) -ne 0) -ne $directory) { throw 'unsupported object' }
        } finally {
            [Runtime.InteropServices.Marshal]::FreeHGlobal($info)
        }
        return $handle
    } catch {
        [void]$native::CloseHandle($handle)
        throw
    }
}

function Assert-PrivateAcl($path, [bool] $directory, $sid) {
    $acl = Get-Acl -LiteralPath $path
    if ($acl.GetOwner([Security.Principal.SecurityIdentifier]) -ne $sid) { throw 'owner' }
    if ($directory -and -not $acl.AreAccessRulesProtected) { throw 'inherited directory ACL' }
    $descriptor = New-Object Security.AccessControl.RawSecurityDescriptor($acl.GetSecurityDescriptorBinaryForm(), 0)
    if ($null -eq $descriptor.DiscretionaryAcl -or $descriptor.DiscretionaryAcl.Count -ne 1 -or
        $descriptor.DiscretionaryAcl[0].AceType -ne [Security.AccessControl.AceType]::AccessAllowed) { throw 'raw ACL' }
    $rules = @($acl.GetAccessRules($true, $true, [Security.Principal.SecurityIdentifier]))
    if ($rules.Count -ne 1) { throw 'ACL count' }
    $rule = $rules[0]
    if ($rule.IdentityReference -ne $sid -or
        $rule.AccessControlType -ne [Security.AccessControl.AccessControlType]::Allow -or
        $rule.FileSystemRights -ne [Security.AccessControl.FileSystemRights]::FullControl) { throw 'ACL' }
    if ($directory -and ($rule.IsInherited -or
        $rule.InheritanceFlags -ne ([Security.AccessControl.InheritanceFlags]::ContainerInherit -bor
            [Security.AccessControl.InheritanceFlags]::ObjectInherit) -or
        $rule.PropagationFlags -ne [Security.AccessControl.PropagationFlags]::None)) { throw 'inheritance' }
}

$handles = New-Object 'System.Collections.Generic.List[System.IntPtr]'
$secret = $null
$cipher = $null
$temporary = $null
$temporaryCreated = $false
$failed = $false
$cleanupFailed = $false
try {
    Add-Type -AssemblyName System.Security
    $reader = New-Object IO.BinaryReader([Console]::OpenStandardInput())
    $operation = $reader.ReadByte()
    $pathLength = $reader.ReadInt32()
    if ($pathLength -le 3 -or $pathLength -gt 4096) { throw 'path length' }
    $pathBytes = $reader.ReadBytes($pathLength)
    if ($pathBytes.Length -ne $pathLength) { throw 'path input' }
    $path = (New-Object Text.UTF8Encoding($false, $true)).GetString($pathBytes)
    $length = $reader.ReadInt32()
    if ($length -lt 0 -or $length -gt 1024) { throw 'input length' }
    $secret = $reader.ReadBytes($length)
    if ($secret.Length -ne $length -or $reader.BaseStream.ReadByte() -ne -1) { throw 'input' }
    if (($operation -eq 1 -and $length -eq 0) -or
        ($operation -ne 1 -and $length -ne 0) -or $operation -notin 1,2,3) { throw 'operation' }

    if ($path -notmatch '^[A-Za-z]:\\' -or $path.Contains('/') -or $path.EndsWith('\')) { throw 'path' }
    $parts = $path.Substring(3).Split('\')
    foreach ($part in $parts) {
        if ($part.Length -eq 0 -or $part -eq '.' -or $part -eq '..' -or
            $part.EndsWith('.') -or $part.EndsWith(' ') -or $part.IndexOfAny([IO.Path]::GetInvalidFileNameChars()) -ge 0) {
            throw 'path component'
        }
    }
    $drive = New-Object IO.DriveInfo($path.Substring(0, 3))
    if ($drive.DriveType -ne [IO.DriveType]::Fixed -or $drive.DriveFormat -ne 'NTFS') { throw 'drive' }
    $current = $path.Substring(0, 3)
    $handles.Add((Open-Checked $current 0 3 $true))
    foreach ($part in $parts) {
        $current = [IO.Path]::Combine($current, $part)
        $handles.Add((Open-Checked $current 0 3 $true))
    }
    $sid = [Security.Principal.WindowsIdentity]::GetCurrent().User
    Assert-PrivateAcl $path $true $sid
    $target = [IO.Path]::Combine($path, 'credential.bin')

    if ($operation -eq 1) {
        $cipher = [Security.Cryptography.ProtectedData]::Protect($secret, $null,
            [Security.Cryptography.DataProtectionScope]::CurrentUser)
        $temporary = [IO.Path]::Combine($path, [Guid]::NewGuid().ToString('N') + '.new')
        $h = Open-Checked $temporary 1073741824 1 $false
        $temporaryCreated = $true
        try {
            Assert-PrivateAcl $temporary $false $sid
            $safe = New-Object Microsoft.Win32.SafeHandles.SafeFileHandle($h, $false)
            $stream = New-Object IO.FileStream($safe, [IO.FileAccess]::Write)
            try { $stream.Write($cipher, 0, $cipher.Length); $stream.Flush($true) }
            finally { $stream.Dispose(); $safe.Dispose() }
        } finally { [void]$native::CloseHandle($h) }
        if ([IO.File]::Exists($target)) {
            $h = Open-Checked $target 0 3 $false
            try { Assert-PrivateAcl $target $false $sid }
            finally { [void]$native::CloseHandle($h) }
        }
        if (-not $native::MoveFileExW($temporary, $target, 9)) { throw 'replace' }
        $temporaryCreated = $false
    } else {
        $h = Open-Checked $target 2147483648 3 $false
        try {
            Assert-PrivateAcl $target $false $sid
            if ($operation -eq 2) {
                $safe = New-Object Microsoft.Win32.SafeHandles.SafeFileHandle($h, $false)
                $stream = New-Object IO.FileStream($safe, [IO.FileAccess]::Read)
                try {
                    if ($stream.Length -le 0 -or $stream.Length -gt 8192) { throw 'cipher length' }
                    $cipher = New-Object byte[] ([int]$stream.Length)
                    $offset = 0
                    while ($offset -lt $cipher.Length) {
                        $read = $stream.Read($cipher, $offset, $cipher.Length - $offset)
                        if ($read -eq 0) { throw 'short read' }
                        $offset += $read
                    }
                } finally { $stream.Dispose(); $safe.Dispose() }
                $secret = [Security.Cryptography.ProtectedData]::Unprotect($cipher, $null,
                    [Security.Cryptography.DataProtectionScope]::CurrentUser)
                if ($secret.Length -eq 0 -or $secret.Length -gt 1024) { throw 'secret length' }
                [Console]::OpenStandardOutput().Write($secret, 0, $secret.Length)
            }
        } finally { [void]$native::CloseHandle($h) }
        if ($operation -eq 3) { [IO.File]::Delete($target) }
    }
} catch {
    $failed = $true
} finally {
    if ($null -ne $secret) { [Array]::Clear($secret, 0, $secret.Length) }
    if ($null -ne $cipher) { [Array]::Clear($cipher, 0, $cipher.Length) }
    if ($temporaryCreated) {
        try { [IO.File]::Delete($temporary) }
        catch { $cleanupFailed = $true }
    }
    for ($i = $handles.Count - 1; $i -ge 0; $i--) { [void]$native::CloseHandle($handles[$i]) }
}
if ($cleanupFailed) { exit 2 }
if ($failed) { exit 1 }
