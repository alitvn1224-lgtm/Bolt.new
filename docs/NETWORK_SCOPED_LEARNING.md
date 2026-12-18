# Network-scoped adaptive learning

## What changed

Rahgozar now scopes endpoint health observations to a coarse underlying network class:
- Wi-Fi
- cellular
- Ethernet
- other
- unknown

A proxy endpoint that fails on a mobile carrier is no longer automatically penalized when the user later switches to Wi-Fi. Likewise, a successful Wi-Fi session does not erase a cellular-specific failure history. The route planner receives the observations for the current underlying network class, while legacy/global observations remain a fallback.

## Privacy boundary

The feature stores only the coarse transport class and the existing normalized endpoint host:port. It does not store SSIDs, BSSIDs, carrier names, subscriber identifiers, local IP addresses, proxy credentials, or browsing history. VPN transport itself is excluded when selecting the underlying network class; if Android does not expose a suitable underlying network, the context is marked unknown.

## Why this matters

Censorship and reachability are path-dependent. The same endpoint can behave differently across Wi-Fi, cellular, and other access networks. A single global health score can therefore learn the wrong lesson after a network handover. Network-scoped memory reduces this cross-network contamination and makes failover decisions more relevant to the currently observed path.

## Validation

JVM tests cover transport classification, isolation of failures between Wi-Fi and cellular, preservation of independent success/failure histories, and backward-compatible use of legacy global observations.

These tests validate the ranking/ledger logic only. They do not prove that a particular network or proxy can bypass filtering. Device tests are still required to validate Android's underlying-network reporting and real tunnel behavior.
