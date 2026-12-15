using System;
using System.ComponentModel;
using System.IO.Pipes;
using System.IO;
using System.Security.AccessControl;
using System.Security.Principal;
using System.Text;
using System.Threading;
using System.Diagnostics;

internal static class AgentControlPipeTests
{
    private static int Main(string[] args)
    {
        try {
            VerifyAuthorizedRequestsAndValidation();
            VerifyUnauthorizedIdentity();
            VerifyPipeSquattingIsRejected();
            VerifyServerIdentity();
            VerifyProtectedCredentialDirectory(args[0]);
            VerifyPipeToJavaBridge(args[0], args[1], args[2]);
            Console.WriteLine("Testes sintéticos do pipe passaram.");
            return 0;
        } catch (Exception exception) {
            Console.Error.WriteLine(exception);
            return 1;
        }
    }

    private static void VerifyServerIdentity()
    {
        string name = "LumenetTest." + Guid.NewGuid().ToString("N");
        using (var server = new AgentControlPipe(name, identity => true, (operation, code) => 1,
                delegate {}, delegate { throw new Exception("Falha inesperada do pipe"); })) {
            server.Start();
            using (var client = Client(name)) {
                client.Connect(5000);
                uint pid = (uint)Process.GetCurrentProcess().Id;
                Assert(AgentControlClient.IsExpectedServer(client.SafePipeHandle, pid), "PID correto recusado");
                Assert(!AgentControlClient.IsExpectedServer(client.SafePipeHandle, 0), "PID vazio aceito");
                Assert(!AgentControlClient.IsExpectedServer(client.SafePipeHandle, pid + 1), "PID incorreto aceito");
            }
        }
    }

    private static void VerifyPipeToJavaBridge(string root, string java, string classpath)
    {
        string credential = Path.Combine(root, "agent-data", "credential");
        string name = "LumenetTest." + Guid.NewGuid().ToString("N");
        SecurityIdentifier user = WindowsIdentity.GetCurrent().User;
        using (var child = new Process()) {
            child.StartInfo = new ProcessStartInfo(java) {
                UseShellExecute = false,
                CreateNoWindow = true,
                RedirectStandardInput = true,
                RedirectStandardOutput = true,
                RedirectStandardError = true,
                Arguments = "-cp \"" + classpath + "\" br.com.lumenet.agent.windows.AgentLocalControlHarness \"" +
                    credential + "\""
            };
            var bridge = new AgentControlBridge(child);
            child.OutputDataReceived += delegate(object sender, DataReceivedEventArgs e) {
                if (e.Data != null && !bridge.HandleOutput(e.Data))
                    throw new Exception("Saída inesperada do processo de teste");
            };
            child.ErrorDataReceived += delegate(object sender, DataReceivedEventArgs e) {
                if (e.Data != null && e.Data.Contains(new String('A', 43)))
                    throw new Exception("Código exposto no log");
            };
            child.Start();
            child.BeginOutputReadLine();
            child.BeginErrorReadLine();
            try {
                using (var server = new AgentControlPipe(name, identity => identity.User.Equals(user),
                        bridge.Forward, delegate {}, delegate { bridge.Cancel(); })) {
                    server.Start();
                    Assert(Call(name, 1, new String('A', 43)) == 1, "Pareamento não chegou ao processo Java");
                    Assert(File.Exists(Path.Combine(credential, "credential.bin")), "DPAPI não persistiu o vínculo");
                    byte[] encrypted = File.ReadAllBytes(Path.Combine(credential, "credential.bin"));
                    Assert(!Encoding.ASCII.GetString(encrypted).Contains(new String('B', 43)), "Segredo sem DPAPI");
                    Assert(Call(name, 1, new String('A', 43)) == 0, "Pareamento duplicado aceito");
                    Assert(Call(name, 2, new String('A', 43)) == 1, "Renovação não chegou ao processo Java");
                }
            } finally {
                bridge.Cancel();
                child.StandardInput.Close();
                if (!child.WaitForExit(30000)) {
                    child.Kill();
                    throw new Exception("Processo de teste não terminou");
                }
            }
            Assert(child.ExitCode == 0, "Processo de teste falhou");
        }
    }

    private static void VerifyProtectedCredentialDirectory(string root)
    {
        string parent = Path.Combine(root, "agent-data");
        Directory.CreateDirectory(parent);
        SecurityIdentifier user = WindowsIdentity.GetCurrent().User;
        var admins = new SecurityIdentifier(WellKnownSidType.BuiltinAdministratorsSid, null);
        var system = new SecurityIdentifier(WellKnownSidType.LocalSystemSid, null);
        var acl = new DirectorySecurity();
        acl.SetOwner(user);
        acl.SetAccessRuleProtection(true, false);
        foreach (SecurityIdentifier sid in new[] { user, admins, system })
            acl.AddAccessRule(new FileSystemAccessRule(sid, FileSystemRights.FullControl,
                InheritanceFlags.ContainerInherit | InheritanceFlags.ObjectInherit,
                PropagationFlags.None, AccessControlType.Allow));
        Directory.SetAccessControl(parent, acl);
        AgentPrivateDirectory.Prepare(parent);
        AgentPrivateDirectory.Prepare(parent);
        string credential = Path.Combine(parent, "credential");
        Assert(Directory.Exists(credential), "Diretório privado não criado");
        var privateAcl = Directory.GetAccessControl(credential);
        Assert(privateAcl.AreAccessRulesProtected &&
            privateAcl.GetOwner(typeof(SecurityIdentifier)).Equals(user), "Proprietário privado inválido");
        acl.SetAccessRuleProtection(false, true);
        Directory.SetAccessControl(parent, acl);
        bool rejected = false;
        try { AgentPrivateDirectory.Prepare(parent); }
        catch (UnauthorizedAccessException) { rejected = true; }
        Assert(rejected, "Diretório pai inseguro aceito");
    }

    private static void VerifyAuthorizedRequestsAndValidation()
    {
        string name = "LumenetTest." + Guid.NewGuid().ToString("N");
        SecurityIdentifier current = WindowsIdentity.GetCurrent().User;
        int calls = 0;
        int fatals = 0;
        using (var server = new AgentControlPipe(name, identity => identity.User.Equals(current),
                delegate(byte operation, byte[] code) {
                    if (operation != 1 && operation != 2) throw new Exception("Operação inesperada");
                    if (Encoding.ASCII.GetString(code) != new String('A', 43)) throw new Exception("Código inválido");
                    Interlocked.Increment(ref calls);
                    return 1;
                }, delegate {}, delegate { Interlocked.Increment(ref fatals); })) {
            server.Start();
            Assert(Call(name, 1, new String('A', 43)) == 1, "Pareamento não encaminhado");
            Assert(Call(name, 2, new String('A', 43)) == 1, "Renovação não encaminhada");
            Assert(Call(name, 1, new String('#', 43)) == 0, "Código inválido aceito");
            Assert(Call(name, 3, new String('A', 43)) == 0, "Operação inválida aceita");
            Assert(calls == 2 && fatals == 0, "Chamadas ou erros inesperados");
        }
    }

    private static void VerifyUnauthorizedIdentity()
    {
        string name = "LumenetTest." + Guid.NewGuid().ToString("N");
        int calls = 0;
        using (var server = new AgentControlPipe(name, identity => false,
                delegate(byte operation, byte[] code) { calls++; return 1; }, delegate {},
                delegate { throw new Exception("Falha inesperada do pipe"); })) {
            server.Start();
            using (var client = Client(name)) {
                client.Connect(5000);
                Assert(client.ReadByte() == 0, "Identidade não autorizada aceita");
            }
            Assert(calls == 0, "Identidade não autorizada chegou ao agente");
        }
        WindowsIdentity identityNow = WindowsIdentity.GetCurrent();
        bool expected = new WindowsPrincipal(identityNow).IsInRole(WindowsBuiltInRole.Administrator);
        Assert(AgentControlPipe.IsAdministrator(identityNow) == expected, "Administração incorreta");
    }

    private static void VerifyPipeSquattingIsRejected()
    {
        string name = "LumenetTest." + Guid.NewGuid().ToString("N");
        using (var squatter = new NamedPipeServerStream(name, PipeDirection.InOut, 1))
        using (var server = new AgentControlPipe(name, identity => true, (operation, code) => 1, delegate {},
                delegate { throw new Exception("Falha inesperada do pipe"); })) {
            bool rejected = false;
            try { server.Start(); }
            catch (Win32Exception) { rejected = true; }
            Assert(rejected, "Pipe preexistente foi aceito");
        }
    }

    private static int Call(string name, byte operation, string code)
    {
        using (var client = Client(name)) {
            client.Connect(5000);
            client.WriteByte(operation);
            byte[] data = Encoding.ASCII.GetBytes(code);
            client.Write(data, 0, data.Length);
            client.Flush();
            return client.ReadByte();
        }
    }

    private static NamedPipeClientStream Client(string name)
    {
        return new NamedPipeClientStream(".", name, PipeDirection.InOut, PipeOptions.None,
            TokenImpersonationLevel.Impersonation);
    }

    private static void Assert(bool condition, string message)
    {
        if (!condition) throw new Exception(message);
    }
}
