# HyperMC / HyperQB 2.0 comparison plan

Status: proposed experiment and implementation plan, researched November 17,
2026. No large models have been generated or benchmarks run for this plan.
All large generation, model enumeration and performance runs belong on the
university's compute nodes through Slurm. Local work is limited to building
portable packages and small regression checks.

## Paper and sources

HyperQB 2.0 unfolds a program and a hyperproperty to a depth bound, then encodes
the problem for SMT (Z3) or QBF (QuAbS). This contrasts with HyperMC's explicit
systems, Buchi automata and approximation/refinement. Bounded semantics enable
sound one-sided conclusions; selected loop-condition encodings address cyclic
cases. A finite search without a bug is not automatically a proof of an
unbounded property. The tool also supports asynchronous specifications, outside
our current comparison scope. See the [paper, Sections 2-4](https://link.springer.com/chapter/10.1007/978-3-032-32519-8_26).

Reproducibility sources:

- [Paper artifact, Zenodo record 20085800](https://zenodo.org/records/20085800):
  archive version v4, about 2.4 GB. Preserve its checksum and documentation.
- [HyperQB source and CLI documentation](https://github.com/HyperQB/HyperRUSTY):
  build and invocation details, backend dependencies and benchmark scripts.
- [Author case-study index](https://hyperqb.github.io/index.html): models and
  formula descriptions. Use pinned executable inputs from the artifact rather
  than retyping the explanatory formulas on the website.

The paper and current repository have different table numbering. Identify suites
by benchmark names and artifact paths, not just script/table numbers. Pin the
artifact version for reproduction; test a newer source commit only as a separate
configuration. Do not compare our server times directly with published times
from different hardware.

## Questions and configurations

Measure three questions separately: agreement of conclusive verdicts, time to a
sound bug/proof, and the benefit of HyperMC approximation relative to exact
checking as size, branching and SCC structure change.

Initial configurations:

| ID | Solver configuration | Role |
| --- | --- | --- |
| hypermc-exact | exact under / exact over | Full-semantics baseline |
| hypermc-reachable | reachable under / reachable over | Approximation comparison |
| hypermc-scc | SCC under / SCC over | Refinement comparison |
| hyperqb-smt | Pinned HyperQB, Z3 | Main new competitor |
| hyperqb-qbf | Same HyperQB, QuAbS | Secondary backend comparison |
| autohyper | Pinned AutoHyper with recorded effective mode | Independent baseline |

Do not initially multiply every under/over strategy combination. Add mixed
strategies only for a motivated follow-up. Record backend and Spot versions,
commit/package hashes, flags, formula polarity and witness settings.

## 1. Establish the semantic contract

The direct comparison is finite-state, synchronous HyperLTL. Initially exclude
A-HLTL trajectory quantifiers, infinite integer domains and Verilog-only cases.
List exclusions as unsupported, not as timeouts or wrong answers.

For each case and invocation record original property, checked property (possibly
its negation), quantified model domains, bounded semantics, bound k, loop mode,
and evidence for completeness. Keep raw solver SAT/UNSAT alongside a normalized
property outcome:

| Normalized outcome | Interpretation |
| --- | --- |
| HOLDS | Full property established under justified semantics/completeness |
| VIOLATED | Sound refutation of the original property |
| BOUNDED_ONLY | Bounded encoding decided, but no justified unbounded conclusion |
| UNKNOWN | Backend cannot decide |
| INCONCLUSIVE | HyperMC approximation exhausted its refinement policy |
| TIMEOUT / OOM / ERROR / UNSUPPORTED | Distinct operational outcomes |

Write and test the adapter's polarity/semantics truth table before accepting
results. The mapping depends on semantics and whether the property was negated;
do not equate the backend's SAT token with our `holds=true`.
The [author background documentation](https://hyperqb.github.io/background_theory_tabs.html)
describes the bounded encodings. Check the pinned implementation too.

For cyclic cases, ordinary bounded exhaustion does not establish HOLDS. Use a
supported loop-condition configuration with its assumptions checked, or leave
the result BOUNDED_ONLY. Start with artifact terminating examples and documented
halting semantics; derive a sufficient termination bound from the model rather
than from an assumed state-count rule.

Keep verdict-only and witness-producing experiments separate. Our current
`check()` reconstructs counterexamples on some negative cases, so a genuinely
verdict-only comparison requires a tested, explicit reconstruction option or
must disclose the extra work. AutoHyper currently receives `--witness` and
`--incl-spot`, which causes a switch to complementation mode. Record the actual
mode; do not describe these runs as inclusion-based. Changing witness settings
must leave the property decision unchanged and receive regression coverage.

## 2. Preserve inputs across representations

There are two tracks:

1. Reproduce selected paper instances from their original pinned NuSMV inputs.
   Enumerate reachable valuations to our JSON format using a validated frontend;
   use AutoHyper's frontend where its NuSMV subset supports the input, or an
   established exporter. Do not write an unchecked general NuSMV interpreter.
2. Generate controlled families from a common finite transition-system
   definition. Export the identical graph to HyperMC JSON, AutoHyper explicit
   format and a HyperQB-compatible NuSMV encoding.

For each conversion preserve initial states, labels, every transition, value
domains, simultaneous updates and nondeterministic choices. Do not independently
combine correlated next-state updates. Preserve terminal self-loops and halt
predicates deliberately; never silently totalize deadlocks or delete cycles.

Our `SystemModel` currently has one initial state and one system for all trace
variables. Start with compatible cases. Multiple initials need a tested
extension or a formally justified encoding. Adding an initial selector step
changes time zero and `X`; it cannot be inserted without transforming the
property accordingly. Multi-model cases such as SNARK require explicit trace
domains or a proved tagged-domain encoding before inclusion in the main table.
Do not conflate agent/reference/implementation models into an unrestricted union.

Arithmetic cross-trace predicates require translation into Boolean propositions
(e.g. bitwise equality on a finite domain), not a new AP labeled independently
on each trace. Preserve widths, signedness and comparisons. Keep AP mapping and
formula ASTs in the manifest. Relational encodings and domain restrictions need
tests before performance experiments.

Validate small instances using graph/valuation correspondence, one-step
successors, property/negation controls and independent exact-tool agreement.
For an alternating property, a single displayed trace is not necessarily a
complete counterexample certificate. Validate it only to the extent justified
by the quantifier structure. Quarantine every conclusive disagreement.

## 3. Select paper cases and scaling families

Begin with the paper's synchronous suite. Useful size anchors from its Table 1
are Bakery7 (996 states), Bakery9 (8,464), Bakery11 (12,544), and NI correct and
incorrect (4,761 each). The SNARK pair has 4,914 / 548 states and is deferred
until multi-model support is validated. These are reported values to reproduce,
not guaranteed counts for a different exporter/version.

Planning provides nominal 10x10, 20x20, 40x40 and 60x60 grids. These dimensions
are not reachable-state counts: variables and reachable valuations determine
the state graph. Measure both. See the [author planning models](https://hyperqb.github.io/case-studies/planning/shortest_path.html).

For controlled extensions use this staged matrix, not its full Cartesian product:

| Family | Scale parameters | Question |
| --- | --- | --- |
| Noninterference | 1, 2, 4, 8, 16, 32 secret/input values; safe/leaking pairs | Branching versus size |
| Grid planning | 10, 20, 40, 60 cells per side; later larger if tractable | Longer paths and EA/AE formulas |
| SCC graphs | 100, 300, 1k, 3k, 10k, 30k reachable states; 100k only after pilot | When SCC refinement helps |
| Quantifier stress | AA, EE, AE, EA, AAE, AEA, EAE; then selected four/five-trace formulas | Alternation versus graph size |

For SCC graphs vary number/size of SCCs, sparse versus dense connections,
branching, and distance to a planted violation. Hold state count fixed for a
subset to isolate structure. Include deep violations and properties that hold,
so early bug finding cannot dominate the suite. Use fixed seeds and three
independent instances per synthetic point initially. Do not plant a bug by
creating only unreachable states.

Test two-trace cases first. Increase quantifier depth at smaller graph sizes;
explicit trace products can grow roughly as a power of graph size even before
automata operations. Do not promise a 10k-state, five-trace run will finish.
Keep unmodified paper instances separate from scaled derivatives and name every
changed parameter. Add difficult small nondeterministic cases as well as large
graphs; state count alone is not a difficulty measure.

## 4. Replace the timing methodology

Build a manifest-driven process runner rather than expanding the existing
fixed six-system JUnit loop. Each measurement gets a fresh process, isolated
working directory and immutable input manifest. Build before timing; do not
invoke Cargo/Gradle/NuGet inside a timed solver run.

Primary metric: end-to-end wall seconds from process launch to exit, including
parsing, encoding and solver subprocesses. Report internal checking/encoding
times separately. Current Java test times are milliseconds around `check()` in
a reused JVM; current AutoHyper CSV times are internal total seconds from a
fresh process. Those existing spreadsheets are not a controlled comparison.

Use five repetitions for the final tractable subset, randomize tool order with
a saved seed, and report medians and spread. Timeouts get one exploratory run
initially; preserve their censored status rather than averaging them as success.
Warm-process measurements, if desired, form a separate experiment with an
explicit warmup protocol for all applicable tools.

Record peak memory and CPU for the process tree/job step, exit status, host/CPU,
Slurm allocation, and timeout policy. Slurm MaxRSS and the largest individual
child's RSS are not automatically simultaneous total process-tree memory;
document the accounting source. Terminate the whole case process group/job step
on timeout, including Spot and SMT/QBF children.

Show two views: native-input end-to-end performance (including required
enumeration/preprocessing), and prepared equivalent-input solving performance
(conversion separately measured). Report conversion timeout/OOM too. Do not
charge symbolic preprocessing to only one tool or hide explicit state explosion.

For HyperQB use artifact-prescribed bounds for reproduction. For scaling, test
fixed k in 5, 10, 20, 40, 80, 160 as an initial proposal, plus model-specific
halting/loop configurations where justified. A bound sweep's time-to-conclusion
includes all attempted bounds; do not compare its final successful bound alone
against a full HyperMC run. Keep fixed-bound and sweep results distinct.

## 5. Deploy and run through Slurm

Pin and package HyperQB's Linux CLI, Z3 dependencies and (for QBF) QuAbS/NuSMV.
The [current source README](https://github.com/HyperQB/HyperRUSTY) documents
these dependencies; confirm them against the artifact. Do not use a macOS
executable on Linux or assume Docker is permitted. Use native approved software
or a site-supported Apptainer image if available. Build/download dependencies
before computation, with the approved environment and work-directory caches.

Retain the Java and .NET portable bundles, and add an external-model Java CLI
launcher; the current portable test launcher selects hardcoded test classes.
HyperQB deployment must match server architecture and library versions. Store
small manifests, generators, scripts and supported portable artifacts in Git;
large source archives and generated state spaces belong under shared `work`.

Pilot requests: one node/task/CPU, 8 GiB, 300 seconds per case. Main proposed
limit: one node/task/CPU, 16 GiB, 1,800 seconds per case with 35 minutes requested
from Slurm for setup/cleanup. A proposed 8 GiB Java heap leaves headroom for
Spot/native allocations; choose it before comparisons and record it. These are
starting estimates, not known university limits. Adjust all tools consistently
after measuring the pilot. No GPU is needed.

Use a job array with one (case, configuration, repetition) per element,
initially throttled to at most two simultaneous elements subject to site policy.
Keep the benchmark runner's process limit separate from Slurm's outer wall
limit. A schematic request is:

```bash
#SBATCH --nodes=1
#SBATCH --ntasks=1
#SBATCH --cpus-per-task=1
#SBATCH --mem=16G
#SBATCH --time=00:35:00
#SBATCH --array=0-N%2
#SBATCH --output=logs/comparison-%A_%a.out
#SBATCH --error=logs/comparison-%A_%a.err
```

This is a design sketch, not a runnable script: substitute the manifest's last
index for N and create logs/ before submission. Launch each case with srun,
inherit the activated environment, limit backend threads and Java visible CPUs,
and pin the same CPU/node class for comparisons where scheduling permits.
Do not run competing measurements on the same allocated CPU. Each task writes
an atomic result record immediately; the merge step only reads completed records.

Do not run the expanded workload through the old two-hour all-cases script.
Do not run large generation/enumeration on the login node or local computer.

## 6. Deliverables and acceptance gates

Implement in this order:

1. `benchmarks/hyperqb/manifest.jsonl`, pinned provenance/checksums and a
   compatibility inventory; no large workload yet.
2. Formula/model adapters, exporters and small semantic regression cases.
3. External-case runner and normalized result adapters for all tool versions;
   classification tests for unknown, polarity, timeout, OOM and inconclusive.
4. Linux packaging, isolated resource measurement and Slurm pilot/array scripts.
5. Tiny smoke batch, then paper-size cases on the server, then generated scales.
6. Results merge to CSV/XLSX and publication-ready plots/tables.

Minimum result fields: case/family/seed, source checksum, model counts per trace,
transitions/APs/SCC statistics, formula/quantifier prefix, tool/build/backend,
k/semantics/loop/witness mode, repeat, raw/normalized verdict, conclusion scope,
wall/encoding/solve/conversion seconds, memory source/value, refinement rounds,
approximation sizes where instrumented, exit status, Slurm job/host and log paths.

Acceptance gates: small translations agree with an independent exact baseline;
all conclusive disagreements are investigated; unknown/inconclusive are retained;
both positive and negative controls exist; runs are repeatable from the manifest;
server-only pilot confirms resource limits before scaling. HyperMC's current
five-round refinement limit remains visible in results; increasing it is a
separate recorded configuration, never silently classifying exhaustion as false.

Report solved/proved/refuted counts, inconclusive and resource-limit counts,
paired runtime/memory plots and scaling curves. Separate bug finding from full
verification; show approximation quality as well as speed. Compute speedups only
for matching tasks with compatible conclusive outcomes. This document specifies
future work; it does not implement a benchmark runner or alter solver algorithms.
