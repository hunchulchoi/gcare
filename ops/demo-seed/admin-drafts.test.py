#!/usr/bin/env python3
"""Offline checks: rows satisfy the server validation rules and a second run writes nothing."""
import importlib.util
from pathlib import Path
import re
import unittest

spec = importlib.util.spec_from_file_location('admin_drafts', Path(__file__).with_name('admin-drafts.py'))
drafts = importlib.util.module_from_spec(spec)
spec.loader.exec_module(drafts)


class FakeResponse:
    def __init__(self, status):
        self.status_code = status


class FakeApp:
    def __init__(self):
        self.stored = set()
        self.puts = 0

    def request(self, method, path, **kwargs):
        if method == 'GET':
            return FakeResponse(200 if path in self.stored else 404)
        self.stored.add(path)
        self.puts += 1
        return FakeResponse(200)


class AdminDraftSeed(unittest.TestCase):
    def test_review_categories_follow_server_rules(self):
        codes = [row[0] for row in drafts.REVIEW_CATEGORIES]
        self.assertEqual(len(codes), len(set(codes)))
        for code, name, target in drafts.REVIEW_CATEGORIES:
            self.assertRegex(code, r'^[A-Za-z0-9_-]{1,64}$')
            self.assertTrue(0 < len(name) <= 128 and name == name.strip() and name.endswith('(데모)'))
            self.assertIn(target, ('PROFILE', 'CREDENTIAL', 'OTHER'))

    def test_templates_follow_server_rules(self):
        keys = [(t['code'], t['version']) for t in drafts.TEMPLATES]
        self.assertEqual(len(keys), len(set(keys)))
        for item in drafts.TEMPLATES:
            self.assertRegex(item['code'], r'^[A-Za-z0-9_-]{1,64}$')
            self.assertIn(item['channel'], ('ALIMTALK', 'SMS'))
            self.assertEqual(item['eventKind'], 'REVIEW_ITEM_DECIDED')
            self.assertTrue(0 < len(item['name']) <= 128 and item['name'] == item['name'].strip() and '(데모)' in item['name'])
            self.assertTrue(0 < len(item['body']) <= 4000)
            self.assertIn('시연용', item['body'])

    def test_second_run_writes_nothing(self):
        app = FakeApp()
        first = drafts.seed(app)
        self.assertEqual(app.puts, len(drafts.REVIEW_CATEGORIES) + len(drafts.TEMPLATES))
        second = drafts.seed(app)
        self.assertEqual(app.puts, len(drafts.REVIEW_CATEGORIES) + len(drafts.TEMPLATES))
        self.assertTrue(all(state == 'kept' for rows in second.values() for state in rows.values()))
        self.assertTrue(all(state == 'saved' for rows in first.values() for state in rows.values()))


if __name__ == '__main__':
    unittest.main()
