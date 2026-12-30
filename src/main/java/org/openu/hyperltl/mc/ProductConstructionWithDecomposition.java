package org.openu.hyperltl.mc;

import org.openu.hyperltl.automaton.*;
import org.openu.hyperltl.model.SystemModel;

import java.util.*;

import static java.util.Objects.isNull;
import static org.openu.hyperltl.utils.Timer.runAndTime;

public final class ProductConstructionWithDecomposition {

    /** Restrict to system traces, then existentially eliminate this trace's alphabet. */
    public static ProductBuildResult eliminate(NBA left, BuiltSystemAutomaton system,
                                               SystemModel model, String variable) {
        return build(left, system, model, variable);
    }

    private static BooleanFormula substitute(BooleanFormula formula, Set<String> fixed, Set<String> valuation) {
        return switch (formula) {
            case BoolConst c -> c;
            case BoolAtom atom -> fixed.contains(atom.ap()) ? new BoolConst(valuation.contains(atom.ap())) : atom;
            case BoolNot not -> {
                BooleanFormula child = substitute(not.child(), fixed, valuation);
                yield child instanceof BoolConst c ? new BoolConst(!c.value()) : new BoolNot(child);
            }
            case BoolAnd and -> {
                BooleanFormula a = substitute(and.left(), fixed, valuation);
                BooleanFormula b = substitute(and.right(), fixed, valuation);
                if (a instanceof BoolConst c) yield c.value() ? b : a;
                if (b instanceof BoolConst c) yield c.value() ? a : b;
                yield new BoolAnd(a, b);
            }
            case BoolOr or -> {
                BooleanFormula a = substitute(or.left(), fixed, valuation);
                BooleanFormula b = substitute(or.right(), fixed, valuation);
                if (a instanceof BoolConst c) yield c.value() ? a : b;
                if (b instanceof BoolConst c) yield c.value() ? b : a;
                yield new BoolOr(a, b);
            }
        };
    }

    public static ProductBuildResult intersect(NBA left, BuiltSystemAutomaton rightSystem) {
        return build(left, rightSystem, null, null);
    }

    private static ProductBuildResult build(NBA left, BuiltSystemAutomaton rightSystem,
                                            SystemModel model, String variable) {
        return runAndTime(() -> {
            NBA right = rightSystem.nba();
            Set<String> fixed = new HashSet<>(right.atomicPropositions());
            List<String> mergedAp = model == null ? mergeAps(left.atomicPropositions(), right.atomicPropositions())
                    : left.atomicPropositions().stream().filter(ap -> !fixed.contains(ap)).toList();

            record ProductState(int leftState, int rightState, int phase) {
            }

            Map<ProductState, Integer> index = new LinkedHashMap<>();
            List<ProductState> reverse = new ArrayList<>();
            Map<Integer, List<NBA.Transition>> out = new LinkedHashMap<>();
            Set<Integer> initial = new LinkedHashSet<>();
            Set<Integer> accepting = new LinkedHashSet<>();
            Map<Integer, ProductStateComponents> decomposition = new LinkedHashMap<>();

            Deque<ProductState> queue = new ArrayDeque<>();
            Set<ProductState> discovered = new LinkedHashSet<>();

            for (int ls : left.initialStates()) {
                for (int rs : right.initialStates()) {
                    ProductState ps = new ProductState(ls, rs, 0);
                    int id = getOrCreate(ps, index, reverse, out);
                    initial.add(id);

                    queue.add(ps);
                    discovered.add(ps);
                    decomposition.put(id, new ProductStateComponents(ls, rs, 0));
                }
            }

            while (!queue.isEmpty()) {
                ProductState cur = queue.removeFirst();
                int curId = index.get(cur);

                if (cur.phase == 1 && right.acceptingStates().contains(cur.rightState)) {
                    accepting.add(curId);
                }

                // Every outgoing system edge carries the exact source valuation.
                // Substitute before exploring successors so false edges never enqueue states.
                Set<String> valuation = new HashSet<>();
                if (model != null) {
                    String source = rightSystem.automatonStateToSystemState().get(cur.rightState);
                    for (String ap : model.states().get(source).labels()) valuation.add(ap + "_" + variable);
                }
                for (NBA.Transition lt : left.outgoing(cur.leftState)) {
                    BooleanFormula projected = model == null ? lt.label() : substitute(lt.label(), fixed, valuation);
                    if (model != null && projected instanceof BoolConst c && !c.value()) continue;
                    for (NBA.Transition rt : right.outgoing(cur.rightState)) {
                        BooleanFormula guard = model == null ? new BoolAnd(lt.label(), rt.label()) : projected;

                        int nextPhase = cur.phase;
                        if (cur.phase == 0 && left.acceptingStates().contains(lt.to())) {
                            nextPhase = 1;
                        } else if (cur.phase == 1 && right.acceptingStates().contains(rt.to())) {
                            nextPhase = 0;
                        }

                        ProductState nxt = new ProductState(lt.to(), rt.to(), nextPhase);
                        int nxtId = getOrCreate(nxt, index, reverse, out);

                        out.computeIfAbsent(curId, __ -> new ArrayList<>())
                                .add(new NBA.Transition(curId, nxtId, guard));

                        if (discovered.add(nxt)) {
                            queue.add(nxt);
                            decomposition.put(nxtId, new ProductStateComponents(lt.to(), rt.to(), nextPhase));
                        }
                    }
                }
            }

            NBA product = new NBA(mergedAp, initial, out, accepting, reverse.size());
            return new ProductBuildResult(product, decomposition);
        }, elapsedTime -> IO.println(elapsedTime + " time to intersect " + elapsedTime));
    }

    private static <S> int getOrCreate(S state, Map<S, Integer> index,
            List<S> reverse, Map<Integer, List<NBA.Transition>> out) {
        Integer id = index.get(state);
        if (isNull(id)) {
            id = reverse.size();
            index.put(state, id);
            reverse.add(state);
            out.putIfAbsent(id, new ArrayList<>());
        }

        return id;
    }

    private static List<String> mergeAps(List<String> a, List<String> b) {
        LinkedHashSet<String> merged = new LinkedHashSet<>(a);
        merged.addAll(b);

        return List.copyOf(merged);
    }
}
