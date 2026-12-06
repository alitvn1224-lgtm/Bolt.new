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
