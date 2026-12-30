# HyperQB 2.0 synchronous benchmarks

List the inputs, then run one case per JVM with Java 25 and Spot.

```powershell
.\gradlew.bat benchmarkHyperQB
.\gradlew.bat benchmarkHyperQB -Pcase=NI_incorrect
.\gradlew.bat benchmarkHyperQB -Pcase=robotic_sp_1600 -Pstrategy=scc
```

Strategies are `exact` (default), `scc` and `reachability`. The last two can
finish inconclusively. Local runs append to `build/hyperqb/results.tsv`.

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

## Inputs and interpretation

These are 14 single-system cases from Table 1 of the supplied HyperQB 2.0
paper. The source is the authors' [HyperRUSTY synchronous suite](https://github.com/HyperQB/HyperRUSTY/tree/9496761c2b01a623408d1b3cd218236410914524/benchmarks/sync).
The explicit graphs and paired formulas live in `src/test/resources/hyperqb`.
The manifest counts reachable states and distinct edges, including any added
start state. Several counts differ from the paper. These are unbounded
HyperMC checks and have no assumed verdict from bounded HyperQB runs.

| Source directory | Model suffixes in order | HyperMC states | Property file |
|---|---|---|---|
| 1_bakery | 3, 7, 9, 11 | 167, 2429, 1347, 1924 | symmetryN.hq |
| 3_ni | correct, incorrect | 69, 17 | NI_formula.hq |
| 5_planning, robotic_robustness | 100, 400, 1600, 3600 | 528, 1148, 2428, 1905 | robotic_robustness_formula2.hq |
| 5_planning, robotic_sp | 100, 400, 1600, 3600 | 1573, 891, 3245, 404 | robotic_sp_formula.hq |

The graphs enumerate reachable tuples of initialized variables. Each step
uses the first matching case per variable on the current tuple and takes
the Cartesian product of all next-value choices. Derived definitions are
evaluated on the current tuple. For SP 3600 the direction definitions
take precedence over duplicate variable declarations. Only property
observations are labelled. Bakery line equality compares three bits,
including bits that remain false. The source keeps processes 3 and up
at line zero. NI compares individual PIN and result bits.

For NI_correct and robustness, a fresh start branches to all original
initial valuations. An outer X skips exactly that shared extra position
on every trace. The robustness property uses the full action-sequence
implication from the second formula file, with GOAL mapped to gOAL.
Its existential-universal prefix follows that file and differs from the
paper's universal-existential row. The first file only compares action 1.
The grid suffix identifies the source file, not a reachable-state count.
