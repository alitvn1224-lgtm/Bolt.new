# Rahgozar adaptive anti-censorship engine

## Design goals

Rahgozar is an Android VPN client built around sing-box/libbox. The app must not depend on a single public feed, endpoint, DNS resolver, or connectivity canary. The approved Android UI is kept separate from transport and connection-intelligence changes.

## Current implementation

- Concurrent subscription-source retrieval with bounded timeouts and candidate deduplication.
- Multi-protocol profile parsing and IPv4/hostname/IPv6 endpoint extraction, with unsupported transports rejected before a connection attempt.
- Parallel TCP reachability sampling. TCP reachability is treated as a weak hint, never as proof that a proxy handshake will work.
- Weighted candidate ranking using latency, recent verified success, failure history, selected-server preference, and endpoint diversity.
- Per-endpoint circuit breaker with bounded cooldown after repeated failures.\n- Locally persisted endpoint health history (host and port only; no proxy credentials), bounded to 256 recent endpoints and a 30-day retention window.
- Bounded exponential retry schedule with jitter.
- Independent HTTPS tunnel canaries (Google connectivity check and Cloudflare) to reduce false negatives from one blocked test domain.
- sing-box owns the TUN lifecycle; the Android service owns foreground notification and fallback orchestration.

## Important limits

A successful TCP handshake is not proof of a working proxy. A VPN transport appearing in Android's active network list is not proof of internet reachability. Only a successful request through the established tunnel counts as a verified connection. Public community configuration feeds are untrusted; do not use them for sensitive accounts or assume they are safe.

## Next engineering phases

1. Add robust import and validation for VLESS, Trojan, Shadowsocks, Hysteria2, TUIC, and VMess profiles supported by the pinned libbox build.
2. Add protocol-specific handshake checks and independent DNS/TLS/HTTP reachability diagnostics.
3. Persist health telemetry locally with bounded retention and no server credentials in analytics.
4. Add transport-aware failover and adaptive probe cadence; avoid high-rate retries that make endpoints easier to identify or block.
5. Add device-level tests on Iranian mobile and fixed-line networks, with user consent and safe rate limits.
6. Evaluate alternative discovery channels and decentralized distribution; do not hardcode a single CDN or repository as a critical dependency.

## Validation

CI must run JVM unit tests and assemble debug APKs for the supported Android ABIs. Real-device tests are required for Android VPN permission, TUN establishment, DNS routing, battery behavior, and network handover.


## Stage-aware network diagnosis

The engine now has a pure, testable classifier for DNS, TCP, TLS, HTTP/block-page, and explicitly measured UDP handshake outcomes. Unmeasured stages remain unknown; a UDP datagram without a response is not enough to declare UDP blocked. The classifier returns explainable recovery hints rather than a single opaque "internet down" result. Live, in-country measurements and integration with active handshake probes remain a separate validation task.


## Research basis and implementation boundaries

- **IRBlock / USENIX Security 2025** measured DNS injection, HTTP block-page injection, and UDP disruption across Iranian networks. Its follow-up dashboard shows that filtering changes over time; a static country-wide assumption is therefore unsafe. References: https://www.usenix.org/conference/usenixsecurity25/presentation/tai and https://irblock.org/
- **OONI measurement methodology** compares DNS, TCP, TLS and HTTP observations and warns that anomalies need to be interpreted over time and by network/ASN, not as one-off proof of blocking. Reference: https://ooni.org/support/interpreting-ooni-data/
- **Geneva (University of Maryland)** demonstrates genetic search over packet-transformation strategies and reports deployments against censors including Iran. However, the research project explicitly warns that its packet manipulations can be detectable, do not encrypt or anonymize traffic, and cannot defeat IP blocking. It is not being embedded as a blind packet-tampering feature in the consumer VPN. Its useful design lesson is to experiment with bounded hypotheses and measure outcomes; any future packet-level experiment must be opt-in, isolated, reviewed, and must not weaken tunnel encryption. References: https://geneva.cs.umd.edu/ and https://github.com/Kkevsterrr/geneva
- **2026 review of censorship measurement and circumvention** emphasizes that real-world effectiveness is rarely evaluated despite a large body of proposed methods. This is why CI success is not described as proof of Iranian-network circumvention. Reference: https://www.sciencedirect.com/science/article/pii/S1574013726001103

The current classifier is an explainable policy model, not yet a live packet-level detector. It keeps unmeasured stages unknown and reports measurement coverage separately from diagnosis. Next, active diagnostics must measure each stage through the VPN tunnel, use low-rate independent canaries, and associate observations with the current network context without collecting user browsing history.


## TLS fragmentation safety boundary

sing-box exposes TLS record fragmentation, and academic work has studied packet segmentation and SNI-based censorship. It is not automatically enabled from the current HTTPS canary result: a failed TLS handshake after the tunnel is established may belong to the destination connection, not the proxy's own handshake. Applying fragmentation to the wrong layer would waste retries and could reduce performance. Any future experiment must first identify the exact failed TLS leg and be restricted to a known affected destination. Official configuration reference: https://sing-box.sagernet.org/configuration/shared/tls/

The USENIX Security 2025 QUIC study reports SNI-based QUIC inspection and describes SNI-slicing integrations across the QUIC ecosystem, including sing-box releases. It also shows why UDP/QUIC should not be assumed to be a universally safe fallback: https://www.usenix.org/conference/usenixsecurity25/presentation/zohaib

The USENIX Security 2024 Snowflake study demonstrates a different resilience property: a large, dynamic pool of short-lived WebRTC relays with secure rendezvous and transparent client switching. Rahgozar does not currently operate a rendezvous service or relay fleet, so it must not pretend that static public subscription feeds provide Snowflake-like churn. Future integration should use an established, audited ecosystem rather than inventing an unauthenticated relay directory: https://www.usenix.org/conference/usenixsecurity24/presentation/bocovich

## Active diagnostic limits

The live probe checks DNS resolution, TCP connect, TLS handshake (including hostname verification), and a small HTTP response against fixed public canaries through the active VPN route. It tries a second resolved address and stops on the first healthy canary to limit battery and traffic. It does not actively test UDP handshakes or independently confirm DNS poisoning; those remain unknown until a valid protocol-level measurement exists. A canary failure is not proof of nationwide blocking.


## sing-box 1.14 DNS compatibility and bootstrap

The runtime is pinned to libbox 1.14.7, so DNS uses the post-1.12 typed server schema (the legacy `address` format was removed in 1.14). Ordinary DNS requests use authenticated HTTPS DNS to Cloudflare through the active proxy outbound. A separate `local` resolver is used only for bootstrap resolution of a domain-based proxy endpoint; this avoids the circular dependency that would occur if the proxy needed its own proxied DNS to resolve its server name. The encrypted DNS server is configured by IP with TLS SNI verification enabled. A JVM regression test asserts the typed schema, TLS identity, proxy detour, and absence of the removed legacy field.

The CI workflow now produces and verifies one universal debug APK containing both supported Android phone ABIs (arm64-v8a and armeabi-v7a). It checks APK signature integrity and package identity before publishing the artifact. This is a debug-signed installable build, not a Play Store production release.
