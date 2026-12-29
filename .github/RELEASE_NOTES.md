## ODME: operational scenarios, allocation to data sets, pairwise coverage and traceability

### New

- **Operational Scenario Editor:** operational scenarios and requirements, linked to each other and to behavior trees.
- **Traceability:** matrix (CSV export) and seven trace checks (XML export).
- **Scenario generation:** sliced Latin hypercube sampling with constraint repair, a recorded seed, and the choice to skip or resample a combination.
- **Allocation to data sets:** allocate each scenario to a data set by selection, seed or rule. The Dataset Report runs six checks.
- **Pairwise coverage:** gaps and unreachable cells for every pair of parameters. A pair can be excluded with a written reason.
- **Scenario coverage per data set,** with bucket widths saved in the project.
- **New coverage map:** one cell per bucket, red if empty, shaded from yellow to green if covered.
- **Schema validation** of models and generated scenarios (XSD 1.1).
- **New user manual:** describes all functions above (Help > User Manual).
- **YAML export** with constraints, alternatives and behaviors.
- **From scenarios to a simulator:** the Python script `odme-python/examples/scenario_setups.py` writes one setup file per scenario. Adapt it to your simulator.
- **New example:** runway detection during landing, in `examples/RunwayDetection`. The full set of 900 scenarios is attached as `RunwayDetection_900_scenarios.zip`.

### Hidden

Some older functions are no longer shown in the menus: import from Cameo, Cartesian generation, scenarios from CSV, Generate Samples, Execution and Feedback Loop.

### Download and run

**Windows:** extract the Windows ZIP and run `ODME/ODME.exe`. Keep the whole folder together; it includes Java. Save your projects before you replace an older application folder.

**Linux and macOS:** use the packages attached below.

The packages may be unsigned, so your system can show a warning at the first start.

### Known limits

- ODME creates scenarios, not images or sensor data.
- The older plugin examples for the runway sign classifier need a complete export file. They do not run from the menu.
- Automatic generation does not support models with multi-aspect nodes.
