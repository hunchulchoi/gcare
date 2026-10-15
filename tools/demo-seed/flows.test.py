"""Offline acceptance checks for match & usage flows fixture planning."""
import importlib.util
from pathlib import Path
import unittest
import sys

sys.dont_write_bytecode = True
spec = importlib.util.spec_from_file_location('flows', Path(__file__).with_name('flows.py'))
flows = importlib.util.module_from_spec(spec)
spec.loader.exec_module(flows)

img_spec = importlib.util.spec_from_file_location('flows_images', Path(__file__).with_name('flows_images.py'))
flows_images = importlib.util.module_from_spec(img_spec)
img_spec.loader.exec_module(flows_images)


class FlowsFixtureTest(unittest.TestCase):
    def test_stable_uuid_determinism(self):
        id1 = flows.generate_uuid("test-entity-1")
        id2 = flows.generate_uuid("test-entity-1")
        id3 = flows.generate_uuid("test-entity-2")
        self.assertEqual(id1, id2)
        self.assertNotEqual(id1, id3)
        self.assertRegex(id1, r'^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$')

    def test_generated_assets(self):
        assets_dir = flows.ASSETS_DIR
        self.assertTrue(assets_dir.exists(), f"Assets directory {assets_dir} must exist")
        files = list(assets_dir.glob('*'))
        self.assertGreaterEqual(len(files), 15)
        self.assertLessEqual(len(files), 25)

        exts = {f.suffix.lower() for f in files}
        self.assertTrue({'.png', '.jpg', '.pdf'}.issubset(exts), f"Must have mix of PNG, JPG, PDF: {exts}")

        for f in files:
            self.assertGreater(f.stat().st_size, 1000, f"File {f.name} is too small or empty")


if __name__ == '__main__':
    unittest.main()
