using System;
using System.ComponentModel;
using System.IO;
using System.IO.Pipes;
using System.Runtime.InteropServices;
using System.Security.Principal;
using System.Threading;
using Microsoft.Win32.SafeHandles;

internal static class AgentControlClient
{
    private static int Main(string[] args)
    {
        if (args.Length != 1 || (args[0] != "pair" && args[0] != "renew")) {
            Console.Error.WriteLine("Use AgentControl.exe pair ou AgentControl.exe renew, sem informar o código em argumentos.");
            return 1;
        }
        if (!new WindowsPrincipal(WindowsIdentity.GetCurrent()).IsInRole(WindowsBuiltInRole.Administrator)) {
            Console.Error.WriteLine("Execute o controle em uma sessão de administrador local elevada.");
            return 1;
        }
        if (Console.IsInputRedirected) {
            Console.Error.WriteLine("Informe o código diretamente em um console, sem redirecionamento.");
            return 1;
        }
        byte[] code = new byte[43];
        try {
            Console.Write("Código de uso único (entrada oculta): ");
            if (!ReadCode(code)) {
                Console.Error.WriteLine("Código inválido.");
                return 1;
            }
            Console.WriteLine();
            using (var pipe = new NamedPipeClientStream(".", "LumenetAgent.Control",
                    PipeDirection.InOut, PipeOptions.Asynchronous, TokenImpersonationLevel.Impersonation)) {
                pipe.Connect(5000);
                if (!IsExpectedServer(pipe.SafePipeHandle, ServiceProcessId())) {
                    Console.Error.WriteLine("O pipe não pertence ao serviço LumenetAgent em execução.");
                    return 1;
                }
                pipe.WriteByte(args[0] == "pair" ? (byte)1 : (byte)2);
                pipe.Write(code, 0, code.Length);
                pipe.Flush();
                byte[] result = new byte[1];
                IAsyncResult pending = pipe.BeginRead(result, 0, 1, null, null);
                using (WaitHandle wait = pending.AsyncWaitHandle) {
                    if (!wait.WaitOne(TimeSpan.FromSeconds(185))) {
                        Console.Error.WriteLine("Resultado desconhecido; não repita sem verificar o vínculo no servidor.");
                        return 1;
                    }
                    if (pipe.EndRead(pending) != 1 || result[0] != 1) {
                        Console.Error.WriteLine("Operação recusada ou resultado desconhecido; verifique o vínculo e consulte a recuperação.");
                        return 1;
                    }
                }
            }
            Console.WriteLine("Operação concluída; verifique o estado do agente no servidor.");
            return 0;
        } catch (IOException) {
            Console.Error.WriteLine("Falha no canal local; o resultado pode ser desconhecido. Verifique o vínculo.");
            return 1;
        } catch (TimeoutException) {
            Console.Error.WriteLine("Não foi possível conectar ao serviço local.");
            return 1;
        } catch (UnauthorizedAccessException) {
            Console.Error.WriteLine("Acesso ao canal local negado.");
            return 1;
        } catch (Win32Exception) {
            Console.Error.WriteLine("Não foi possível confirmar a identidade do serviço local.");
            return 1;
        } finally {
            Array.Clear(code, 0, code.Length);
        }
    }

    internal static bool IsExpectedServer(SafePipeHandle pipe, uint expectedPid)
    {
        uint serverPid;
        if (!GetNamedPipeServerProcessId(pipe, out serverPid))
            throw new Win32Exception(Marshal.GetLastWin32Error());
        return expectedPid != 0 && serverPid == expectedPid;
    }

    private static bool ReadCode(byte[] code)
    {
        int length = 0;
        while (true) {
            ConsoleKeyInfo key = Console.ReadKey(true);
            if (key.Key == ConsoleKey.Enter) return length == code.Length;
            if (key.Key == ConsoleKey.Backspace) {
                if (length > 0) code[--length] = 0;
                continue;
            }
            char c = key.KeyChar;
            if (length == code.Length || !((c >= 'A' && c <= 'Z') || (c >= 'a' && c <= 'z') ||
                (c >= '0' && c <= '9') || c == '_' || c == '-')) return false;
            code[length++] = (byte)c;
        }
    }

    private static uint ServiceProcessId()
    {
        IntPtr manager = OpenSCManager(null, null, 0x0001);
        if (manager == IntPtr.Zero) throw new Win32Exception(Marshal.GetLastWin32Error());
        try {
            IntPtr service = OpenService(manager, "LumenetAgent", 0x0004);
            if (service == IntPtr.Zero) throw new Win32Exception(Marshal.GetLastWin32Error());
            try {
                ServiceStatusProcess status;
                uint needed;
                if (!QueryServiceStatusEx(service, 0, out status,
                        (uint)Marshal.SizeOf(typeof(ServiceStatusProcess)), out needed))
                    throw new Win32Exception(Marshal.GetLastWin32Error());
                return status.CurrentState == 4 ? status.ProcessId : 0;
            } finally {
                CloseServiceHandle(service);
            }
        } finally {
            CloseServiceHandle(manager);
        }
    }

    [StructLayout(LayoutKind.Sequential)]
    private struct ServiceStatusProcess
    {
        public uint ServiceType, CurrentState, ControlsAccepted, Win32ExitCode, ServiceSpecificExitCode;
        public uint CheckPoint, WaitHint, ProcessId, ServiceFlags;
    }

    [DllImport("kernel32.dll", SetLastError = true)]
    private static extern bool GetNamedPipeServerProcessId(SafePipeHandle pipe, out uint processId);

    [DllImport("advapi32.dll", CharSet = CharSet.Unicode, SetLastError = true, EntryPoint = "OpenSCManagerW")]
    private static extern IntPtr OpenSCManager(string machine, string database, uint access);

    [DllImport("advapi32.dll", CharSet = CharSet.Unicode, SetLastError = true, EntryPoint = "OpenServiceW")]
    private static extern IntPtr OpenService(IntPtr manager, string name, uint access);

    [DllImport("advapi32.dll", SetLastError = true)]
    private static extern bool QueryServiceStatusEx(IntPtr service, int level, out ServiceStatusProcess status,
        uint size, out uint needed);

    [DllImport("advapi32.dll", SetLastError = true)]
    private static extern bool CloseServiceHandle(IntPtr handle);
}
