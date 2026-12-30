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
HYPERQB_TIMEOUT_SEC=120 bash run-benchmarks.sh submit hyperqb new all --cpus-per-task=2 --mem=16G --time=04:00:00
HYPERQB_HEAP=8g bash run-benchmarks.sh submit hyperqb all all --cpus-per-task=2 --mem=16G --time=12:00:00
```

Choose a case name, `original` (14), `new` (33) or `all` (47), then a strategy
or `all`. The full suite runs 141 checks serially. Extra arguments go to
`sbatch`, including `--account` and `--partition`. Defaults are one CPU, 8 GiB
of memory and a 4 GiB Java heap. Leave memory for Spot and JVM
overhead. The job runs serially in fresh JVMs. CPU allocation sets the JVM
processor count and OpenMP thread count. Slurm `--time` covers the entire job.
The submit wrapper estimates a default from the number of checks, the
per-check timeout, five seconds overhead per check and five minutes of slack.

`HYPERQB_TIMEOUT_SEC` defaults to 120 seconds per case and strategy, including
worker startup and Spot. The supervisor stops a timed-out worker, records
`TIMEOUT` with `UNVERIFIED` and continues. `HYPERQB_MAX_ROUNDS` defaults
to 20 in these benchmarks. Set it to 5 to reproduce the old refinement cap.
Both settings take positive integers and also work with the Gradle task.
Successful rows time the checker alone. Timeout rows time the whole worker.
A scheduler kill can interrupt even the supervisor.

Each completed check appends one row to `results/job-JOBID/results.tsv`.
The columns give case, strategy, states, verdict, refinement rounds, checker
time in milliseconds and diagnostic detail. Inconclusive checks are recorded
separately from errors. A failed JVM sets a nonzero job exit status and the
launcher attempts the remaining cases. A hard kill can leave the current row
missing. Check `hypermc-hyperqb-JOBID.out` and `.err` for progress and failures.
Inside an interactive allocation, omit `submit` and all resource options.

## Reading the results

The 47 inputs follow the HyperQB command lines in the authors'
[Zenodo artifact, record 20085800](https://zenodo.org/records/20085800),
scripts `build/HyperRUSTY/run_hltl_1.sh` and `run_hltl_2.sh` inside the image. HyperMC checks unbounded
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

## Job 1641577 and the original 14 cases

| Strategy | SAT | UNSAT | Inconclusive | Spot errors | Total seconds |
|---|---:|---:|---:|---:|---:|
| exact | 4 | 5 | 0 | 5 | 1198.6 |
| scc | 6 | 4 | 2 | 2 | 1373.6 |
| reachability | 0 | 4 | 5 | 5 | 1234.4 |

All 23 conclusive rows agreed with their references. Both approximation
strategies exhausted five rounds on both NI cases. Reachability also ran
out on SP 100, 400 and 3600. Failed complement calls consumed 3004 of
3807 seconds. All three SP 1600 errors reported Spot's 32 acceptance-set
limit. The nine robustness errors had empty stderr, so their cause remains
unknown. The new outer existential check asks whether any system word lies
outside the projected violation language. It avoids materializing the final
complement. Product exploration now drops guards falsified by the current
state before visiting successors, preserving all feasible runs.

A 120-second cap would have stopped ten failed runs and two successful
SCC runs. Use `HYPERQB_TIMEOUT_SEC=360` for Bakery7 and Bakery11 if needed.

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

Among the original 14, only Bakery3 matches the published count. All 14 archived models matched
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

## Additional Table 1 cases

The following counts include the union of all distinct input systems.
A shared start adds one state for multiple initial choices. Each trace is
restricted to the system assigned in the archived command. The domain
condition is an implication for a universal and a conjunction for an
existential. Component tags never change after the shared start. Moving
the guarded quantifiers to the front preserves truth because every domain
is nonempty and each tag depends only on its own trace.

| Case | Paper | NuSMV | HyperMC | AutoHyper |
|---|---:|---:|---:|---|
| `snark1` | 4914/548 | 2128 | 2129 | UNSAT |
| `nrp_correct` | 69 | 63 | 63 | SAT |
| `nrp_incorrect` | 69 | 34 | 34 | UNSAT |
| `mutation` | 32 | 30 | 31 | SAT |
| `coterm` | 9 | 53 | 53 | SAT |
| `deniability` | 13 | 2199 | 2200 | - |
| `buffer_scheduled_classic` | 42 | 228 | 229 | UNSAT |
| `buffer_scheduled_intrans_od` | 42 | 228 | 229 | SAT |
| `buffer_scheduled_intrans_gmni` | 42 | 228 | 229 | SAT |
| `buffer_unscheduled_classic` | 16 | 876 | 877 | UNSAT |
| `niexp_tini` | 16 | 576 | 577 | SAT |
| `niexp_tsni` | 16 | 576 | 577 | SAT |
| `ksafety` | 35 | 462 | 463 | SAT |
| `mapsynth1` | 9 | 33 | 34 | SAT |
| `mapsynth2` | 10 | 499 | 500 | - |
| `teamltl_v1` | 65 | 65 | 66 | UNSAT |
| `teamltl_v2` | 257 | 145 | 146 | UNSAT |
| `ndet_v1` | 4 | 6 | 7 | UNSAT |
| `ndet_v2` | 17 | 33 | 34 | UNSAT |
| `ndet_v3` | 8 | 34 | 34 | UNSAT |
| `bank_v1` | 20 | 864 | 865 | UNSAT |
| `bank_v2` | 15 | 155 | 156 | UNSAT |
| `bank_v3` | 14 | 146 | 147 | UNSAT |
| `constructor` | 26 | 153 | 154 | SAT |
| `bidding_safe_1` | 17 | 6 | 6 | SAT |
| `bidding_safe_2` | 12 | 33 | 33 | SAT |
| `bidding_safe_3` | 16 | 577 | 577 | SAT |
| `bidding_unsafe` | 15 | 153 | 153 | UNSAT |
| `iqueue` | 89 | 15874 | 15875 | - |
| `keypad` | 6 | 400 | 401 | - |
| `simple_queue` | 49 | 22 | 23 | UNSAT |
| `emm_aba` | 56 | 2976 | 2977 | UNSAT |
| `lazy_list` | 34 | 16189 | 16190 | - |

A dash marks an AutoHyper timeout at 35 seconds. References apply to the
translated, unbounded inputs. They do not establish equivalence to a
bounded HyperQB run or explain the paper's state-count discrepancies.

## Running the authors' SMT implementation

From the compiled HyperRUSTY checkout with the HyperQB environment active,
submit the separate script from the extracted bundle. It uses the authors'
two drivers and GNU time. Replace the example path with your bundle path.

```bash
TIMEOUT_SEC=120 sbatch --export=ALL --cpus-per-task=2 --mem=16G --time=04:00:00 /path/to/hypermc-benchmarks/hyperqb14.sbatch all
```

The filename is retained for compatibility. Select `original` (default),
`new` or `all`. Find timings in `results-hyperqb-JOBID/results.csv` and
inspect each case's `run.log` for the native solver output.
