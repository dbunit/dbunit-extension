"""Apply exact-substring edits to files while keeping each file's line endings.

Usage: python -I -X utf8 crlf_edit.py <spec.py> [--dry-run]

The spec defines EDITS = [(path, old, new), ...] with old/new written with LF line ends. For
every edit the file must be pure CRLF or pure LF, and `old` must occur exactly once in the
file as it stands after the earlier edits of the same file. Nothing is written unless every
edit applies. The file is written back with its own line ending.
"""
import runpy
import sys


def load(path):
    data = open(path, "rb").read()
    crlf = data.count(b"\r\n")
    lf = data.count(b"\n")
    if b"\r" in data.replace(b"\r\n", b""):
        sys.exit(f"ABORT: {path} has a bare CR")
    if crlf == lf and crlf > 0:
        eol = "\r\n"
    elif crlf == 0:
        eol = "\n"
    else:
        sys.exit(f"ABORT: {path} has mixed line ends ({crlf} CRLF of {lf})")
    text = data.decode("utf-8").replace("\r\n", "\n")
    return text, eol


def main():
    spec_path = sys.argv[1]
    dry_run = "--dry-run" in sys.argv[2:]
    edits = runpy.run_path(spec_path)["EDITS"]
    files = {}
    for path, old, new in edits:
        if path not in files:
            files[path] = load(path)
        text, eol = files[path]
        count = text.count(old)
        if count != 1:
            sys.exit(f"ABORT: in {path} the old text occurs {count} times:\n{old[:200]}")
        files[path] = (text.replace(old, new), eol)
    for path, (text, eol) in files.items():
        out = text.replace("\n", eol).encode("utf-8")
        if dry_run:
            print(f"dry run ok: {path} ({eol!r}, {len(out)} bytes)")
            continue
        open(path, "wb").write(out)
        reread = open(path, "rb").read()
        if reread != out:
            sys.exit(f"ABORT: read back of {path} differs")
        print(f"edited: {path} ({'CRLF' if eol == chr(13) + chr(10) else 'LF'})")


main()
