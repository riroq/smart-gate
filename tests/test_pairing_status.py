import importlib.util
from pathlib import Path
import unittest

spec = importlib.util.spec_from_file_location("smart_gate_protocol", Path(__file__).resolve().parents[1] / "custom_components/smart_gate/protocol.py")
protocol = importlib.util.module_from_spec(spec)
spec.loader.exec_module(protocol)

class PairingStatusTest(unittest.TestCase):
    def test_lifecycle(self):
        i = "a" * 32
        phones = {i: {"source": "app", "enabled": True, "hash": protocol.digest("secret")}}
        self.assertEqual(protocol.pairing_status(phones, i, "secret"), "active")
        self.assertEqual(protocol.pairing_status(phones, i, "wrong"), "invalid")
        phones[i]["enabled"] = False
        self.assertEqual(protocol.pairing_status(phones, i, "secret"), "blocked")
        self.assertEqual(protocol.pairing_status(phones, i, "wrong"), "invalid")
        del phones[i]
        self.assertEqual(protocol.pairing_status(phones, i, "secret"), "invalid")

    def test_non_app(self):
        i = "a" * 32
        self.assertEqual(protocol.pairing_status({i: {"source": "companion", "enabled": True}}, i, "secret"), "invalid")

if __name__ == "__main__":
    unittest.main()
