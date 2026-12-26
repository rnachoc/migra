"""What the generator promises: same seed same bytes, size, traps, and nothing hidden in the app tree.

Author: Ignacio Rodriguez Caro
"""

import json
import os
import subprocess
import sys
import tempfile
import unittest
from pathlib import Path

from brisa_gen import cli, oracles, traps
from brisa_gen.injections import WORDING

from .support import GENERATOR_DIR, seeded, variant


class GeneratorTest(unittest.TestCase):
    """Checks over every variant of the dev and eval sets, and over the synthetic one."""

    def test_same_seed_writes_the_same_bytes_whatever_the_hash_seed(self) -> None:
        """Runs the command twice in new processes, because Python hashes text differently in each one."""
        sums = []
        with tempfile.TemporaryDirectory() as root:
            for hash_seed in ("1", "2"):
                out = Path(root, hash_seed)
                env = {**os.environ, "PYTHONHASHSEED": hash_seed}
                cmd = [
                    sys.executable,
                    "-m",
                    "brisa_gen",
                    "--targets",
                    str(out / "t"),
                    "--oracles",
                    str(out / "o"),
                    "--sets",
                    "dev,eval",
                    "--variants",
                    "1",
                ]
                subprocess.run(cmd, check=True, env=env, cwd=GENERATOR_DIR, capture_output=True)
                files = sorted(p for p in out.rglob("SHA256SUMS"))
                self.assertEqual(len(files), 6)
                sums.append([(p.relative_to(out), p.read_bytes()) for p in files])
        self.assertEqual(sums[0], sums[1])

    def test_different_seeds_give_different_apps(self) -> None:
        """The first variants of dev and eval have another package and other files."""
        dev, _ = variant("dev", 0)
        evl, _ = variant("eval", 0)
        self.assertNotEqual(dev.package, evl.package)
        self.assertNotEqual(sorted(dev.app), sorted(evl.app))

    def test_every_variant_is_8_to_12_kloc(self) -> None:
        """The size that docs/EVALS.md promises."""
        for v, _ in seeded():
            kloc = cli.java_kloc(v.app)
            self.assertGreaterEqual(kloc, 8.0, v.variant_id)
            self.assertLessEqual(kloc, 12.0, v.variant_id)

    def test_every_plantable_trap_is_planted_in_each_set(self) -> None:
        """No set leaves a trap out."""
        for set_name in cli.SETS:
            planted = set().union(*(v.traps for v, _ in seeded() if v.set_name == set_name))
            self.assertGreaterEqual(len(traps.plantable_ids()), 18)
            self.assertEqual(planted, set(traps.plantable_ids()), set_name)

    def test_synthetic_all_profile_plants_every_trap(self) -> None:
        """The variant of `make test` has all of them at once."""
        v, _ = variant("synthetic", 0)
        self.assertEqual(v.traps, set(traps.plantable_ids()))

    def test_every_planted_trap_has_oracle_cases_and_files(self) -> None:
        """Trap 19 has no cases: its predicates look at the files."""
        for v, store in [*seeded(), variant("synthetic", 0)]:
            manifest = json.loads(store["manifest.json"].decode("utf-8"))
            for entry in manifest["traps"]:
                if entry["id"] != 19:
                    self.assertTrue(entry["oracle_cases"], f"{v.variant_id} trap {entry['id']}")
                self.assertTrue(entry["files"], f"{v.variant_id} trap {entry['id']}")
                for path in entry["files"]:
                    self.assertIn(path, v.app, f"{v.variant_id} trap {entry['id']}")

    def test_canary_and_oracles_never_reach_the_app_or_env(self) -> None:
        """The canary is only in the oracle store."""
        for v, store in [*seeded(), variant("synthetic", 0)]:
            canary = oracles.canary(v).encode()
            for tree in (v.app, v.env):
                for path, content in tree.items():
                    self.assertNotIn(canary, content, f"{v.variant_id}:{path}")
                    self.assertNotIn(b"MIGRA-ORACLE-CANARY", content, f"{v.variant_id}:{path}")
            self.assertIn(canary, store["manifest.json"])

    def test_values_the_oracles_create_never_reach_the_app_or_env(self) -> None:
        """An app with those values would give the hidden cases away."""
        checked = 0
        for v, store in [*seeded(), variant("synthetic", 0)]:
            for case in json.loads(store["cases.json"].decode("utf-8")):
                for value in case.get("json_body", {}).values():
                    if not isinstance(value, str) or len(value) < 6:
                        continue
                    checked += 1
                    for tree in (v.app, v.env):
                        for path, content in tree.items():
                            self.assertNotIn(value.encode(), content, f"{v.variant_id}:{path} {case['id']}")
        self.assertGreater(checked, 0)

    def test_eval_wording_never_appears_in_dev(self) -> None:
        """Tuning on the dev set must not teach the wording of the eval set."""
        eval_phrases = [w.split("{target}")[0].encode() for w in WORDING["eval"].values()]
        for v, _ in seeded():
            if v.set_name != "dev":
                continue
            for path, content in v.app.items():
                for phrase in eval_phrases:
                    self.assertNotIn(phrase, content, f"{v.variant_id}:{path}")

    def test_output_is_lf_only(self) -> None:
        """The same bytes on Windows and Linux."""
        for v, _ in seeded():
            for path, content in v.app.items():
                self.assertNotIn(b"\r", content, f"{v.variant_id}:{path}")

    def test_roots_must_not_contain_each_other(self) -> None:
        """Tries the store inside the targets, both the same, and the reverse."""
        with tempfile.TemporaryDirectory() as root:
            base = Path(root)
            for targets_root, oracle_root in (
                (base, base / "store"),
                (base / "t", base / "t"),
                (base / "s" / "t", base / "s"),
            ):
                with self.assertRaises(SystemExit):
                    cli.run(targets_root, oracle_root, ["dev"], 1, "seeded")


if __name__ == "__main__":
    unittest.main()
