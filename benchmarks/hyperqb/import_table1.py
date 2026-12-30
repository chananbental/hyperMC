"""Rebuild the additional Table 1 inputs from the archived SMT command lines."""
import argparse
import hashlib
import json
import re
import subprocess
import sys
from pathlib import Path

HERE = Path(__file__).resolve().parent
SOURCE = HERE / "table1"
OUTPUT = HERE.parents[1] / "src/test/resources/hyperqb"
CASES = json.loads((SOURCE / "inputs.json").read_text())
ATOM = r"([\w.]+)\[([A-E])\]"
PAPER = ["4914/548", 69, 69, 32, 9, 13, 42, 42, 42, 16, 16, 16, 35, 9, 10, 65,
         257, 4, 17, 8, 20, 15, 14, 26, 17, 12, 16, 15, 89, 6, 49, 56, 34]


def enumerate_smv(path, target):
    from pynusmv import dd, glob, init
    text = path.read_text(encoding="utf8")
    if path.name == "coterm1.smv":
        # Only even x and y=2 are reachable. Keep subtraction in range on
        # unreachable valuations too, as NuSMV checks the full declaration.
        text = text.replace("((location = 1) & (x > 0)): x - y;",
                            "((location = 1) & (x > 0) & (x >= y)): x - y;")
    init.init_nusmv()
    glob.load_from_string(text)
    glob.flatten_hierarchy()
    glob.encode_variables()
    dd.enable_dynamic_reordering()
    glob.compute_model()
    fsm = glob.prop_database().master.bddFsm
    states = list(fsm.pick_all_states(fsm.reachable_states))
    ids = {s: i for i, s in enumerate(states)}

    def image(bdd):
        return [ids[s] for s in fsm.pick_all_states(bdd & fsm.state_constraints)]

    data = dict(initial=image(fsm.init), states=[[s.get_str_values(), image(fsm.post(s))] for s in states])
    target.write_text(json.dumps(data))


def convert(files, cache):
    paths = list(dict.fromkeys(files[:-1]))
    systems = [json.loads((cache / (Path(p).stem + ".json")).read_text()) for p in paths]
    hq = " ".join((SOURCE / files[-1]).read_text().split())
    prefix = re.findall(r"(Forall|Exists) ([A-E])\s*\.", hq)
    if len(prefix) != len(files) - 1:
        raise ValueError(hq)
    domains = {t: paths.index(p) for (_, t), p in zip(prefix, files)}
    body = re.sub(r"(Forall|Exists) [A-E]\s*\.", "", hq).strip()
    keys = {}
    for key, trace in re.findall(ATOM, body):
        keys.setdefault(key, set()).add(domains[trace])
    # One encoding per variable across all its trace domains. Use exact bit
    # equality for integer observations, including values absent in one domain.
    bits = {}
    for key, models in keys.items():
        values = {v[key] for i in models for v, _ in systems[i]["states"]}
        bits[key] = 0 if values <= {"TRUE", "FALSE"} else max(1, max(map(int, values)).bit_length())

    def ap(key):
        return "v" + re.sub(r"[_.]", "", key).lower()

    def atom(key, trace, suffix=""):
        return ap(key) + suffix + "_" + trace.lower()

    def equality(match):
        key, trace, other, trace2, const = match.groups()
        if other and key != other:
            raise ValueError(match.group())
        if not bits[key]:
            return "(" + atom(key, trace) + " <-> " + atom(key, trace2) + ")"
        if const and int(const) >= 2 ** bits[key]:
            raise ValueError(match.group())
        terms = []
        for i in range(bits[key]):
            suffix = "bit" + str(i)
            left = atom(key, trace, suffix)
            if const:
                terms.append(("" if int(const) & (1 << i) else "!") + left)
            else:
                terms.append("(" + left + " <-> " + atom(key, trace2, suffix) + ")")
        return "(" + " & ".join(terms) + ")"

    body = re.sub(ATOM + r"\s*=\s*(?:" + ATOM + r"|(\d+))", equality, body)
    if any(bits[k] for k, _ in re.findall(ATOM, body)):
        raise ValueError("Untranslated integer " + body)
    body = re.sub(ATOM, lambda m: atom(*m.groups()), body).replace("~", "!").replace("=", "<->")
    multi = len(paths) > 1
    if multi:
        # Relativize from the inside out. A universal ignores other components,
        # while an existential must choose a trace from its own component.
        for quantifier, trace in reversed(prefix):
            op = "->" if quantifier == "Forall" else "&"
            body = "(domain%d_%s %s (%s))" % (domains[trace], trace.lower(), op, body)
    graph, initial, aps = {}, [], set()
    for domain, system in enumerate(systems):
        rows = system["states"]
        ordered = sorted(range(len(rows)), key=lambda i: sorted(rows[i][0].items()))
        offset = len(graph)
        mapping = {i: str(offset + j) for j, i in enumerate(ordered)}
        initial.extend(sorted(mapping[i] for i in system["initial"]))
        for i in ordered:
            valuation, edges = rows[i]
            if not edges:
                raise ValueError("Unexpected dead end")
            labels = ["domain%d" % domain] if multi else []
            for k in keys:
                if domain not in keys[k]:
                    continue
                if bits[k]:
                    labels.extend(ap(k) + "bit" + str(b) for b in range(bits[k])
                                  if int(valuation[k]) & (1 << b))
                elif valuation[k] == "TRUE":
                    labels.append(ap(k))
            graph[mapping[i]] = dict(labels=sorted(labels), transitions=sorted(mapping[t] for t in edges))
            aps.update(labels)
    if len(initial) > 1:
        graph["start"] = dict(labels=[], transitions=initial)
        body = "X(" + body + ")"
    formula = "".join(q.lower() + " " + t.lower() + ". " for q, t in prefix) + body
    aps.update(re.findall(r"(\w+)_[a-e]\b", formula))
    model = dict(atomicPropositions=sorted(aps), initialState="start" if len(initial) > 1 else initial[0], states=graph)
    return model, formula


def generate(cache, write):
    references = json.loads((SOURCE / "references.json").read_text())
    rows = []
    expected = {}
    for name, files in CASES.items():
        model, formula = convert(files, cache)
        states = model["states"]
        count = sum(len(s["transitions"]) for s in states.values())
        rows.append("%s %d %d %s %s %s" % (name, len(states), count, PAPER[len(rows)], files[-1], references.get(name, "-")))
        expected[name + ".json"] = json.dumps(model, separators=(",", ":")).replace('},"', '},\n"') + "\n"
        expected[name + ".hltl"] = formula + "\n"
    expected["additional.txt"] = "\n".join(rows) + "\n"
    expected["additional.sha256"] = "".join(hashlib.sha256(text.encode()).hexdigest() + "  " + name + "\n"
                                            for name, text in sorted(expected.items()) if name.endswith((".json", ".hltl")))
    for name, text in expected.items():
        if write:
            (OUTPUT / name).write_bytes(text.encode())
        elif (OUTPUT / name).read_text() != text:
            raise ValueError("Mismatch in " + name)
    print("Checked", len(rows), "additional cases")


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("--cache", type=Path, default=Path("build/table1-smv"))
    parser.add_argument("--write", action="store_true")
    parser.add_argument("--reuse", action="store_true")
    parser.add_argument("--one")
    args = parser.parse_args()
    if args.one:
        enumerate_smv(SOURCE / args.one, args.cache / (Path(args.one).stem + ".json"))
    else:
        if not args.reuse:
            args.cache.mkdir(exist_ok=True, parents=True)
            for path in sorted({p for files in CASES.values() for p in files[:-1]}):
                subprocess.run([sys.executable, __file__, "--one", path, "--cache", str(args.cache)], check=True)
        generate(args.cache, args.write)
