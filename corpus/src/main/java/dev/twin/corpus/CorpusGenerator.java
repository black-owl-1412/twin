package dev.twin.corpus;

import dev.twin.corpus.FileSpec.Batch;
import dev.twin.corpus.FileSpec.Company;
import dev.twin.corpus.FileSpec.Transfer;
import java.math.BigDecimal;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Random;
import java.util.Set;

/**
 * Generates the replay corpus: mostly valid pain.001 files, plus edge cases that each sit on the boundary of one
 * rule of the payment service, so that a regression in that rule shows up in the diff.
 *
 * <p>Everything random comes from one {@code java.util.Random(seed)}; there is no clock and no UUID. The same seed
 * always gives the same files, byte for byte.
 */
public final class CorpusGenerator {

    /** Edge-case families, one per rule boundary (see the rule table in docs/architecture.md). */
    public static final List<String> EDGE_FAMILIES = List.of(
            "iban-checksum", // AC01: last digit changed
            "iban-length", // AC01: one character short
            "iban-formatting", // accepted: lower case with spaces, valid after normalisation
            "bic-invalid", // RC01: 6 characters
            "bic-lengths", // accepted: 8- and 11-character BICs mixed
            "currency-not-allowed", // AM03: SEK
            "half-cent-fee", // accepted: every fee is an exact half cent, so rounding decides
            "fee-min-max", // accepted: amounts at the edges of the fee minimum and maximum
            "jpy-decimals", // AM12: yen with decimals
            "amount-max", // AM12 one cent above the maximum, accepted exactly at it
            "amount-zero", // AM12
            "amount-decimals", // AM12: three decimals in EUR
            "weekend-date", // DT01
            "holiday-date", // DT01: TARGET2 closing day on a weekday
            "past-date", // DT01: the previous business day
            "far-future", // DT01 a year and a day ahead, accepted exactly a year ahead
            "cutoff-winter-before", // same day, 15:59:59 Paris (UTC+1)
            "cutoff-winter-at", // next business day, 16:00:00 Paris (UTC+1)
            "cutoff-summer-before", // same day, 15:59:59 Paris (UTC+2)
            "cutoff-summer-at", // next business day, 16:00:00 Paris (UTC+2)
            "duplicate-msgid", // AM05: the previous file's MsgId
            "ctrlsum-mismatch", // AM10: one cent off
            "nboftxs-mismatch"); // AM18: one too many

    /** Same closing days as payment-service's application.yml. CorpusGeneratorTest fails if they drift apart. */
    private static final Set<LocalDate> HOLIDAYS = Set.of(
            LocalDate.of(2026, 1, 1),
            LocalDate.of(2026, 4, 3),
            LocalDate.of(2026, 4, 6),
            LocalDate.of(2026, 5, 1),
            LocalDate.of(2026, 12, 25),
            LocalDate.of(2026, 12, 26),
            LocalDate.of(2027, 1, 1),
            LocalDate.of(2027, 3, 26),
            LocalDate.of(2027, 3, 29),
            LocalDate.of(2027, 5, 1),
            LocalDate.of(2027, 12, 25),
            LocalDate.of(2027, 12, 26));

    /** Files are "received" on business days in this range, which spans the 29 March daylight-saving change. */
    private static final LocalDate FIRST_RECEIPT_DAY = LocalDate.of(2026, 3, 2);

    private static final LocalDate LAST_RECEIPT_DAY = LocalDate.of(2026, 4, 24);

    private static final List<String> BICS = List.of(
            "DEUTDEFF",
            "BNPAFRPP",
            "NWBKGB2L",
            "ABNANL2A",
            "CAIXESBB",
            "UNCRITMM",
            "GEBABEBB",
            "BCEELULL",
            "INGBNL2A",
            "COBADEFF");
    private static final List<String> CREDITORS = List.of(
            "Muster GmbH",
            "Jansen BV",
            "Smith Ltd",
            "Garcia SL",
            "Rossi SpA",
            "Dupont SARL",
            "Peeters NV",
            "Silva Lda",
            "Huber AG",
            "Weber KG");
    // Map.of has no fixed iteration order; sorting keeps the generator deterministic.
    private static final List<String> COUNTRIES =
            Ibans.LENGTH_BY_COUNTRY.keySet().stream().sorted().toList();

    private final long seed;
    private final Random random;
    private final List<Company> debtors;
    private final List<LocalDate> receiptDays;

    public CorpusGenerator(long seed) {
        this.seed = seed;
        this.random = new Random(seed);
        this.debtors = List.of(
                new Company("ACME SAS", Ibans.generate("FR", random), "BNPAFRPPXXX"),
                new Company("Nordwind GmbH", Ibans.generate("DE", random), "DEUTDEFF"),
                new Company("Tulip Trading BV", Ibans.generate("NL", random), "ABNANL2A"),
                new Company("Iberia Foods SA", Ibans.generate("ES", random), "CAIXESBBXXX"),
                new Company("Atelier Brussels SRL", Ibans.generate("BE", random), "GEBABEBB"));
        this.receiptDays = FIRST_RECEIPT_DAY
                .datesUntil(LAST_RECEIPT_DAY.plusDays(1))
                .filter(CorpusGenerator::isBusinessDay)
                .toList();
    }

    public List<GeneratedFile> generate(int count) {
        List<String> scenarios = plan(count);
        List<GeneratedFile> files = new ArrayList<>();
        for (int i = 0; i < scenarios.size(); i++) {
            String scenario = scenarios.get(i);
            FileSpec file = scenario.equals("large-batch") ? baseFile(i, 1, 500, true) : baseFile(i, scenario);
            breakOneThing(scenario, file, files);
            files.add(new GeneratedFile(
                    String.format("%04d.xml", i + 1),
                    scenario,
                    file.messageId,
                    file.receivedAt,
                    Pain001Renderer.render(file)));
        }
        return files;
    }

    /** About 70 % valid files, 30 % edge cases spread evenly over the families, and 5 batches of 500 transfers. */
    private List<String> plan(int count) {
        int large = Math.min(5, count / 200);
        int edge = count * 3 / 10;
        List<String> scenarios = new ArrayList<>();
        for (int i = 0; i < edge; i++) {
            scenarios.add(EDGE_FAMILIES.get(i % EDGE_FAMILIES.size()));
        }
        for (int i = 0; i < large; i++) {
            scenarios.add("large-batch");
        }
        while (scenarios.size() < count) {
            scenarios.add("valid");
        }
        Collections.shuffle(scenarios, random);
        // A duplicate copies the previous file's MsgId, so it cannot come first.
        if (!scenarios.isEmpty() && scenarios.getFirst().equals("duplicate-msgid")) {
            int other = 0;
            while (scenarios.get(other).equals("duplicate-msgid")) {
                other++;
            }
            Collections.swap(scenarios, 0, other);
        }
        return scenarios;
    }

    private FileSpec baseFile(int index, String scenario) {
        // Valid files: 1-2 batches of 1-10 transfers. Edge cases: always 2 small batches, so the broken one is
        // next to a valid one and the file is partially accepted.
        return scenario.equals("valid")
                ? baseFile(index, 1 + random.nextInt(2), 10, false)
                : baseFile(index, 2, 3, false);
    }

    private FileSpec baseFile(int index, int batches, int maxTransfers, boolean exactTransfers) {
        var file = new FileSpec();
        file.messageId = String.format("MSG-%d-%05d", seed, index + 1);
        LocalDate day = receiptDays.get(random.nextInt(receiptDays.size()));
        // 06:00 to 18:59 UTC: the Paris date is always the same as the UTC date.
        file.receivedAt = day.atTime(6 + random.nextInt(13), random.nextInt(60), random.nextInt(60))
                .toInstant(ZoneOffset.UTC);
        file.includeControlSum = random.nextInt(5) != 0;
        for (int b = 0; b < batches; b++) {
            var batch = new Batch();
            batch.id = String.format("PMT-%d-%05d-%d", seed, index + 1, b + 1);
            batch.requestedDate = random.nextInt(10) < 3 ? day : addBusinessDays(day, 1 + random.nextInt(8));
            batch.urgent = random.nextInt(100) < 15;
            batch.debtor = debtors.get(random.nextInt(debtors.size()));
            int transfers = exactTransfers ? maxTransfers : 1 + random.nextInt(maxTransfers);
            for (int t = 0; t < transfers; t++) {
                batch.transfers.add(transfer(String.format("E2E-%05d-%d-%03d", index + 1, b + 1, t + 1)));
            }
            file.batches.add(batch);
        }
        return file;
    }

    private Transfer transfer(String endToEndId) {
        var tx = new Transfer();
        tx.endToEndId = endToEndId;
        tx.currency = currency();
        tx.amount = amount(tx.currency);
        tx.creditorName = CREDITORS.get(random.nextInt(CREDITORS.size()));
        tx.creditorIban = Ibans.generate(COUNTRIES.get(random.nextInt(COUNTRIES.size())), random);
        String bic = BICS.get(random.nextInt(BICS.size()));
        tx.creditorBic = random.nextBoolean() ? bic : bic + "XXX";
        tx.remittance = "Invoice " + (10000 + random.nextInt(90000));
        return tx;
    }

    /** EUR 60 %, USD 15 %, GBP 10 %, CHF 10 %, JPY 5 %. */
    private String currency() {
        int r = random.nextInt(100);
        if (r < 60) return "EUR";
        if (r < 75) return "USD";
        if (r < 85) return "GBP";
        if (r < 95) return "CHF";
        return "JPY";
    }

    /**
     * Skewed towards small amounts (the product of two uniforms): up to 50,000, or 900,000 for yen. The service's
     * maximum (1,000,000) applies in any currency, so yen must stay below it to be valid.
     */
    private String amount(String currency) {
        double skew = random.nextDouble() * random.nextDouble();
        if (currency.equals("JPY")) {
            return String.valueOf(100 + (long) (skew * 900_000));
        }
        return BigDecimal.valueOf(100 + (long) (skew * 4_999_900), 2).toPlainString();
    }

    private void breakOneThing(String scenario, FileSpec file, List<GeneratedFile> earlier) {
        Batch first = file.batches.getFirst();
        Transfer tx = first.transfers.get(random.nextInt(first.transfers.size()));
        LocalDate day = file.receivedAt.atOffset(ZoneOffset.UTC).toLocalDate();
        switch (scenario) {
            case "valid", "large-batch" -> {}
            case "iban-checksum" -> tx.creditorIban = Ibans.breakChecksum(tx.creditorIban);
            case "iban-length" -> tx.creditorIban = tx.creditorIban.substring(0, tx.creditorIban.length() - 1);
            case "iban-formatting" ->
                tx.creditorIban = Ibans.printFormat(tx.creditorIban).toLowerCase(Locale.ROOT);
            case "bic-invalid" -> tx.creditorBic = tx.creditorBic.substring(0, 6);
            case "bic-lengths" -> {
                var all = file.transfers();
                for (int i = 0; i < all.size(); i++) {
                    String bic = all.get(i).creditorBic.substring(0, 8);
                    all.get(i).creditorBic = i % 2 == 0 ? bic : bic + "XXX";
                }
            }
            case "currency-not-allowed" -> tx.currency = "SEK";
            case "half-cent-fee" -> {
                // fee = amount x 0.15 %. With amount = k x 10.00 and k odd, the fee is k x 0.015: an exact half
                // cent. k from 335 to 4999 keeps the fee between the 5.00 minimum and the 75.00 maximum.
                for (Transfer t : first.transfers) {
                    t.currency = List.of("USD", "GBP", "CHF").get(random.nextInt(3));
                    t.amount = (335 + 2 * random.nextInt(2333)) * 10 + ".00";
                }
            }
            case "fee-min-max" -> {
                // 3333.33 and 3333.34 straddle the minimum (fee 4.999995 vs 5.00001); 50000.00 is exactly the
                // maximum fee (75.00), 50000.01 just above it.
                first.transfers.clear();
                for (String amount : List.of("3333.33", "3333.34", "50000.00", "50000.01")) {
                    var t = transfer(first.id.replace("PMT", "E2E") + "-" + amount);
                    t.currency = "USD";
                    t.amount = amount;
                    first.transfers.add(t);
                }
            }
            case "jpy-decimals" -> {
                tx.currency = "JPY";
                tx.amount = (100 + random.nextInt(100_000)) + ".50";
            }
            case "amount-max" -> {
                tx.currency = "EUR";
                tx.amount = "1000000.01";
                var atMax = transfer(tx.endToEndId + "-MAX");
                atMax.currency = "EUR";
                atMax.amount = "1000000.00";
                first.transfers.add(atMax);
            }
            case "amount-zero" -> tx.amount = tx.currency.equals("JPY") ? "0" : "0.00";
            case "amount-decimals" -> {
                tx.currency = "EUR";
                tx.amount = String.format("%d.%02d5", 1 + random.nextInt(5000), random.nextInt(100));
            }
            case "weekend-date" ->
                first.requestedDate =
                        nextOnOrAfter(day.plusDays(1), DayOfWeek.SATURDAY).plusDays(random.nextInt(2));
            case "holiday-date" -> {
                // A weekday holiday after the receipt day, so only the holiday rule rejects it.
                var candidates = HOLIDAYS.stream()
                        .filter(h -> h.isAfter(day) && !h.isAfter(day.plusYears(1)) && isWeekday(h))
                        .sorted()
                        .toList();
                first.requestedDate = candidates.get(random.nextInt(candidates.size()));
            }
            case "past-date" -> first.requestedDate = previousBusinessDay(day);
            case "far-future" -> {
                first.requestedDate = nextBusinessDayOnOrAfter(day.plusYears(1).plusDays(1));
                file.batches.get(1).requestedDate = previousBusinessDayOnOrBefore(day.plusYears(1));
            }
            case "cutoff-winter-before" -> receivedOnTheDay(file, "2026-03-27T14:59:59Z");
            case "cutoff-winter-at" -> receivedOnTheDay(file, "2026-03-27T15:00:00Z");
            case "cutoff-summer-before" -> receivedOnTheDay(file, "2026-03-30T13:59:59Z");
            case "cutoff-summer-at" -> receivedOnTheDay(file, "2026-03-30T14:00:00Z");
            case "duplicate-msgid" -> file.messageId = earlier.getLast().messageId();
            case "ctrlsum-mismatch" -> {
                file.includeControlSum = true;
                file.controlSumDelta = new BigDecimal("0.01");
            }
            case "nboftxs-mismatch" -> file.numberOfTransactionsDelta = 1;
            default -> throw new IllegalArgumentException("unknown scenario " + scenario);
        }
    }

    /** Received at that instant, with the first batch asking for the same day and the second for later. */
    private void receivedOnTheDay(FileSpec file, String instant) {
        file.receivedAt = Instant.parse(instant);
        LocalDate day = file.receivedAt.atOffset(ZoneOffset.UTC).toLocalDate();
        file.batches.get(0).requestedDate = day;
        file.batches.get(1).requestedDate = addBusinessDays(day, 2);
    }

    private static boolean isWeekday(LocalDate date) {
        return date.getDayOfWeek() != DayOfWeek.SATURDAY && date.getDayOfWeek() != DayOfWeek.SUNDAY;
    }

    private static boolean isBusinessDay(LocalDate date) {
        return isWeekday(date) && !HOLIDAYS.contains(date);
    }

    private static LocalDate addBusinessDays(LocalDate date, int days) {
        LocalDate result = date;
        for (int i = 0; i < days; i++) {
            result = nextBusinessDayOnOrAfter(result.plusDays(1));
        }
        return result;
    }

    private static LocalDate nextBusinessDayOnOrAfter(LocalDate date) {
        LocalDate result = date;
        while (!isBusinessDay(result)) {
            result = result.plusDays(1);
        }
        return result;
    }

    private static LocalDate previousBusinessDayOnOrBefore(LocalDate date) {
        LocalDate result = date;
        while (!isBusinessDay(result)) {
            result = result.minusDays(1);
        }
        return result;
    }

    private static LocalDate previousBusinessDay(LocalDate date) {
        return previousBusinessDayOnOrBefore(date.minusDays(1));
    }

    private static LocalDate nextOnOrAfter(LocalDate date, DayOfWeek day) {
        LocalDate result = date;
        while (result.getDayOfWeek() != day) {
            result = result.plusDays(1);
        }
        return result;
    }
}
