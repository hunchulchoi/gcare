"""Offline acceptance checks for fictional caregiver fixture planning."""
import importlib.util
from pathlib import Path
import unittest
import sys
sys.dont_write_bytecode = True
spec = importlib.util.spec_from_file_location('caregivers', Path(__file__).with_name('caregivers.py'))
seed = importlib.util.module_from_spec(spec)
spec.loader.exec_module(seed)

class FixturePlanTest(unittest.TestCase):
    def test_diversity_and_fictional_boundary(self):
        profiles = [seed.profile(i) for i in range(1, 21)]
        self.assertEqual(len({p['gender'] for p in profiles}), 2)
        self.assertEqual(len({r for p in profiles for r in p['regionCodes']}), 8)
        self.assertEqual(len({t for p in profiles for t in p['careTypes']}), 5)
        self.assertEqual(min(p['desiredHourlyRate'] for p in profiles), 12000)
        self.assertEqual(max(p['desiredHourlyRate'] for p in profiles), 25000)
        self.assertTrue(all('(데모)' in p['selfIntroduction'] for p in profiles))
        self.assertTrue(all(not {'phone', 'address', 'accountNumber'} & p.keys() for p in profiles))

    def test_stable_keys_and_review_distribution(self):
        self.assertEqual(seed.stable('01/QUALIFICATION'), seed.stable('01/QUALIFICATION'))
        self.assertNotEqual(seed.stable('01/QUALIFICATION'), seed.stable('02/QUALIFICATION'))
        from collections import Counter
        self.assertEqual(Counter(seed.outcome(i) for i in range(1, 21)),
                         {'APPROVE': 15, 'SUPPLEMENT': 2, 'REJECT': 1, None: 2})

if __name__ == '__main__':
    unittest.main()
