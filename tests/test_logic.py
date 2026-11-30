import importlib.util
import pathlib
import unittest

spec = importlib.util.spec_from_file_location("logic", pathlib.Path(__file__).resolve().parents[1]/"custom_components"/"smart_gate"/"logic.py")
logic = importlib.util.module_from_spec(spec)
spec.loader.exec_module(logic)

class LogicTests(unittest.TestCase):
    def setUp(self):
        self.s = dict(max_age=15,max_accuracy=25,min_speed=3,closed_state="closed",zones_valid=True)
        self.p = dict(enabled=True,locked=True)
        self.data = dict(gps_age_s=0,gps_accuracy=5,speed_kmh=10,bluetooth_connected=True,near_gate=True,near_reset=True,near_home=False)
    def check(self, data=None, elapsed=0, gate="closed", now=100, timer=None):
        return logic.evaluate(self.p,self.data if data is None else data,elapsed,self.s,gate,now,timer)
    def test_countdown_from_server_timer(self):
        d = dict(self.data, near_home=True, bluetooth_connected=False)
        remaining = logic.lock_reset_remaining
        self.assertEqual(remaining(True, True, True, d, (10, 98), 100, 120), 30)
        self.assertEqual(remaining(True, True, True, d, (0, 119), 120, 120), 0)
        self.assertIsNone(remaining(True, True, True, d, (10, 90), 100, 120))
        self.assertIsNone(remaining(False, True, True, d, (10, 98), 100, 120))
        self.assertIsNone(remaining(True, False, True, d, (10, 98), 100, 120))
        self.assertIsNone(remaining(True, True, False, d, (10, 98), 100, 120))
        self.assertIsNone(remaining(True, True, True, dict(d, bluetooth_connected=True), (10, 98), 100, 120))
        self.assertIsNone(remaining(True, True, True, dict(d, near_home=False), (10, 98), 100, 120))

    def test_locked_initially(self):
        self.assertFalse(self.check()[2]["open_requested"])
    def test_outside_and_reenter(self):
        self.assertFalse(self.check(dict(self.data,near_gate=False,near_reset=False))[0])
        self.p["locked"]=False
        locked, _, diag=self.check()
        self.assertTrue(locked and diag["open_requested"])
        self.p["locked"]=locked
        self.assertFalse(self.check()[2]["open_requested"])
    def test_no_action_when_invalid(self):
        self.p["locked"]=False
        for data in [dict(self.data,gps_accuracy=30),dict(self.data,gps_age_s=16),dict(self.data,speed_kmh=2),dict(self.data,bluetooth_connected=False),dict(self.data,near_gate=False),dict(self.data,near_reset=None)]:
            self.assertFalse(self.check(data)[2]["open_requested"])
        self.assertFalse(self.check(gate="open")[2]["open_requested"])
        self.assertFalse(self.check(elapsed=16)[2]["open_requested"])
    def test_two_minute_reset(self):
        d=dict(self.data,near_home=True,bluetooth_connected=False)
        timer=None
        for t in range(100,221,2):
            locked,timer,_=self.check(d,now=t,timer=timer)
            self.assertEqual(locked,t<220)
    def test_gap_restarts_timer(self):
        d=dict(self.data,near_home=True,bluetooth_connected=False)
        locked,_,_=self.check(d,now=300,timer=(100,110))
        self.assertTrue(locked)
    def test_individual(self):
        p2=dict(enabled=True,locked=False)
        self.assertTrue(logic.evaluate(p2,self.data,0,self.s,"closed",100,None)[2]["open_requested"])
        self.assertFalse(self.check()[2]["open_requested"])
    def test_bt(self):
        self.assertTrue(logic.bluetooth_connected("1",["aa:bb:cc:dd:ee:ff (Auto)"],"AA:BB:CC:DD:EE:FF"))
        self.assertFalse(logic.bluetooth_connected("0",[],"AA:BB:CC:DD:EE:FF"))
        self.assertIsNone(logic.bluetooth_connected("unknown",[],"AA:BB:CC:DD:EE:FF"))

if __name__=="__main__": unittest.main()
