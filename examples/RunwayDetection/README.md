# Runway detection example

This model describes the operating conditions of a camera-based function that detects the runway during an ILS CAT I approach, from 3 NM to the decision height. It shows how operational scenarios, the operational design domain (ODD), generated scenarios, coverage and trace links work together in ODME.

It is a research example. Do not use it for operational purposes.

## What the model contains

| Part | Content |
|---|---|
| Aircraft | Distance to the threshold, vertical and lateral path angle, yaw, pitch, roll |
| Runways | EDDS 25, EDDM 26R, LFQQ 26, LSZH 14, LIRF 16L, with threshold coordinates |
| Light | Day or twilight with lights on or off, night with lights on; sun elevation and azimuth |
| Sky | Nine combinations of cloud cover and rain; cloud base |
| Visibility | 550 to 10,000 m |

Five runways, five light options and nine sky options give 225 combinations.

The constraints exclude conditions that do not belong together:

- The runway must lie within the visibility.
- With a low cloud layer, the aircraft must be below the cloud base.
- The position of the sun must occur at that airport at some time of the year.

## Operational scenarios

| ID | Scenario | What it exercises |
|---|---|---|
| OS-1 | Stabilized approach | Detection from 3 NM to the decision height |
| OS-2 | Cloud break-out | "Not visible" in cloud, and fast detection after it |
| OS-3 | Go-around | No false detection when fog hides the runway |
| OS-4 | Approach at dusk | Change from daylight to runway lights |
| OS-5 | Parallel runway in view | The correct one of two parallel runways |

Each one has a behavior tree in `BehaviorTrees/` and one reference scenario. Five requirements are linked to them. OS-2 starts in cloud, outside the ODD, on purpose.

## Try it

1. In ODME, choose **Domain Modelling > Open** and select this folder. To keep the original, work on a copy.
2. Open **Operational Scenarios > Operational Scenario Editor** and look at the four tabs.
3. Switch to **Scenario Modelling** with the button at the bottom right. Open **Scenario Manager > Scenarios List** and click **Automatic Scenario Generation**. Set one sample per combination, enter a seed, for example 42, and choose **Resample** under **Advanced**. You get 225 scenarios.
4. Click **Estimate Coverage**. The bucket widths are already set in `coverage.json`.

## From scenarios to images

Choose **Tools > Run Python Plugin...** and select [`scenario_setups.py`](../../odme-python/examples/scenario_setups.py). It writes one setup file per scenario into the folder `plugin_output` of the project. Adapt the script to your simulator, and let the simulator create the images.

## The full set of 900 scenarios

The file `RunwayDetection_900_scenarios.zip` on the [Releases page](https://github.com/aeronautical-informatics/ODME/releases) contains the same model with 900 scenarios. Each scenario is allocated to one of six data sets. The table shows how well the scenarios of each data set cover the model:

| Data set | Scenarios | Runways | Buckets covered | Pairs covered |
|---|---|---|---|---|
| Training | 360 | without LIRF 16L | 262 of 263 | 95.3 % |
| Validation | 180 | without LIRF 16L | 260 of 263 | 85.4 % |
| Test-ID | 180 | without LIRF 16L | 262 of 263 | 85.3 % |
| Test-A | 135 | only LIRF 16L | 252 of 263 | 73.6 % |
| Test-B | 40 | without LIRF 16L | dynamic scenarios | dynamic scenarios |
| Reference | 5 | without LIRF 16L | dynamic scenarios | dynamic scenarios |

LIRF 16L is held out of training, to test a runway that the detector has not seen (`datasets.json`).

## Notes

- This example contains scenarios, not images. The data set of a scenario says what its images will be used for.
- Coverage shows how well the scenarios fill this model. It does not show that the model is complete, or that the scenarios represent real operation.
- The runway data are rounded and may be out of date. Take current values from the official aeronautical publications.
