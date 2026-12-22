"""Compare two APKs. Prints every difference and exits 1 if they are not identical."""
import hashlib
import sys
import zipfile


def digest(data):
    return hashlib.sha256(data).hexdigest()


def entries(path):
    with zipfile.ZipFile(path) as apk:
        return [(i.filename, i.date_time, i.compress_type, digest(apk.read(i))) for i in apk.infolist()]


def main(first, second):
    with open(first, "rb") as a, open(second, "rb") as b:
        hashes = [digest(a.read()), digest(b.read())]
    one, two = entries(first), entries(second)
    print(f"first  sha256={hashes[0]} entries={len(one)}")
    print(f"second sha256={hashes[1]} entries={len(two)}")
    for name, *_ in one:
        if name.endswith(".so"):
            print(f"native library: {name}")
    if hashes[0] == hashes[1]:
        print("IDENTICAL")
        return 0
    left, right = {e[0]: e for e in one}, {e[0]: e for e in two}
    for name in sorted(left.keys() | right.keys()):
        if name not in left or name not in right:
            print(f"only in {'second' if name not in left else 'first'}: {name}")
        elif left[name][3] != right[name][3]:
            print(f"content differs: {name}")
        elif left[name] != right[name]:
            print(f"zip details differ: {name}")
    if [e[0] for e in one] != [e[0] for e in two]:
        print("the order of the entries differs")
    print("DIFFERENT")
    return 1


if __name__ == "__main__":
    sys.exit(main(sys.argv[1], sys.argv[2]))
