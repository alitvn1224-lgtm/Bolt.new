# Rahgozar integration build

This integration branch combines the maintained implementation line with the Android UI and server-scan work.

## Integrated source lines

- `main`: baseline Android service, VPN engine and project configuration; already ancestral to the adaptive branch.
- `ui/android-studio-ready`: approved native Android screen, 2+2+1 action layout, animated orb, dark-to-green backdrop, and ABI split build configuration.
- `fix/parallel-server-scan`: bounded parallel scanning and VLESS parsing/test work. The adaptive branch contains the more complete successor parser and parallel scanner, so older duplicate implementations are not copied over it.
- `feat/adaptive-censorship-resilience`: current connection planner, server health ledger, profile parser, stage-aware diagnostics, DNS configuration, tunnel probe, and failover service.

## Integration fixes in this branch

- Clear stale service error state before starting each candidate, preventing an earlier failure from prematurely rejecting a new asynchronous VPN start.
- Give tunnel startup a longer bounded verification window.
- Reduce subscription retrieval and TCP scan budgets while increasing parallel probe capacity.
- Scan and rank a larger candidate set.
- Display the engine status and network diagnosis when a connection attempt fails instead of showing only a generic failure.

## Validation boundary

GitHub Actions must pass JVM tests and both ABI APK builds before distributing this branch. Those checks do not prove that a public proxy endpoint is alive or that the VPN works on a particular carrier. Real-device connection tests are still required; no device result is claimed here.

The public community server feeds are untrusted and may contain expired or malicious endpoints. Do not use them for sensitive accounts.
