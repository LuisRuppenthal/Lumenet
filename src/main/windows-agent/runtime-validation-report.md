# Runtime Validation Report

**Generated**: 2026-12-19
**Target**: Lumenet Windows agent and Docker Desktop server

## Summary

| Step | Status | Exit Code | Details |
|---|---|---:|---|
| Synthetic test suite | PASS | 0 | `mvn test`: 337 tests, 0 failures, 0 errors, 4 skipped |
| Docker Compose server | PASS | 0 | Disposable stack started; PostgreSQL became healthy and the app root returned HTTP 200 |
| Authorized Npcap observation | PASS | 0 | One explicitly authorized `/32`; ARP and challenged ICMP response matched the supplied MAC and stayed within the probe budget |
| Windows agent package | FAIL | 1 | `Build-Agent.ps1` cannot compile the agent because `AgentChannelClient` references `AgentEvidenceEnvelope`, which is not included in its `javac` inputs |
| Real agent-to-server flow | UNVERIFIED | n/a | The Windows package could not be built, so the packaged process was not paired or run against Docker |

**Overall**: FAIL — packaging blocks real-agent runtime validation.

## Test Evidence

- Full suite: `mvn test`, exit code 0; 337 tests, 0 failures, 0 errors, 4 skipped.
- The default suite skipped both cases in `NpcapControlledWindowsTest`; the class is opt-in.
- Authorized active run: `mvn -Dtest=NpcapControlledWindowsTest -Dlumenet.test.npcap.active=true -Dlumenet.test.npcap.source=<authorized-source> -Dlumenet.test.npcap.target=<authorized-target> -Dlumenet.test.db.port=<temporary-port> test`, exit code 0; 2 tests passed.
- The active run used a disposable Docker Compose database with a single-target policy. The database identifier and policy were checked before the probe. The temporary containers, image, network, volume, and override file were removed afterward.
- The first opt-in attempt exited 1 because the expected-MAC environment variable was omitted. It failed before loading Npcap and sent no packets. The corrected run passed.
- Docker Desktop and Node.js were available. Browser E2E was not run because this task validates the agent, not the web UI.
- `git diff --check` passed.

## Issues Found

| Severity | Description | Status |
|---|---|---|
| Blocker | The Windows package build omits the `AgentEvidenceEnvelope` source required by `AgentChannelClient`; the packaged agent cannot be produced. | Requires an implementation fix before T-56.7 can pass |
| Gap | Real agent pairing, service-account/DPAPI behavior, and inventory delivery to the Docker server were not exercised. | Blocked by package build failure |
| Gap | Only the explicitly authorized live target was observed. Real isolated and disconnected network scenarios were not exercised. | Synthetic tests passed; further active targets require separate confirmation |

The existing Windows-agent documentation was reviewed; no installation or operational documentation changes were made in this validation run.
