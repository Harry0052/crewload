import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.*;
import java.util.stream.Collectors;

/** Exact schedule accounting. Never estimates physiology, readiness, or safe staffing. */
public final class CrewLoad {
    enum Kind { DUTY, TRAVEL, OFF_DUTY, UNKNOWN }
    record Span(String record, String crew, Kind kind, String assignment, Instant start, Instant end) {}
    record Task(String id, Instant start, Instant end) {}
    record Window(Instant start, Instant end) {}
    record Totals(long duty, long travel, long offDuty, long unknown, long longest) {}
    record Review(Map<String, Totals> crews, Map<String, Long> unfilled) {}
    static final Instant ORIGIN = Instant.EPOCH;

    static Instant hour(long hour) { return ORIGIN.plus(Duration.ofHours(hour)); }
    static long minutes(Instant a, Instant b) { return Duration.between(a, b).toMinutes(); }
    static Instant later(Instant a, Instant b) { return a.isAfter(b) ? a : b; }
    static Instant earlier(Instant a, Instant b) { return a.isBefore(b) ? a : b; }

    static void validTime(String label, Instant a, Instant b) {
        if (a.getNano() != 0 || b.getNano() != 0 || a.getEpochSecond() % 60 != 0 ||
            b.getEpochSecond() % 60 != 0 || !a.isBefore(b)) {
            throw new IllegalArgumentException(label + ": expected a positive whole-minute interval");
        }
    }

    static Review evaluate(Window window, List<String> crews, List<Task> tasks, List<Span> rows) {
        validTime("review window", window.start, window.end);
        var assignments = new LinkedHashMap<String, Task>();
        for (Task task : tasks) {
            validTime(task.id, task.start, task.end);
            if (assignments.putIfAbsent(task.id, task) != null) throw new IllegalArgumentException("Duplicate task: " + task.id);
        }
        var byCrew = new LinkedHashMap<String, List<Span>>();
        for (String crew : crews) {
            if (byCrew.putIfAbsent(crew, new ArrayList<>()) != null) throw new IllegalArgumentException("Duplicate crew: " + crew);
        }
        var records = new HashSet<String>();
        for (Span row : rows) {
            validTime(row.record, row.start, row.end);
            if (!records.add(row.record)) throw new IllegalArgumentException("Duplicate interval: " + row.record);
            if (!byCrew.containsKey(row.crew)) throw new IllegalArgumentException("Unknown crew: " + row.record);
            if (row.assignment != null && (row.kind != Kind.DUTY || !assignments.containsKey(row.assignment))) {
                throw new IllegalArgumentException("Invalid assignment: " + row.record);
            }
            byCrew.get(row.crew).add(row);
        }

        var totals = new LinkedHashMap<String, Totals>();
        for (var entry : byCrew.entrySet()) {
            List<Span> log = entry.getValue();
            log.sort(Comparator.comparing(Span::start).thenComparing(Span::end));
            long duty = 0, travel = 0, off = 0, longest = 0, current = 0;
            Instant chainEnd = null;
            Span previous = null;
            for (Span row : log) {
                if (previous != null && row.start.isBefore(previous.end)) {
                    throw new IllegalArgumentException("Overlapping records: " + previous.record + " and " + row.record);
                }
                previous = row;
                Instant start = later(row.start, window.start), end = earlier(row.end, window.end);
                if (!start.isBefore(end)) continue;
                long minutes = minutes(start, end);
                if (row.kind == Kind.DUTY || row.kind == Kind.TRAVEL) {
                    duty += minutes;
                    if (row.kind == Kind.TRAVEL) travel += minutes;
                    current = start.equals(chainEnd) ? current + minutes : minutes;
                    longest = Math.max(longest, current);
                    chainEnd = end;
                } else {
                    current = 0;
                    chainEnd = null;
                    if (row.kind == Kind.OFF_DUTY) off += minutes;
                }
            }
            totals.put(entry.getKey(), new Totals(duty, travel, off, minutes(window.start, window.end) - duty - off, longest));
        }

        var unfilled = new LinkedHashMap<String, Long>();
        for (Task task : tasks) {
            Instant start = later(task.start, window.start), end = earlier(task.end, window.end);
            if (!start.isBefore(end)) continue;
            List<Span> allocated = rows.stream().filter(row -> task.id.equals(row.assignment))
                    .sorted(Comparator.comparing(Span::start)).toList();
            long covered = 0;
            Instant cursor = start;
            for (Span row : allocated) {
                Instant from = later(later(start, row.start), cursor), until = earlier(end, row.end);
                if (from.isBefore(until)) {
                    covered += minutes(from, until);
                    cursor = until;
                }
            }
            unfilled.put(task.id, minutes(start, end) - covered);
        }
        return new Review(Collections.unmodifiableMap(totals), Collections.unmodifiableMap(unfilled));
    }

    static Span span(String record, String crew, Kind kind, String assignment, long start, long end) {
        return new Span(record, crew, kind, assignment, hour(start), hour(end));
    }
    static final List<String> CREWS = List.of("Crew A", "Crew B", "Crew C", "Crew D");
    static final List<String> OPTIONS = List.of("Crew A", "Crew D", "Unassigned");
    static final Window WINDOW = new Window(hour(0), hour(96));
    static final List<Task> TASKS = List.of(
        new Task("Day 1", hour(0), hour(24)), new Task("Day 2", hour(24), hour(48)),
        new Task("Day 3", hour(48), hour(72)), new Task("Day 4", hour(72), hour(96)));
    static List<Span> plan(String owner) {
        if (!OPTIONS.contains(owner)) throw new IllegalArgumentException("Unknown preset arrangement");
        var rows = new ArrayList<>(List.of(
            span("day1", "Crew A", Kind.DUTY, "Day 1", 0, 24),
            span("a-off", "Crew A", Kind.OFF_DUTY, null, 24, 72),
            span("day2", "Crew B", Kind.DUTY, "Day 2", 24, 48),
            span("b-off", "Crew B", Kind.OFF_DUTY, null, 48, 120),
            span("day3", "Crew C", Kind.DUTY, "Day 3", 48, 72),
            span("c-off", "Crew C", Kind.OFF_DUTY, null, 72, 120)
        ));
        if (!owner.equals("Unassigned")) rows.add(span("day4", owner, Kind.DUTY, "Day 4", 72, 96));
        return rows;
    }
    static Review preset(String owner) { return evaluate(WINDOW, CREWS, TASKS, plan(owner)); }

    static String quote(String s) {
        return "\"" + s.replace("\\", "\\\\").replace("\"", "\\\"") + "\"";
    }
    static String reportJson(Review r) {
        var crews = r.crews.entrySet().stream().map(entry -> {
            var t = entry.getValue();
            return "{\"name\":" + quote(entry.getKey()) + ",\"duty\":" + t.duty + ",\"travel\":" + t.travel
                 + ",\"offDuty\":" + t.offDuty + ",\"unknown\":" + t.unknown + ",\"longest\":" + t.longest + "}";
        }).collect(Collectors.joining(","));
        var missing = r.unfilled.entrySet().stream().map(entry -> quote(entry.getKey()) + ":" + entry.getValue())
                .collect(Collectors.joining(","));
        return "{\"crews\":[" + crews + "],\"missingMinutes\":{" + missing + "}}";
    }
    static String exportJson() {
        return "{\"reviewMinutes\":" + minutes(WINDOW.start, WINDOW.end) + ",\"plans\":{" + OPTIONS.stream()
            .map(owner -> quote(owner) + ":" + reportJson(preset(owner))).collect(Collectors.joining(",")) + "}}\n";
    }
    static String ledgerCsv() {
        var result = new StringBuilder("scenario,record,crew,kind,assignment,start_min,end_min\n");
        for (String owner : OPTIONS) {
            for (Span s : plan(owner)) {
                result.append(owner).append(',').append(s.record).append(',').append(s.crew)
                    .append(',').append(s.kind).append(',').append(s.assignment == null ? "" : s.assignment)
                    .append(',').append(minutes(ORIGIN, s.start)).append(',').append(minutes(ORIGIN, s.end)).append('\n');
            }
        }
        return result.toString();
    }

    static int tests = 0;
    static void eq(Object actual, Object expected) {
        tests++;
        if (!Objects.equals(actual, expected)) throw new AssertionError("Expected " + expected + "; got " + actual);
    }
    static void invalid(Runnable test, String message) {
        tests++;
        try { test.run(); } catch (IllegalArgumentException e) {
            if (e.getMessage().contains(message)) return;
            throw new AssertionError(e);
        }
        throw new AssertionError("Expected validation error: " + message);
    }
    static void verify() {
        eq(preset("Crew A").crews.get("Crew A"), new Totals(2880, 0, 2880, 0, 1440));
        eq(preset("Crew D").crews.get("Crew A"), new Totals(1440, 0, 2880, 1440, 1440));
        eq(preset("Crew D").crews.get("Crew D"), new Totals(1440, 0, 0, 4320, 1440));
        eq(preset("Crew A").unfilled, preset("Crew D").unfilled);
        eq(preset("Unassigned").unfilled.get("Day 4"), 1440L);
        eq(minutes(plan("Crew A").get(2).start, plan("Crew A").get(2).end), 24L * 60);
        eq(minutes(plan("Crew A").get(1).start, plan("Crew A").get(1).end), 48L * 60);
        eq(minutes(plan("Crew A").get(3).start, plan("Crew A").get(3).end), 72L * 60);

        var edge = List.of(span("travel", "Crew A", Kind.TRAVEL, null, 0, 24),
                           span("work", "Crew A", Kind.DUTY, "Day 2", 24, 48),
                           span("missing", "Crew A", Kind.UNKNOWN, null, 48, 72),
                           span("after-gap", "Crew A", Kind.DUTY, "Day 4", 72, 96));
        var report = evaluate(new Window(hour(0), hour(72)), CREWS, TASKS, edge);
        eq(report.crews.get("Crew A"), new Totals(2880, 1440, 0, 1440, 2880));
        eq(report.unfilled.containsKey("Day 4"), false);
        eq(evaluate(WINDOW, CREWS, TASKS, edge).crews.get("Crew A").longest, 2880L);
        eq(evaluate(new Window(hour(0), hour(72)), CREWS, TASKS,
            List.of(span("clip", "Crew A", Kind.TRAVEL, null, 48, 96))).crews.get("Crew A").travel, 1440L);
        invalid(() -> evaluate(WINDOW, CREWS, TASKS, List.of(
            span("first", "Crew A", Kind.TRAVEL, null, 0, 48),
            span("second", "Crew A", Kind.DUTY, "Day 2", 24, 48))), "first and second");
        invalid(() -> evaluate(WINDOW, CREWS, TASKS,
            List.of(span("negative", "Crew A", Kind.TRAVEL, null, 24, 0))), "negative");
        System.out.println(tests + " ledger assertions passed");
    }

    public static void main(String[] args) throws IOException {
        if (args.length == 1 && args[0].equals("--test")) verify();
        else if (args.length == 2 && args[0].equals("--export")) Files.writeString(Path.of(args[1]), exportJson());
        else if (args.length == 1 && args[0].equals("--ledger")) System.out.print(ledgerCsv());
        else System.out.print(exportJson());
    }
}
