import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.*;
import java.util.stream.Collectors;
import java.util.zip.GZIPInputStream;

/** Exact schedule accounting. Never estimates physiology, readiness, or safe staffing. */
public final class CrewLoad {
    enum Kind { DUTY, TRAVEL, OFF_DUTY, UNKNOWN }
    record Span(String record, String crew, Kind kind, String assignment, Instant start, Instant end) {}
    record Task(String id, Instant start, Instant end) {}
    record Window(Instant start, Instant end) {}
    record Totals(long duty, long travel, long offDuty, long unknown, long longest) {}
    record Review(Map<String, Totals> crews, Map<String, Long> unfilled) {}
    static final Instant ORIGIN = Instant.EPOCH;
    static final String SLIM_HEADER = "mobilised,incident,id,appliance,station,location,pump,perf,turnout_s,travel_s,attendance_s,returned,clock_attend_s,scene_s";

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
                long length = minutes(start, end);
                if (row.kind == Kind.DUTY || row.kind == Kind.TRAVEL) {
                    duty += length;
                    if (row.kind == Kind.TRAVEL) travel += length;
                    current = start.equals(chainEnd) ? current + length : length;
                    longest = Math.max(longest, current);
                    chainEnd = end;
                } else {
                    current = 0;
                    chainEnd = null;
                    if (row.kind == Kind.OFF_DUTY) off += length;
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
        return "{\"fixture\":true,\"label\":" + quote("Author-defined test fixture. Not an observed roster.")
            + ",\"reviewMinutes\":" + minutes(WINDOW.start, WINDOW.end) + ",\"plans\":{" + OPTIONS.stream()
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

    static final class Appliance {
        final String code;
        String homeStation = "";
        long mobilisations, homeRows, otherRows, unknownLocationRows, completeRows;
        long turnout, travel, attendanceComplete, attendanceAll;
        Appliance(String code) { this.code = code; }
    }
    static final class ReturnRow {
        String id, incident, appliance, mobilised, station, homeStation = "";
        int attendance;
        Integer turnout, travel;
    }
    static final class StationTally {
        final String station;
        final long rows;
        StationTally(String station, long rows) { this.station = station; this.rows = rows; }
    }
    static final class Disagreement {
        final String appliance;
        final List<StationTally> stations;
        Disagreement(String appliance, List<StationTally> stations) {
            this.appliance = appliance;
            this.stations = stations;
        }
    }
    static final class Observed {
        long rows, returnedRecorded, completeRows, incompleteRows, secondMismatches, clockViolations, perfViolations;
        long turnout, travel, attendanceComplete, attendanceAll, sceneSum, sceneRows, sceneUnrecorded;
        long homeRows, otherRows, unknownLocationRows, homeStationBlank, distinctDays;
        int maxAbsClockDelta = -1, longestAttendance = -1, rowsAtLongest = 0;
        String first = "", last = "";
        String longestId = "", longestIncident = "", longestAppliance = "", longestMobilised = "", longestStation = "";
        final List<ReturnRow> returns = new ArrayList<>();
        final List<Appliance> appliances = new ArrayList<>();
        final List<Disagreement> disagreements = new ArrayList<>();
    }

    static Map<String, String> properties(Path path) throws IOException {
        var map = new LinkedHashMap<String, String>();
        for (String line : Files.readAllLines(path)) {
            if (line.isBlank() || line.startsWith("#")) continue;
            int split = line.indexOf('=');
            if (split < 1) throw new IllegalArgumentException("Bad manifest line: " + line);
            map.put(line.substring(0, split), line.substring(split + 1));
        }
        return map;
    }

    static String sha256(Path path) throws IOException {
        try {
            var digest = MessageDigest.getInstance("SHA-256");
            try (var in = Files.newInputStream(path)) {
                var buffer = new byte[65536];
                int read;
                while ((read = in.read(buffer)) >= 0) digest.update(buffer, 0, read);
            }
            var hex = new StringBuilder();
            for (byte value : digest.digest()) hex.append(String.format("%02x", value & 0xff));
            return hex.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    static Integer optionalInt(String value, String label) {
        if (value.isEmpty()) return null;
        try {
            return Integer.valueOf(value);
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException(label + ": " + value);
        }
    }

    static int requiredInt(String value, String label) {
        Integer parsed = optionalInt(value, label);
        if (parsed == null) throw new IllegalArgumentException(label + " is blank");
        return parsed;
    }

    static String modeStation(Map<String, Long> counts) {
        String best = "";
        long bestRows = -1;
        for (var entry : counts.entrySet()) {
            if (entry.getValue() > bestRows || (entry.getValue() == bestRows && entry.getKey().compareTo(best) < 0)) {
                best = entry.getKey();
                bestRows = entry.getValue();
            }
        }
        return best;
    }

    static Observed buildObserved(Path gzip) throws IOException {
        var observed = new Observed();
        var appliances = new LinkedHashMap<String, Appliance>();
        var homes = new HashMap<String, Map<String, Long>>();
        var seen = new HashSet<String>();
        var days = new HashSet<String>();
        try (var reader = new BufferedReader(new InputStreamReader(new GZIPInputStream(Files.newInputStream(gzip)), StandardCharsets.UTF_8))) {
            String header = reader.readLine();
            if (!SLIM_HEADER.equals(header)) throw new IllegalArgumentException("Unexpected mobilisation header");
            String line;
            while ((line = reader.readLine()) != null) {
                if (line.isEmpty()) continue;
                String[] column = line.split(",", -1);
                if (column.length != 14) throw new IllegalArgumentException("Expected 14 columns: " + line);
                String mobilised = column[0], incident = column[1], id = column[2], code = column[3], station = column[4];
                String location = column[5], perf = column[7];
                if (!mobilised.matches("\\d{4}-\\d{2}-\\d{2}T\\d{2}:\\d{2}:\\d{2}") || incident.isEmpty() || id.isEmpty() || code.isEmpty()) {
                    throw new IllegalArgumentException("Incomplete mobilisation identity: " + id);
                }
                if (!seen.add(id)) throw new IllegalArgumentException("Duplicate mobilisation id: " + id);
                int pump = requiredInt(column[6], id + " pump");
                Integer turnout = optionalInt(column[8], id + " turnout");
                Integer travel = optionalInt(column[9], id + " travel");
                int attendance = requiredInt(column[10], id + " attendance");
                int returned = requiredInt(column[11], id + " returned");
                int clock = requiredInt(column[12], id + " clock");
                Integer scene = optionalInt(column[13], id + " scene");
                if (attendance < 0 || clock < 0 || (turnout != null && turnout < 0) || (travel != null && travel < 0) || (scene != null && scene < 0)) {
                    throw new IllegalArgumentException("Negative duration: " + id);
                }
                if (returned != 0 && returned != 1) throw new IllegalArgumentException("Return flag: " + id);
                if (clock % 60 != 0 || (scene != null && scene % 60 != 0)) {
                    throw new IllegalArgumentException("Clock field is not whole minutes: " + id);
                }
                observed.rows++;
                days.add(mobilised.substring(0, 10));
                if (observed.first.isEmpty() || mobilised.compareTo(observed.first) < 0) observed.first = mobilised;
                if (mobilised.compareTo(observed.last) > 0) observed.last = mobilised;
                int delta = Math.abs(clock - attendance);
                if (delta > observed.maxAbsClockDelta) observed.maxAbsClockDelta = delta;
                if (delta >= 60) observed.clockViolations++;
                boolean perfOk = ("1".equals(perf) && pump == 1) || ("2".equals(perf) && pump == 2) || ("unused".equals(perf) && pump >= 3);
                if (!perfOk) observed.perfViolations++;
                observed.attendanceAll += attendance;
                var appliance = appliances.computeIfAbsent(code, Appliance::new);
                appliance.mobilisations++;
                appliance.attendanceAll += attendance;
                if ("home".equals(location)) {
                    observed.homeRows++;
                    appliance.homeRows++;
                    if (station.isEmpty()) observed.homeStationBlank++;
                    else homes.computeIfAbsent(code, key -> new HashMap<>()).merge(station, 1L, Long::sum);
                } else if ("other".equals(location)) {
                    observed.otherRows++;
                    appliance.otherRows++;
                } else if ("unknown".equals(location)) {
                    observed.unknownLocationRows++;
                    appliance.unknownLocationRows++;
                } else throw new IllegalArgumentException("Unknown location: " + id);
                if (turnout != null && travel != null) {
                    observed.completeRows++;
                    appliance.completeRows++;
                    observed.turnout += turnout;
                    observed.travel += travel;
                    observed.attendanceComplete += attendance;
                    appliance.turnout += turnout;
                    appliance.travel += travel;
                    appliance.attendanceComplete += attendance;
                    if (turnout + travel != attendance) observed.secondMismatches++;
                } else observed.incompleteRows++;
                if (scene == null) observed.sceneUnrecorded++;
                else {
                    observed.sceneRows++;
                    observed.sceneSum += scene;
                }
                if (returned == 1) {
                    observed.returnedRecorded++;
                    var kept = new ReturnRow();
                    kept.id = id;
                    kept.incident = incident;
                    kept.appliance = code;
                    kept.mobilised = mobilised;
                    kept.station = station;
                    kept.attendance = attendance;
                    kept.turnout = turnout;
                    kept.travel = travel;
                    observed.returns.add(kept);
                }
                if (attendance > observed.longestAttendance) {
                    observed.longestAttendance = attendance;
                    observed.rowsAtLongest = 1;
                    observed.longestId = id;
                    observed.longestIncident = incident;
                    observed.longestAppliance = code;
                    observed.longestMobilised = mobilised;
                    observed.longestStation = station;
                } else if (attendance == observed.longestAttendance) {
                    observed.rowsAtLongest++;
                    if (mobilised.compareTo(observed.longestMobilised) < 0) {
                        observed.longestId = id;
                        observed.longestIncident = incident;
                        observed.longestAppliance = code;
                        observed.longestMobilised = mobilised;
                        observed.longestStation = station;
                    }
                }
            }
        }
        if (observed.rows == 0) throw new IllegalArgumentException("Mobilisation extract is empty");
        long span = ChronoUnit.DAYS.between(LocalDate.parse(observed.first.substring(0, 10)), LocalDate.parse(observed.last.substring(0, 10))) + 1;
        if (span != days.size()) throw new IllegalArgumentException("Missing calendar days between " + observed.first + " and " + observed.last);
        observed.distinctDays = days.size();
        for (var appliance : appliances.values()) {
            appliance.homeStation = modeStation(homes.getOrDefault(appliance.code, Map.of()));
            var counts = homes.get(appliance.code);
            if (counts != null && counts.size() > 1) {
                var stations = counts.entrySet().stream()
                    .sorted(Comparator.<Map.Entry<String, Long>>comparingLong(Map.Entry::getValue).reversed().thenComparing(Map.Entry::getKey))
                    .map(entry -> new StationTally(entry.getKey(), entry.getValue()))
                    .toList();
                observed.disagreements.add(new Disagreement(appliance.code, stations));
            }
        }
        for (var kept : observed.returns) {
            Appliance appliance = appliances.get(kept.appliance);
            kept.homeStation = appliance == null ? "" : appliance.homeStation;
        }
        observed.returns.sort(Comparator.comparing((ReturnRow row) -> row.mobilised).thenComparing(row -> row.id));
        observed.disagreements.sort(Comparator.comparing(item -> item.appliance));
        observed.appliances.addAll(appliances.values());
        observed.appliances.sort(Comparator.comparingLong((Appliance appliance) -> appliance.attendanceComplete).reversed()
            .thenComparing(appliance -> appliance.code));
        return observed;
    }

    static String numOrNull(Integer value) { return value == null ? "null" : value.toString(); }

    static String observedJson(Observed observed, Map<String, String> meta) {
        var json = new StringBuilder();
        json.append("{\n");
        json.append("  \"fixture\": false,\n");
        json.append("  \"kind\": \"observed-appliance-mobilisations\",\n");
        json.append("  \"source\": {\n");
        json.append("    \"publisher\": ").append(quote(meta.get("publisher"))).append(",\n");
        json.append("    \"dataset\": ").append(quote(meta.get("dataset"))).append(",\n");
        json.append("    \"datasetUrl\": ").append(quote(meta.get("dataset_url"))).append(",\n");
        json.append("    \"downloadUrl\": ").append(quote(meta.get("download_url"))).append(",\n");
        json.append("    \"licence\": ").append(quote(meta.get("licence"))).append(",\n");
        json.append("    \"licenceUrl\": ").append(quote(meta.get("licence_url"))).append(",\n");
        json.append("    \"attribution\": ").append(quote(meta.get("attribution"))).append(",\n");
        json.append("    \"retrieved\": ").append(quote(meta.get("retrieved"))).append(",\n");
        json.append("    \"sha256\": ").append(quote(meta.get("sha256"))).append(",\n");
        json.append("    \"rawBytes\": ").append(meta.get("raw_bytes")).append(",\n");
        json.append("    \"rawRows\": ").append(meta.get("raw_rows")).append(",\n");
        json.append("    \"duplicateIdGroups\": ").append(meta.get("duplicate_id_groups")).append(",\n");
        json.append("    \"exactCopyGroups\": ").append(meta.get("exact_copy_groups")).append(",\n");
        json.append("    \"boroughOrWardConflictGroups\": ").append(meta.get("borough_or_ward_conflict_groups")).append(",\n");
        json.append("    \"extraRowsRemoved\": ").append(meta.get("extra_rows_removed")).append(",\n");
        json.append("    \"mobilisedFirst\": ").append(quote(observed.first)).append(",\n");
        json.append("    \"mobilisedLast\": ").append(quote(observed.last)).append(",\n");
        json.append("    \"distinctDays\": ").append(observed.distinctDays).append(",\n");
        json.append("    \"continuousDays\": true\n");
        json.append("  },\n");
        json.append("  \"counts\": {\n");
        json.append("    \"rows\": ").append(observed.rows).append(",\n");
        json.append("    \"returnedRecorded\": ").append(observed.returnedRecorded).append(",\n");
        json.append("    \"returnedBlank\": ").append(observed.rows - observed.returnedRecorded).append(",\n");
        json.append("    \"completeSeconds\": ").append(observed.completeRows).append(",\n");
        json.append("    \"incompleteSeconds\": ").append(observed.incompleteRows).append(",\n");
        json.append("    \"secondMismatches\": ").append(observed.secondMismatches).append(",\n");
        json.append("    \"clockViolations\": ").append(observed.clockViolations).append(",\n");
        json.append("    \"maxAbsClockDeltaSeconds\": ").append(observed.maxAbsClockDelta).append(",\n");
        json.append("    \"perfViolations\": ").append(observed.perfViolations).append(",\n");
        json.append("    \"appliances\": ").append(observed.appliances.size()).append(",\n");
        json.append("    \"homeRows\": ").append(observed.homeRows).append(",\n");
        json.append("    \"otherRows\": ").append(observed.otherRows).append(",\n");
        json.append("    \"unknownLocationRows\": ").append(observed.unknownLocationRows).append(",\n");
        json.append("    \"homeStationBlank\": ").append(observed.homeStationBlank).append(",\n");
        json.append("    \"sceneRows\": ").append(observed.sceneRows).append(",\n");
        json.append("    \"sceneUnrecorded\": ").append(observed.sceneUnrecorded).append(",\n");
        json.append("    \"sceneErrorBoundSeconds\": ").append(59L * observed.sceneRows).append("\n");
        json.append("  },\n");
        json.append("  \"seconds\": {\n");
        json.append("    \"turnout\": ").append(observed.turnout).append(",\n");
        json.append("    \"travel\": ").append(observed.travel).append(",\n");
        json.append("    \"attendanceComplete\": ").append(observed.attendanceComplete).append(",\n");
        json.append("    \"attendanceAll\": ").append(observed.attendanceAll).append(",\n");
        json.append("    \"sceneClock\": ").append(observed.sceneSum).append("\n");
        json.append("  },\n");
        json.append("  \"longest\": {\n");
        json.append("    \"attendanceSeconds\": ").append(observed.longestAttendance).append(",\n");
        json.append("    \"rowsAtMaximum\": ").append(observed.rowsAtLongest).append(",\n");
        json.append("    \"id\": ").append(quote(observed.longestId)).append(",\n");
        json.append("    \"incident\": ").append(quote(observed.longestIncident)).append(",\n");
        json.append("    \"appliance\": ").append(quote(observed.longestAppliance)).append(",\n");
        json.append("    \"mobilised\": ").append(quote(observed.longestMobilised)).append(",\n");
        json.append("    \"station\": ").append(quote(observed.longestStation)).append(",\n");
        String longestHome = "";
        for (var appliance : observed.appliances) if (appliance.code.equals(observed.longestAppliance)) longestHome = appliance.homeStation;
        json.append("    \"homeStation\": ").append(quote(longestHome)).append("\n");
        json.append("  },\n");
        json.append("  \"returns\": [\n");
        for (int i = 0; i < observed.returns.size(); i++) {
            var row = observed.returns.get(i);
            json.append("    {\"id\": ").append(quote(row.id))
                .append(", \"incident\": ").append(quote(row.incident))
                .append(", \"appliance\": ").append(quote(row.appliance))
                .append(", \"homeStation\": ").append(quote(row.homeStation))
                .append(", \"station\": ").append(quote(row.station))
                .append(", \"mobilised\": ").append(quote(row.mobilised))
                .append(", \"attendanceSeconds\": ").append(row.attendance)
                .append(", \"turnoutSeconds\": ").append(numOrNull(row.turnout))
                .append(", \"travelSeconds\": ").append(numOrNull(row.travel))
                .append("}");
            json.append(i + 1 == observed.returns.size() ? "\n" : ",\n");
        }
        json.append("  ],\n");
        json.append("  \"homeStationDisagreements\": [\n");
        for (int i = 0; i < observed.disagreements.size(); i++) {
            var item = observed.disagreements.get(i);
            json.append("    {\"appliance\": ").append(quote(item.appliance)).append(", \"stations\": [");
            for (int j = 0; j < item.stations.size(); j++) {
                var station = item.stations.get(j);
                if (j > 0) json.append(", ");
                json.append("{\"station\": ").append(quote(station.station)).append(", \"rows\": ").append(station.rows).append("}");
            }
            json.append("]}");
            json.append(i + 1 == observed.disagreements.size() ? "\n" : ",\n");
        }
        json.append("  ],\n");
        json.append("  \"appliances\": [\n");
        for (int i = 0; i < observed.appliances.size(); i++) {
            var appliance = observed.appliances.get(i);
            json.append("    {\"code\": ").append(quote(appliance.code))
                .append(", \"homeStation\": ").append(quote(appliance.homeStation))
                .append(", \"mobilisations\": ").append(appliance.mobilisations)
                .append(", \"homeRows\": ").append(appliance.homeRows)
                .append(", \"otherRows\": ").append(appliance.otherRows)
                .append(", \"unknownLocationRows\": ").append(appliance.unknownLocationRows)
                .append(", \"completeRows\": ").append(appliance.completeRows)
                .append(", \"turnoutSeconds\": ").append(appliance.turnout)
                .append(", \"travelSeconds\": ").append(appliance.travel)
                .append(", \"attendanceCompleteSeconds\": ").append(appliance.attendanceComplete)
                .append(", \"attendanceAllSeconds\": ").append(appliance.attendanceAll)
                .append("}");
            json.append(i + 1 == observed.appliances.size() ? "\n" : ",\n");
        }
        json.append("  ]\n}\n");
        return json.toString();
    }

    static void checkObserved(Observed observed, Map<String, String> meta, Path gzip) throws IOException {
        eq(observed.rows, Long.parseLong(meta.get("deduped_rows")));
        eq(observed.returnedRecorded, Long.parseLong(meta.get("returned_rows")));
        eq(observed.completeRows, Long.parseLong(meta.get("complete_rows")));
        eq(observed.incompleteRows, Long.parseLong(meta.get("incomplete_rows")));
        eq(observed.secondMismatches, Long.parseLong(meta.get("second_mismatches")));
        eq(observed.maxAbsClockDelta, Integer.parseInt(meta.get("max_abs_clock_delta_s")));
        eq(observed.perfViolations, Long.parseLong(meta.get("perf_violations")));
        eq(observed.unknownLocationRows, Long.parseLong(meta.get("location_unknown")));
        eq(observed.sceneRows, Long.parseLong(meta.get("scene_rows")));
        eq(observed.sceneUnrecorded, Long.parseLong(meta.get("scene_unrecorded")));
        eq(observed.turnout, Long.parseLong(meta.get("sum_turnout_s")));
        eq(observed.travel, Long.parseLong(meta.get("sum_travel_s")));
        eq(observed.attendanceComplete, Long.parseLong(meta.get("sum_attendance_complete_s")));
        eq(observed.attendanceAll, Long.parseLong(meta.get("sum_attendance_all_s")));
        eq(observed.sceneSum, Long.parseLong(meta.get("sum_scene_s")));
        eq(observed.distinctDays, Long.parseLong(meta.get("distinct_days")));
        eq(observed.first, meta.get("mobilised_first"));
        eq(observed.last, meta.get("mobilised_last"));
        eq(sha256(gzip), meta.get("slim_sha256"));
        eq(observed.turnout + observed.travel, observed.attendanceComplete);
        eq(observed.completeRows + observed.incompleteRows, observed.rows);
        eq(observed.homeRows + observed.otherRows + observed.unknownLocationRows, observed.rows);
        eq(observed.sceneRows + observed.sceneUnrecorded, observed.rows);
        eq(observed.secondMismatches, 0L);
        eq(observed.clockViolations, 0L);
        eq(observed.perfViolations, 0L);
        eq(observed.maxAbsClockDelta < 60, true);
        eq(Long.parseLong(meta.get("raw_rows")) - Long.parseLong(meta.get("extra_rows_removed")), observed.rows);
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
    static void verify() throws IOException {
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

        var gzip = Path.of("data/lfb-slim.csv.gz");
        var meta = properties(Path.of("data/lfb-source.properties"));
        var observed = buildObserved(gzip);
        checkObserved(observed, meta, gzip);
        eq(observed.returns.size(), (int) observed.returnedRecorded);
        System.out.println(tests + " ledger assertions passed");
    }

    public static void main(String[] args) throws IOException {
        if (args.length == 1 && args[0].equals("--test")) verify();
        else if (args.length == 2 && args[0].equals("--export")) Files.writeString(Path.of(args[1]), exportJson());
        else if (args.length == 1 && args[0].equals("--ledger")) System.out.print(ledgerCsv());
        else if (args.length == 4 && args[0].equals("--observed")) {
            var gzip = Path.of(args[1]);
            var meta = properties(Path.of(args[2]));
            var observed = buildObserved(gzip);
            checkObserved(observed, meta, gzip);
            Files.writeString(Path.of(args[3]), observedJson(observed, meta));
        } else System.out.print(exportJson());
    }
}
