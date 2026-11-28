"""Standalone unit tests: python -m unittest discover -s tests -v."""
import json
import pathlib
import sys
import types
import unittest

root = pathlib.Path(__file__).resolve().parents[1] / 'custom_components' / 'smart_gate'
pkg = types.ModuleType('sg_test'); pkg.__path__ = [str(root)]; sys.modules[pkg.__name__] = pkg
from sg_test.pairing import issue, consume, normalize_code, revoke, PairLimiter, DURATIONS
from sg_test.protocol import digest, validate_report

class PairTests(unittest.TestCase):
    def test_format_and_one_use(self):
        p = {}; code, item = issue(p, 'Telefon', 3600, 100)
        self.assertRegex(code, r'^\d{4}-\d{4}-\d{4}$')
        self.assertNotIn(code, json.dumps(p))
        self.assertIn(digest(normalize_code(code)), p)
        self.assertEqual(consume(p, code.replace('-', ' '), 101), item)
        self.assertIsNone(consume(p, code, 102))

    def test_durations_and_expiry(self):
        for duration in DURATIONS:
            p = {}; code, item = issue(p, 'Telefon', duration, 100)
            self.assertEqual(item['expires'], 100 + duration)
            self.assertIsNone(consume(p, code, 100 + duration))
        with self.assertRaises(ValueError): issue({}, 'Telefon', 1, 100)

    def test_restart_and_revoke(self):
        p = {}; code, item = issue(p, 'Telefon', 86400, 100)
        p = json.loads(json.dumps(p))
        self.assertTrue(revoke(p, item['id']))
        self.assertFalse(revoke(p, item['id']))
        self.assertIsNone(consume(p, code, 101))
        code, item = issue(p, 'Telefon', 86400, 100)
        self.assertEqual(consume(json.loads(json.dumps(p)), code, 110), item)

    def test_bad_code(self):
        for code in [None, 1234, '1'*11, '1'*13, 'a'*12, '１'*12, '1'*100]:
            with self.assertRaises(ValueError): normalize_code(code)
        self.assertEqual(normalize_code('0000-1234-5678'), '000012345678')

    def test_pending_cap(self):
        p = {}
        for _ in range(20): issue(p, 'Telefon', 300, 100)
        with self.assertRaises(ValueError): issue(p, 'Telefon', 300, 101)
        issue(p, 'Telefon', 300, 401)
        self.assertEqual(len(p), 1)

    def test_rate_limits(self):
        l = PairLimiter()
        for _ in range(5): self.assertTrue(l.allow('one', 100))
        self.assertFalse(l.allow('one', 100))
        for i in range(15): self.assertTrue(l.allow(str(i), 100))
        self.assertFalse(l.allow('new', 100))
        self.assertTrue(l.allow('one', 160))

    def test_private_report(self):
        old = {"bluetooth_connected":True,"near_gate":False,"moving":True}
        self.assertEqual(validate_report(old),old)
        new = dict(old,near_reset=True,near_home=False)
        self.assertEqual(validate_report(new),new)
        with self.assertRaises(ValueError): validate_report(dict(old,latitude=54))
        with self.assertRaises(ValueError): validate_report(dict(old,near_reset=1))

if __name__ == '__main__': unittest.main()
