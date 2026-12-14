# NaiveProxy support and operational limits

Rahgozar imports user-provided sing-box NaiveProxy share links:

- `naive+https://user:password@host:port` for HTTP/2 over TLS.
- `naive+quic://user:password@host:port` for QUIC.
- `extra-headers` may carry URL-encoded CRLF-separated header pairs.
- When omitted, the URI port defaults to 443.

The Android adapter emits the native sing-box `naive` outbound. TLS is implicit for this outbound, so its TLS object emits only `server_name` (or the documented certificate/ECH fields when those are explicitly supported later). It does not emit the generic `enabled` flag, uTLS fingerprints, ALPN overrides, or insecure-certificate flags because those are not part of Naive's supported TLS schema. Extra headers are parsed as individual name/value pairs and malformed names or line breaks in values are rejected.

## Compatibility gate

The project currently consumes `com.github.singbox-android:libbox:1.14.7`. Upstream sing-box documents Naive outbound for Android and requires the Android NDK build path for that feature. The upstream sing-box v1.14.7 Android libbox build source explicitly includes the `with_naive_outbound` tag in its main Android variant (the legacy Android variant intentionally omits it). This confirms that the selected upstream build configuration includes the feature. CI still validates our app integration; a live test with a real server is required before describing it as operationally verified.

## Adaptive routing

Naive is only ranked when a user has imported a Naive profile. It receives a preference boost for observed TLS-handshake or HTTP block-page failures; it is not generated automatically and no endpoint is invented. This is a heuristic preference, not a guarantee that Naive will work on a particular ISP or filtering regime.

## Server requirement and privacy

Rahgozar is a client. It does not create, host, or provision a Naive server. A working profile requires a compatible server, valid credentials, and a valid publicly trusted TLS certificate. Credentials and extra headers remain in the imported profile/config and must never be copied into diagnostics or telemetry.

No approved UI asset is changed by this feature.
