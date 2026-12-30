package org.openu.hyperltl.mc;

import org.junit.jupiter.api.Test;
import org.openu.hyperltl.formula.HyperLTLParser;
import org.openu.hyperltl.model.SystemModelLoader;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.HashSet;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.*;

class HyperQBBenchmarkTest {
    @Test
    void keepsPriorResultsWithOneHeader(@org.junit.jupiter.api.io.TempDir Path dir) throws Exception {
        var output = dir.resolve("results.tsv");
        String first = "NI_incorrect\texact\t17\tUNSAT\t0\t30\t\t17\t4761\tNI_formula.hq\tUNSAT\tAGREES";
        String second = "bakery7\tscc\t2429\tINCONCLUSIVE\t\t40\tstalled\t2429\t996\tsymmetry7.hq\tUNSAT\tUNVERIFIED";
        HyperQBBenchmark.appendResult(output, first);
        HyperQBBenchmark.appendResult(output, second);
        assertEquals(List.of(HyperQBBenchmark.HEADER,
                first, second), Files.readAllLines(output));
    }

    @Test
    void unverifiedRunsCannotPassAsAgreement() {
        assertEquals("UNVERIFIED", HyperQBBenchmark.comparison("INCONCLUSIVE", "SAT"));
        assertEquals("UNVERIFIED", HyperQBBenchmark.comparison("TIMEOUT", "SAT"));
        assertEquals("UNVERIFIED", HyperQBBenchmark.comparison("SAT", "-"));
        assertEquals("DISAGREES", HyperQBBenchmark.comparison("UNSAT", "SAT"));
        assertEquals("AGREES", HyperQBBenchmark.comparison("SAT", "SAT"));
        assertEquals("AGREES_BY_INVARIANT", HyperQBBenchmark.comparison("SAT", "SAT_INIT"));
        assertEquals("DISAGREES", HyperQBBenchmark.comparison("UNSAT", "SAT_INIT"));
    }

    @Test
    void archiveInputsMatchAuditedFiles() throws Exception {
        var dir = HyperQBBenchmark.directory();
        var hashes = Files.readAllLines(dir.resolve("verified.sha256"));
        hashes.addAll(Files.readAllLines(dir.resolve("additional.sha256")));
        assertEquals(98, hashes.size());
        for (String line : hashes) {
            String[] entry = line.split("  ");
            HyperQBBenchmark.verifyFile(dir.resolve(entry[1]), entry[0]);
        }
    }

    @Test
    void shortestPathWitnessCoversEveryPossibleGoalTime() throws Exception {
        var dir = HyperQBBenchmark.directory();
        for (int size : List.of(100, 400, 1600, 3600)) {
            String name = "robotic_sp_" + size;
            assertEquals("exists a. forall b. F(goal_a) & G(!goal_a -> !goal_b)",
                    Files.readString(dir.resolve(name + ".hltl")).strip());
            var model = SystemModelLoader.load(dir.resolve(name + ".json"));
            // At each depth, a must be at goal if any b can be there. Keep only
            // witness prefixes meeting every requirement so far. A repeated pair
            // of nonempty frontiers permits arbitrarily long compatible prefixes.
            record Frontiers(Set<String> all, Set<String> witnesses) {}
            var seen = new HashSet<Frontiers>();
            Set<String> all = Set.of(model.initialState());
            Set<String> witnesses = all;
            boolean reached = false;
            while (seen.add(new Frontiers(all, witnesses))) {
                Set<String> goals = all.stream().filter(k -> model.states().get(k).labels().contains("goal"))
                        .collect(Collectors.toSet());
                if (!goals.isEmpty()) {
                    reached = true;
                    witnesses = witnesses.stream().filter(goals::contains).collect(Collectors.toSet());
                }
                assertFalse(witnesses.isEmpty(), name);
                all = all.stream().flatMap(k -> model.states().get(k).transitions().stream()).collect(Collectors.toSet());
                witnesses = witnesses.stream().flatMap(k -> model.states().get(k).transitions().stream())
                        .collect(Collectors.toSet());
            }
            assertTrue(reached, name);
        }
    }

    @Test
    void checkPublishedInputs() throws Exception {
        var dir = HyperQBBenchmark.directory();
        var rows = Files.readAllLines(dir.resolve("cases.txt"));
        rows.addAll(Files.readAllLines(dir.resolve("additional.txt")));
        assertEquals(47, rows.size());
        assertEquals(47, rows.stream().map(row -> row.split(" ")[0]).distinct().count());
        for (String row : rows) {
            String[] fields = row.split(" ");
            assertEquals(6, fields.length);
            String name = fields[0];
            assertTrue(List.of("SAT", "UNSAT", "SAT_INIT", "-").contains(fields[5]));
            var model = SystemModelLoader.load(dir.resolve(name + ".json"));
            assertEquals(Integer.parseInt(fields[1]), model.states().size(), name);
            assertEquals(Integer.parseInt(fields[2]), model.states().values().stream()
                    .mapToInt(s -> s.transitions().size()).sum(), name);
            assertTrue(model.states().values().stream().noneMatch(s -> s.transitions().isEmpty()), name);
            String text = Files.readString(dir.resolve(name + ".hltl"));
            if (name.startsWith("robotic_robustness_")) {
                assertEquals("exists a. forall b. X(F(act1_a <-> act1_b))", text.strip());
                assertEquals("robotic_robustness_formula.hq", fields[4]);
                for (String initial : model.states().get("start").transitions()) {
                    assertTrue(model.states().get(initial).labels().contains("act1"));
                }
                String full = name.replace("robotic_", "full_");
                assertEquals(name, HyperQBBenchmark.modelName(full));
                var alternate = new HyperLTLParser().parse(Files.readString(dir.resolve(full + ".hltl")));
                assertTrue(alternate.body().atomicPropositions().containsAll(List.of("goal_a", "goal_b", "act4_a")));
            }
            var formula = new HyperLTLParser().parse(text);
            assertTrue(formula.quantifiers().size() >= 2 && formula.quantifiers().size() <= 5, name);
            assertEquals(model.initialState().equals("start"), text.contains(". X("), name);
            var atoms = Pattern.compile("(\\w+)_[a-e]\\b").matcher(text);
            while (atoms.find()) assertTrue(model.atomicPropositions().contains(atoms.group(1)), name);
        }
    }
}
