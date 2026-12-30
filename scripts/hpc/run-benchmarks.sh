#!/usr/bin/env bash
set -euo pipefail

bundle_dir="$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")" && pwd)"
mode="${1:-all}"
if [[ "$mode" == hyperqb || ( "$mode" == submit && "${2:-}" == hyperqb ) ]]; then
    submit=false
    if [[ "$mode" == submit ]]; then submit=true; shift; fi
    shift
    manifest="$bundle_dir/classes/hyperqb/cases.txt"
    extra="$bundle_dir/classes/hyperqb/additional.txt"
    if [[ "${1:-}" == list ]]; then
        echo 'case states transitions paperStates propertySource autoHyper'
        cat "$manifest" "$extra"
        echo "Optional full_robustness_{100,400,1600,3600} uses AutoHyper 5.1.hq"
        exit 0
    fi
    if (( $# < 2 )); then
        echo 'Usage: bash run-benchmarks.sh [submit] hyperqb CASE|original|new|all exact|scc|reachability|all [sbatch options]' >&2
        exit 2
    fi
    selected="$1"
    strategy="$2"
    shift 2
    manifests=("$manifest" "$extra")
    case "$selected" in
        original) manifests=("$manifest") ;;
        new) manifests=("$extra") ;;
    esac
    mapfile -t cases < <(cut -d' ' -f1 "${manifests[@]}")
    (( ${#cases[@]} )) || exit 1
    if [[ "$selected" != all && "$selected" != original && "$selected" != new ]]; then
        printf '%s\n' "${cases[@]}" | grep -Fxq -- "${selected/#full_robustness_/robotic_robustness_}" || { echo "Unknown case: $selected" >&2; exit 2; }
        cases=("$selected")
    fi
    case "$strategy" in
        all) strategies=(exact scc reachability) ;;
        exact|scc|reachability) strategies=("$strategy") ;;
        *) echo "Unknown strategy: $strategy" >&2; exit 2 ;;
    esac
    export HYPERQB_TIMEOUT_SEC="${HYPERQB_TIMEOUT_SEC:-120}"
    export HYPERQB_MAX_ROUNDS="${HYPERQB_MAX_ROUNDS:-20}"
    for limit in "$HYPERQB_TIMEOUT_SEC" "$HYPERQB_MAX_ROUNDS"; do
        [[ "$limit" =~ ^[1-9][0-9]{0,8}$ ]] || { echo "Expected a positive integer limit" >&2; exit 2; }
    done
    if $submit; then
        minutes=$(( ( ${#cases[@]} * ${#strategies[@]} * (HYPERQB_TIMEOUT_SEC + 5) + 359 ) / 60 ))
        walltime=("--time=$minutes")
        for opt in "$@"; do
            case "$opt" in --time|--time=*|-t*) walltime=() ;; esac
        done
        cd -- "$bundle_dir"
        exec sbatch --export=ALL --job-name=hypermc-hyperqb "${walltime[@]}" "$@" \
            "$bundle_dir/benchmarks.sbatch" hyperqb "$selected" "$strategy"
    fi
    (( $# == 0 )) || { echo 'Resource options require submit.' >&2; exit 2; }
    mode=hyperqb
fi
if [[ "$mode" == submit ]]; then
    shift
    mode="${1:-all}"
    case "$mode" in all|approximate|exact) ;; *) echo 'Submit mode must be all, approximate, or exact.' >&2; exit 2 ;; esac
    command -v sbatch >/dev/null || { echo 'sbatch is not on PATH.' >&2; exit 1; }
    # The activated Conda environment must be visible on compute nodes.
    exec sbatch --export=ALL --chdir="$bundle_dir" \
        "$bundle_dir/benchmarks.sbatch" "$mode" "${2:-}"
fi

case "$mode" in
    hyperqb) ;;
    all) selectors=(--select-class=org.openu.hyperltl.mc.ModelCheckerTest --select-class=org.openu.hyperltl.mc.ExactModelCheckerTest) ;;
    approximate) selectors=(--select-class=org.openu.hyperltl.mc.ModelCheckerTest) ;;
    exact) selectors=(--select-class=org.openu.hyperltl.mc.ExactModelCheckerTest) ;;
    discover) selectors=(--select-class=org.openu.hyperltl.mc.ModelCheckerTest --select-class=org.openu.hyperltl.mc.ExactModelCheckerTest) ;;
    *) echo 'Usage: bash run-benchmarks.sh [submit [all|approximate|exact]|all|approximate|exact|discover] [output-directory]' >&2; exit 2 ;;
esac

if [[ "$mode" == discover ]]; then
    exec java -cp "$bundle_dir/classes:$bundle_dir/lib/*" \
        org.junit.platform.console.ConsoleLauncher discover "${selectors[@]}" --disable-ansi-colors
fi

if [[ -z "${SLURM_JOB_ID:-}" ]]; then
    echo 'No Slurm allocation. Use: bash run-benchmarks.sh submit [all|approximate|exact]' >&2
    echo 'Or run inside an interactive srun allocation.' >&2
    exit 1
fi

for tool in java ltl2tgba autfilt; do
    command -v "$tool" >/dev/null || { echo "Missing $tool on PATH; activate your environment." >&2; exit 1; }
done

# The existing tests write relative to their working directory. Isolate each run.
output_dir="${2:-$bundle_dir/results/$(date +%Y%m%d-%H%M%S)-$$}"
if [[ "$mode" == hyperqb ]]; then output_dir="${HYPERQB_OUTPUT_DIR:-$output_dir}"; fi
mkdir -p -- "$output_dir"
cd -- "$output_dir"
echo "Benchmark results: $PWD"
java -version
ltl2tgba --version
autfilt --version

if [[ "$mode" == hyperqb ]]; then
    echo "Limit per run $HYPERQB_TIMEOUT_SEC seconds, up to $HYPERQB_MAX_ROUNDS rounds"
    failed=0
    for name in "${cases[@]}"; do
        for strategy in "${strategies[@]}"; do
            echo "Running $name $strategy"
            java "-Xmx${HYPERQB_HEAP:-4g}" "-XX:ActiveProcessorCount=${SLURM_CPUS_PER_TASK:-1}" \
                -cp "$bundle_dir/classes:$bundle_dir/lib/*" org.openu.hyperltl.mc.HyperQBBenchmark \
                "$name" "$strategy" "$PWD/results.tsv" || failed=1
        done
    done
    exit "$failed"
fi

exec java -Xmx4g "-XX:ActiveProcessorCount=${SLURM_CPUS_PER_TASK:-1}" -Djava.awt.headless=true \
    -Djunit.jupiter.execution.parallel.enabled=false \
    -cp "$bundle_dir/classes:$bundle_dir/lib/*" \
    org.junit.platform.console.ConsoleLauncher execute \
    "${selectors[@]}" --fail-if-no-tests --disable-ansi-colors \
    --reports-dir=junit-reports
