package org.openu.hyperltl.mc;

import org.openu.hyperltl.approx.*;
import org.openu.hyperltl.formula.HyperLTLParser;
import org.openu.hyperltl.model.SystemModelLoader;
import org.openu.hyperltl.spot.SpotAutomatonUtil;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.io.IOException;
import java.util.List;
import java.util.Objects;

public final class HyperQBBenchmark {
    static Path directory() throws Exception {
        return Path.of(Objects.requireNonNull(HyperQBBenchmark.class.getResource("/hyperqb/cases.txt"))
                .toURI()).getParent();
    }

    static ApproximationStrategy strategy(String name) {
        return switch (name) {
            case "exact" -> new ExactApproximationStrategy();
            case "scc" -> new SccApproximationStrategy();
            case "reachability" -> new ReachabilityApproximationStrategy();
            default -> throw new IllegalArgumentException("Unknown strategy " + name);
        };
    }

    public static void main(String[] args) throws Exception {
        Path dir = directory();
        List<String> cases = Files.readAllLines(dir.resolve("cases.txt"));
        if (args.length == 0 || args[0].equals("list")) {
            System.out.println("case states transitions");
            cases.forEach(System.out::println);
            return;
        }
        String name = args[0];
        if (cases.stream().noneMatch(row -> row.startsWith(name + " "))) {
            throw new IllegalArgumentException("Unknown HyperQB case " + name);
        }
        String mode = args.length > 1 ? args[1] : "exact";
        var model = SystemModelLoader.load(dir.resolve(name + ".json"));
        var formula = new HyperLTLParser().parse(Files.readString(dir.resolve(name + ".hltl")));
        var checker = new HyperLTLModelChecker(new SpotAutomatonUtil(),
                new ApproximationCoordinator(strategy(mode), strategy(mode)));
        Path output = args.length > 2 ? Path.of(args[2]) : Path.of("build", "hyperqb", "results.tsv");
        Files.createDirectories(output.toAbsolutePath().getParent());
        System.out.println("Results file: " + output.toAbsolutePath());
        long start = System.nanoTime();
        String verdict;
        String rounds = "";
        String detail = "";
        RuntimeException failure = null;
        try {
            var result = checker.check(model, formula);
            verdict = result.holds() ? "SAT" : "UNSAT";
            rounds = Integer.toString(result.refinementRounds());
        } catch (RuntimeException e) {
            detail = e.toString().replaceAll("[\\t\\r\\n]+", " ");
            if (e instanceof IllegalStateException && String.valueOf(e.getMessage()).startsWith("Inconclusive:")) {
                verdict = "INCONCLUSIVE";
            } else {
                verdict = "ERROR";
                failure = e;
            }
        }
        long elapsed = (System.nanoTime() - start) / 1_000_000;
        appendResult(output, String.join("\t", name, mode, Integer.toString(model.states().size()),
                verdict, rounds, Long.toString(elapsed), detail));
        if (failure != null) throw failure;
    }

    static void appendResult(Path output, String row) throws IOException {
        String header = "case\tstrategy\tstates\tverdict\trounds\telapsedMs\tdetail";
        boolean first = Files.notExists(output) || Files.size(output) == 0;
        Files.writeString(output, (first ? header + "\n" : "") + row + "\n",
                StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        System.out.println(header);
        System.out.println(row);
    }
}
