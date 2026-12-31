"""Checks the files of data/pack.sh and uploads them to the release the app loads from. Called by data/publish.sh."""
import hashlib
import os
import subprocess
import sys
import tempfile
import zipfile
from collections import Counter
from pathlib import Path

REPO = os.environ.get("MAPS_REPO", "zedage/ridebutler-maps")
RELEASE = "data"
HEAD = "ridebutler-index\t1"
PART = 1900 << 20  # GitHub takes files below 2 GiB
KEEP = 0.9  # less than this part of the last time looks like an error
CATEGORIES = ("FUEL", "FOOD", "SHOP", "SLEEP")
MAP_FILES = {"region.properties", "roads.bin", "places.tsv", "speeds.bin"}
PLACES_FILES = {"region.properties", "places.tsv"}


class Refused(Exception):
    pass


def parse(text):
    """Rows of the index: kind, region, name, day, file, bytes, sha256, counts."""
    lines = text.splitlines()
    if not lines or lines[0] != HEAD:
        raise Refused("The published index is not readable")
    return [line.split("\t") for line in lines[1:]]


def render(rows):
    return "\n".join([HEAD] + ["\t".join(r) for r in rows]) + "\n"


def merge(old, new):
    """The new rows replace the ones of the same kind and region. Parts of a file stay in their order."""
    done = {(r[0], r[1]) for r in new}
    rows = [r for r in old if (r[0], r[1]) not in done] + new
    return sorted(rows, key=lambda r: (r[1], r[0]))


def check(kind, path, region):
    """Reads the whole file. Returns name, day and what is counted for the comparison with the next time."""
    with zipfile.ZipFile(path) as z:
        bad = z.testzip()
        if bad:
            raise Refused(f"{path.name}: {bad} is damaged")
        names = z.namelist()
        info = dict(line.split("=", 1) for line in z.read("region.properties").decode().splitlines() if "=" in line)
        places = Counter(line.split("\t", 1)[0] for line in z.read("places.tsv").decode().splitlines())
        sizes = {i.filename: i.file_size for i in z.infolist()}
    parts = sorted(n for n in names if n.startswith("map.pmtiles."))
    expected = MAP_FILES | set(parts) if kind == "maps" else PLACES_FILES
    if set(names) != expected or kind == "maps" and not parts:
        raise Refused(f"{path.name}: wrong content {names}")
    if info.get("id") != region or info.get("format") != "2":
        raise Refused(f"{path.name}: not the region {region}")
    counts = {c: places[c] for c in CATEGORIES}
    if kind == "maps":
        counts |= {"roads": sizes["roads.bin"], "speeds": sizes["speeds.bin"], "map": sum(sizes[p] for p in parts)}
    if not all(counts.values()):
        raise Refused(f"{path.name}: something is empty {counts}")
    return info["name"], info["date"] if kind == "maps" else info["places"], counts


def compare(region, old, new):
    """A rider who trusts a list with missing stations runs dry: rather no update than a bad one."""
    for key, count in old.items():
        if new.get(key, 0) < count * KEEP:
            raise Refused(f"{region}: {key} fell from {count} to {new.get(key, 0)}")


def counts_of(row):
    return {k: int(v) for k, v in (p.split("=") for p in row[7].split(","))}


def digest(path, start, length):
    sha = hashlib.sha256()
    with open(path, "rb") as f:
        f.seek(start)
        while length > 0 and (block := f.read(min(length, 1 << 20))):
            sha.update(block)
            length -= len(block)
    return sha.hexdigest()


def rows_of(kind, path, region, name, day, counts, part=PART):
    """One row per part. The names contain the checksum: a name never gets another content."""
    size = path.stat().st_size
    text = ",".join(f"{k}={v}" for k, v in counts.items())
    rows = []
    for n, start in enumerate(range(0, size, part)):
        length = min(part, size - start)
        sha = digest(path, start, length)
        middle = "" if kind == "maps" else "-places"
        end = "" if size <= part else f".{n:02}"
        rows.append([kind, region, name, day, f"{region}{middle}-{day}-{sha[:8]}.zip{end}", str(length), sha, text])
    return rows


def gh(*args):
    return subprocess.run(["gh", *args], check=True, capture_output=True, text=True).stdout


def upload(path, start, length, name):
    """Under its final name, so a link or a copy is enough where the file is not cut."""
    with tempfile.TemporaryDirectory(dir=path.parent) as folder:
        target = Path(folder, name)
        if start == 0 and length == path.stat().st_size:
            os.link(path, target)
        else:
            with open(path, "rb") as f, open(target, "wb") as out:
                f.seek(start)
                while length > 0 and (block := f.read(min(length, 1 << 20))):
                    out.write(block)
                    length -= len(block)
        gh("release", "upload", RELEASE, str(target), "--repo", REPO, "--clobber")


def published():
    """Name and size of the complete files in the release."""
    lines = gh("release", "view", RELEASE, "--repo", REPO, "--json", "assets",
               "--jq", '.assets[] | select(.state == "uploaded") | [.name, .size] | @tsv').splitlines()
    return {name: int(size) for name, size in (line.split("\t") for line in lines)}


def main(kind, regions):
    dry, force = bool(os.environ.get("DRY_RUN")), bool(os.environ.get("FORCE"))
    # An error here ends the run: without the old index the other countries would disappear
    there = {} if os.environ.get("FIRST") else published()
    old_text = gh("release", "download", RELEASE, "--repo", REPO, "--pattern", "index.tsv", "--output", "-") if "index.tsv" in there else ""
    if there and not old_text:
        raise Refused("There are files but no index. FIRST=1 starts again")
    old = parse(old_text) if old_text else []
    new, sources, refused = [], {}, []
    for region in regions:
        path = Path("data/out", f"{region}.zip" if kind == "maps" else f"{region}-places.zip")
        try:
            name, day, counts = check(kind, path, region)
            last = next((r for r in old if r[0] == kind and r[1] == region), None)
            if last and not force:
                compare(region, counts_of(last), counts)
            if last and day < last[3]:
                raise Refused(f"{region}: {day} is older than the published {last[3]}")
            rows = rows_of(kind, path, region, name, day, counts)
            new += rows
            start = 0
            for r in rows:
                sources[r[4]] = (path, start, int(r[5]))
                start += int(r[5])
            print(f"{region}: {day}, {len(rows)} file(s), {counts}", flush=True)
        except (Refused, OSError, KeyError, zipfile.BadZipFile) as e:
            refused.append(region)
            print(f"REFUSED {region}: {e}", file=sys.stderr)
    rows = merge(old, new)
    text = render(rows)
    if dry:
        print(text, end="")
    elif new and text != old_text:
        if os.environ.get("FIRST"):
            gh("release", "create", RELEASE, "--repo", REPO, "--title", "Map data", "--notes",
               "Loaded by the app. © OpenStreetMap contributors, ODbL. Map tiles: Protomaps.")
        for name, (path, start, length) in sources.items():
            if there.get(name) != length:
                print(f"upload {name}", flush=True)
                upload(path, start, length, name)
        # The index last: it only names files that are there
        with tempfile.TemporaryDirectory() as folder:
            Path(folder, "index.tsv").write_text(text)
            gh("release", "upload", RELEASE, str(Path(folder, "index.tsv")), "--repo", REPO, "--clobber")
        # Files of the index before stay one more time, for downloads that are running
        keep = {"index.tsv"} | {r[4] for r in rows} | {r[4] for r in old}
        for name in there.keys() - keep:
            gh("release", "delete-asset", RELEASE, name, "--repo", REPO, "--yes")
    if refused:
        sys.exit(1)


if __name__ == "__main__":
    try:
        main(sys.argv[1], sys.argv[2:])
    except Refused as e:
        sys.exit(f"REFUSED: {e}")
    except subprocess.CalledProcessError as e:
        sys.exit(f"{' '.join(e.cmd[:3])}: {e.stderr}")
