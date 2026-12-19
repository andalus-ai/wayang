"""Unit tests for deterministic WEM catalog rendering (Python standard library only)."""
import unittest

import generate_catalogs


class GenerateCatalogsTest(unittest.TestCase):
    def setUp(self):
        self.registry = {
            "codes": {
                "WYG-ZZZZ-002": {
                    "category": "INTERNAL", "defaultSeverity": "ERROR",
                    "defaultRetryable": False, "defaultHttpStatus": 500,
                    "messageKey": "errors.sample.second", "status": "ACTIVE",
                    "owner": "Wayang Test",
                },
                "WYG-AUTH-001": {
                    "category": "AUTHENTICATION", "defaultSeverity": "WARNING",
                    "defaultRetryable": False, "defaultHttpStatus": 401,
                    "messageKey": "errors.sample.first", "status": "ACTIVE",
                    "owner": "Wayang Test",
                },
            }
        }

    def test_java_output_is_deterministic_and_sorted(self):
        first = generate_catalogs.render_java(self.registry)
        reordered = {"codes": dict(reversed(list(self.registry["codes"].items())))}
        second = generate_catalogs.render_java(reordered)
        self.assertEqual(first, second)
        self.assertLess(first.index("WYG-AUTH-001"), first.index("WYG-ZZZZ-002"))

    def test_dart_output_contains_catalog_metadata(self):
        output = generate_catalogs.render_dart(self.registry)
        self.assertIn('"WYG-AUTH-001"', output)
        self.assertIn('defaultHttpStatus: 401', output)
        self.assertIn('messageKey: "errors.sample.first"', output)
        self.assertLess(output.index('"WYG-AUTH-001"'), output.index('"WYG-ZZZZ-002"'))


if __name__ == "__main__":
    unittest.main()
