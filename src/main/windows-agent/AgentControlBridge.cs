using System;
using System.Diagnostics;
using System.IO;
using System.Text;
using System.Threading;

internal sealed class AgentControlBridge
{
    private readonly Process child;
    private readonly object requestGate = new object();
    private readonly object responseGate = new object();
    private readonly AutoResetEvent responseReady = new AutoResetEvent(false);
    private string expectedResponse;
    private byte responseCode;
    private bool cancelled;

    internal AgentControlBridge(Process child)
    {
        this.child = child;
    }

    internal byte Forward(byte operation, byte[] code)
    {
        lock (requestGate) {
            string id = Guid.NewGuid().ToString("N");
            byte[] frame = new byte[76];
            try {
                byte[] idBytes = Encoding.ASCII.GetBytes(id);
                Buffer.BlockCopy(idBytes, 0, frame, 0, idBytes.Length);
                frame[32] = operation;
                Buffer.BlockCopy(code, 0, frame, 33, code.Length);
                lock (responseGate) {
                    if (cancelled || child.HasExited) return 2;
                    responseReady.Reset();
                    expectedResponse = id;
                    responseCode = 2;
                }
                try {
                    child.StandardInput.BaseStream.Write(frame, 0, frame.Length);
                    child.StandardInput.BaseStream.Flush();
                } catch (IOException) {
                    return 2;
                }
                if (!responseReady.WaitOne(TimeSpan.FromSeconds(180))) return 2;
                lock (responseGate) {
                    return responseCode;
                }
            } finally {
                lock (responseGate) {
                    if (expectedResponse == id) expectedResponse = null;
                }
                Array.Clear(frame, 0, frame.Length);
            }
        }
    }

    internal bool HandleOutput(string line)
    {
        const string prefix = "LUMENET-CONTROL:";
        if (!line.StartsWith(prefix, StringComparison.Ordinal)) return false;
        string payload = line.Substring(prefix.Length);
        lock (responseGate) {
            if (expectedResponse == null || payload.Length < 34 ||
                !payload.StartsWith(expectedResponse + ":", StringComparison.Ordinal)) return true;
            string result = payload.Substring(33);
            if (result != "OK" && result != "FAIL") return true;
            responseCode = result == "OK" ? (byte)1 : (byte)0;
            responseReady.Set();
        }
        return true;
    }

    internal void Cancel()
    {
        lock (responseGate) {
            cancelled = true;
            responseCode = 2;
            responseReady.Set();
        }
    }
}
