"""Safely extracts update.zip into the repository. Adds or replaces files, never deletes them."""
import os
import stat
import sys
import zipfile
from pathlib import Path, PurePosixPath

MAX_ENTRIES = 5000
MAX_TOTAL = 500 * 1024 * 1024
MAX_FILE = 95 * 1024 * 1024
MARKER = "settings.gradle.kts"
PROTECTED = {".git", ".github"}
JUNK = {"__MACOSX", ".DS_Store", "Thumbs.db"}


class Rejected(Exception):
    pass


def plan(archive, root):
    infos = [i for i in archive.infolist() if not i.is_dir()]
    if len(infos) > MAX_ENTRIES:
        raise Rejected("Too many entries.")
    if sum(i.file_size for i in infos) > MAX_TOTAL:
        raise Rejected("Unpacked size is too large.")

    entries, skipped = [], []
    for info in infos:
        name = info.filename
        parts = PurePosixPath(name).parts
        if name.startswith("/") or "\\" in name or ".." in parts or any(":" in p for p in parts) \
                or any(ord(c) < 32 for c in name):
            raise Rejected(f"Unsafe path: {name!r}")
        if stat.S_ISLNK(info.external_attr >> 16):
            raise Rejected(f"Symlink entry: {name!r}")
        if info.file_size > MAX_FILE:
            raise Rejected(f"File is too large: {name!r}")
        if JUNK.intersection(parts):
            skipped.append(name)
        else:
            entries.append((parts, info))

    tops = {parts[0] for parts, _ in entries}
    if len(tops) == 1 and any(parts == (next(iter(tops)), MARKER) for parts, _ in entries):
        entries = [(parts[1:], info) for parts, info in entries]

    files = {}
    for parts, info in entries:
        rel = "/".join(parts)
        if PROTECTED.intersection(p.lower() for p in parts) or rel.lower() == "update.zip":
            skipped.append(info.filename)
            continue
        if rel in files:
            raise Rejected(f"Duplicate entry: {rel!r}")
        files[rel] = info

    for rel in files:
        parts = rel.split("/")
        for n in range(1, len(parts)):
            parent = "/".join(parts[:n])
            if parent in files or (root / parent).is_file() or (root / parent).is_symlink():
                raise Rejected(f"File and folder conflict at {parent!r}")
        if (root / rel).is_dir() or (root / rel).is_symlink():
            raise Rejected(f"Cannot replace folder or symlink: {rel!r}")
    if not files:
        raise Rejected("The archive has no files to extract.")
    return files, skipped


def unpack(zip_path, root):
    with zipfile.ZipFile(zip_path) as archive:
        files, skipped = plan(archive, root)
        if archive.testzip() is not None:
            raise Rejected("The archive is corrupted.")
        for rel, info in files.items():
            target = root / rel
            target.parent.mkdir(parents=True, exist_ok=True)
            target.write_bytes(archive.read(info))
    return sorted(files), skipped


def main():
    root = Path.cwd()
    zip_path = root / "update.zip"
    summary = os.environ.get("GITHUB_STEP_SUMMARY")
    try:
        files, skipped = unpack(zip_path, root)
    except (Rejected, zipfile.BadZipFile, OSError, RuntimeError, NotImplementedError) as error:
        report = f"## Unpack rejected\n\n{error}\n\nNothing was committed.\n"
        code = 1
    else:
        Path(os.environ["FILE_LIST"]).write_bytes(b"".join(f.encode() + b"\0" for f in files))
        zip_path.unlink()
        report = f"## Unpack succeeded\n\nExtracted: {len(files)}, skipped: {len(skipped)}\n\n"
        report += "".join(f"- extracted `{f}`\n" for f in files)
        report += "".join(f"- skipped `{f}`\n" for f in skipped)
        code = 0
    print(report)
    if summary:
        with open(summary, "a", encoding="utf-8") as out:
            out.write(report)
    return code


if __name__ == "__main__":
    sys.exit(main())
