using System;
using System.ComponentModel;
using System.Diagnostics;
using System.IO;
using System.IO.Pipes;
using System.Runtime.InteropServices;
using System.Security.AccessControl;
using System.Security.Principal;
using System.Threading;
using Microsoft.Win32.SafeHandles;

internal sealed class AgentControlPipe : IDisposable
{
    private const int FrameSize = 44;
    private readonly string name;
    private readonly Func<WindowsIdentity, bool> authorize;
    private readonly Func<byte, byte[], byte> execute;
    private readonly Action fatal;
    private readonly Action clientFailure;
    private readonly object gate = new object();
    private NamedPipeServerStream current;
    private Thread thread;
    private bool stopping;

    internal AgentControlPipe(string name, Func<WindowsIdentity, bool> authorize,
        Func<byte, byte[], byte> execute, Action clientFailure, Action fatal)
    {
        if (String.IsNullOrEmpty(name) || name.Length > 120)
            throw new ArgumentException("Nome de pipe inválido.");
        foreach (char c in name)
            if (!(Char.IsLetterOrDigit(c) || c == '.' || c == '-' || c == '_'))
                throw new ArgumentException("Nome de pipe inválido.");
        this.name = name;
        this.authorize = authorize;
        this.execute = execute;
        this.clientFailure = clientFailure;
        this.fatal = fatal;
    }

    internal void Start()
    {
        lock (gate) {
            if (thread != null || stopping)
                throw new InvalidOperationException("O pipe já foi iniciado.");
            current = CreateServer();
            thread = new Thread(Run) { IsBackground = true, Name = "LumenetAgent.Control" };
            thread.Start();
        }
    }

    private void Run()
    {
        try {
            while (true) {
                NamedPipeServerStream pipe;
                lock (gate) {
                    if (stopping) return;
                    if (current == null) current = CreateServer();
                    pipe = current;
                }
                try {
                    pipe.WaitForConnection();
                    HandleClient(pipe);
                } catch (IOException) {
                    lock (gate) {
                        if (!stopping) clientFailure();
                    }
                } finally {
                    lock (gate) {
                        pipe.Dispose();
                        if (current == pipe) current = null;
                    }
                }
            }
        } catch (Exception exception) {
            lock (gate) {
                if (stopping) return;
            }
            if (exception is IOException || exception is ObjectDisposedException ||
                exception is UnauthorizedAccessException || exception is Win32Exception) {
                fatal();
                return;
            }
            throw;
        }
    }

    private void HandleClient(NamedPipeServerStream pipe)
    {
        bool allowed = false;
        try {
            pipe.RunAsClient(delegate {
                using (WindowsIdentity identity = WindowsIdentity.GetCurrent(true)) {
                    allowed = identity != null && authorize(identity);
                }
            });
        } catch (UnauthorizedAccessException) {
            allowed = false;
        }
        if (!allowed) {
            clientFailure();
            pipe.WriteByte(0);
            return;
        }
        byte[] frame = new byte[FrameSize];
        byte[] code = new byte[43];
        try {
            int offset = 0;
            Stopwatch deadline = Stopwatch.StartNew();
            while (offset < frame.Length) {
                IAsyncResult pending = pipe.BeginRead(frame, offset, frame.Length - offset, null, null);
                using (WaitHandle wait = pending.AsyncWaitHandle) {
                    TimeSpan remaining = TimeSpan.FromSeconds(10) - deadline.Elapsed;
                    if (remaining <= TimeSpan.Zero || !wait.WaitOne(remaining))
                        throw new IOException("Tempo limite no pipe.");
                    int count = pipe.EndRead(pending);
                    if (count == 0) throw new IOException("Mensagem incompleta no pipe.");
                    offset += count;
                }
            }
            if (frame[0] != 1 && frame[0] != 2) {
                pipe.WriteByte(0);
                return;
            }
            for (int i = 0; i < code.Length; i++) {
                byte value = frame[i + 1];
                if (!((value >= 'A' && value <= 'Z') || (value >= 'a' && value <= 'z') ||
                      (value >= '0' && value <= '9') || value == '_' || value == '-')) {
                    pipe.WriteByte(0);
                    return;
                }
                code[i] = value;
            }
            pipe.WriteByte(execute(frame[0], code));
        } finally {
            Array.Clear(frame, 0, frame.Length);
            Array.Clear(code, 0, code.Length);
        }
    }

    internal static bool IsAdministrator(WindowsIdentity identity)
    {
        return new WindowsPrincipal(identity).IsInRole(WindowsBuiltInRole.Administrator);
    }

    private NamedPipeServerStream CreateServer()
    {
        PipeSecurity security = new PipeSecurity();
        security.SetAccessRuleProtection(true, false);
        security.AddAccessRule(new PipeAccessRule(
            new SecurityIdentifier(WellKnownSidType.NetworkSid, null), PipeAccessRights.FullControl,
            AccessControlType.Deny));
        security.AddAccessRule(new PipeAccessRule(WindowsIdentity.GetCurrent().User,
            PipeAccessRights.FullControl, AccessControlType.Allow));
        security.AddAccessRule(new PipeAccessRule(
            new SecurityIdentifier(WellKnownSidType.BuiltinAdministratorsSid, null),
            PipeAccessRights.ReadWrite, AccessControlType.Allow));
        byte[] descriptor = security.GetSecurityDescriptorBinaryForm();
        IntPtr memory = Marshal.AllocHGlobal(descriptor.Length);
        try {
            Marshal.Copy(descriptor, 0, memory, descriptor.Length);
            var attributes = new SecurityAttributes {
                Length = Marshal.SizeOf(typeof(SecurityAttributes)),
                SecurityDescriptor = memory,
                InheritHandle = false
            };
            SafePipeHandle handle = CreateNamedPipe(
                @"\\.\pipe\" + name, 0x00000003 | 0x00080000 | 0x40000000,
                0x00000008, 1, 128, 128, 0, ref attributes);
            if (handle.IsInvalid) {
                int error = Marshal.GetLastWin32Error();
                handle.Dispose();
                throw new Win32Exception(error, "Não foi possível criar o pipe de controle.");
            }
            try {
                return new NamedPipeServerStream(PipeDirection.InOut, true, false, handle);
            } catch {
                handle.Dispose();
                throw;
            }
        } finally {
            Marshal.FreeHGlobal(memory);
        }
    }

    public void Dispose()
    {
        Thread worker;
        lock (gate) {
            stopping = true;
            if (current != null) current.Dispose();
            worker = thread;
        }
        if (worker != null && worker != Thread.CurrentThread && !worker.Join(TimeSpan.FromSeconds(5)))
            throw new InvalidOperationException("Não foi possível encerrar o pipe de controle.");
    }

    [StructLayout(LayoutKind.Sequential)]
    private struct SecurityAttributes
    {
        public int Length;
        public IntPtr SecurityDescriptor;
        [MarshalAs(UnmanagedType.Bool)] public bool InheritHandle;
    }

    [DllImport("kernel32.dll", CharSet = CharSet.Unicode, SetLastError = true, EntryPoint = "CreateNamedPipeW")]
    private static extern SafePipeHandle CreateNamedPipe(string name, uint openMode, uint pipeMode,
        uint maxInstances, uint outputBufferSize, uint inputBufferSize, uint defaultTimeout,
        ref SecurityAttributes securityAttributes);
}
