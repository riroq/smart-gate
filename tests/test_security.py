import pathlib
import sys
import types
import unittest
import json
root = pathlib.Path(__file__).resolve().parents[1] / "custom_components" / "smart_gate"
pkg = types.ModuleType("sg_secure_test"); pkg.__path__=[str(root)]; sys.modules[pkg.__name__]=pkg
from sg_secure_test.security import InviteVault, ReportSession, revision
from sg_secure_test.pairing import issue, consume, reveal, replace_code, prune, normalize_code
from sg_secure_test.protocol import digest

class SecurityTests(unittest.TestCase):
    def setUp(self):
        self.key=InviteVault.generate_key()
        self.v=InviteVault(self.key)
    def test_recovery_after_restart(self):
        p={}; code,item=issue(p,"one",3600,100,vault=self.v)
        raw=json.dumps(p)
        self.assertNotIn(normalize_code(code),raw)
        self.assertNotIn(digest(normalize_code(code)),p)
        p=json.loads(raw); v=InviteVault(self.key)
        self.assertEqual(reveal(p,item["id"],v,101)[0],code)
        self.assertEqual(consume(p,code,102,vault=v)["name"],"one")
        self.assertIsNone(consume(p,code,103,vault=v))
        with self.assertRaises(ValueError): reveal(p,item["id"],v,103)
    def test_legacy_and_replace(self):
        p={}; old,item=issue(p,"old",3600,100)
        with self.assertRaises(ValueError): reveal(p,item["id"],self.v,101)
        code,new=replace_code(p,item["id"],self.v,101)
        self.assertEqual(new["expires"],item["expires"])
        self.assertIsNone(consume(p,old,102,vault=self.v))
        self.assertEqual(consume(p,code,103,vault=self.v)["name"],"old")
        old,item=issue(p,"legacy",300,100)
        self.assertEqual(consume(p,old,101,vault=self.v),item)
    def test_expiry_and_wrong_key(self):
        p={}; code,item=issue(p,"one",300,100,vault=self.v)
        with self.assertRaises(ValueError): reveal(p,item["id"],InviteVault(InviteVault.generate_key()),101)
        self.assertTrue(prune(p,400)); self.assertEqual(p,{})
    def test_replay_and_stale(self):
        s=ReportSession(); r=revision({"interval":2})
        e={"session":s.id,"sequence":1,"sent_at":100,"config_revision":r}
        self.assertIsNone(s.check(e,r,100,20,15))
        s.accept(1,20)
        self.assertEqual(s.check(e,r,101,21,15),"replay")
        e["sequence"]=2
        self.assertEqual(s.check(e,r,101,20.1,15),"rate_limited")
        self.assertEqual(s.check(e,r,116,36,15),"stale")
        self.assertEqual(s.check(e,revision({"interval":1}),101,21,15),"config_changed")
        self.assertEqual(ReportSession().check(e,r,101,21,15),"session_required")
        self.assertIsNone(s.check(e,r,101,21,15))
        self.assertEqual(s.check(dict(e,session="ż"),r,101,21,15),"session_required")
        self.assertEqual(s.check(dict(e,sent_at=10**1000),r,101,21,15),"stale")
    def test_revision_stable(self):
        self.assertEqual(revision({"a":1,"b":2}),revision({"b":2,"a":1}))

if __name__ == "__main__": unittest.main()
