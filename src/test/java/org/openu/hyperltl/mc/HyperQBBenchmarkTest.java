package org.openu.hyperltl.mc;

import org.junit.jupiter.api.Test;
import org.openu.hyperltl.formula.HyperLTLParser;
import org.openu.hyperltl.model.SystemModelLoader;

import java.nio.file.Files;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.*;

class HyperQBBenchmarkTest {
    @Test
    void keepsPriorResultsWithOneHeader(@org.junit.jupiter.api.io.TempDir java.nio.file.Path dir) throws Exception {
        var output = dir.resolve("results.tsv");
        String first = "NI_incorrect\texact\t17\tUNSAT\t0\t30\t";
        String second = "bakery7\tscc\t2429\tINCONCLUSIVE\t\t40\tstalled";
        HyperQBBenchmark.appendResult(output, first);
        HyperQBBenchmark.appendResult(output, second);
        assertEquals(java.util.List.of("case\tstrategy\tstates\tverdict\trounds\telapsedMs\tdetail",
                first, second), Files.readAllLines(output));
    }

    @Test
    void checkPublishedInputs() throws Exception {
        var dir = HyperQBBenchmark.directory();
        var rows = Files.readAllLines(dir.resolve("cases.txt"));
        assertEquals(14, rows.size());
        for (String row : rows) {
            String[] fields = row.split(" ");
            String name = fields[0];
            var model = SystemModelLoader.load(dir.resolve(name + ".json"));
            assertEquals(Integer.parseInt(fields[1]), model.states().size(), name);
            assertEquals(Integer.parseInt(fields[2]), model.states().values().stream()
                    .mapToInt(s -> s.transitions().size()).sum(), name);
            assertTrue(model.states().values().stream().noneMatch(s -> s.transitions().isEmpty()), name);
            String text = Files.readString(dir.resolve(name + ".hltl"));
            var formula = new HyperLTLParser().parse(text);
            assertEquals(2, formula.quantifiers().size(), name);
            assertEquals(model.initialState().equals("start"), text.contains(". X("), name);
            var atoms = Pattern.compile("(\\w+)_[ab]\\b").matcher(text);
            while (atoms.find()) assertTrue(model.atomicPropositions().contains(atoms.group(1)), name);
        }
    }
}
