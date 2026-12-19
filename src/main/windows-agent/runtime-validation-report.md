# Runtime Validation Report

**Generated**: 2026-12-19
**Target**: Lumenet Windows agent and Docker Desktop server

## Summary

| Step | Status | Exit Code | Details |
|---|---|---:|---|
| Synthetic test suite | PASS with shutdown warning | 0 | `mvn test`: 338 tests, 0 failures, 0 errors, 4 skipped; Surefire forcibly stopped its fork after the exit timeout |
| Docker Compose server | PASS | 0 | Disposable stack started; PostgreSQL became healthy and the app root returned HTTP 200 |
| Authorized Npcap observation | PASS | 0 | One explicitly authorized `/32`; ARP and challenged ICMP response matched the supplied MAC and stayed within the probe budget |
| Windows agent package | PASS | 0 | `Build-Agent.ps1` produced an unsigned standalone package; a Windows regression test builds it and verifies its evidence contract |
| Real agent-to-server flow | UNVERIFIED | n/a | The service is not installed; this session is not elevated and no valid code-signing certificate is available in the current user's store |

**Overall**: NEEDS_SIGNOFF — real-agent runtime validation remains incomplete.

## Test Evidence

- Full suite after the packaging fix: `mvn test`, exit code 0; 338 tests, 0 failures, 0 errors, 4 skipped. Surefire logged that it forcibly stopped the fork after its 30-second exit timeout; the log also shows scheduled tasks attempting to reconnect after test PostgreSQL containers had stopped. This shutdown behavior remains uninvestigated.
- The default suite skipped both cases in `NpcapControlledWindowsTest`; the class is opt-in.
- Authorized active run: `mvn -Dtest=NpcapControlledWindowsTest -Dlumenet.test.npcap.active=true -Dlumenet.test.npcap.source=<authorized-source> -Dlumenet.test.npcap.target=<authorized-target> -Dlumenet.test.db.port=<temporary-port> test`, exit code 0; 2 tests passed.
- The active run used a disposable Docker Compose database with a single-target policy. The database identifier and policy were checked before the probe. The temporary containers, image, network, volume, and override file were removed afterward.
- The first opt-in attempt exited 1 because the expected-MAC environment variable was omitted. It failed before loading Npcap and sent no packets. The corrected run passed.
- Package fix: the agent uses its own evidence DTO. A focused test deserializes its JSON into the server contract; another invokes the actual Windows build and checks that the agent contract, not the server validation class, is packaged.
- `Build-Agent.ps1 -OutputDirectory target\t56-7-agent-package`: exit code 0; generated `LumenetAgent.zip` is unsigned and must not be installed without the documented signature verification.
- Focused suite: `mvn -Dtest=WindowsAgentPackageTest,AgentChannelClientTest test`, exit code 0; 17 tests passed. An earlier attempt failed because the test decoded native PowerShell output as strict UTF-8; that test issue was corrected.
- Final package regression: `mvn -Dtest=WindowsAgentPackageTest test`, exit code 0; 2 tests passed.
- The runtime environment check found no installed `LumenetAgent` service, no elevated session, no currently valid code-signing certificate with a private key in the current user's store, and no Nginx executable on PATH. The existing Docker stack was not stopped or modified.
- Docker Desktop and Node.js were available. Browser E2E was not run because this task validates the agent, not the web UI.
- `git diff --check` passed.

## Issues Found

| Severity | Description | Status |
|---|---|---|
| Resolved | The Windows package build previously failed because `AgentChannelClient` depended on the server's `AgentEvidenceEnvelope`. | Replaced the dependency with an agent-local DTO; standalone build and wire-contract tests pass |
| Blocker | Real agent pairing, service-account/DPAPI behavior, and inventory delivery to the Docker server were not exercised. | Requires an elevated installation of a validly signed package and an appropriately configured HTTPS/mTLS channel in an isolated test environment |
| Gap | Only the explicitly authorized live target was observed. Real isolated and disconnected network scenarios were not exercised. | Synthetic tests passed; further active targets require separate confirmation |
| Gap | The production agent still rejects identity-evidence commands as unavailable; automatic collection is not connected to the check scheduler. | T-56.6 is not complete end to end; no evidence or identity confirmation should be claimed |

The existing Windows-agent documentation was reviewed; no installation or operational documentation changes were made in this validation run.
