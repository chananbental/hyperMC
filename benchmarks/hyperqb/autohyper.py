"""Run the same labelled models and formulas through a local AutoHyper installation."""
import argparse
import json
from pathlib import Path
import re
import subprocess
from verify import MODELS


def export(name, target, native_init):
    model = json.loads((MODELS / (name + ".json")).read_text())
    formula = (MODELS / (name + ".hltl")).read_text()
    initial = [model["initialState"]]
    if native_init and initial == ["start"]:
        # AutoHyper accepts an initial set. Remove exactly the shared prefix and its X.
        initial = model["states"].pop("start")["transitions"]
        prefix, body = formula.strip().split(". X(", 1)
        if not body.endswith(")"):
            raise ValueError("Missing initial-state wrapper")
        formula = prefix + ". " + body[:-1]
    aps = model["atomicPropositions"]
    # AutoHyper requires every variable to occur, even the unused mutation trace.
    for var in re.findall(r"(?:exists|forall) (\w+)\.", formula):
        if not re.search(r"_" + var + r"\b", formula):
            atom = aps[0] + "_" + var
            prefix, body = formula.rsplit(". ", 1)
            formula = prefix + ". (" + body.strip() + ") & (" + atom + " | !" + atom + ")"
    ids = {key: i for i, key in enumerate(model["states"])}
    with (target / "model.txt").open("w") as out:
        print("Variables:", *['("%s" Bool)' % ap for ap in aps], file=out)
        print("Init:", *(ids[k] for k in initial), file=out)
        print("--BODY--", file=out)
        for key, state in model["states"].items():
            labels = ['("%s" %s)' % (ap, str(ap in state["labels"]).lower()) for ap in aps]
            print("State:", ids[key], "{", *labels, "}", file=out)
            print(*(ids[t] for t in state["transitions"]), file=out)
        print("--END--", file=out)
    (target / "formula.hq").write_text(re.sub(r'\b(\w+)_([a-e])\b', r'{"\1"_\2}', formula))


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("executable", type=Path)
    parser.add_argument("cases", nargs="*")
    parser.add_argument("--method", default="comp", choices=["comp", "incl-spot", "incl-forq"])
    parser.add_argument("--timeout", type=int, default=300)
    parser.add_argument("--native-init", action="store_true")
    parser.add_argument("--no-bisim", action="store_true")
    parser.add_argument("--initial-proof", action="store_true",
                        help="Check the sufficient initial-action invariant for the action cases")
    args = parser.parse_args()
    rows = [line.split() for manifest in ("cases.txt", "additional.txt")
            for line in (MODELS / manifest).read_text().splitlines()]
    references = {row[0]: row[-1].split("_")[0] for row in rows}
    failed = False
    for name in args.cases or references:
        if name not in references:
            parser.error("Unknown case " + name)
        method = "initial-proof" if args.initial_proof else args.method
        target = Path("build/hyperqb/autohyper") / method / name
        target.mkdir(exist_ok=True, parents=True)
        export(name, target, args.native_init)
        if args.initial_proof:
            if references[name] not in ("SAT", "-") or not name.startswith("robotic_robustness_") or args.native_init:
                parser.error("Initial proof requires the original action cases with the shared start")
            if (MODELS / (name + ".hltl")).read_text().strip() != "exists a. forall b. X(F(act1_a <-> act1_b))":
                parser.error("Unexpected robustness property")
            (target / "formula.hq").write_text('forall a. X({"act1"_a})')
        cmd = [str(args.executable.resolve()), "--explicit", "--" + args.method, "model.txt", "formula.hq"]
        if args.no_bisim:
            cmd.insert(2, "--no-bisim")
        with (target / "run.log").open("w") as log:
            try:
                result = subprocess.run(cmd, cwd=str(target), timeout=args.timeout,
                                        stdout=log, stderr=subprocess.STDOUT)
                verdict = "ERROR"
                if result.returncode == 0:
                    lines = (target / "run.log").read_text(errors="replace").splitlines()
                    verdict = next((s.strip() for s in lines if s.strip() in ("SAT", "UNSAT")), "ERROR")
            except subprocess.TimeoutExpired:
                verdict = "TIMEOUT"
        print(name, method, verdict, flush=True)
        if args.initial_proof and verdict != "SAT":
            failed = True
        failed |= verdict not in ("SAT", "UNSAT") or references[name] not in ("-", verdict)
    raise SystemExit(int(failed))
