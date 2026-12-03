"""Reconcile indexed SQLite window analysis to the Java output."""
import csv
import json
import sqlite3
import subprocess
from pathlib import Path

def main():
    root = Path(__file__).resolve().parents[1]
    expected = json.loads((root / "web/plans.json").read_text())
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
    for scenario, comparison in expected["plans"].items():
        for row in comparison["crews"]:
            args = {"scenario": scenario, "crew": row["name"], "window_start": 0,
                    "window_end": expected["reviewMinutes"]}
            actual = conn.execute(query, args).fetchone()
            assert actual == (row["duty"], row["travel"], row["longest"]), (args, actual)
            plan = conn.execute("EXPLAIN QUERY PLAN " + query, args).fetchall()
            seen_index |= any("SEARCH interval USING INDEX interval_scenario_crew_start" in p[3] for p in plan)
    assert seen_index, "Expected SQLite to filter via the composite index"
    print("12 SQLite ledger comparisons matched Java; composite lookup index verified.")

if __name__ == "__main__":
    main()
