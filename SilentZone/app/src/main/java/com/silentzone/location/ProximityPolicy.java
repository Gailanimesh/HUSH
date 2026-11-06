package com.silentzone.location;

/**
 * Shared, Android-independent radius, fix-quality and power rules. All distances are metres.
 * Kept in plain Java so CI can verify it with javac alone (see tests/ProximityPolicyCheck.java).
 */
public final class ProximityPolicy {
    private ProximityPolicy() {}

    public enum Position { INSIDE, OUTSIDE, UNCERTAIN }

    /**
     * How hard the location service works: close to a boundary needs GPS, far away does not, and
     * REST (the user is not moving) needs no GPS at all until motion is detected.
     * Declared from most to least demanding: a lower ordinal is always an upgrade.
     */
    public enum Tier { NEAR, MID, FAR, REST }

    /** Within this many metres (or the fix's accuracy, if worse) of one spot counts as "not moving". */
    public static final float STATIONARY_RADIUS_METERS = 30f;
    /** Fixes vaguer than this cannot prove the user is still; they end any still period. */
    public static final float STATIONARY_MAX_ACCURACY_METERS = 100f;
    public static final long STATIONARY_AFTER_MS = 180_000L;
    public static final float STATIONARY_MAX_SPEED_MPS = 0.6f;

    /** The leash geofence: a circle around the user that wakes Hush if they leave it while it is stopped. */
    public static final float LEASH_RADIUS_METERS = 300f;
    public static final float LEASH_MOVE_METERS = 250f;
    public static final long LEASH_MIN_INTERVAL_MS = 120_000L;
    public static final float LEASH_MAX_ACCURACY_METERS = 200f;

    public static final float MIN_RADIUS_METERS = 100f;
    public static final float EXIT_BUFFER_METERS = 6f;
    public static final long MAX_FIX_AGE_MS = 30_000L;
    public static final float MAX_TRANSITION_ACCURACY_METERS = 70f;

    /** Fixes used only to choose a power tier may be coarse (Wi-Fi / cell). */
    public static final float MAX_TIER_ACCURACY_METERS = 2_000f;
    public static final long MAX_TIER_FIX_AGE_MS = 120_000L;

    /** One-shot recovery (boot, watchdog) accepts a slightly older fix than the live stream. */
    public static final float MAX_RECOVERY_ACCURACY_METERS = 100f;
    public static final long MAX_RECOVERY_FIX_AGE_MS = 120_000L;

    public static final float NEAR_BOUNDARY_METERS = 600f;
    public static final float MID_BOUNDARY_METERS = 3_000f;
    /** Seconds of travel to look ahead when deciding whether a boundary is "near". */
    public static final float LOOKAHEAD_SECONDS = 120f;

    public static boolean needsTracking(int zones, int alarms) {
        return zones > 0 || alarms > 0;
    }

    public static float effectiveRadius(float radius) {
        return Float.isFinite(radius) ? Math.max(MIN_RADIUS_METERS, radius) : MIN_RADIUS_METERS;
    }

    public static boolean usableFix(boolean hasAccuracy, float accuracy, long ageMs) {
        return fixWithin(hasAccuracy, accuracy, ageMs, MAX_TRANSITION_ACCURACY_METERS, MAX_FIX_AGE_MS);
    }

    public static boolean usableForTier(boolean hasAccuracy, float accuracy, long ageMs) {
        return fixWithin(hasAccuracy, accuracy, ageMs, MAX_TIER_ACCURACY_METERS, MAX_TIER_FIX_AGE_MS);
    }

    public static boolean usableForRecovery(boolean hasAccuracy, float accuracy, long ageMs) {
        return fixWithin(hasAccuracy, accuracy, ageMs, MAX_RECOVERY_ACCURACY_METERS, MAX_RECOVERY_FIX_AGE_MS);
    }

    /** Nearby search only needs a rough area, so a 300 m / 5 min fix is good enough. */
    public static final float MAX_NEARBY_ACCURACY_METERS = 300f;
    public static final long MAX_NEARBY_FIX_AGE_MS = 300_000L;

    public static boolean usableForNearby(Float accuracyMeters, long ageMs) {
        return accuracyMeters != null
                && fixWithin(true, accuracyMeters, ageMs, MAX_NEARBY_ACCURACY_METERS, MAX_NEARBY_FIX_AGE_MS);
    }

    private static boolean fixWithin(boolean hasAccuracy, float accuracy, long ageMs,
                                     float maxAccuracy, long maxAgeMs) {
        return hasAccuracy && Float.isFinite(accuracy) && accuracy >= 0f && accuracy <= maxAccuracy
                && ageMs >= 0L && ageMs <= maxAgeMs;
    }

    public static Position classify(float distance, float radius, float accuracy) {
        if (!Float.isFinite(distance) || distance < 0f || !Float.isFinite(accuracy) || accuracy < 0f) {
            return Position.UNCERTAIN;
        }
        float boundary = effectiveRadius(radius);
        if (distance + accuracy <= boundary) return Position.INSIDE;
        if (distance - accuracy > boundary + EXIT_BUFFER_METERS) return Position.OUTSIDE;
        return Position.UNCERTAIN;
    }

    /** Metres until the circle's edge is crossed, from either side. */
    public static float boundaryDistance(float distance, float radius) {
        if (!Float.isFinite(distance)) return Float.POSITIVE_INFINITY;
        return Math.abs(distance - effectiveRadius(radius));
    }

    /**
     * Picks the cheapest tier that still notices the nearest boundary in time.
     * Accuracy is subtracted so a vague fix cannot hide a nearby boundary, and speed widens the
     * "near" band so a train or bus switches to GPS early enough.
     */
    public static Tier tierFor(float nearestBoundary, float accuracy, float speedMps) {
        if (!Float.isFinite(nearestBoundary)) return Tier.FAR;
        float slack = Float.isFinite(accuracy) && accuracy > 0f ? accuracy : 0f;
        float lookahead = Float.isFinite(speedMps) && speedMps > 0f ? speedMps * LOOKAHEAD_SECONDS : 0f;
        float near = Math.max(NEAR_BOUNDARY_METERS, lookahead);
        float mid = Math.max(MID_BOUNDARY_METERS, near * 4f);
        float d = nearestBoundary - slack;
        if (d <= near) return Tier.NEAR;
        if (d <= mid) return Tier.MID;
        return Tier.FAR;
    }

    /** Whether a fix is precise enough to count as evidence that the user is still. */
    public static boolean provesStill(float accuracy) {
        return Float.isFinite(accuracy) && accuracy >= 0f && accuracy <= STATIONARY_MAX_ACCURACY_METERS;
    }

    /** Whether a fix [distanceFromAnchor] metres from the still period's first fix is the same spot. */
    public static boolean sameSpot(float distanceFromAnchor, float accuracy) {
        return provesStill(accuracy) && Float.isFinite(distanceFromAnchor) && distanceFromAnchor >= 0f
                && distanceFromAnchor <= Math.max(STATIONARY_RADIUS_METERS, accuracy);
    }

    public enum Stillness { SAME_SPOT, MOVED, UNKNOWN }

    /**
     * How a new fix relates to the still period's first fix. A vague fix only counts as a move
     * when even its error circle cannot reach the resting spot; otherwise it proves nothing, so
     * a burst of poor indoor Wi-Fi fixes does not switch GPS back on.
     */
    public static Stillness compareToAnchor(float distanceFromAnchor, float accuracy) {
        if (sameSpot(distanceFromAnchor, accuracy)) return Stillness.SAME_SPOT;
        if (!Float.isFinite(distanceFromAnchor) || !Float.isFinite(accuracy) || accuracy < 0f) return Stillness.UNKNOWN;
        if (provesStill(accuracy)) return Stillness.MOVED;
        return distanceFromAnchor > accuracy + STATIONARY_RADIUS_METERS ? Stillness.MOVED : Stillness.UNKNOWN;
    }

    /** True once the user has stayed in one spot long enough that GPS can rest. */
    public static boolean isStationary(long stillForMs, float speedMps) {
        float speed = Float.isFinite(speedMps) && speedMps > 0f ? speedMps : 0f;
        return stillForMs >= STATIONARY_AFTER_MS && speed < STATIONARY_MAX_SPEED_MPS;
    }

    /**
     * The tier to run at. A user who is not moving rests (no GPS) unless a change may be due: a
     * place or trip in its uncertain boundary band, or on a side not yet acted on. Only precise
     * fixes can settle those. While the phone is held quiet and the user is moving, GPS stays on
     * for a prompt exit.
     */
    public static Tier chooseTier(Tier byDistance, boolean holdingQuiet, boolean stationary, boolean transitionPending) {
        if (stationary && !transitionPending) return Tier.REST;
        if (holdingQuiet) return Tier.NEAR;
        return byDistance;
    }

    /**
     * Whether to move the leash geofence to the current fix. [distanceFromCentre] is infinite when
     * no leash is set yet.
     */
    public static boolean leashDue(float distanceFromCentre, long sinceLastMoveMs, float accuracy) {
        if (!Float.isFinite(accuracy) || accuracy < 0f || accuracy > LEASH_MAX_ACCURACY_METERS) return false;
        if (!Float.isFinite(distanceFromCentre)) return true;
        return distanceFromCentre > LEASH_MOVE_METERS && sinceLastMoveMs >= LEASH_MIN_INTERVAL_MS;
    }

    public static String distanceLabel(float distance, float radius, float accuracy) {
        String quality = Float.isFinite(accuracy) && accuracy >= 0f
                ? " · GPS ±" + Math.round(accuracy) + "m" : " · GPS accuracy unknown";
        return Math.round(distance) + "m to centre · radius "
                + Math.round(effectiveRadius(radius)) + "m" + quality;
    }

    /** Short human distance: "80 m", "1.4 km", "12 km". */
    public static String formatDistance(float meters) {
        if (!Float.isFinite(meters) || meters < 0f) return "—";
        if (meters < 1000f) return Math.round(meters / 10f) * 10 + " m";
        if (meters < 10_000f) {
            long tenths = Math.round(meters / 100f);
            return (tenths % 10 == 0 ? String.valueOf(tenths / 10) : String.format(java.util.Locale.US, "%.1f", tenths / 10f)) + " km";
        }
        return Math.round(meters / 1000f) + " km";
    }
}
