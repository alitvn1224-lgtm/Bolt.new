# Layer Zero — Resource Admission Core (prototype)

This is an isolated prototype on `feat/layer-zero-resource-core`. It does not modify the Android app or the existing VPN service.

## Purpose
Evaluate *explicitly authorized* network gateways before an Android transport adapter is selected. This component does not create bandwidth, discover secret credentials, scan third-party proxies, or claim that a tunnel is working.

## Admission rules
A resource is eligible only when owner authorization and user consent are present, trust/privacy checks pass, the resource is active and unexpired, and a fresh finite capacity measurement exists. Empty or duplicate resource IDs, invalid upstream identities, non-finite/non-positive capacities, negative measurement TTLs, future measurements and stale measurements are rejected. Capacity is grouped by upstream identity; within one shared upstream group, the conservative aggregate is the maximum measured capacity rather than the sum.

## Status
- `READY`: admitted capacity meets demand.
- `PARTIAL_CAPACITY`: some authorized capacity exists but is insufficient.
- `NO_AUTHORIZED_CAPACITY`: no resource passes all admission gates.

## Run tests
```sh
python -m unittest discover -s layer-zero/tests -v
```

## Not yet implemented
Real source discovery, Android `VpnService` integration, transport adapters, end-to-end traffic verification, and device testing. Those require real authorized gateway endpoints and Android runtime validation. Unit tests are not evidence of working Internet connectivity.
