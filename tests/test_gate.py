import importlib.util
import pathlib
import unittest

def load(name):
    path = pathlib.Path(__file__).resolve().parents[1]/"custom_components"/"smart_gate"/(name+".py")
    spec = importlib.util.spec_from_file_location(name,path)
    mod = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(mod)
    return mod

gate = load("gate")
logic = load("logic")

class GateTests(unittest.TestCase):
    def setUp(self):
        self.s = dict(gate.DEFAULTS,sensor_1="binary_sensor.a",sensor_2="binary_sensor.b")
    def test_live_migration_disarms_and_preserves_guard_data(self):
        settings = dict(self.s, test_mode=True, automation_enabled=True)
        phones = {"a":{"locked":False,"enabled":True,"hash":"keep"}}
        self.assertTrue(gate.migrate_live_settings(settings, phones))
        self.assertFalse(settings["automation_enabled"])
        self.assertNotIn("test_mode", settings)
        self.assertTrue(phones["a"]["locked"])
        self.assertEqual(phones["a"]["hash"],"keep")
        settings["automation_enabled"] = True
        self.assertFalse(gate.migrate_live_settings(settings, phones))
        self.assertTrue(settings["automation_enabled"])
        settings["test_mode"] = False
        self.assertTrue(gate.migrate_live_settings(settings, phones))
        self.assertFalse(settings["automation_enabled"])

    def test_dispatch_rechecks_freshness_and_gate(self):
        ready = gate.impulse_ready
        self.assertTrue(ready("button.gate","2026-01-01","closed",[],2,1,15))
        for target,state,pos,samples,age,elapsed in [
            ("switch.gate","on","closed",[],2,1),("button.gate","unknown","closed",[],2,1),
            ("button.gate","unavailable","closed",[],2,1),("button.gate","on","middle",[],2,1),
            ("button.gate","on","closed",["middle"],2,1),("button.gate","on","closed",[],14,2),
            ("button.gate","on","closed",[],None,1)]:
            self.assertFalse(ready(target,state,pos,samples,age,elapsed,15))

    def test_configurable_mapping(self):
        self.assertEqual(gate.position(self.s,"off","off"),"closed")
        self.assertEqual(gate.position(self.s,"off","on"),"middle")
        self.assertEqual(gate.position(self.s,"on","on"),"open")
        self.assertEqual(gate.position(self.s,"on","off"),"unknown")
        self.assertEqual(gate.position(dict(self.s,position_middle="on/off"),"on","off"),"middle")
        self.assertFalse(gate.valid_mapping(dict(self.s,position_middle="off/off")))
        self.assertFalse(gate.valid_mapping(dict(self.s,sensor_2=self.s["sensor_1"])))
    def test_direction_and_reopening(self):
        g=gate.GateState()
        self.assertEqual([g.observe(p) for p in ("closed","middle","middle","open","middle","open","middle","closed")],
                         ["closed","opening","opening","open","closing","open","closing","closed"])
    def test_unavailable(self):
        self.assertEqual(gate.position(self.s,"off","unavailable"),"unavailable")
        self.assertEqual(gate.position(self.s,"unknown","off"),"unknown")
        g=gate.GateState()
        self.assertEqual(g.observe("middle"),"unknown")
        g.observe("closed")
        g.observe("middle")
        g.observe("unavailable")
        self.assertEqual(g.last_valid,"middle")
        self.assertEqual(g.observe("middle"),"unknown")
        self.assertEqual(g.observe("closed"),"closed")
    def test_guard_no_duplicate_and_cycle(self):
        g=gate.new_guard("1","User",100)
        g,event=gate.guard_step(g,"closed",105)
        self.assertEqual(g["phase"],"waiting")
        self.assertIsNone(event)
        g,event=gate.guard_step(g,"middle",106)
        self.assertEqual(g["phase"],"active")
        for p in ("open","middle","unavailable","open","middle"):
            g,event=gate.guard_step(g,p,108)
            self.assertTrue(g)
        self.assertEqual(gate.guard_step(g,"closed",150,True),({},"cycle_finished"))
    def test_no_response_and_restart(self):
        g=gate.new_guard("1","User",100)
        g,event=gate.guard_step(g,"closed",110,True)
        self.assertEqual(event,"no_response")
        self.assertTrue(g)
        g,event=gate.guard_step(g,"closed",150,True)
        self.assertIsNone(event)
        g,event=gate.guard_step(g,"open",151)
        self.assertEqual(g["phase"],"active")
        self.assertTrue(gate.guard_step(g,"closed",180,False)[0])
    def test_retention(self):
        self.assertEqual(gate.prune_history([{"time":1},{"time":900000}],900001,7),[{"time":900000}])
    def test_global_and_maintenance_blocks(self):
        s=dict(max_age=15,max_accuracy=25,min_speed=3,closed_state="closed",zones_valid=True)
        p=dict(enabled=True,locked=False)
        d=dict(gps_age_s=0,gps_accuracy=5,speed_kmh=10,bluetooth_connected=True,near_gate=True,near_reset=True,near_home=False)
        for extra in (dict(global_blocked=True),dict(automation_enabled=False)):
            locked,_,diag=logic.evaluate(p,d,0,dict(s,**extra),"closed",100,None)
            self.assertFalse(locked)
            self.assertFalse(diag["open_requested"])
        self.assertTrue(logic.evaluate(p,d,0,s,"closed",100,None)[2]["open_requested"])
    def test_parking_reset_without_fresh_gps(self):
        s=dict(max_age=15,max_accuracy=25,min_speed=3,closed_state="closed",zones_valid=True,bt_reset_seconds=10)
        p=dict(enabled=True,locked=True)
        d=dict(gps_age_s=300,gps_accuracy=5,speed_kmh=0,bluetooth_connected=False,near_gate=True,near_reset=True,near_home=True)
        timer=None
        for now in range(100,111,2):
            locked,timer,diag=logic.evaluate(p,d,0,s,"closed",now,timer)
            self.assertEqual(locked,now<110)
            self.assertFalse(diag["open_requested"])
        d["bluetooth_connected"]=True
        self.assertFalse(logic.evaluate(dict(p,locked=False),d,0,s,"closed",111,None)[2]["open_requested"])

if __name__=="__main__":
    unittest.main()
