package dev.myvu.sdk.nav;

import java.util.HashMap;
import java.util.Map;

/**
 * Maps route maneuvers to the glasses' {@code ic} value.
 *
 * The stock MYVU phone app does not maintain a separate icon table: it sends
 * {@code com.here.sdk.routing.ManeuverAction.value} verbatim. These constants
 * mirror the enum bundled in the original MYVU AR APK.
 */
public final class IcMap {
    private IcMap() {}

    public static final int DEPART = 0;
    public static final int ARRIVE = 1;
    public static final int LEFT_U_TURN = 2;
    public static final int SHARP_LEFT_TURN = 3;
    public static final int LEFT_TURN = 4;
    public static final int SLIGHT_LEFT_TURN = 5;
    public static final int CONTINUE_ON = 6;
    public static final int SLIGHT_RIGHT_TURN = 7;
    public static final int RIGHT_TURN = 8;
    public static final int SHARP_RIGHT_TURN = 9;
    public static final int RIGHT_U_TURN = 10;
    public static final int LEFT_EXIT = 11;
    public static final int RIGHT_EXIT = 12;
    public static final int LEFT_RAMP = 13;
    public static final int RIGHT_RAMP = 14;
    public static final int LEFT_FORK = 15;
    public static final int MIDDLE_FORK = 16;
    public static final int RIGHT_FORK = 17;
    public static final int ENTER_HIGHWAY_FROM_LEFT = 18;
    public static final int ENTER_HIGHWAY_FROM_RIGHT = 19;
    public static final int LEFT_ROUNDABOUT_ENTER = 20;
    public static final int RIGHT_ROUNDABOUT_ENTER = 21;
    public static final int LEFT_ROUNDABOUT_PASS = 22;
    public static final int RIGHT_ROUNDABOUT_PASS = 23;
    private static final int LEFT_ROUNDABOUT_EXIT1 = 24;
    private static final int RIGHT_ROUNDABOUT_EXIT1 = 36;

    public static final int DEFAULT_IC = CONTINUE_ON;

    private static final Map<String, Integer> BY_MODIFIER = new HashMap<>();

    static {
        BY_MODIFIER.put("straight", CONTINUE_ON);
        BY_MODIFIER.put("right", RIGHT_TURN);
        BY_MODIFIER.put("left", LEFT_TURN);
        BY_MODIFIER.put("slight right", SLIGHT_RIGHT_TURN);
        BY_MODIFIER.put("slight left", SLIGHT_LEFT_TURN);
        BY_MODIFIER.put("sharp right", SHARP_RIGHT_TURN);
        BY_MODIFIER.put("sharp left", SHARP_LEFT_TURN);
        BY_MODIFIER.put("uturn", LEFT_U_TURN);
    }

    public static int forManeuver(String type, String modifier) {
        if ("arrive".equals(type)) return ARRIVE;
        if ("depart".equals(type)) return DEPART;
        if ("roundabout".equals(type) || "rotary".equals(type)
                || "roundabout turn".equals(type)) return RIGHT_ROUNDABOUT_ENTER;
        if ("merge".equals(type)) {
            return isLeft(modifier) ? ENTER_HIGHWAY_FROM_LEFT : ENTER_HIGHWAY_FROM_RIGHT;
        }
        if ("on ramp".equals(type)) return isLeft(modifier) ? LEFT_RAMP : RIGHT_RAMP;
        if ("off ramp".equals(type)) return isLeft(modifier) ? LEFT_EXIT : RIGHT_EXIT;
        if ("fork".equals(type)) {
            if (isLeft(modifier)) return LEFT_FORK;
            if (isRight(modifier)) return RIGHT_FORK;
            return MIDDLE_FORK;
        }
        if ("end of road".equals(type)) {
            return isRight(modifier) ? RIGHT_TURN : LEFT_TURN;
        }
        Integer ic = modifier != null ? BY_MODIFIER.get(modifier) : null;
        return ic != null ? ic : DEFAULT_IC;
    }

    /** HERE has a distinct icon for each of the first twelve roundabout exits. */
    public static int roundaboutExit(int exit, boolean rightHandTraffic) {
        int bounded = Math.max(1, Math.min(12, exit));
        return (rightHandTraffic ? RIGHT_ROUNDABOUT_EXIT1 : LEFT_ROUNDABOUT_EXIT1)
                + bounded - 1;
    }

    private static boolean isLeft(String modifier) {
        return modifier != null && modifier.contains("left");
    }

    private static boolean isRight(String modifier) {
        return modifier != null && modifier.contains("right");
    }
}
