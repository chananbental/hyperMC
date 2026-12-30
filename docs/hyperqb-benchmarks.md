# HyperQB 2.0 synchronous benchmarks

List the inputs, then run one case per JVM with Java 25 and Spot.

```powershell
.\gradlew.bat benchmarkHyperQB
.\gradlew.bat benchmarkHyperQB -Pcase=NI_incorrect
.\gradlew.bat benchmarkHyperQB -Pcase=robotic_sp_1600 -Pstrategy=scc
```

Strategies are `exact` (default), `scc` and `reachability`. The last two can
finish inconclusively. Local runs append to `build/hyperqb/artifact/results.tsv`.

## Remote Slurm jobs

Extract the portable benchmark ZIP on the server and activate the
environment with Java 25 and Spot. Run these commands from the extracted
`hypermc-benchmarks` directory. Each submit example creates a separate job.

```bash
bash run-benchmarks.sh hyperqb list
bash run-benchmarks.sh submit hyperqb NI_incorrect exact
bash run-benchmarks.sh submit hyperqb all scc --cpus-per-task=2 --mem=16G --time=04:00:00
HYPERQB_HEAP=8g bash run-benchmarks.sh submit hyperqb all all --cpus-per-task=2 --mem=16G --time=12:00:00
```

Choose a case name or `all`, then a strategy or `all`. Extra arguments go to
`sbatch`, including `--account` and `--partition`. Defaults are one CPU, 8 GiB
of memory, two hours and a 4 GiB Java heap. Leave memory for Spot and JVM
overhead. The job runs serially in fresh JVMs. CPU allocation sets the JVM
processor count and OpenMP thread count. The time limit covers the entire job.

Each completed check appends one row to `results/job-JOBID/results.tsv`.
The columns give case, strategy, states, verdict, refinement rounds, checker
time in milliseconds and diagnostic detail. Inconclusive checks are recorded
separately from errors. A failed JVM sets a nonzero job exit status and the
launcher attempts the remaining cases. A hard kill can leave the current row
missing. Check `hypermc-hyperqb-JOBID.out` and `.err` for progress and failures.
Inside an interactive allocation, omit `submit` and all resource options.

## Reading the results

The 14 default inputs follow the HyperQB command lines in the authors'
[Zenodo artifact, record 20085800](https://zenodo.org/records/20085800),
file `build/HyperRUSTY/run_hltl_1.sh` inside the image. HyperMC checks unbounded
HyperLTL. HyperQB uses bounds and backend-specific semantics. Compare the
three HyperMC strategies on identical inputs. Treat published times as context.

* `states` counts the full loaded HyperMC graph before any approximation.
  `smvStates` excludes the synthetic start, and `paperStates` transcribes
  Table 1. None of these reports how many states a strategy explored.
* `propertySource` identifies the archived property. `autoHyper` is the local
  reference on the explicit input. SAT_INIT records a sufficient initial-action
  proof. A dash means no reference.
* `comparison` is AGREES or DISAGREES only for two conclusive verdicts.
  AGREES_BY_INVARIANT denotes agreement established by an initial-action
  proof. UNVERIFIED covers inconclusive checks and missing references.
  Disagreements are written before the job reports failure.
* The launcher checks the model and formula against audited SHA-256 hashes.
  Use a fresh job directory. Old TSV headers are rejected.

| Case | Paper | NuSMV | HyperMC | AutoHyper |
|---|---:|---:|---:|---|
| `bakery11` | 12544 | 1924 | 1924 | UNSAT |
| `bakery3` | 167 | 167 | 167 | UNSAT |
| `bakery7` | 996 | 2429 | 2429 | UNSAT |
| `bakery9` | 8464 | 1347 | 1347 | UNSAT |
| `NI_correct` | 4761 | 68 | 69 | SAT |
| `NI_incorrect` | 4761 | 17 | 17 | UNSAT |
| `robotic_robustness_100` | 266 | 527 | 528 | SAT |
| `robotic_robustness_1600` | 1212 | 2427 | 2428 | SAT_INIT |
| `robotic_robustness_3600` | 1852 | 1904 | 1905 | SAT_INIT |
| `robotic_robustness_400` | 572 | 1147 | 1148 | SAT |
| `robotic_sp_100` | 49 | 1573 | 1573 | SAT |
| `robotic_sp_1600` | 248 | 3245 | 3245 | SAT |
| `robotic_sp_3600` | 357 | 404 | 404 | SAT |
| `robotic_sp_400` | 126 | 891 | 891 | SAT |

Only Bakery3 matches the published count. All 14 archived models matched
the previously imported GitHub files byte for byte. The NuSMV audit
confirmed every initial state, state label and transition after the two
syntax repairs below. The reason for the remaining published count
differences is unresolved. No graph was padded or reduced to fit Table 1.

## Formula differences that matter

The four `robotic_robustness_*` cases now follow the archived HyperQB
`robotic_robustness_formula.hq`. It asks whether some trace eventually
agrees with each other trace on whether action 1 is selected. All initial
actions are 1, so the formula is true immediately. These are poor tests
of robust navigation. Direct AutoHyper checks of sizes 1600 and 3600
failed in Spot or timed out. For both, AutoHyper proved `forall a. X(act1_a)`
on the entire graph. Totality and nonempty initial sets ensure an existential
trace exists, and every pair agrees at the first original position.
Table 1 prints the opposite quantifier order.

The authors' AutoHyper command uses `AH_formulas/5.1.hq`, the full
robust-path implication. The previous HyperMC bundle used this stronger
property for all four cases. Run it separately under an explicit alias.
Do not pool previous robustness results with the new default cases.

```bash
bash run-benchmarks.sh submit hyperqb full_robustness_1600 all --mem=16G --time=04:00:00
```

Use suffix 100, 400, 1600 or 3600. The optional aliases are excluded from
`all`. They have no default AutoHyper reference. The archived Bakery3
and Bakery11 AutoHyper files also differ in their lists of comparisons.
We use the HyperQB symmetry files and check the corresponding translated
formulas on the same explicit systems.

The single start state for NI_correct and the robustness models branches
to every original initial valuation. One outer X skips that position on
every trace, preserving the original time-zero observations. Bakery line
equality compares all three bits. NuSMV requires a missing semicolon
in SP 1600 and removal of four duplicate direction declarations in SP 3600.
The audit applies those fixes in memory and retains the direction definitions.

See `benchmarks/hyperqb/README.md` in the source checkout for reproduction.
