# Interference-aware profile selection

Rahgozar's fallback policy is being extended from generic endpoint health to *failure-signature compatibility*. It does not generate arbitrary servers or probe arbitrary destinations. It ranks only profiles supplied/imported by the user.

| Measured signature | Compatibility preference |
| --- | --- |
| DNS resolution failure | Literal-IP endpoints, which avoid hostname bootstrap for that endpoint |
| TCP reachability failure | Avoid the exact failed endpoint; use port 443 only as a weak tie-break |
| TLS handshake failure | Prefer Reality or explicit uTLS fingerprint profiles and a different SNI |
| HTTP block-page signature | Prefer a materially different Reality/transport profile; AnyTLS is an additional option when the user has a provisioned AnyTLS server |
| UDP handshake failure | Prefer TCP-based profiles over Hysteria2/TUIC |

AnyTLS support is native sing-box outbound support: it requires a real AnyTLS server and valid credentials; the app does not manufacture a server or turn a normal TLS endpoint into AnyTLS.\n\nThe preferences are intentionally bounded. A failure against one canary does not establish nationwide filtering, and a profile's protocol label does not prove that it will evade DPI. The planner changes ordering; it does not fabricate credentials, endpoints, or server-side configuration.

## Known limitations

- DNS failure currently means the system resolver failed on the diagnostic path; poisoned DNS is not yet distinguished from timeout or resolver outage.
- HTTP block-page detection depends on an explicit response signature and can miss silent resets or injected pages.
- A valid Reality profile must be provisioned correctly by its server operator; the client cannot turn an ordinary TLS server into a Reality server.
- Real device and carrier measurements are required before drawing conclusions about Iranian ISP behavior.


## Iran-specific measurement basis

The design treats filtering as layered and network-dependent rather than assuming a single universal block:
- The 2025 IRBlock study reports DNS poisoning, HTTP blockage injection, and UDP disruption at scale across Iranian address space.
- OONI's Iran measurements document DNS tampering using private block-page addresses such as `10.10.34.35`.
- 2026 preliminary research reports an evolving allowlist regime and SNI-based filtering after partial restoration.

References:
- https://www.usenix.org/system/files/usenixsecurity25-tai.pdf
- https://ooni.org/support/interpreting-ooni-data/
- https://randlab.engineering.ucsc.edu/blogs/iran-allowlist/
- https://www.rfc-editor.org/rfc/rfc9505.html

These are research observations, not proof that the same rule is active on every Iranian ISP today. The app records per-network evidence and avoids turning one failed canary into a nationwide conclusion.
