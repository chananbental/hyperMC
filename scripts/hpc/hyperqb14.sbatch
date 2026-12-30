#!/bin/bash
#SBATCH --job-name=hyperqb14
#SBATCH --cpus-per-task=2
#SBATCH --mem=16G
#SBATCH --time=12:00:00
#SBATCH --output=hyperqb14-%j.out
#SBATCH --error=hyperqb14-%j.err

set -euo pipefail
root="$SLURM_SUBMIT_DIR"
export CARGO_BIN="$root/target/release/HyperRUSTY"
export TIMEOUT_SEC="${TIMEOUT_SEC:-120}"
out="$root/results-hyperqb-$SLURM_JOB_ID"
mkdir "$out"
# The authors' script invokes gtime inside a child bash. Linux often names it time.
for timer in "$(type -P gtime || true)" "${CONDA_PREFIX:-}/bin/time" "$(type -P time || true)" /usr/bin/time; do
    if [[ -x "$timer" ]] && "$timer" -f '%e,%U,%S,%M' -o "$out/timer-check" true 2>/dev/null; then
        mkdir "$out/bin"
        ln -s "$(realpath "$timer")" "$out/bin/gtime"
        export PATH="$out/bin:$PATH"
        break
    fi
done
if ! bash -c 'gtime -f "%e,%U,%S,%M" -o "$1" true' bash "$out/timer-check"; then
    echo 'GNU time unavailable. Install GNU time in the active environment before submitting.' >&2
    exit 1
fi
git -C "$root" rev-parse HEAD > "$out/commit.txt"
echo 'Case,Benchmark,Variant,Encoding,Solving,Total' > "$out/results.csv"
failed=0
original=(bakery3 bakery7 bakery9 bakery11 ni_correct ni_incorrect
          rb100 rb400 rb1600 rb3600 sp100 sp400 sp1600 sp3600)
extra1=(snark1 nrp_correct nrp_incorrect mutation)
extra2=(coterm deniability buffer_scheduled_classic buffer_scheduled_intrans_od
        buffer_scheduled_intrans_gmni buffer_unscheduled_classic niexp_tini niexp_tsni
        ksafety mapsynth1 mapsynth2 teamltl_v1
        teamltl_v2 ndet_v1 ndet_v2 ndet_v3
        bank_v1 bank_v2 bank_v3 constructor
        bidding_safe_1 bidding_safe_2 bidding_safe_3 bidding_unsafe
        iqueue keypad simple_queue emm_aba
        lazy_list)
case "${1:-original}" in
    original) first=("${original[@]}"); second=() ;;
    new) first=("${extra1[@]}"); second=("${extra2[@]}") ;;
    all) first=("${original[@]}" "${extra1[@]}"); second=("${extra2[@]}") ;;
    *) echo 'Expected original, new or all' >&2; exit 2 ;;
esac
for c in "${first[@]}" "${second[@]}"; do
    part=1
    if [[ " ${second[*]} " == *" $c "* ]]; then part=2; fi
    echo "Running $c"
    mkdir "$out/$c"
    cd "$out/$c"
    ln -s "$root/benchmarks" benchmarks
    csv="_outfiles/table1(hltl_$part)_results_long.csv"
    if bash "$root/run_hltl_$part.sh" -case "$c" smt > run.log 2>&1 &&
       [[ -f "$csv" && $(wc -l < "$csv") -eq 2 ]]; then
        row=$(tail -n 1 "$csv")
        [[ "$row" != *,ERR ]] || failed=1
    else
        row="$c,SMT,ERR,ERR,ERR"
        failed=1
    fi
    echo "$c,$row" | tee -a "$out/results.csv"
done
exit "$failed"
