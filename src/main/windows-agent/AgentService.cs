using System;
using System.Diagnostics;
using System.IO;
using System.ServiceProcess;
using System.Threading;

internal sealed class AgentService : ServiceBase
{
    private Process child;
    private int stopping;
    private AgentControlPipe controlPipe;
    private AgentControlBridge bridge;

    private AgentService()
    {
        ServiceName = "LumenetAgent";
        CanStop = true;
        AutoLog = false;
    }

    private static void Main()
    {
        Run(new AgentService());
    }

    protected override void OnStart(string[] args)
    {
        if (args.Length != 0)
            throw new InvalidOperationException("O serviço não aceita argumentos.");

        string installation = Directory.GetParent(
            AppDomain.CurrentDomain.BaseDirectory.TrimEnd(Path.DirectorySeparatorChar)).FullName;
        AgentPrivateDirectory.Prepare(Path.Combine(installation, "agent-data"));
        string launcher = Path.Combine(AppDomain.CurrentDomain.BaseDirectory,
            "LumenetAgent", "LumenetAgent.exe");
        child = new Process();
        bridge = new AgentControlBridge(child);
        child.StartInfo = new ProcessStartInfo(launcher) {
            UseShellExecute = false,
            CreateNoWindow = true,
            RedirectStandardInput = true,
            RedirectStandardOutput = true,
            RedirectStandardError = true,
            WorkingDirectory = Path.GetDirectoryName(launcher)
        };
        child.EnableRaisingEvents = true;
        child.OutputDataReceived += delegate(object sender, DataReceivedEventArgs e) {
            if (e.Data != null && !bridge.HandleOutput(e.Data))
                WriteLog(e.Data, EventLogEntryType.Information);
        };
        child.ErrorDataReceived += delegate(object sender, DataReceivedEventArgs e) {
            if (e.Data != null) WriteLog(e.Data, EventLogEntryType.Error);
        };
        child.Exited += delegate {
            bridge.Cancel();
            if (Volatile.Read(ref stopping) == 0) {
                WriteLog("O processo do agente terminou inesperadamente.", EventLogEntryType.Error);
                Environment.Exit(1);
            }
        };
        if (!child.Start())
            throw new InvalidOperationException("Não foi possível iniciar o processo do agente.");
        child.BeginOutputReadLine();
        child.BeginErrorReadLine();
        try {
            if (child.WaitForExit(2000))
                throw new InvalidOperationException("O processo do agente terminou durante a inicialização.");
            controlPipe = new AgentControlPipe("LumenetAgent.Control", AgentControlPipe.IsAdministrator,
                bridge.Forward, delegate {
                    WriteLog("Solicitação local recusada, interrompida ou expirada.", EventLogEntryType.Warning);
                }, delegate {
                    WriteLog("Falha no pipe de controle do agente.", EventLogEntryType.Error);
                    Interlocked.Exchange(ref stopping, 1);
                    bridge.Cancel();
                    if (!child.HasExited) {
                        child.Kill();
                        if (!child.WaitForExit(10000))
                            WriteLog("Não foi possível encerrar o processo do agente.", EventLogEntryType.Error);
                    }
                    Environment.Exit(1);
                });
            controlPipe.Start();
        } catch {
            Interlocked.Exchange(ref stopping, 1);
            if (!child.HasExited) {
                child.Kill();
                child.WaitForExit(10000);
            }
            throw;
        }
    }

    protected override void OnStop()
    {
        Interlocked.Exchange(ref stopping, 1);
        if (bridge != null) bridge.Cancel();
        if (controlPipe != null) controlPipe.Dispose();
        if (child != null && !child.HasExited) {
            child.Kill();
            if (!child.WaitForExit(10000))
                throw new InvalidOperationException("Não foi possível parar o processo do agente.");
        }
    }

    private static void WriteLog(string message, EventLogEntryType type)
    {
        EventLog.WriteEntry("LumenetAgent", message, type);
    }
}
