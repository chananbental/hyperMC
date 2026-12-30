# Reproducing the Table 1 input audit

The SMV and HQ files are from the [authors' CAV 2026 archive](https://zenodo.org/records/20085800),
under the included MIT license. The downloaded artifact.zip matched the
published MD5 77511815457be305158778204b76b7a5. The nested hyperqb2.tar.gz
is an uncompressed Docker image tar despite its name. In the manifest's
layer 21 (zero based), look under build/HyperRUSTY/benchmarks/sync for
1_bakery, 3_ni, 5_planning and AH_formulas/5.1.hq. The selections follow
build/HyperRUSTY/run_hltl_1.sh. No Docker image execution is needed.

## Graphs

From the repository root, run the following in a dedicated environment
with PyNuSMV 1.0rc8. The audit used Linux x86-64, Python 3.6.13 and
pyparsing 2.4.7. The remote benchmark bundle needs none of these tools.

    python benchmarks/hyperqb/verify.py

Pass a case name to check one model. The script uses dynamic BDD reordering
and starts a new interpreter per case. An order file lists HyperMC state IDs
in lexicographic order of the sorted NuSMV variable/value string pairs.
These permutations preserve the original JSON numbering. The verifier
checks bijectivity, initial valuations, all observable labels and every
successor set. All 14 passed. Two repairs are applied in memory as described
in [the benchmark guide](../../docs/hyperqb-benchmarks.md).

## Reference verdicts

The following commands use Python 3.9+ and the local AutoHyper executable
with Spot configured. On Linux replace the executable path as appropriate.
Run from the repository root. Logs and translated input files go under
build/hyperqb/autohyper. No reference file is updated automatically.

    python -B benchmarks/hyperqb/autohyper.py AutoHyper/app/AutoHyper.exe NI_correct NI_incorrect bakery3 robotic_sp_100 robotic_sp_400 robotic_sp_3600
    python -B benchmarks/hyperqb/autohyper.py AutoHyper/app/AutoHyper.exe bakery7 bakery9 bakery11 robotic_robustness_100 robotic_robustness_400 --method incl-spot
    python -B benchmarks/hyperqb/autohyper.py AutoHyper/app/AutoHyper.exe robotic_sp_1600 --no-bisim
    python -B benchmarks/hyperqb/autohyper.py AutoHyper/app/AutoHyper.exe robotic_robustness_1600 robotic_robustness_3600 --initial-proof --no-bisim

The first three invocations cover 12 direct verdicts. SP 1600 completed
with bisimulation preprocessing disabled after a timeout with it enabled.
The fourth checks the sufficient invariant on all traces after direct
Spot failures. To retry the direct checks omit --initial-proof. For an
independent encoding of multiple initial states, --native-init removes
the shared start and the corresponding X together.

The Java regression test also checks shortest-path satisfaction directly.
At each depth it propagates the reachable set and candidate witnesses.
When any trace can be at goal, it retains only witnesses at goal. A
repeating pair of nonempty frontiers after a required goal establishes
arbitrarily long matching prefixes. Finite branching then gives an
infinite witness. This check is specific to the archived SP formula.

## Remaining 33 cases

`table1/inputs.json` records each SMT command's SMV files in quantifier
order followed by its HQ file. The first four entries come from the first
driver and the remaining 29 from run_hltl_2.sh. Source paths are relative
to the archive's benchmarks/sync directory. Use the same PyNuSMV environment
as above to enumerate all 40 distinct models and compare generated inputs.

    python benchmarks/hyperqb/import_table1.py

Use --reuse to check an existing build/table1-smv cache and --write to
regenerate the additional resources. The co-termination subtraction is
guarded by x >= y to satisfy the range checker. Since x starts at 100 and
decreases by y = 2 until zero, no reachable transition changes. Integer
equalities use all bits needed by reachable values across the trace domains.
Multi-system guards and state counts are explained in the benchmark guide.

The file table1/references.json contains the 28 completed AutoHyper checks.
For a repeat run with Python 3.9+ and the local executable in PowerShell, use

    $names = Get-Content src/test/resources/hyperqb/additional.txt | ForEach-Object { ($_ -split ' ')[0] }
    python -B benchmarks/hyperqb/autohyper.py AutoHyper/app/AutoHyper.exe $names --method comp --timeout 35

AutoHyper requires even the unused mutation trace to occur syntactically.
The exporter adds a tautology for that trace.
