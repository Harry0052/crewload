"""Fetch two federal national aggregate reports; verify and export selected counts."""
import argparse
import hashlib
import json
import re
import subprocess
import tempfile
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
REPORT = "https://www.nifc.gov/sites/default/files/NICC/2-Predictive%20Services/Intelligence/Annual%20Reports/"
SOURCES = {2024: ("2024/annual_report_2024.pdf", 27), 2025: ("2025/annual_report_2025_4.pdf", 28)}
FORMAT = re.compile(
    r"NICC received ([\d,]+) crew requests in (\d{4})\.\s+Of those requests:\s+"
    r"([\d,]+) were filled,\s+([\d,]+) were\s+canceled and ([\d,]+) were UTF"
)

def extract(blob, year):
    match = FORMAT.search(blob)
    if not match:
        raise ValueError(f"{year}: request-count paragraph not found")
    requests, report_year, filled, canceled, unavailable = [int(x.replace(",", "")) for x in match.groups()]
    if report_year != year or requests != filled + canceled + unavailable:
        raise ValueError(f"{year}: report year or reconciliation mismatch")
    return {"year": year, "requests": requests, "filled": filled,
            "canceled": canceled, "unavailable": unavailable}

def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--pdf-dir", type=Path, help="Use local PDF files named 2024.pdf and 2025.pdf")
    args = parser.parse_args()
    result = []
    with tempfile.TemporaryDirectory() as temporary:
        for year, (path, page) in SOURCES.items():
            pdf = (args.pdf_dir or Path(temporary)) / f"{year}.pdf"
            if args.pdf_dir is None:
                subprocess.run(["curl", "-fLsS", "--max-time", "40", REPORT + path, "-o", str(pdf)], check=True)
            blob = subprocess.check_output(["pdftotext", "-layout", "-f", str(page), "-l", str(page), str(pdf), "-"], text=True)
            row = extract(blob, year)
            row |= {"source": REPORT + path + f"#page={page}", "sha256": hashlib.sha256(pdf.read_bytes()).hexdigest()}
            result.append(row)
    (ROOT / "web/nicc.json").write_text(json.dumps(result, indent=2) + "\n", encoding="utf-8")

if __name__ == "__main__":
    main()
