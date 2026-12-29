"""Tests for the scenario setup example, using the runway detection project."""

import csv
import json
import subprocess
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
SCRIPT = ROOT / "odme-python" / "examples" / "scenario_setups.py"
PROJECT = ROOT / "examples" / "RunwayDetection"


def run(tmp_path, *source):
    return subprocess.run(
        [sys.executable, str(SCRIPT), *source, "--output-dir", str(tmp_path / "out")],
        check=True, capture_output=True, text=True)


def test_writes_one_setup_per_scenario(tmp_path):
    run(tmp_path, "--project-dir", str(PROJECT))
    assert len(list((tmp_path / "out" / "setups").glob("*.json"))) == 5
    setup = json.loads((tmp_path / "out" / "setups" / "OS2_CloudBreakOut_EDDS25.json").read_text("utf-8"))
    assert setup["dataset"] == "Reference"
    assert setup["parameters"]["CloudBaseFt"] == 600.0
    assert setup["parameters"]["CloudCoverOkta"] == 8
    assert setup["parameters"]["IcaoCode"] == "EDDS"
    assert "Overcast_Rain" in setup["entities"]
    assert setup["behaviorFile"] == "OS2_CloudBreakOut_EDDS25/MergedXMLforxsd.xml"
    with (tmp_path / "out" / "scenarios.csv").open(encoding="utf-8") as file:
        assert len(list(csv.DictReader(file))) == 5


def test_accepts_the_export_file_from_odme(tmp_path):
    export = tmp_path / "plugin_export.json"
    export.write_text(json.dumps({"project": {"directory": str(PROJECT)}}), encoding="utf-8")
    assert "Wrote 5 setup files" in run(tmp_path, "--odme-project", str(export)).stdout
