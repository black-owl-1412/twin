package dev.twin.corpus;

import java.io.IOException;
import java.nio.file.Path;

/** {@code java -jar corpus.jar --seed 42 --count 1000 --out corpus/files} */
public final class Main {

    private Main() {}

    public static void main(String[] args) throws IOException {
        long seed = 42;
        int count = 1000;
        Path out = Path.of("corpus/files");
        for (int i = 0; i < args.length; i += 2) {
            if (i + 1 >= args.length) {
                fail("missing value for " + args[i]);
            }
            String value = args[i + 1];
            switch (args[i]) {
                case "--seed" -> seed = Long.parseLong(value);
                case "--count" -> count = Integer.parseInt(value);
                case "--out" -> out = Path.of(value);
                default -> fail("unknown option " + args[i]);
            }
        }
        var files = new CorpusGenerator(seed).generate(count);
        CorpusWriter.write(files, seed, out);
        System.out.printf("wrote %d files and manifest.json to %s (seed %d)%n", files.size(), out, seed);
    }

    private static void fail(String message) {
        System.err.println(message);
        System.err.println("usage: java -jar corpus.jar [--seed 42] [--count 1000] [--out corpus/files]");
        System.exit(2);
    }
}
