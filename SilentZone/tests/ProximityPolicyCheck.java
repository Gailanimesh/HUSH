import com.silentzone.location.ProximityPolicy;
import static com.silentzone.location.ProximityPolicy.Position.*;

/** Runs the actual shared production policy without Android or downloaded dependencies. */
public class ProximityPolicyCheck {
    private static int checks;
    private static void check(boolean value, String message) {
        checks++;
        if (!value) throw new AssertionError(message);
    }
    public static void main(String[] args) {
        check(ProximityPolicy.needsTracking(1, 0), "Zone-only tracking must stay alive");
        check(ProximityPolicy.needsTracking(0, 1), "Alarm-only tracking must stay alive");
        check(ProximityPolicy.needsTracking(2, 1), "Combined tracking");
        check(!ProximityPolicy.needsTracking(0, 0), "Idle tracking stops");
        check(ProximityPolicy.classify(80, 100, 10) == INSIDE, "Confirmed entry");
        check(ProximityPolicy.classify(95, 100, 10) == UNCERTAIN, "Uncertainty overlaps boundary");
        check(ProximityPolicy.classify(109, 100, 10) == UNCERTAIN, "Do not exit on GPS drift");
        check(ProximityPolicy.classify(117, 100, 10) == OUTSIDE, "Confirmed exit");
        check(ProximityPolicy.classify(90, 100, 10) == INSIDE, "Exact inner boundary");
        check(ProximityPolicy.classify(116, 100, 10) == UNCERTAIN, "Exact outer boundary");
        check(ProximityPolicy.classify(90, 50, 5) == INSIDE, "Legacy radius uses same 100m minimum");
        check(ProximityPolicy.classify(Float.NaN, 100, 5) == UNCERTAIN, "Invalid distance");
        check(ProximityPolicy.classify(20, 100, Float.NaN) == UNCERTAIN, "Missing accuracy");
        check(ProximityPolicy.usableFix(true, 10, 30000), "Age limit accepted");
        check(!ProximityPolicy.usableFix(true, 10, 30001), "Stale fix rejected");
        check(!ProximityPolicy.usableFix(true, 10, -1), "Future fix rejected");
        check(!ProximityPolicy.usableFix(false, 0, 0), "Missing accuracy rejected");
        check(!ProximityPolicy.usableFix(true, 71, 0), "Poor accuracy rejected");
        check(!ProximityPolicy.usableFix(true, Float.NaN, 0), "NaN accuracy rejected");
        check(!ProximityPolicy.usableFix(true, -1, 0), "Negative accuracy rejected");
        check(ProximityPolicy.distanceLabel(95.6f, 50, 12).equals(
            "96m to centre · radius 100m · GPS ±12m"), "Display shares effective radius");
        check(ProximityPolicy.distanceLabel(10, 100, Float.NaN).contains("accuracy unknown"), "Unknown accuracy label");
        check(ProximityPolicy.tierFor(300, 20, 0) == ProximityPolicy.Tier.NEAR, "GPS near a boundary");
        check(ProximityPolicy.tierFor(2000, 20, 0) == ProximityPolicy.Tier.MID, "Balanced power mid-range");
        check(ProximityPolicy.tierFor(20000, 50, 0) == ProximityPolicy.Tier.FAR, "Low power far away");
        check(ProximityPolicy.tierFor(2000, 20, 20) == ProximityPolicy.Tier.NEAR, "Speed widens the near band");
        check(!ProximityPolicy.usableForRecovery(true, 30, 180_000), "Recovery rejects old fixes");
        check(ProximityPolicy.formatDistance(1450).equals("1.4 km") || ProximityPolicy.formatDistance(1450).equals("1.5 km"), "Distance format");
        check(ProximityPolicy.formatDistance(84).equals("80 m"), "Short distance format");
        check(ProximityPolicy.usableForNearby(300f, 300000L), "Nearby accepts limits");
        check(!ProximityPolicy.usableForNearby(301f, 0L), "Nearby rejects poor accuracy");
        check(!ProximityPolicy.usableForNearby(50f, 300_001L), "Nearby rejects old fix");
        check(!ProximityPolicy.usableForNearby(null, 0L), "Nearby rejects missing accuracy");
        check(!ProximityPolicy.isStationary(179_999L, 0f), "Not still before three minutes");
        check(ProximityPolicy.isStationary(180_000L, 0f), "Still after three minutes");
        check(ProximityPolicy.compareToAnchor(200f, 400f) == ProximityPolicy.Stillness.UNKNOWN, "Vague fix proves nothing");
        check(ProximityPolicy.compareToAnchor(45f, 10f) == ProximityPolicy.Stillness.MOVED, "Precise fix off the spot is a move");
        check(ProximityPolicy.chooseTier(ProximityPolicy.Tier.NEAR, false, true, false) == ProximityPolicy.Tier.REST, "GPS rests when still");
        check(ProximityPolicy.chooseTier(ProximityPolicy.Tier.NEAR, false, true, true) == ProximityPolicy.Tier.NEAR, "No rest on an uncertain edge");
        check(ProximityPolicy.leashDue(Float.POSITIVE_INFINITY, 0L, 20f), "First leash");
        check(!ProximityPolicy.leashDue(800f, 60_000L, 20f), "Leash not re-centred too often");
        System.out.println(checks + " production policy checks passed");
    }
}
