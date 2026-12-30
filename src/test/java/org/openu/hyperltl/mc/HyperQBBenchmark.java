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
        cases.addAll(Files.readAllLines(dir.resolve("additional.txt")));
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
        hashes.addAll(Files.readAllLines(dir.resolve("additional.sha256")));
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
        int roundsLimit = positiveSetting("HYPERQB_MAX_ROUNDS", 20);
        if (!Boolean.getBoolean("hyperqb.worker")) {
            supervise(output, name, mode, entry, smvStates, source, reference);
            return;
        }
        long start = System.nanoTime();
        String verdict;
        String rounds = "";
        String detail = "";
        RuntimeException failure = null;
        try {
            var result = checker.check(model, formula, roundsLimit);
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

    private static int positiveSetting(String key, int fallback) {
        int value = Integer.parseInt(System.getenv().getOrDefault(key, Integer.toString(fallback)));
        if (value < 1) throw new IllegalArgumentException(key + " must be positive");
        return value;
    }

    // Only the supervisor appends to the job file. A killed worker cannot leave a partial row.
    private static void supervise(Path output, String name, String mode, String[] entry, int smvStates,
                                  String source, String reference) throws Exception {
        int seconds = positiveSetting("HYPERQB_TIMEOUT_SEC", 120);
        var runtime = Runtime.getRuntime();
        Path temp = Files.createTempDirectory("hyperqb-");
        Path result = temp.resolve("worker.tsv");
        long start = System.nanoTime();
        try {
            var worker = new ProcessBuilder(Path.of(System.getProperty("java.home"), "bin", "java").toString(),
                    "-Xmx" + runtime.maxMemory() / (1024 * 1024) + "m", "-Xss8m",
                    "-XX:ActiveProcessorCount=" + runtime.availableProcessors(),
                    "-Djava.io.tmpdir=" + temp, "-Dhyperqb.worker=true", "-cp", System.getProperty("java.class.path"),
                    HyperQBBenchmark.class.getName(), name, mode, result.toString()).inheritIO().start();
            boolean finished;
            try {
                finished = worker.waitFor(seconds, java.util.concurrent.TimeUnit.SECONDS);
            } finally {
                if (worker.isAlive()) {
                    var children = worker.descendants().toList();
                    worker.destroyForcibly();
                    children.forEach(ProcessHandle::destroyForcibly);
                    worker.waitFor();
                }
            }
            var lines = finished && Files.exists(result) ? Files.readAllLines(result) : List.<String>of();
            if (lines.size() == 2 && HEADER.equals(lines.getFirst())) {
                appendResult(output, lines.getLast());
            } else {
                String detail = finished ? "Worker exited " + worker.exitValue() : "Exceeded " + seconds + " seconds";
                appendResult(output, String.join("\t", name, mode, entry[1], finished ? "ERROR" : "TIMEOUT",
                        "", Long.toString((System.nanoTime() - start) / 1_000_000), detail,
                        Integer.toString(smvStates), entry[3], source, reference, "UNVERIFIED"));
            }
            if (finished && (worker.exitValue() != 0 || lines.size() != 2)) {
                throw new IllegalStateException("Benchmark failed for " + name + " " + mode);
            }
        } finally {
            try (var files = Files.list(temp)) {
                for (Path file : files.toList()) Files.deleteIfExists(file);
            }
            Files.deleteIfExists(temp);
        }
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
        if (Boolean.getBoolean("hyperqb.worker")) return;
        System.out.println("Results file: " + output.toAbsolutePath());
        System.out.println(HEADER);
        System.out.println(row);
    }
}
