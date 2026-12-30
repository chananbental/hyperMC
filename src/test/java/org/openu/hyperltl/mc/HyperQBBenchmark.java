package org.openu.hyperltl.mc;

import org.openu.hyperltl.approx.*;
import org.openu.hyperltl.formula.HyperLTLParser;
import org.openu.hyperltl.model.SystemModelLoader;
import org.openu.hyperltl.spot.SpotAutomatonUtil;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.List;
import java.util.Objects;

public final class HyperQBBenchmark {
    static final String HEADER = "case\tstrategy\tstates\tverdict\trounds\telapsedMs\tdetail"
            + "\tsmvStates\tpaperStates\tpropertySource\tautoHyper\tcomparison";

    static String modelName(String name) {
        return name.replaceFirst("^full_robustness_", "robotic_robustness_");
    }

    static String comparison(String verdict, String reference) {
        if (!List.of("SAT", "UNSAT").contains(verdict)) return "UNVERIFIED";
        if (reference.equals("SAT_INIT")) {
            return verdict.equals("SAT") ? "AGREES_BY_INVARIANT" : "DISAGREES";
        }
        if (!List.of("SAT", "UNSAT").contains(reference)) {
            return "UNVERIFIED";
        }
        return verdict.equals(reference) ? "AGREES" : "DISAGREES";
    }

    static void verifyFile(Path path, String expected) throws Exception {
        byte[] content = Files.readString(path).replace("\r\n", "\n").getBytes(java.nio.charset.StandardCharsets.UTF_8);
        String actual = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(content));
        if (!expected.equals(actual)) throw new IOException("Benchmark input changed since audit: " + path);
    }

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
            System.out.println("case states transitions paperStates propertySource autoHyper");
            cases.forEach(System.out::println);
            System.out.println("Optional full_robustness_{100,400,1600,3600} uses AutoHyper 5.1.hq");
            return;
        }
        String name = args[0];
        String modelName = modelName(name);
        String[] entry = cases.stream().filter(row -> row.split(" ")[0].equals(modelName)).findFirst()
                .orElseThrow(() -> new IllegalArgumentException("Unknown HyperQB case " + name)).split(" ");
        boolean full = !name.equals(modelName);
        String source = full ? "5.1.hq" : entry[4];
        String reference = full ? "-" : entry[5];
        String mode = args.length > 1 ? args[1] : "exact";
        var hashes = Files.readAllLines(dir.resolve("verified.sha256"));
        for (String file : List.of(modelName + ".json", name + ".hltl")) {
            String hash = hashes.stream().filter(line -> line.endsWith("  " + file)).findFirst()
                    .orElseThrow(() -> new IOException("No audit record for " + file)).split("  ")[0];
            verifyFile(dir.resolve(file), hash);
        }
        var model = SystemModelLoader.load(dir.resolve(modelName + ".json"));
        int smvStates = model.states().size() - (model.initialState().equals("start") ? 1 : 0);
        if (model.states().size() != Integer.parseInt(entry[1])
                || model.states().values().stream().mapToInt(state -> state.transitions().size()).sum()
                != Integer.parseInt(entry[2])) {
            throw new IllegalStateException("Model differs from the verified manifest: " + name);
        }
        var formula = new HyperLTLParser().parse(Files.readString(dir.resolve(name + ".hltl")));
        var checker = new HyperLTLModelChecker(new SpotAutomatonUtil(),
                new ApproximationCoordinator(strategy(mode), strategy(mode)));
        Path output = args.length > 2 ? Path.of(args[2]) : Path.of("build", "hyperqb", "artifact", "results.tsv");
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
        String status = comparison(verdict, reference);
        appendResult(output, String.join("\t", name, mode, Integer.toString(model.states().size()),
                verdict, rounds, Long.toString(elapsed), detail, Integer.toString(smvStates),
                entry[3], source, reference, status));
        if (status.equals("DISAGREES")) throw new IllegalStateException("AutoHyper disagreement: " + name);
        if (failure != null) throw failure;
    }

    static void appendResult(Path output, String row) throws IOException {
        boolean first = Files.notExists(output) || Files.size(output) == 0;
        if (!first) {
            try (var reader = Files.newBufferedReader(output)) {
                if (!HEADER.equals(reader.readLine())) throw new IOException("Incompatible TSV header: " + output);
            }
        }
        Files.writeString(output, (first ? HEADER + "\n" : "") + row + "\n",
                StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        System.out.println(HEADER);
        System.out.println(row);
    }
}
