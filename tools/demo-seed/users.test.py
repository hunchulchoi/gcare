"""Offline checks for the fictional user fixture plan."""
import datetime as dt
import importlib.util
from pathlib import Path
import re
import unittest

spec = importlib.util.spec_from_file_location('users', Path(__file__).with_name('users.py'))
seed = importlib.util.module_from_spec(spec)
spec.loader.exec_module(seed)


class FixturePlanTest(unittest.TestCase):
    def setUp(self):
        self.today = dt.date(2026, 10, 15)
        self.built = seed.plan(self.today)
        self.users = self.built['users']

    def test_accounts_and_consent_mix(self):
        self.assertEqual([user['loginId'] for user in self.users], [f'demo-user-{n:02d}' for n in range(1, 31)])
        self.assertTrue(all(user['displayName'].endswith('(데모)') for user in self.users))
        self.assertTrue(all(user['memberId'] == user['loginId'] for user in self.users))
        states = {code: [user['consents'][code] for user in self.users] for code in ('terms', 'address', 'sensitive', 'voucher-account')}
        self.assertEqual(states['terms'].count('AGREED'), 28)
        self.assertEqual(states['terms'].count('DISAGREED'), 2)
        for code in ('address', 'sensitive', 'voucher-account'):
            self.assertIn('AGREED', states[code])
            self.assertIn('DISAGREED', states[code])

    def test_children_demands_and_schedule(self):
        genders, relations, years, regions, types = set(), set(), set(), set(), set()
        buckets, periods, drafts, completes, multi = set(), set(), 0, 0, 0
        for user in self.users:
            agreed = user['consents']['terms'] == 'AGREED'
            self.assertEqual(bool(user['children']), agreed)
            self.assertEqual(bool(user['demands']), agreed)
            if not agreed:
                continue
            self.assertTrue(1 <= len(user['children']) <= 3)
            self.assertTrue(1 <= len(user['demands']) <= 3)
            for child in user['children']:
                body = child['body']
                genders.add(body['gender'])
                relations.add(body['relation'])
                years.add(body['birthYearMonth'][:4])
                self.assertRegex(body['birthYearMonth'], r'^[0-9]{4}-(0[1-9]|1[0-2])$')
                sensitive = {'allergy', 'medication', 'disabilityDisease', 'notes'} & body.keys()
                if user['consents']['sensitive'] != 'AGREED':
                    self.assertEqual(sensitive, set())
                self.assertTrue(all('(데모)' in body[key] for key in sensitive))
            for demand in user['demands']:
                body = demand['body']
                regions.add(body['regionCode'])
                types.add(body['careType'])
                buckets.add(demand['bucket'])
                periods.add(demand['period'])
                drafts += body['writeStatus'] == 'DRAFT'
                completes += body['writeStatus'] == 'COMPLETE'
                multi += body['multiChildCare'] is True
                if user['consents']['address'] != 'AGREED':
                    self.assertNotIn('addressDetail', body)
                    self.assertEqual(body['writeStatus'], 'DRAFT')
                else:
                    self.assertIn('(데모)', body['addressDetail'])
                    self.assertIn('가상', body['addressDetail'])
                if body['writeStatus'] == 'COMPLETE':
                    self.assertEqual(body['multiChildCare'], len(demand['childIndexes']) >= 2)
                    self.assertLess(body['careStartAt'], body['careEndAt'])
        self.assertEqual(genders, {'M', 'F'})
        self.assertEqual(relations, {'자녀', '손자녀', '조카'})
        self.assertGreaterEqual(len(years), 8)
        self.assertEqual(regions, set(seed.REGIONS))
        self.assertEqual(types, set(seed.TYPES))
        self.assertEqual(buckets, {'past', 'this-week', 'future'})
        self.assertEqual(periods, {'morning', 'afternoon', 'evening'})
        self.assertGreater(drafts, 0)
        self.assertGreater(completes, 0)
        self.assertGreater(multi, 0)

    def test_voucher_and_stable_keys(self):
        eligible = self.built['eligible']
        self.assertEqual(len(eligible), 10)
        self.assertEqual([row['mode'] for row in eligible].count('proof'), 6)
        self.assertEqual([row['mode'] for row in eligible].count('account'), 2)
        self.assertEqual([row['mode'] for row in eligible].count('none'), 2)
        soon = [row for row in eligible if (dt.date.fromisoformat(row['validTo']) - self.today).days <= 21]
        self.assertGreaterEqual(len(soon), 3)
        self.assertTrue(all(dt.date.fromisoformat(row['validTo']) >= self.today for row in eligible))
        self.assertEqual({row['categoryCode'] for row in eligible}, {'stage-general', 'demo-infant', 'demo-sick'})
        formats = {row['format'] for row in self.built['proofs']}
        self.assertEqual(formats, {'png', 'jpeg', 'pdf'})
        self.assertTrue(any(row['tilt'] for row in self.built['proofs']))
        self.assertTrue(all(800 <= row['width'] <= 2000 and 800 <= row['height'] <= 2000 for row in self.built['proofs']))
        self.assertTrue(any(row['width'] > row['height'] for row in self.built['proofs']))
        self.assertTrue(any(row['height'] > row['width'] for row in self.built['proofs']))
        holder = re.compile(r"^[\uac00-\ud7a3]+ 데모$")
        for n in range(1, 9):
            self.assertRegex(seed.holder_name(n), holder)
            self.assertRegex(seed.account_number(n), r'^9000[0-9]{12}$')
        self.assertEqual(seed.stable('01/child/0'), seed.stable('01/child/0'))
        self.assertNotEqual(seed.stable('01/child/0'), seed.stable('02/child/0'))
        self.assertNotIn('010-', str(self.built))


if __name__ == '__main__':
    unittest.main()
