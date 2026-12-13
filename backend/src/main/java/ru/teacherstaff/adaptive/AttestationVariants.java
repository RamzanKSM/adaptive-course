package ru.teacherstaff.adaptive;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * The attestations of the course (owner, 2026-12-13): a few fixed ones — by date, plus «Зачёт» over all topics. The teacher
 * chooses which one he holds (setting attestation_variant), the student which one he practises; a variant groups the
 * tasks of the attestation pool and of the practice pool by their keys («attest:java-att32-…», «practice:py-practice47-…»,
 * «attest:java-zach44-…»): the number in the key is the task's level (topics 1…N), and each level belongs to one variant.
 */
final class AttestationVariants {
    static final String ZACHET = "zachet";

    /** id — the date YYYY-MM-DD or «zachet»; day — the plan line the variant's levels are matched against (null: no plan, the whole course). */
    record Variant(String id, String title, LocalDate day) {
        boolean zachet() { return ZACHET.equals(id); }
    }

    static final List<Variant> ALL = List.of(
            new Variant("2026-10-26", "26.10", LocalDate.parse("2026-10-26")),
            new Variant("2026-11-16", "16.11", LocalDate.parse("2026-11-16")),
            new Variant("2026-12-01", "01.12", LocalDate.parse("2026-12-01")),
            new Variant("2026-12-14", "14.12", LocalDate.parse("2026-12-14")),
            new Variant(ZACHET, "Зачёт", null));

    private static final Pattern KEY = Pattern.compile("^(?:attest|practice):(java|py)-(?:att|prac|practice|zach)(\\d+)-");
    private static final Map<String, Map<Integer, String>> LEVELS = Map.of(
            "java", Map.of(9, "2026-10-26", 12, "2026-10-26", 14, "2026-10-26", 22, "2026-11-16", 24, "2026-11-16", 25, "2026-11-16",
                           32, "2026-12-01", 40, "2026-12-14", 44, ZACHET),
            "py", Map.of(10, "2026-10-26", 11, "2026-10-26", 14, "2026-10-26", 26, "2026-11-16", 28, "2026-11-16", 29, "2026-11-16",
                         37, "2026-12-01", 47, "2026-12-14", 52, ZACHET));

    private AttestationVariants() {}

    /** The variant id of a pool task key, null for a key of no known variant. */
    static String of(String key) {
        if (key == null) return null;
        var m = KEY.matcher(key);
        return m.find() ? LEVELS.get(m.group(1)).get(Integer.parseInt(m.group(2))) : null;
    }

    static Variant get(String id) {
        return id == null ? null : ALL.stream().filter(v -> v.id().equals(id)).findFirst().orElse(null);
    }

    /** «14.12» or «Зачёт» for an id, the id itself when unknown. */
    static String title(String id) {
        var v = get(id);
        return v == null ? id : v.title();
    }
}
