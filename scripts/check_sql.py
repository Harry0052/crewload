"""Reconcile indexed SQLite checks to the Java outputs."""
import csv
import gzip
import json
import sqlite3
import subprocess
from pathlib import Path


def optional_int(value):
    return int(value) if value != "" else None


def check_fixture(root):
    expected = json.loads((root / "data/fixtures.json").read_text())
    assert expected["fixture"] is True
    proc = subprocess.run(["java", "src/CrewLoad.java", "--ledger"], cwd=root,
                          text=True, capture_output=True, check=True)
    rows = list(csv.DictReader(proc.stdout.splitlines()))
    conn = sqlite3.connect(":memory:")
    conn.executescript((root / "data/001-schema.sql").read_text())
    for table, values in (
        ("scenario", expected["plans"].keys()),
        ("crew", [row["name"] for row in expected["plans"]["Crew A"]["crews"]]),
        ("assignment", expected["plans"]["Crew A"]["missingMinutes"].keys()),
    ):
        conn.executemany(f"INSERT INTO {table}(id) VALUES (?)", [(name,) for name in values])
    for row in rows:
        row["assignment"] = row["assignment"] or None
        conn.execute("""INSERT INTO interval VALUES (:scenario,:record,:crew,:kind,
                     :assignment,:start_min,:end_min)""", row)
    query = (root / "data/duty-islands.sql").read_text()
    seen_index = False
    comparisons = 0
    for scenario, comparison in expected["plans"].items():
        for row in comparison["crews"]:
            args = {"scenario": scenario, "crew": row["name"], "window_start": 0,
                    "window_end": expected["reviewMinutes"]}
            actual = conn.execute(query, args).fetchone()
            assert actual == (row["duty"], row["travel"], row["longest"]), (args, actual)
            plan = conn.execute("EXPLAIN QUERY PLAN " + query, args).fetchall()
            seen_index |= any("SEARCH interval USING INDEX interval_scenario_crew_start" in item[3] for item in plan)
            comparisons += 1
    assert seen_index, "Expected SQLite to filter via the composite index"
    assert comparisons == 12
    print("12 SQLite fixture comparisons matched Java; composite lookup index verified.")


def check_observed(root):
    ledger = json.loads((root / "web/ledger.json").read_text())
    conn = sqlite3.connect(":memory:")
    conn.execute("""CREATE TABLE mob (
        mobilised TEXT, incident TEXT, id TEXT PRIMARY KEY, appliance TEXT, station TEXT,
        location TEXT, pump INTEGER, perf TEXT, turnout_s INTEGER, travel_s INTEGER,
        attendance_s INTEGER NOT NULL, returned INTEGER NOT NULL, clock_attend_s INTEGER NOT NULL,
        scene_s INTEGER
    )""")
    with gzip.open(root / "data/lfb-slim.csv.gz", "rt", encoding="utf-8", newline="") as handle:
        loaded = []
        for row in csv.DictReader(handle):
            loaded.append((
                row["mobilised"], row["incident"], row["id"], row["appliance"], row["station"],
                row["location"], int(row["pump"]), row["perf"],
                optional_int(row["turnout_s"]), optional_int(row["travel_s"]), int(row["attendance_s"]),
                int(row["returned"]), int(row["clock_attend_s"]), optional_int(row["scene_s"]),
            ))
    conn.executemany("INSERT INTO mob VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?)", loaded)
    counts = ledger["counts"]
    seconds = ledger["seconds"]
    actual = conn.execute("""
        SELECT COUNT(*),
               SUM(returned),
               SUM(CASE WHEN turnout_s IS NOT NULL AND travel_s IS NOT NULL THEN 1 ELSE 0 END),
               SUM(CASE WHEN turnout_s IS NOT NULL AND travel_s IS NOT NULL AND turnout_s + travel_s != attendance_s THEN 1 ELSE 0 END),
               SUM(CASE WHEN turnout_s IS NOT NULL AND travel_s IS NOT NULL THEN turnout_s ELSE 0 END),
               SUM(CASE WHEN turnout_s IS NOT NULL AND travel_s IS NOT NULL THEN travel_s ELSE 0 END),
               SUM(CASE WHEN turnout_s IS NOT NULL AND travel_s IS NOT NULL THEN attendance_s ELSE 0 END),
               SUM(attendance_s),
               MAX(ABS(clock_attend_s - attendance_s)),
               SUM(CASE WHEN ABS(clock_attend_s - attendance_s) >= 60 THEN 1 ELSE 0 END),
               MAX(attendance_s),
               SUM(CASE WHEN attendance_s = (SELECT MAX(attendance_s) FROM mob) THEN 1 ELSE 0 END),
               SUM(CASE WHEN scene_s IS NULL THEN 1 ELSE 0 END),
               SUM(COALESCE(scene_s, 0)),
               SUM(CASE WHEN location = 'home' THEN 1 ELSE 0 END),
               SUM(CASE WHEN location = 'other' THEN 1 ELSE 0 END),
               SUM(CASE WHEN location = 'unknown' THEN 1 ELSE 0 END),
               SUM(CASE WHEN NOT ((perf = '1' AND pump = 1) OR (perf = '2' AND pump = 2) OR (perf = 'unused' AND pump >= 3)) THEN 1 ELSE 0 END),
               SUM(CASE WHEN clock_attend_s % 60 != 0 OR (scene_s IS NOT NULL AND scene_s % 60 != 0) THEN 1 ELSE 0 END)
        FROM mob
    """).fetchone()
    expected = (
        counts["rows"], counts["returnedRecorded"], counts["completeSeconds"], counts["secondMismatches"],
        seconds["turnout"], seconds["travel"], seconds["attendanceComplete"], seconds["attendanceAll"],
        counts["maxAbsClockDeltaSeconds"], counts["clockViolations"],
        ledger["longest"]["attendanceSeconds"], ledger["longest"]["rowsAtMaximum"],
        counts["sceneUnrecorded"], seconds["sceneClock"],
        counts["homeRows"], counts["otherRows"], counts["unknownLocationRows"],
        counts["perfViolations"], 0,
    )
    assert actual == expected, (actual, expected)
    days, first, last = conn.execute(
        "SELECT COUNT(DISTINCT substr(mobilised, 1, 10)), MIN(mobilised), MAX(mobilised) FROM mob").fetchone()
    assert (days, first, last) == (ledger["source"]["distinctDays"], ledger["source"]["mobilisedFirst"], ledger["source"]["mobilisedLast"])
    print(f"Observed SQLite sums matched the Java ledger ({counts['rows']} mobilisations).")


def main():
    root = Path(__file__).resolve().parents[1]
    check_fixture(root)
    check_observed(root)


if __name__ == "__main__":
    main()
