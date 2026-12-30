"""Check the ID mapping, observations and full transition relation using PyNuSMV."""
import json
import re
import subprocess
import sys
from pathlib import Path

HERE = Path(__file__).resolve().parent
MODELS = HERE.parents[1] / "src/test/resources/hyperqb"


def source(name):
    text = (HERE / (name + ".smv")).read_text()
    # NuSMV rejects two files as shipped. Never edit the archived originals.
    if name == "robotic_sp_1600":
        text, count = re.subn(r"TRUE:\s*FALSE(\s*esac;)", r"TRUE: FALSE;\1", text)
        if count != 1:
            raise ValueError("Unexpected SP 1600 syntax")
    if name == "robotic_sp_3600":
        for direction in ("UP", "DOWN", "LEFT", "RIGHT"):
            if not re.search(r"\b" + direction + r"\s*:=", text):
                raise ValueError("Missing direction definition")
            text, count = re.subn(r"(?m)^\s*" + direction + r": boolean;", "", text)
            if count != 1:
                raise ValueError("Unexpected direction declaration")
    return text


def observed(values, ap):
    if ap == "goal":
        return values["gOAL"] == "TRUE"
    if ap.startswith("act"):
        return values["act"] == ap[-1]
    if ap.endswith("token"):
        return values[ap[:-5] + "_TOKEN"] == "TRUE"
    if "bit" in ap:
        process, bit = ap.split("bit")
        return int(values[process + "_line"]) & (1 << int(bit))
    if ap == "halt":
        return values["halt"] == "TRUE"
    return values[ap[:-1].upper() + "_" + ap[-1]] == "1"


def verify(name):
    from pynusmv import dd, glob, init
    init.init_nusmv()
    glob.load_from_string(source(name))
    glob.flatten_hierarchy()
    glob.encode_variables()
    dd.enable_dynamic_reordering()
    glob.compute_model()
    fsm = glob.prop_database().master.bddFsm
    states = sorted(fsm.pick_all_states(fsm.reachable_states),
                    key=lambda s: sorted(s.get_str_values().items()))
    # A permutation is a proposed bijection, never an expected transition list.
    order = (HERE / (name + ".order")).read_text().split()
    model = json.loads((MODELS / (name + ".json")).read_text())
    graph = model["states"]
    if len(states) != len(order) or len(set(order)) != len(order) or set(order) != set(graph) - {"start"}:
        raise ValueError("Invalid mapping for " + name)
    ids = dict(zip(states, order))

    def image(bdd):
        return {ids[s] for s in fsm.pick_all_states(bdd & fsm.state_constraints)}

    initial = image(fsm.init)
    if len(initial) > 1:
        if model["initialState"] != "start" or graph["start"]["labels"] or set(graph["start"]["transitions"]) != initial:
            raise ValueError("Initial branching mismatch")
    elif initial != {model["initialState"]} or "start" in graph:
        raise ValueError("Initial state mismatch")
    for state, key in ids.items():
        values = state.get_str_values()
        labels = {ap for ap in model["atomicPropositions"] if observed(values, ap)}
        if labels != set(graph[key]["labels"]):
            raise ValueError("Incorrect labels at " + key)
        if image(fsm.post(state)) != set(graph[key]["transitions"]):
            raise ValueError("Incorrect successors at " + key)
    print(name, len(states), len(initial), "PASS", flush=True)


if __name__ == "__main__":
    if len(sys.argv) == 2:
        verify(sys.argv[1])
    else:
        for row in (MODELS / "cases.txt").read_text().splitlines():
            subprocess.run([sys.executable, __file__, row.split()[0]], check=True)
