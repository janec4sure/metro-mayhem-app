#!/usr/bin/env python3
"""Build compact London bus data from one version of TfL's iBus static feed."""
import argparse
import collections
import concurrent.futures
import pathlib
import re
import urllib.parse
import urllib.request
import xml.etree.ElementTree as ET
import zipfile

BUCKET = "https://s3.eu-west-1.amazonaws.com/ibus.data.tfl.gov.uk"


def download(version, folder):
    folder.mkdir(parents=True, exist_ok=True)
    keys, token = [], None
    while True:
        params = {"list-type": "2", "prefix": f"Base_Version_{version}/"}
        if token:
            params["continuation-token"] = token
        root = ET.fromstring(urllib.request.urlopen(BUCKET + "?" + urllib.parse.urlencode(params)).read())
        keys.extend(x.findtext("{*}Key") for x in root.findall("{*}Contents"))
        token = root.findtext("{*}NextContinuationToken")
        if not token:
            break

    def fetch(key):
        dest = folder / key.rsplit("/", 1)[-1]
        if dest.exists():
            return
        with urllib.request.urlopen(BUCKET + "/" + urllib.parse.quote(key), timeout=90) as response:
            data = response.read()
        temp = dest.with_suffix(".partial")
        temp.write_bytes(data)
        temp.replace(dest)

    wanted = [k for k in keys if any(s in k for s in ("/Stop_Point_", "/Pattern_data_", "/schedule_"))]
    if not wanted:
        raise ValueError("No matching feed files")
    with concurrent.futures.ThreadPoolExecutor(max_workers=8) as pool:
        list(pool.map(fetch, wanted))


def records(archive, prefix, tag):
    """Read one XML entity file at a time, clearing processed records."""
    with zipfile.ZipFile(archive) as z:
        for name in z.namelist():
            if not name.startswith(prefix) or not name.endswith(".xml"):
                continue
            with z.open(name) as stream:
                for _, element in ET.iterparse(stream, events=("end",)):
                    if element.tag == tag:
                        yield element
                        element.clear()


def chunks(lines, limit=12000):
    batch, size = [], 0
    for line in lines:
        if size + len(line) + 1 > limit and batch:
            yield "\n".join(batch)
            batch, size = [], 0
        batch.append(line)
        size += len(line) + 1
    if batch:
        yield "\n".join(batch)


def build(folder, output, version):
    stops = {}
    stop_archive = folder / f"Stop_Point_{version}.zip"
    patterns = sorted(folder.glob(f"Pattern_data_*_{version}.zip"))
    schedules = sorted(folder.glob(f"schedule_*_{version}.zip"))
    if not stop_archive.is_file() or not patterns or not schedules:
        raise ValueError("Missing stop, pattern or schedule archives for requested version")
    for e in records(stop_archive, "Stop_Point_", "Stop_Point"):
        try:
            lat, lon = float(e.findtext("Location_Latitude")), float(e.findtext("Location_Longitude"))
        except (ValueError, TypeError):
            continue
        if 50.8 < lat < 52.2 and -1.0 < lon < 0.7:
            stops[int(e.attrib["aStop_Point_Idx"])] = (round(lat * 100000), round(lon * 100000))

    # Stop_In_Pattern IDs are the join key for scheduled drive times.
    sop = {}
    for archive in patterns:
        active = set()
        for e in records(archive, "Pattern_", "Pattern"):
            if e.findtext("Type") == "1":
                active.add(int(e.attrib["aPattern_Idx"]))
        for e in records(archive, "Stop_In_Pattern_", "Stop_In_Pattern"):
            pat = int(e.attrib["aPattern_Idx"])
            stop = int(e.attrib["aStop_Point_Idx"])
            if pat in active and stop in stops:
                sop[int(e.attrib["aStop_In_Pattern_Idx"])] = (pat, stop)

    # Aggregate all scheduled trips by directed pattern segment. No live data.
    # Regex handles the documented iBus XML attribute names independently of order.
    drive = re.compile(rb'<Journey_Drive_Time\s+([^>]+)>(.*?)</Journey_Drive_Time>', re.S)
    attr_from = re.compile(rb'aStop_In_Pattern_From_Idx="(\d+)"')
    attr_to = re.compile(rb'aStop_In_Pattern_To_Idx="(\d+)"')
    duration = re.compile(rb'<Drive_Time>(\d+)</Drive_Time>')
    hist = collections.defaultdict(collections.Counter)
    for archive in schedules:
        with zipfile.ZipFile(archive) as z:
            for name in z.namelist():
                if not name.startswith("Journey_Drive_Time_") or not name.endswith(".xml"):
                    continue
                data = z.read(name)
                for m in drive.finditer(data):
                    attrs, body = m.groups()
                    a, b, t = attr_from.search(attrs), attr_to.search(attrs), duration.search(body)
                    if not a or not b or not t:
                        continue
                    x, y = sop.get(int(a[1])), sop.get(int(b[1]))
                    seconds = int(t[1])
                    if x and y and x[0] == y[0] and x[1] != y[1] and 0 < seconds <= 3600:
                        hist[x[0], x[1], y[1]][seconds] += 1

    if not hist:
        raise ValueError("No scheduled segments found; check feed schema and version")
    used = sorted({s for _, a, b in hist for s in (a, b)})
    # Duplicate iBus stop records can refer to the same physical stop.
    coords = sorted({stops[s] for s in used})
    coord_index = {p: i for i, p in enumerate(coords)}
    edges = []
    for (pat, a, b), counts in sorted(hist.items()):
        n = sum(counts.values())
        cumulative = 0
        for seconds, count in sorted(counts.items()):
            cumulative += count
            if cumulative * 2 >= n:
                break
        x, y = coord_index[stops[a]], coord_index[stops[b]]
        if x != y:
            edges.append(f"{x},{y},{seconds},{pat}")

    def kotlin_list(name, lines):
        return "    val " + name + ": List<String> = listOf(\n" + ",\n".join(
            '        """' + c + '"""' for c in chunks(lines)
        ) + "\n    )\n"

    source = (
        "package app.metromayhem\n\n"
        "/** Generated from TfL iBus static base " + version + ". See docs/bus-network-data.md. */\n"
        "internal object BusGraphData {\n"
        + kotlin_list("stopChunks", (f"{a},{b}" for a, b in coords))
        + kotlin_list("edgeChunks", edges)
        + "}\n"
    )
    output.parent.mkdir(parents=True, exist_ok=True)
    output.write_text(source)
    print(f"{len(coords)} stops, {len(edges)} directed pattern segments, {len(source):,} source bytes")


def main():
    p = argparse.ArgumentParser(description=__doc__)
    p.add_argument("--version", required=True, help="iBus base version YYYYMMDD")
    p.add_argument("--input", type=pathlib.Path, required=True, help="directory containing ZIPs")
    p.add_argument("--download", action="store_true", help="download this base version from TfL")
    p.add_argument("--output", type=pathlib.Path, required=True)
    args = p.parse_args()
    if args.download:
        download(args.version, args.input)
    build(args.input, args.output, args.version)


if __name__ == "__main__":
    main()
