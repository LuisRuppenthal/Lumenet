using System;
using System.Collections.Generic;
using System.IO;
using System.Security.AccessControl;
using System.Security.Principal;

internal static class AgentPrivateDirectory
{
    internal static void Prepare(string dataRoot)
    {
        SecurityIdentifier service = WindowsIdentity.GetCurrent().User;
        SecurityIdentifier administrators = new SecurityIdentifier(WellKnownSidType.BuiltinAdministratorsSid, null);
        SecurityIdentifier system = new SecurityIdentifier(WellKnownSidType.LocalSystemSid, null);
        var parent = new DirectoryInfo(dataRoot);
        RequireDirectory(parent);
        Verify(parent, new[] { service, administrators, system }, null);

        string path = Path.Combine(dataRoot, "credential");
        if (!Directory.Exists(path)) {
            DirectorySecurity security = new DirectorySecurity();
            security.SetOwner(service);
            security.SetAccessRuleProtection(true, false);
            security.AddAccessRule(new FileSystemAccessRule(service, FileSystemRights.FullControl,
                InheritanceFlags.ContainerInherit | InheritanceFlags.ObjectInherit,
                PropagationFlags.None, AccessControlType.Allow));
            Directory.CreateDirectory(path, security);
        }
        var credential = new DirectoryInfo(path);
        RequireDirectory(credential);
        Verify(credential, new[] { service }, service);
    }

    private static void RequireDirectory(DirectoryInfo directory)
    {
        directory.Refresh();
        if (!directory.Exists || (directory.Attributes & FileAttributes.ReparsePoint) != 0)
            throw new IOException("Diretório protegido indisponível ou redirecionado.");
    }

    private static void Verify(DirectoryInfo directory, SecurityIdentifier[] allowed, SecurityIdentifier exactOwner)
    {
        DirectorySecurity acl = directory.GetAccessControl();
        SecurityIdentifier owner = (SecurityIdentifier)acl.GetOwner(typeof(SecurityIdentifier));
        if (!acl.AreAccessRulesProtected || (exactOwner != null && !owner.Equals(exactOwner)) ||
            (exactOwner == null && !Contains(allowed, owner)))
            throw new UnauthorizedAccessException("Proprietário ou herança do diretório protegido inválido.");
        var rules = acl.GetAccessRules(true, true, typeof(SecurityIdentifier));
        var descriptor = new RawSecurityDescriptor(acl.GetSecurityDescriptorBinaryForm(), 0);
        var remaining = new HashSet<SecurityIdentifier>(allowed);
        if (rules.Count != allowed.Length || descriptor.DiscretionaryAcl == null ||
            descriptor.DiscretionaryAcl.Count != allowed.Length)
            throw new UnauthorizedAccessException("ACL do diretório protegido inválida.");
        foreach (GenericAce ace in descriptor.DiscretionaryAcl)
            if (ace.AceType != AceType.AccessAllowed)
                throw new UnauthorizedAccessException("ACL do diretório protegido inválida.");
        foreach (FileSystemAccessRule rule in rules) {
            if (!remaining.Remove((SecurityIdentifier)rule.IdentityReference) ||
                rule.AccessControlType != AccessControlType.Allow || rule.IsInherited ||
                rule.FileSystemRights != FileSystemRights.FullControl ||
                rule.InheritanceFlags != (InheritanceFlags.ContainerInherit | InheritanceFlags.ObjectInherit) ||
                rule.PropagationFlags != PropagationFlags.None)
                throw new UnauthorizedAccessException("ACL do diretório protegido inválida.");
        }
        if (remaining.Count != 0)
            throw new UnauthorizedAccessException("ACL do diretório protegido inválida.");
    }

    private static bool Contains(SecurityIdentifier[] allowed, SecurityIdentifier value)
    {
        foreach (SecurityIdentifier item in allowed)
            if (item.Equals(value)) return true;
        return false;
    }
}
