#!/usr/bin/env python3
"""Turn the scenarios of an ODME project into setup files for a simulator.

For each saved scenario, the script writes one JSON file with the selected
entities, all parameter values, the data set the scenario is allocated to, and
the path of the scenario file with its behavior tree. A table lists all
scenarios.

The files do not depend on a simulator. To support your simulator, change the
function ``convert``: map each parameter to a setting and convert its unit.
The script does not start a simulator and does not create images.

From ODME:   Tools > Run Python Plugin... > select this file
Standalone:  python scenario_setups.py --project-dir path/to/project --output-dir out
"""

from __future__ import annotations

import argparse
import csv
import json
import xml.etree.ElementTree as ET
from pathlib import Path


def convert(setup: dict) -> dict:
    """Change this function for your simulator. By default nothing is converted."""
    return setup


def _value(var: ET.Element):
    text = var.get("default", "")
    kind = var.get("type", "string")
    if kind == "int":
        return int(float(text))
    if kind in ("double", "float"):
        return float(text)
    if kind == "boolean":
        return text.strip().lower() == "true"
    return text


def read_scenario(xml_file: Path) -> tuple[list[str], dict]:
    """Return the entity names and the parameter values of one scenario file."""
    entities: list[str] = []
    found: list[tuple[str, str, object]] = []

    def walk(element: ET.Element, entity: str) -> None:
        for child in element:
            if child.tag == "entity":
                entities.append(child.get("name", ""))
                walk(child, child.get("name", ""))
            elif child.tag == "var":
                found.append((entity, child.get("name", ""), _value(child)))
            else:
                walk(child, entity)

    root = ET.parse(xml_file).getroot()
    walk(root, root.get("name", ""))
    names = [name for _, name, _ in found]
    # The entity is added only if two entities use the same parameter name.
    parameters = {
        (f"{entity}.{name}" if names.count(name) > 1 else name): value
        for entity, name, value in found
    }
    return entities, parameters


def export_setups(project_dir: Path, output_dir: Path) -> list[dict]:
    """Write one setup file per scenario and the table. Return all setups."""
    entries = json.loads((project_dir / "scenarios.json").read_text(encoding="utf-8"))
    setup_dir = output_dir / "setups"
    setup_dir.mkdir(parents=True, exist_ok=True)
    setups = []
    for entry in entries:
        scenario = entry["scenario"]
        name = scenario["name"]
        xml_file = project_dir / name / "xmlforxsd.xml"
        if name == "InitScenario":
            continue
        if not xml_file.is_file():
            print(f"Skipped {name}: no scenario file xmlforxsd.xml")
            continue
        entities, parameters = read_scenario(xml_file)
        merged = project_dir / name / "MergedXMLforxsd.xml"
        setup = {
            "scenario": name,
            "dataset": scenario.get("dataset", ""),
            "seed": scenario.get("seed", ""),
            "entities": entities,
            "parameters": parameters,
            "behaviorFile": f"{name}/{merged.name}" if merged.is_file() else None,
        }
        (setup_dir / f"{name}.json").write_text(
            json.dumps(convert(setup), indent=2, ensure_ascii=False), encoding="utf-8")
        setups.append(setup)

    columns = list(dict.fromkeys(key for s in setups for key in s["parameters"]))
    with (output_dir / "scenarios.csv").open("w", newline="", encoding="utf-8") as file:
        writer = csv.writer(file)
        writer.writerow(["scenario", "dataset", "setup_file", *columns])
        for s in setups:
            writer.writerow([s["scenario"], s["dataset"], f"setups/{s['scenario']}.json",
                             *(s["parameters"].get(c, "") for c in columns)])
    return setups


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    source = parser.add_mutually_exclusive_group(required=True)
    source.add_argument("--odme-project", type=Path, help="export file, passed by ODME")
    source.add_argument("--project-dir", type=Path, help="folder of the ODME project")
    parser.add_argument("--output-dir", type=Path, required=True)
    args = parser.parse_args()

    project_dir = args.project_dir
    if project_dir is None:
        export = json.loads(args.odme_project.read_text(encoding="utf-8"))
        project_dir = Path(export["project"]["directory"])
    setups = export_setups(project_dir, args.output_dir)
    print(f"Wrote {len(setups)} setup files to {args.output_dir}")


if __name__ == "__main__":
    main()
