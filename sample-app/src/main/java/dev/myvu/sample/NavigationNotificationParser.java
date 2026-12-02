package dev.myvu.sample;

import dev.myvu.sdk.nav.IcMap;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Converts the user-visible text of a maps notification into a MYVU HUD frame. */
final class NavigationNotificationParser {
    private static final Pattern DISTANCE = Pattern.compile(
            "(?iu)(\\d+(?:[.,]\\d+)?)\\s*(км|km|м|m)(?=\\s|$|[.,;:·])");
    private static final Pattern HOURS = Pattern.compile(
            "(?iu)(\\d+(?:[.,]\\d+)?)\\s*(?:ч(?:ас(?:а|ов)?)?|h(?:ours?)?)(?=\\s|$|[.,;:·])");
    private static final Pattern MINUTES = Pattern.compile(
            "(?iu)(\\d+)\\s*(?:мин(?:ут(?:а|ы)?)?|min(?:utes?)?)(?=\\s|$|[.,;:·])");
    private static final Pattern ROUNDABOUT_EXIT = Pattern.compile(
            "(?iu)(?:кругов|кольц|roundabout|rotary).*?(?:"
                    + "(\\d{1,2})|"
                    + "(перв(?:ый|ом)|втор(?:ой|ом)|трет(?:ий|ьем)|четверт(?:ый|ом)|пят(?:ый|ом)|"
                    + "шест(?:ой|ом)|седьм(?:ой|ом)|восьм(?:ой|ом)|девят(?:ый|ом)|десят(?:ый|ом))"
                    + ")\\s*(?:съезд|exit)");

    static final class Frame {
        final int icon;
        final int nextTurnDistanceM;
        final int remainingDistanceM;
        final int remainingSeconds;
        final String instruction;

        Frame(int icon, int nextTurnDistanceM, int remainingDistanceM,
              int remainingSeconds, String instruction) {
            this.icon = icon;
            this.nextTurnDistanceM = nextTurnDistanceM;
            this.remainingDistanceM = remainingDistanceM;
            this.remainingSeconds = remainingSeconds;
            this.instruction = instruction;
        }
    }

    private NavigationNotificationParser() {}

    static Frame parse(String title, String body, String subtext) {
        String heading = clean(title);
        String detail = clean(body);
        String status = clean(subtext);
        String all = join(heading, detail, status).toLowerCase(Locale.ROOT);

        int firstDistance = 0;
        int largestDistance = 0;
        Matcher distance = DISTANCE.matcher(all);
        while (distance.find()) {
            int meters = toMeters(distance.group(1), distance.group(2));
            if (firstDistance == 0) firstDistance = meters;
            largestDistance = Math.max(largestDistance, meters);
        }

        int seconds = 0;
        Matcher hours = HOURS.matcher(all);
        while (hours.find()) seconds += Math.round(parseNumber(hours.group(1)) * 3600f);
        Matcher minutes = MINUTES.matcher(all);
        while (minutes.find()) seconds += Integer.parseInt(minutes.group(1)) * 60;

        String instruction = bestInstruction(heading, detail);
        if (instruction.length() > 120) instruction = instruction.substring(0, 120);
        return new Frame(iconFor(all), firstDistance, Math.max(firstDistance, largestDistance),
                seconds, instruction);
    }

    private static int iconFor(String text) {
        if (has(text, "прибы", "финиш", "destination", "arrive")) return IcMap.ARRIVE;
        if (has(text, "разворот", "разверн", "u-turn", "uturn")) return IcMap.LEFT_U_TURN;
        if (has(text, "кругов", "кольц", "roundabout", "rotary")) {
            int exit = roundaboutExit(text);
            return exit > 0 ? IcMap.roundaboutExit(exit, true) : IcMap.RIGHT_ROUNDABOUT_ENTER;
        }
        if (has(text, "резко направо", "sharp right")) return IcMap.SHARP_RIGHT_TURN;
        if (has(text, "резко налево", "sharp left")) return IcMap.SHARP_LEFT_TURN;
        if (has(text, "правее", "slight right", "keep right")) return IcMap.SLIGHT_RIGHT_TURN;
        if (has(text, "левее", "slight left", "keep left")) return IcMap.SLIGHT_LEFT_TURN;
        if (has(text, "направо", "вправо", "right")) return IcMap.RIGHT_TURN;
        if (has(text, "налево", "влево", "left")) return IcMap.LEFT_TURN;
        return IcMap.DEFAULT_IC;
    }

    private static int roundaboutExit(String text) {
        Matcher m = ROUNDABOUT_EXIT.matcher(text);
        if (!m.find()) return 0;
        if (m.group(1) != null) return Integer.parseInt(m.group(1));
        String word = m.group(2);
        String[] stems = {"перв", "втор", "трет", "четверт", "пят", "шест", "седьм", "восьм", "девят", "десят"};
        for (int i = 0; i < stems.length; i++) if (word.startsWith(stems[i])) return i + 1;
        return 0;
    }

    private static String bestInstruction(String heading, String detail) {
        if (isOnlyMeasurement(detail) && !heading.isEmpty()) return heading;
        if (!detail.isEmpty()) return detail;
        return !heading.isEmpty() ? heading : "Маршрут";
    }

    private static boolean isOnlyMeasurement(String value) {
        if (value.isEmpty()) return false;
        String withoutDistances = DISTANCE.matcher(value).replaceAll("");
        withoutDistances = HOURS.matcher(withoutDistances).replaceAll("");
        withoutDistances = MINUTES.matcher(withoutDistances).replaceAll("");
        return withoutDistances.replaceAll("[\\s.,;:·—–-]", "").isEmpty();
    }

    private static boolean has(String text, String... needles) {
        for (String needle : needles) if (text.contains(needle)) return true;
        return false;
    }

    private static int toMeters(String value, String unit) {
        float n = parseNumber(value);
        return Math.max(0, Math.round(n * (unit.toLowerCase(Locale.ROOT).startsWith("к")
                || unit.toLowerCase(Locale.ROOT).startsWith("k") ? 1000f : 1f)));
    }

    private static float parseNumber(String value) {
        return Float.parseFloat(value.replace(',', '.'));
    }

    private static String clean(String value) {
        return value == null ? "" : value.trim().replaceAll("\\s+", " ");
    }

    private static String join(String... values) {
        StringBuilder out = new StringBuilder();
        for (String value : values) {
            if (value.isEmpty()) continue;
            if (out.length() > 0) out.append(" · ");
            out.append(value);
        }
        return out.toString();
    }
}
