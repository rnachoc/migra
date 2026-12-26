"""Writes a generated tree byte for byte: sorted paths, LF text, fixed file mode, and a SHA256SUMS file.

Author: Ignacio Rodriguez Caro
"""

import hashlib
import os
import shutil
from pathlib import Path, PurePosixPath

Tree = dict[str, bytes]

SUMS_FILE = "SHA256SUMS"


def text(content: str) -> bytes:
    """Encodes generated text, which must not have Windows line endings."""
    if "\r" in content:
        raise ValueError("generated text must use LF line endings")
    return content.encode("utf-8")


def check_path(path: str) -> str:
    """Returns the path if it stays inside the tree, and fails if not."""
    pure = PurePosixPath(path)
    bad_chars = "\\" in path or ":" in path or "//" in path or path.endswith("/")
    if (
        pure.is_absolute()
        or bad_chars
        or not pure.parts
        or any(p in (".", "..") for p in path.split("/"))
        or path == SUMS_FILE
    ):
        raise ValueError(f"unsafe generated path: {path}")
    return path


def sums(tree: Tree) -> bytes:
    """Content of SHA256SUMS: one line per file, sorted."""
    lines = [f"{hashlib.sha256(tree[p]).hexdigest()}  {p}\n" for p in sorted(tree)]
    return "".join(lines).encode("ascii")


def write_tree(root: Path, tree: Tree) -> None:
    """Replaces `root` with exactly the files in `tree`, plus SHA256SUMS."""
    for path in tree:
        check_path(path)
    if root.exists():
        shutil.rmtree(root)
    for path in sorted(tree):
        target = root / check_path(path)
        target.parent.mkdir(parents=True, exist_ok=True)
        target.write_bytes(tree[path])
        os.chmod(target, 0o644)
    root.mkdir(parents=True, exist_ok=True)
    (root / SUMS_FILE).write_bytes(sums(tree))
    os.chmod(root / SUMS_FILE, 0o644)
