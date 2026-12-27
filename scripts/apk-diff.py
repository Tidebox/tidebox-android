#!/usr/bin/env python3
"""Compares two APKs and ignores only their signatures.

    scripts/apk-diff.py <one.apk> <other.apk>

Used by scripts/release.sh --verify. F-Droid takes the signature of our APK,
puts it on the one it has built and checks it: that works only when every byte
outside the signature is the same. So this is what decides here too; when it is
not so, the files inside the APKs are compared, to show where to look.

Exit status: 0 the same, 1 different, 2 not two APKs.
"""

import struct
import sys
import zipfile


def without_signature(path):
    """The bytes of the APK, in three parts, without the signing block.

    The block is between the files and the directory of the ZIP, and moves the
    directory: its position, 4 bytes near the end, is left out as well.
    """
    with open(path, "rb") as file:
        data = file.read()
    end = data.rfind(b"PK\5\6")
    if end < 0:
        raise zipfile.BadZipFile("not an APK")
    directory = struct.unpack_from("<I", data, end + 16)[0]
    files_end = directory
    if data[directory - 16:directory] == b"APK Sig Block 42":
        files_end -= struct.unpack_from("<Q", data, directory - 24)[0] + 8
    # There may be zeros before the block, to align it.
    files = data[:files_end].rstrip(b"\0")
    return files, data[directory:end], data[end:end + 16] + data[end + 20:]


def differences(one, other):
    """What differs among the files inside the two APKs, one line for each."""
    with zipfile.ZipFile(one) as a, zipfile.ZipFile(other) as b:
        names_a, names_b = a.namelist(), b.namelist()
        both = set(names_a) & set(names_b)
        lines = [f"only in the first: {name}" for name in names_a if name not in both]
        lines += [f"only in the second: {name}" for name in names_b if name not in both]
        lines += [f"different content: {name}" for name in names_a if name in both and a.read(name) != b.read(name)]
        if [name for name in names_a if name in both] != [name for name in names_b if name in both]:
            lines.append("the files are in another order")
        for field in ("compress_type", "date_time", "extra", "external_attr"):
            names = [name for name in names_a
                     if name in both and getattr(a.getinfo(name), field) != getattr(b.getinfo(name), field)]
            if names:
                lines.append(f"different {field}: {names[0]}" + (f" and {len(names) - 1} more" if names[1:] else ""))
        return lines


def main():
    if len(sys.argv) != 3:
        print(__doc__, file=sys.stderr)
        return 2
    one, other = sys.argv[1:]
    try:
        if without_signature(one) == without_signature(other):
            print(f"The same, apart from the signature: {one}")
            return 0
        lines = differences(one, other)
    except (OSError, struct.error, zipfile.BadZipFile) as error:
        print(f"Cannot compare {one} with {other}: {error}", file=sys.stderr)
        return 2
    print(f"DIFFERENT: {one} (first) and {other} (second)")
    for line in lines[:30]:
        print(f"  {line}")
    if len(lines) > 30:
        print(f"  and {len(lines) - 30} more")
    if not lines:
        print("  the files inside are the same, the bytes around them are not")
    return 1


if __name__ == "__main__":
    sys.exit(main())
