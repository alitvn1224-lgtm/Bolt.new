"""Conservative admission and capacity accounting for authorized gateways."""
from dataclasses import dataclass
from enum import Enum
from typing import Iterable


class Status(str, Enum):
    READY = "READY"
    PARTIAL_CAPACITY = "PARTIAL_CAPACITY"
    NO_AUTHORIZED_CAPACITY = "NO_AUTHORIZED_CAPACITY"


@dataclass(frozen=True)
class Resource:
    resource_id: str
    upstream_id: str
    capacity_mbps: float
    authorized: bool
    consented: bool
    trusted: bool
    privacy_approved: bool
    active: bool
    expires_at: int
    measured_at: int
    measurement_ttl_seconds: int = 120


@dataclass(frozen=True)
class Assessment:
    status: Status
    eligible_ids: tuple[str, ...]
    effective_capacity_mbps: float
    rejected: dict[str, str]


def rejection_reason(r: Resource, now: int) -> str | None:
    if not r.authorized:
        return "NOT_AUTHORIZED"
    if not r.consented:
        return "CONSENT_MISSING"
    if not r.trusted:
        return "UNTRUSTED"
    if not r.privacy_approved:
        return "PRIVACY_NOT_APPROVED"
    if not r.active:
        return "INACTIVE"
    if r.expires_at <= now:
        return "EXPIRED"
    if r.capacity_mbps <= 0:
        return "NO_MEASURED_CAPACITY"
    if r.measured_at > now:
        return "MEASUREMENT_FROM_FUTURE"
    if now - r.measured_at > r.measurement_ttl_seconds:
        return "STALE_MEASUREMENT"
    if not r.upstream_id.strip():
        return "UPSTREAM_ID_MISSING"
    return None


def assess(resources: Iterable[Resource], demand_mbps: float, now: int) -> Assessment:
    if demand_mbps < 0:
        raise ValueError("demand_mbps must be non-negative")

    eligible: list[Resource] = []
    rejected: dict[str, str] = {}
    seen: set[str] = set()

    for resource in resources:
        if resource.resource_id in seen:
            rejected[resource.resource_id] = "DUPLICATE_RESOURCE_ID"
            continue
        seen.add(resource.resource_id)
        reason = rejection_reason(resource, now)
        if reason:
            rejected[resource.resource_id] = reason
        else:
            eligible.append(resource)

    # Do not sum gateways sharing one upstream bottleneck.
    by_upstream: dict[str, float] = {}
    for resource in eligible:
        by_upstream[resource.upstream_id] = max(
            by_upstream.get(resource.upstream_id, 0.0),
            resource.capacity_mbps,
        )
    capacity = sum(by_upstream.values())

    if not eligible:
        status = Status.NO_AUTHORIZED_CAPACITY
    elif capacity >= demand_mbps:
        status = Status.READY
    else:
        status = Status.PARTIAL_CAPACITY

    return Assessment(
        status=status,
        eligible_ids=tuple(sorted(r.resource_id for r in eligible)),
        effective_capacity_mbps=capacity,
        rejected=rejected,
    )
