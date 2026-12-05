"""Refresh pinned public inputs.

The London Fire Brigade mobilisation extract is the observed ledger. NICC annual
reports remain a separate national request series. Author-defined schedules are
not produced here.
"""
import argparse
import csv
import gzip
import hashlib
import json
import re
import subprocess
import tempfile
from collections import Counter, defaultdict
from datetime import datetime, timezone
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
LFB_PAGE = "https://data.london.gov.uk/dataset/london-fire-brigade-mobilisation-records-24r65"
LFB_FILE = "https://data.london.gov.uk/download/24r65/7d5b4e2f-3ddb-48b9-8a4d-bf86bdf6a4ef/LFB%20Mobilisation%20data%20from%202025.csv"
LFB_LICENCE = "Open Government Licence v2.0"
LFB_LICENCE_URL = "https://www.nationalarchives.gov.uk/doc/open-government-licence/version/2/"
ATTRIBUTION = "Contains public sector information licensed under the Open Government Licence v2.0."
SLIM_HEADER = [
    "mobilised", "incident", "id", "appliance", "station", "location", "pump", "perf",
    "turnout_s", "travel_s", "attendance_s", "returned", "clock_attend_s", "scene_s",
]
IGNORE = {"BoroughName", "WardName"}

REPORT = "https://www.nifc.gov/sites/default/files/NICC/2-Predictive%20Services/Intelligence/Annual%20Reports/"
NICC_SOURCES = {2024: ("2024/annual_report_2024.pdf", 27), 2025: ("2025/annual_report_2025_4.pdf", 28)}
NICC_FORMAT = re.compile(
    r"NICC received ([\d,]+) crew requests in (\d{4})\.\s+Of those requests:\s+"
    r"([\d,]+) were filled,\s+([\d,]+) were\s+canceled and ([\d,]+) were UTF"
)


def parse_clock(value):
    text = (value or "").strip()
    if not text or text.upper() == "NULL":
        return None
    for fmt in ("%d/%m/%Y %H:%M:%S", "%d/%m/%Y %H:%M"):
        try:
            return datetime.strptime(text, fmt)
        except ValueError:
            continue
    raise ValueError(f"unparsed timestamp {value!r}")


def parse_int(value):
    text = (value or "").strip()
    if not text or text.upper() == "NULL":
        return None
    if not re.fullmatch(r"-?\d+", text):
        raise ValueError(f"expected an integer, got {value!r}")
    return int(text)


def blank(value):
    text = (value or "").strip()
    return "" if text.upper() == "NULL" else text


def safe(value):
    if any(ch in value for ch in ",\"\n\r"):
        raise ValueError(f"field is not safe for a split CSV: {value!r}")
    return value


def iso(moment):
    return moment.strftime("%Y-%m-%dT%H:%M:%S")


def nicc_extract(blob, year):
    match = NICC_FORMAT.search(blob)
    if not match:
        raise ValueError(f"{year}: request-count paragraph not found")
    requests, report_year, filled, canceled, unavailable = [int(x.replace(",", "")) for x in match.groups()]
    if report_year != year or requests != filled + canceled + unavailable:
        raise ValueError(f"{year}: report year or reconciliation mismatch")
    return {"year": year, "requests": requests, "filled": filled,
            "canceled": canceled, "unavailable": unavailable}


def refresh_nicc(pdf_dir):
    result = []
    with tempfile.TemporaryDirectory() as temporary:
        for year, (path, page) in NICC_SOURCES.items():
            pdf = (pdf_dir or Path(temporary)) / f"{year}.pdf"
            if pdf_dir is None:
                subprocess.run(["curl", "-fLsS", "--max-time", "40", REPORT + path, "-o", str(pdf)], check=True)
            blob = subprocess.check_output(
                ["pdftotext", "-layout", "-f", str(page), "-l", str(page), str(pdf), "-"], text=True)
            row = nicc_extract(blob, year)
            row |= {"source": REPORT + path + f"#page={page}", "sha256": hashlib.sha256(pdf.read_bytes()).hexdigest()}
            result.append(row)
    (ROOT / "web/nicc.json").write_text(json.dumps(result, indent=2) + "\n", encoding="utf-8")


def refresh_lfb(csv_path):
    raw = csv_path.read_bytes()
    digest = hashlib.sha256(raw).hexdigest()
    first = {}
    fulls = defaultdict(set)
    counts = Counter()
    signature_fields = None
    with csv_path.open(newline="", encoding="utf-8-sig") as handle:
        reader = csv.DictReader(handle)
        signature_fields = [name for name in reader.fieldnames if name not in IGNORE]
        for row in reader:
            mobilisation_id = row["ResourceMobilisationId"]
            counts[mobilisation_id] += 1
            signature = tuple(row[name] for name in signature_fields)
            entire = tuple(row[name] for name in reader.fieldnames)
            if mobilisation_id not in first:
                first[mobilisation_id] = (signature, row)
            elif first[mobilisation_id][0] != signature:
                raise ValueError(
                    f"{mobilisation_id}: duplicate rows disagree beyond borough and ward; refusing to drop one")
            fulls[mobilisation_id].add(entire)

    exact_groups = conflict_groups = extra = 0
    for mobilisation_id, copies in counts.items():
        if copies == 1:
            continue
        extra += copies - 1
        if len(fulls[mobilisation_id]) == 1:
            exact_groups += 1
        else:
            conflict_groups += 1

    kept = []
    turnout_sum = travel_sum = attendance_complete = attendance_all = scene_sum = 0
    complete = incomplete = returned = mismatches = perf_violations = unknown_location = 0
    scene_rows = scene_unrecorded = 0
    max_delta = 0
    first_moment = last_moment = None
    days = set()
    for _, row in first.values():
        mobilised = parse_clock(row["DateAndTimeMobilised"])
        arrived = parse_clock(row["DateAndTimeArrived"])
        left = parse_clock(row["DateAndTimeLeft"])
        back = parse_clock(row["DateAndTimeReturned"])
        if mobilised is None or arrived is None:
            raise ValueError(f"{row['ResourceMobilisationId']}: mobilisation or arrival clock is blank")
        turnout = parse_int(row["TurnoutTimeSeconds"])
        travel = parse_int(row["TravelTimeSeconds"])
        attendance = parse_int(row["AttendanceTimeSeconds"])
        if attendance is None or attendance < 0:
            raise ValueError(f"{row['ResourceMobilisationId']}: attendance seconds missing or negative")
        clock = int((arrived - mobilised).total_seconds())
        if clock % 60 != 0:
            raise ValueError(f"{row['ResourceMobilisationId']}: arrival clock is not whole minutes")
        delta = abs(clock - attendance)
        max_delta = max(max_delta, delta)
        location_raw = blank(row["DeployedFromLocation"])
        if location_raw == "Home Station":
            location = "home"
        elif location_raw == "Other Station":
            location = "other"
        elif location_raw == "":
            location = "unknown"
            unknown_location += 1
        else:
            raise ValueError(f"unexpected deployment location {location_raw!r}")
        perf_raw = blank(row["PerformanceReporting"])
        if perf_raw == "1":
            perf = "1"
        elif perf_raw == "2":
            perf = "2"
        elif perf_raw == "Not Used":
            perf = "unused"
        else:
            raise ValueError(f"unexpected performance flag {perf_raw!r}")
        pump = parse_int(row["PumpOrder"])
        if pump is None:
            raise ValueError(f"{row['ResourceMobilisationId']}: pump order missing")
        if not ((perf == "1" and pump == 1) or (perf == "2" and pump == 2) or (perf == "unused" and pump >= 3)):
            perf_violations += 1
        if left is None:
            scene = ""
            scene_unrecorded += 1
        elif left < arrived:
            raise ValueError(f"{row['ResourceMobilisationId']}: left scene before arrival")
        else:
            scene_seconds = int((left - arrived).total_seconds())
            if scene_seconds % 60 != 0:
                raise ValueError(f"{row['ResourceMobilisationId']}: scene clock is not whole minutes")
            scene = str(scene_seconds)
            scene_rows += 1
            scene_sum += scene_seconds
        attendance_all += attendance
        if turnout is None or travel is None:
            incomplete += 1
        else:
            if turnout < 0 or travel < 0:
                raise ValueError(f"{row['ResourceMobilisationId']}: negative turnout or travel")
            complete += 1
            turnout_sum += turnout
            travel_sum += travel
            attendance_complete += attendance
            if turnout + travel != attendance:
                mismatches += 1
        if back is not None:
            returned += 1
        moment = iso(mobilised)
        days.add(moment[:10])
        if first_moment is None or moment < first_moment:
            first_moment = moment
        if last_moment is None or moment > last_moment:
            last_moment = moment
        kept.append([
            moment,
            safe(row["IncidentNumber"].strip()),
            safe(row["ResourceMobilisationId"].strip()),
            safe(row["Resource_Code"].strip()),
            safe(blank(row["DeployedFromStation_Name"])),
            location,
            str(pump),
            perf,
            "" if turnout is None else str(turnout),
            "" if travel is None else str(travel),
            str(attendance),
            "1" if back is not None else "0",
            str(clock),
            scene,
        ])

    if extra != sum(counts.values()) - len(kept):
        raise ValueError("duplicate-row accounting does not match the kept extract")
    start = datetime.strptime(first_moment[:10], "%Y-%m-%d").date()
    end = datetime.strptime(last_moment[:10], "%Y-%m-%d").date()
    span = (end - start).days + 1
    if span != len(days):
        raise ValueError(f"mobilisation days have gaps: {len(days)} distinct days across {span} calendar days")
    kept.sort(key=lambda item: int(item[2]))

    slim_path = ROOT / "data/lfb-slim.csv.gz"
    payload = io_csv(kept)
    with slim_path.open("wb") as raw_out:
        with gzip.GzipFile(fileobj=raw_out, mode="wb", mtime=0, filename="", compresslevel=9) as gz:
            gz.write(payload)
    slim_hash = hashlib.sha256(slim_path.read_bytes()).hexdigest()
    properties = {
        "publisher": "London Fire Brigade",
        "dataset": "London Fire Brigade Mobilisation Records",
        "dataset_url": LFB_PAGE,
        "download_url": LFB_FILE,
        "licence": LFB_LICENCE,
        "licence_url": LFB_LICENCE_URL,
        "attribution": ATTRIBUTION,
        "retrieved": datetime.now(timezone.utc).date().isoformat(),
        "sha256": digest,
        "raw_bytes": str(len(raw)),
        "raw_rows": str(sum(counts.values())),
        "deduped_rows": str(len(kept)),
        "duplicate_id_groups": str(exact_groups + conflict_groups),
        "exact_copy_groups": str(exact_groups),
        "borough_or_ward_conflict_groups": str(conflict_groups),
        "extra_rows_removed": str(extra),
        "mobilised_first": first_moment,
        "mobilised_last": last_moment,
        "distinct_days": str(len(days)),
        "complete_rows": str(complete),
        "incomplete_rows": str(incomplete),
        "returned_rows": str(returned),
        "second_mismatches": str(mismatches),
        "max_abs_clock_delta_s": str(max_delta),
        "perf_violations": str(perf_violations),
        "location_unknown": str(unknown_location),
        "scene_rows": str(scene_rows),
        "scene_unrecorded": str(scene_unrecorded),
        "sum_turnout_s": str(turnout_sum),
        "sum_travel_s": str(travel_sum),
        "sum_attendance_complete_s": str(attendance_complete),
        "sum_attendance_all_s": str(attendance_all),
        "sum_scene_s": str(scene_sum),
        "slim_sha256": slim_hash,
    }
    lines = [
        "# Measured from the official mobilisation CSV. Java recomputes the totals from data/lfb-slim.csv.gz.",
        *[f"{key}={value}" for key, value in properties.items()],
        "",
    ]
    (ROOT / "data/lfb-source.properties").write_text("\n".join(lines), encoding="utf-8")
    print(
        f"LFB extract: raw_rows={properties['raw_rows']} deduped={properties['deduped_rows']} "
        f"returned={returned} complete={complete} mismatches={mismatches} "
        f"travel_s={travel_sum} max_clock_delta_s={max_delta} sha256={digest}"
    )


def io_csv(rows):
    from io import StringIO
    buffer = StringIO()
    writer = csv.writer(buffer, lineterminator="\n")
    writer.writerow(SLIM_HEADER)
    writer.writerows(rows)
    return buffer.getvalue().encode("utf-8")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--only", choices=("all", "lfb", "nicc"), default="all")
    parser.add_argument("--lfb-csv", type=Path, help="Official LFB CSV already on disk")
    parser.add_argument("--pdf-dir", type=Path, help="Use local NICC PDFs named 2024.pdf and 2025.pdf")
    args = parser.parse_args()
    if args.only in ("all", "lfb"):
        if args.lfb_csv is None:
            with tempfile.TemporaryDirectory() as temporary:
                destination = Path(temporary) / "lfb.csv"
                subprocess.run(["curl", "-fL", "--retry", "3", "--max-time", "180", "-o", str(destination), LFB_FILE], check=True)
                refresh_lfb(destination)
        else:
            refresh_lfb(args.lfb_csv)
    if args.only in ("all", "nicc"):
        refresh_nicc(args.pdf_dir)


if __name__ == "__main__":
    main()
