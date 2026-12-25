"""The trap catalogue, the probes that reproduce it and docs/TRAPS.md agree with each other."""

import re
import unittest

from brisa_gen import traps

from .support import REPO_ROOT

PROBES = REPO_ROOT / "targets" / "probes"


def probe_source(side: str, cls: str) -> str:
    matches = list((PROBES / side / "src" / "test" / "java").rglob(f"{cls}.java"))
    if len(matches) != 1:
        raise AssertionError(f"{side}/{cls}.java: found {len(matches)}")
    return matches[0].read_text(encoding="utf-8")


class CatalogueTest(unittest.TestCase):
    def test_ids_are_1_to_19(self) -> None:
        self.assertEqual([t.id for t in traps.catalogue()], list(range(1, 20)))

    def test_every_kept_trap_has_a_source_and_probes(self) -> None:
        for trap in traps.catalogue():
            self.assertTrue(trap.source.startswith("https://"), trap.id)
            if trap.status == "removed":
                self.assertFalse(trap.plantable, trap.id)
                self.assertTrue(trap.removed_reason, trap.id)
            else:
                self.assertTrue(trap.probes, trap.id)

    def test_probe_methods_exist(self) -> None:
        for trap in traps.catalogue():
            for side, ref in trap.probes.items():
                if side == "generator":
                    self.assertTrue((REPO_ROOT / "targets" / "generator" / ref).is_file(), ref)
                    continue
                cls, method = ref.split("#")
                self.assertRegex(probe_source(side, cls), rf"void {re.escape(method)}\(", f"trap {trap.id} {ref}")

    def test_traps_md_lists_the_same_ids_and_status(self) -> None:
        doc = (REPO_ROOT / "docs" / "TRAPS.md").read_text(encoding="utf-8")
        rows = {int(m.group(1)): m.group(0) for m in re.finditer(r"^\| (\d+) \|.*$", doc, re.MULTILINE)}
        self.assertEqual(sorted(rows), [t.id for t in traps.catalogue()])
        for trap in traps.catalogue():
            self.assertIn(trap.status, rows[trap.id], f"trap {trap.id}")


if __name__ == "__main__":
    unittest.main()
