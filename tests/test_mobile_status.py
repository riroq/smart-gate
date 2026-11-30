import importlib.util
from pathlib import Path
import unittest
spec = importlib.util.spec_from_file_location("smart_gate_protocol", Path(__file__).resolve().parents[1] / "custom_components/smart_gate/protocol.py")
p = importlib.util.module_from_spec(spec)
spec.loader.exec_module(p)
class MobileStatusTest(unittest.TestCase):
    def test_private_status(self):
        data = p.mobile_status_payload({"name":"A","hash":"secret","locked":False},{"automation_enabled":True},"closed",False,{"checks":{"near_gate":True,"latitude":54},"reason":"OK"},True,1)
        self.assertEqual(data["gate_status"],"closed")
        self.assertTrue(data["app_can_actuate"])
        self.assertEqual(data["api_version"],4)
        self.assertFalse(data["test_mode"])
        self.assertEqual(data["checks"],{"near_gate":True})
        self.assertNotIn("hash",data)
        self.assertNotIn("latitude",data)
    def test_stale_status(self):
        data=p.mobile_status_payload({},{},"invalid",True,{"checks":{"near_gate":True}},False,1)
        self.assertEqual(data["gate_status"],"unknown")
        self.assertEqual(data["checks"],{})
        self.assertTrue(data["locked"])
        self.assertTrue(data["global_blocked"])
