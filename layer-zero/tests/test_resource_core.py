import sys
import unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
from resource_core import Resource, Status, assess


NOW = 1_800_000_000


def resource(resource_id="gw-1", **changes):
    values = dict(
        resource_id=resource_id, upstream_id="isp-a", capacity_mbps=10.0,
        authorized=True, consented=True, trusted=True, privacy_approved=True,
        active=True, expires_at=NOW + 600, measured_at=NOW,
        measurement_ttl_seconds=120,
    )
    values.update(changes)
    return Resource(**values)


class AdmissionTests(unittest.TestCase):
    def test_valid_resource_meets_demand(self):
        result = assess([resource()], 5, NOW)
        self.assertEqual(result.status, Status.READY)
        self.assertEqual(result.effective_capacity_mbps, 10)

    def test_no_resources(self):
        self.assertEqual(assess([], 1, NOW).status, Status.NO_AUTHORIZED_CAPACITY)

    def test_unauthorized_is_rejected(self):
        result = assess([resource(authorized=False)], 1, NOW)
        self.assertEqual(result.rejected["gw-1"], "NOT_AUTHORIZED")
        self.assertEqual(result.status, Status.NO_AUTHORIZED_CAPACITY)

    def test_missing_consent_is_rejected(self):
        self.assertEqual(assess([resource(consented=False)], 1, NOW).rejected["gw-1"], "CONSENT_MISSING")

    def test_untrusted_is_rejected(self):
        self.assertEqual(assess([resource(trusted=False)], 1, NOW).rejected["gw-1"], "UNTRUSTED")

    def test_privacy_gate(self):
        self.assertEqual(assess([resource(privacy_approved=False)], 1, NOW).rejected["gw-1"], "PRIVACY_NOT_APPROVED")

    def test_inactive_is_rejected(self):
        self.assertEqual(assess([resource(active=False)], 1, NOW).rejected["gw-1"], "INACTIVE")

    def test_expired_is_rejected(self):
        self.assertEqual(assess([resource(expires_at=NOW)], 1, NOW).rejected["gw-1"], "EXPIRED")

    def test_stale_measurement_is_rejected(self):
        self.assertEqual(assess([resource(measured_at=NOW-121)], 1, NOW).rejected["gw-1"], "STALE_MEASUREMENT")

    def test_future_measurement_is_rejected(self):
        self.assertEqual(assess([resource(measured_at=NOW+1)], 1, NOW).rejected["gw-1"], "MEASUREMENT_FROM_FUTURE")

    def test_zero_capacity_is_rejected(self):
        self.assertEqual(assess([resource(capacity_mbps=0)], 1, NOW).rejected["gw-1"], "INVALID_CAPACITY")

    def test_non_finite_capacity_is_rejected(self):
        for capacity in (float("nan"), float("inf"), float("-inf")):
            with self.subTest(capacity=capacity):
                self.assertEqual(assess([resource(capacity_mbps=capacity)], 1, NOW).rejected["gw-1"], "INVALID_CAPACITY")

    def test_non_finite_demand_is_rejected(self):
        for demand in (float("nan"), float("inf"), float("-inf")):
            with self.subTest(demand=demand), self.assertRaises(ValueError):
                assess([resource()], demand, NOW)

    def test_negative_demand_rejected(self):
        with self.assertRaises(ValueError):
            assess([resource()], -1, NOW)

    def test_partial_capacity(self):
        self.assertEqual(assess([resource()], 20, NOW).status, Status.PARTIAL_CAPACITY)

    def test_independent_upstreams_are_summed(self):
        result = assess([resource(), resource("gw-2", upstream_id="isp-b", capacity_mbps=7)], 16, NOW)
        self.assertEqual(result.effective_capacity_mbps, 17)
        self.assertEqual(result.status, Status.READY)

    def test_shared_upstream_is_not_double_counted(self):
        result = assess([resource(capacity_mbps=10), resource("gw-2", capacity_mbps=8)], 11, NOW)
        self.assertEqual(result.effective_capacity_mbps, 10)
        self.assertEqual(result.status, Status.PARTIAL_CAPACITY)

    def test_all_duplicate_ids_are_rejected(self):
        result = assess([resource(), resource(capacity_mbps=99)], 1, NOW)
        self.assertEqual(result.rejected["gw-1"], "DUPLICATE_RESOURCE_ID")
        self.assertEqual(result.eligible_ids, ())
        self.assertEqual(result.effective_capacity_mbps, 0)

    def test_missing_resource_id_is_rejected(self):
        result = assess([resource(resource_id=" ")], 1, NOW)
        self.assertEqual(result.rejected["<invalid-resource-0>"], "RESOURCE_ID_MISSING")

    def test_missing_upstream_identity_is_rejected(self):
        self.assertEqual(assess([resource(upstream_id=" ")], 1, NOW).rejected["gw-1"], "UPSTREAM_ID_MISSING")

    def test_negative_measurement_ttl_is_rejected(self):
        self.assertEqual(assess([resource(measurement_ttl_seconds=-1)], 1, NOW).rejected["gw-1"], "INVALID_MEASUREMENT_TTL")

    def test_exact_capacity_is_ready(self):
        self.assertEqual(assess([resource()], 10, NOW).status, Status.READY)

    def test_all_invalid_sources_return_no_capacity(self):
        result = assess([resource(authorized=False), resource("gw-2", active=False)], 1, NOW)
        self.assertEqual(result.status, Status.NO_AUTHORIZED_CAPACITY)
        self.assertEqual(result.effective_capacity_mbps, 0)

    def test_eligible_ids_are_stable(self):
        result = assess([resource("z"), resource("a", upstream_id="isp-b")], 1, NOW)
        self.assertEqual(result.eligible_ids, ("a", "z"))


if __name__ == "__main__":
    unittest.main()
