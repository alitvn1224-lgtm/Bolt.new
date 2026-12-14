# Interference-aware profile selection

Rahgozar's fallback policy is being extended from generic endpoint health to *failure-signature compatibility*. It does not generate arbitrary servers or probe arbitrary destinations. It ranks only profiles supplied/imported by the user.

| Measured signature | Compatibility preference |
| --- | --- |
| DNS resolution failure | Literal-IP endpoints, which avoid hostname bootstrap for that endpoint |
| TCP reachability failure | Avoid the exact failed endpoint; use port 443 only as a weak tie-break |
| TLS handshake failure | Prefer Reality or explicit uTLS fingerprint profiles and a different SNI |
| HTTP block-page signature | Prefer a materially different Reality/transport profile |
| UDP handshake failure | Prefer TCP-based profiles over Hysteria2/TUIC |

The preferences are intentionally bounded. A failure against one canary does not establish nationwide filtering, and a profile's protocol label does not prove that it will evade DPI. The planner changes ordering; it does not fabricate credentials, endpoints, or server-side configuration.

## Known limitations

- DNS failure currently means the system resolver failed on the diagnostic path; poisoned DNS is not yet distinguished from timeout or resolver outage.
- HTTP block-page detection depends on an explicit response signature and can miss silent resets or injected pages.
- A valid Reality profile must be provisioned correctly by its server operator; the client cannot turn an ordinary TLS server into a Reality server.
- Real device and carrier measurements are required before drawing conclusions about Iranian ISP behavior.
