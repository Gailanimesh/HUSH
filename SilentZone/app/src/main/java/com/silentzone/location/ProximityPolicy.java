package com.silentzone.location;

/** Shared, Android-independent radius and fix-quality rules. All distances are metres. */
public final class ProximityPolicy {
    private ProximityPolicy() {}
    public enum Position { INSIDE, OUTSIDE, UNCERTAIN }
    public static final long MAX_FIX_AGE_MS = 30_000L;

    public static boolean needsTracking(int zones, int alarms) {
        return zones > 0 || alarms > 0;
    }

    public static float effectiveRadius(float radius) {
        return Float.isFinite(radius) ? Math.max(100f, radius) : 100f;
    }

    public static boolean usableFix(boolean hasAccuracy, float accuracy, long ageMs) {
        return hasAccuracy && Float.isFinite(accuracy) && accuracy >= 0f && accuracy <= 70f
                && ageMs >= 0L && ageMs <= MAX_FIX_AGE_MS;
    }

    public static Position classify(float distance, float radius, float accuracy) {
        if (!Float.isFinite(distance) || distance < 0f || !Float.isFinite(accuracy) || accuracy < 0f) {
            return Position.UNCERTAIN;
        }
        float boundary = effectiveRadius(radius);
        if (distance + accuracy <= boundary) return Position.INSIDE;
        if (distance - accuracy > boundary + 6f) return Position.OUTSIDE;
        return Position.UNCERTAIN;
    }

    public static String distanceLabel(float distance, float radius, float accuracy) {
        String quality = Float.isFinite(accuracy) && accuracy >= 0f
                ? " · GPS ±" + Math.round(accuracy) + "m" : " · GPS accuracy unknown";
        return Math.round(distance) + "m to centre · radius "
                + Math.round(effectiveRadius(radius)) + "m" + quality;
    }
}
