# ODME: Operational Domain Modeling Environment

**Model the operational domain of an AI-based system, generate scenarios from it, and show how well these scenarios cover it.**

ODME is a free desktop application for engineers and researchers who build AI-based systems for safety-critical use, with a focus on aviation. You describe the operating conditions once, in one model. ODME generates scenarios from this model. You allocate them to data sets such as training and test, and ODME measures how well they cover the model.

ODME works with **scenarios**: descriptions of the conditions, not images or sensor data. A Python script turns them into input files for your simulator, and the simulator creates the data.

![Parameter coverage map: each row is one parameter of the operational design domain](docs/images/coverage_map.png)

*Coverage map of the 360 scenarios allocated to training, for runway detection. Each row is one parameter, each cell one bucket. Red: empty bucket. Yellow to green: few to many scenarios nearby.*

## What you can do with ODME

| Step | What ODME offers |
|---|---|
| **1. Describe** | Operational scenarios and requirements with an editor, linked to each other |
| **2. Model** | The operational domain and the operational design domain (ODD) as a System Entity Structure (SES), with variables, ranges, constraints and behaviors |
| **3. Generate** | Scenarios for every valid combination, sampled with constrained Latin hypercube sampling and a recorded seed |
| **4. Allocate** | You allocate each scenario to a data set, for example training, validation or test. A report checks for overlaps and held-out elements |
| **5. Measure** | Structural, parameter and pairwise coverage of the scenarios, in total or for each data set, before you create any data |
| **6. Trace** | From operational scenario and requirement to behavior tree and generated scenario, with automatic checks |
| **7. Hand over** | A Python script turns the scenarios into input files for your simulator. The simulator creates the images or sensor data |

### Scenario coverage at a glance

Choose all scenarios or only those allocated to one data set.

![Coverage report: options, parameter buckets and pairs covered by the scenarios for training](docs/images/coverage_report.png)

### Pairwise coverage that respects your constraints

ODME counts which combinations of two parameters occur in your scenarios. Combinations for which no valid scenario was found are marked as unreachable, so they don't count as gaps. You can also exclude a pair, but only with a written reason, which appears in the report.

![Pairwise coverage: green cells are covered, red cells are gaps, hatched cells are unreachable](docs/images/pairwise_coverage.png)

### Traceability at a glance

![Traceability matrix: operational scenarios, requirements, behavior trees and number of scenarios](docs/images/traceability_matrix.png)

### Operational scenarios as a starting point

![Operational Scenario Editor](docs/images/operational_scenarios.png)

### From scenarios to data

ODME does not create images or sensor data itself. It hands the scenarios over to a simulator:

1. In ODME, choose **Tools > Run Python Plugin...** and select [`scenario_setups.py`](odme-python/examples/scenario_setups.py) from this repository. You need Python 3.10 or newer.
2. The script writes one setup file (JSON) per scenario, with all parameter values and the data set the scenario is allocated to. It also writes a table of all scenarios.
3. Adapt the function `convert` in the script to your simulator, for example to turn a sun position into a date and time.
4. Run the simulator with these files. Store the scenario name with every image or recording, so that you can trace it back.

The files do not depend on a certain simulator.

## Features in detail

| Area | Functions |
|---|---|
| **Operational scenarios** | Editor for scenarios and requirements; only the essential fields are mandatory; traceability matrix (CSV export); seven trace checks (XML export) |
| **Domain model** | SES as graph and tree; variables, constraints and behaviors; templates |
| **Schema validation** | Checks the model and all generated scenarios against the ODME schema (XSD 1.1) |
| **ODD** | ODD Manager; YAML export with ranges, constraints, alternatives and behaviors |
| **Scenario generation** | Sliced Latin hypercube sampling with constraint repair; seed; skip or resample if no valid sample is found |
| **Allocation to data sets** | Allocate scenarios by selection, seed or rule; Dataset Report with six checks (XML export) |
| **Coverage** | Coverage estimate, parameter coverage map, pairwise coverage, comparison between data sets |
| **Behavior** | Behavior editor; behavior trees linked to operational scenarios; export and merge of XML |
| **Connection to simulators** | Python scripts that run on the open project and write input files for a simulator |

Constraints use a subset of XPath 2.0, see [CONSTRAINT_LANGUAGE.md](CONSTRAINT_LANGUAGE.md). Example: `if (@sun > @max_sun) then false() else true()`.

### What ODME does not do

- ODME creates scenarios, not images or sensor data. For those you need a simulator.
- Coverage shows how well the scenarios fill the modelled domain. It does not show that the model is complete, or that the data represent real operation.
- Schema validation checks the structure of a file, not whether the ODD is correct.
- Automatic generation does not support models with multi-aspect nodes.

## Get started

### Download

Get the latest version from the [Releases page](https://github.com/aeronautical-informatics/ODME/releases).

- **Windows:** extract the ZIP and start `ODME.exe`. Java is included. Keep the whole folder together.
- **Linux and macOS:** use the packages attached to the release.

The packages may be unsigned, so your system can show a warning at the first start.

### Your first five minutes

1. Copy the folder `examples/RunwayDetection` from this repository, choose **Domain Modelling > Open** and select the copy.
2. Look at the model in the graph, then click the **Validation** button in the toolbar.
3. Open **Operational Scenarios > Operational Scenario Editor**. The traceability matrix shows how scenarios, requirements and behavior trees belong together.
4. Switch to **Scenario Modelling** with the button at the bottom right. Open **Scenario Manager > Scenarios List** and click **Automatic Scenario Generation**. Set one sample per combination and choose **Resample** under **Advanced**. You get 225 scenarios, one for each valid combination.
5. Click **Estimate Coverage** and look at the **Parameter Coverage Map** and **Pairwise Coverage**.

The full manual is in ODME under **Help > User Manual**.

## Example: runway detection

The example models the operating conditions of a camera-based system that detects the runway during landing: five runways, distance, attitude, weather, light and sun position. It contains five operational scenarios, five requirements and five behavior trees. The screenshots on this page show this model with the full set of 900 scenarios, which you can download from the [Releases page](https://github.com/aeronautical-informatics/ODME/releases). Read more in [examples/RunwayDetection](examples/RunwayDetection/README.md).

It is a research example. Do not use it for operational purposes.

## Build from source

You need **Java 17 or newer** and **Maven 3.8 or newer**.

```bash
git clone https://github.com/aeronautical-informatics/ODME.git
cd ODME
mvn clean package -DskipTests
java -jar target/SESEditor-2.0.0-SNAPSHOT.jar
```

To build the Windows application with its own Java runtime, use a full JDK that includes `jpackage`:

```powershell
powershell -ExecutionPolicy Bypass -File .\launcher\build-windows-exe.ps1
```

The result is `dist\ODME\ODME.exe`. For Linux and macOS see [launcher/README-packaging.md](launcher/README-packaging.md).

Run the tests with `mvn test`. The Python plugin tests need Python; set `ODME_PYTHON` to the interpreter if it is not found.

## Documentation

- [CONSTRAINT_LANGUAGE.md](CONSTRAINT_LANGUAGE.md): how to write constraints
- [COVERAGE_MAP.md](COVERAGE_MAP.md): the parameter coverage map
- [ARCHITECTURE.md](ARCHITECTURE.md) and [DEVELOPER_GUIDE.md](DEVELOPER_GUIDE.md): structure of the code
- [CHANGELOG.md](CHANGELOG.md): what changed

## Contributing

Ideas, bug reports and pull requests are welcome. Please read [CONTRIBUTING.md](CONTRIBUTING.md) first.

## License

The ODME source code is released under the [MIT License](LICENSE).

ODME uses [mXparser](https://mathparser.org/mxparser-license/) to evaluate constraints. mXparser has its own license, which separates non-commercial and commercial use. If you want to use ODME commercially, please check the mXparser license first.
