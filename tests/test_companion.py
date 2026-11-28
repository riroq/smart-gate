import importlib.util
import pathlib
import unittest
spec=importlib.util.spec_from_file_location("companion",pathlib.Path(__file__).resolve().parents[1]/"custom_components"/"smart_gate"/"companion.py")
mod=importlib.util.module_from_spec(spec)
spec.loader.exec_module(mod)

class CompanionTests(unittest.TestCase):
    def test_paired_including_disconnected(self):
        result=mod.paired_options({"paired_devices":["aa:bb:cc:dd:ee:ff (Car)","00:11:22:33:44:55 (Watch)","bad"],"connected_paired_devices":["00:11:22:33:44:55 (Watch)"]})
        self.assertEqual(len(result),2)
        self.assertEqual(result[0],{"mac":"AA:BB:CC:DD:EE:FF","name":"Car","connected":False})
        self.assertTrue(result[1]["connected"])
    def test_no_paired_list(self):
        self.assertEqual(mod.paired_options({"connected_paired_devices":["AA:BB:CC:DD:EE:FF"]}),[])
    def test_validation(self):
        devices=[{"id":"one","trackers":[{"id":"device_tracker.one"}],"bluetooth":[{"id":"sensor.one_bt","paired":[{"mac":"AA:BB:CC:DD:EE:FF"}]}]}]
        self.assertEqual(mod.validate_selection(devices,"one","device_tracker.one","sensor.one_bt","AA:BB:CC:DD:EE:FF"),devices[0])
        for device,tracker,bt,mac in [("two","device_tracker.one","sensor.one_bt","AA:BB:CC:DD:EE:FF"),("one","device_tracker.two","sensor.one_bt","AA:BB:CC:DD:EE:FF"),("one","device_tracker.one","sensor.two_bt","AA:BB:CC:DD:EE:FF"),("one","device_tracker.one","sensor.one_bt","00:11:22:33:44:55")]:
            with self.assertRaises(ValueError): mod.validate_selection(devices,device,tracker,bt,mac)
if __name__=="__main__": unittest.main()
