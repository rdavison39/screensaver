import importlib.util
from pathlib import Path
import unittest
from unittest.mock import Mock, patch

ROOT = Path(__file__).resolve().parents[2]
SPEC = importlib.util.spec_from_file_location("activate_phase_e", ROOT / "scripts" / "activate-phase-e.py")
ACTIVATE = importlib.util.module_from_spec(SPEC)
with patch.dict("sys.modules", {"pwd": Mock()}):
    SPEC.loader.exec_module(ACTIVATE)


class PhaseEActivationTests(unittest.TestCase):
    def test_compose_persistence_edits_only_the_guarded_service(self):
        initial = ("services:\n  immich-server:\n    restart: always # comment\n"
                   "    image: unchanged\n  redis:\n    restart: always\n")
        desired = initial.replace("always # comment", '"no" # comment')
        self.assertEqual(ACTIVATE.compose_candidate(initial), desired)

    def test_compose_validation_refuses_ambiguous_or_wrong_source(self):
        block = "  immich-server:\n    restart: always\n"
        for original in ("services:\n", "services:\n" + block * 2,
                         "services:\n" + block.replace("always", '"no"')):
            with self.subTest(original=original), self.assertRaises(ValueError):
                ACTIVATE.compose_candidate(original)
