package ru.teacherstaff.adaptive;

import java.util.Map;
import java.util.Set;

/** Known dates of practice variants. Dates are assigned to individual known task keys. */
final class PracticeDates {
    private static final Map<String, String> DATES = Map.of(
            "practice:java-practice32-posters", "2026-12-01",
            "practice:java-practice32-race", "2026-12-01",
            "practice:py-practice37-locker-numbers", "2026-12-01",
            "practice:py-practice37-recipe-flour", "2026-12-01",
            "practice:java-practice40-garden", "2026-12-14",
            "practice:java-practice40-music", "2026-12-14",
            "practice:py-practice47-library-loans", "2026-12-14",
            "practice:py-practice47-daily-sales", "2026-12-14");

    private static final Set<String> OCTOBER = Set.of(
            "practice:java-prac9-plants",
            "practice:java-prac9-power-bill",
            "practice:java-prac9-chores",
            "practice:java-prac9-laundry",
            "practice:java-prac12-boxes",
            "practice:java-prac12-instalment",
            "practice:java-prac12-scales",
            "practice:java-prac12-halfprice",
            "practice:java-prac14-walk",
            "practice:java-prac14-feeder",
            "practice:java-prac14-shelter",
            "practice:java-prac14-incubator",
            "practice:py-prac10-cartoon",
            "practice:py-prac10-band-fee",
            "practice:py-prac10-subtitles",
            "practice:py-prac10-metronome",
            "practice:py-prac11-timesheet",
            "practice:py-prac11-double-print",
            "practice:py-prac11-seniority",
            "practice:py-prac11-supplier-payment",
            "practice:py-prac14-rover",
            "practice:py-prac14-station",
            "practice:py-prac14-sprouts",
            "practice:py-prac14-update");

    private PracticeDates() {}

    static String dateOf(String key) {
        return key == null ? null : OCTOBER.contains(key) ? "2026-10-26" : DATES.get(key);
    }
}
