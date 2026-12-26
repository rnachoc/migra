"""The writer refuses paths that leave the tree, and does not touch the old tree when it refuses.

Author: Ignacio Rodriguez Caro
"""

import tempfile
import unittest
from pathlib import Path

from brisa_gen.writer import check_path, write_tree


class WriterTest(unittest.TestCase):
    """Checks of the paths before anything is written."""

    def test_unsafe_paths_are_refused(self) -> None:
        """Absolute paths, parent directories, Windows forms, empty parts and the sums file."""
        for path in ("/etc/x", "../x", "a/../../x", "a\\b", "C:x", "", ".", "a//b", "a/", "SHA256SUMS", "a/./b"):
            with self.assertRaises(ValueError, msg=path):
                check_path(path)

    def test_a_bad_path_leaves_the_existing_tree_alone(self) -> None:
        """All paths are checked before the old tree is deleted."""
        with tempfile.TemporaryDirectory() as root:
            target = Path(root, "t")
            write_tree(target, {"a.txt": b"one\n"})
            with self.assertRaises(ValueError):
                write_tree(target, {"b.txt": b"two\n", "../escape": b"x"})
            self.assertEqual(Path(target, "a.txt").read_bytes(), b"one\n")
            self.assertFalse(Path(root, "escape").exists())


if __name__ == "__main__":
    unittest.main()
