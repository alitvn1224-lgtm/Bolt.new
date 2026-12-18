# Evidence-adaptive route planner (v2)

## Problem

The existing planner gives a relatively large boost to raw TCP latency and uses a simple weighted score. A reachable TCP port does not prove that a proxy handshake, TLS negotiation, DNS resolution, or a request through the tunnel will work. Treating TCP reachability as strong evidence can waste connection attempts on endpoints that accept sockets but do not carry traffic.

## New policy

```text
verified recent tunnel success  >  recent endpoint health  >  weak TCP reachability
```

The new planner has four deliberate properties:

1. **Evidence hierarchy:** recent successful tunnel verification is the strongest signal. TCP latency is capped at eight score points and is explicitly a weak hint.
2. **Failure decay and cooldown:** recent consecutive failures reduce priority; an active cooldown pushes an endpoint to the back without permanently deleting it.
3. **Exploration:** endpoints with no local history remain eligible and receive a small exploration allowance. Unknown does not mean dead.
4. **Diversity:** when scores are close, the order alternates endpoint hosts and transport families (TCP-like versus UDP-based profiles) to reduce correlated first-batch failures.

## Safety and privacy

- The planner does not mutate proxy profiles, credentials, TLS settings, or packet contents.
- It does not infer that UDP is blocked without a measured protocol-level outcome.
- It uses only local endpoint health already maintained by Rahgozar.
- It does not upload host history or browsing activity.

## Validation boundary

JVM tests exercise ranking invariants. Passing them proves deterministic planner behavior only; it does not prove that any public endpoint is live or that censorship circumvention works on a carrier. Device and in-country integration tests remain necessary.
