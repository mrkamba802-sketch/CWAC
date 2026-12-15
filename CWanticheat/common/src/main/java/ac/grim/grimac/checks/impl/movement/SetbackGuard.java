package ac.grim.grimac.checks.impl.movement;

import ac.grim.grimac.GrimAPI;
import ac.grim.grimac.checks.Check;
import ac.grim.grimac.checks.CheckData;
import ac.grim.grimac.player.GrimPlayer;
import ac.grim.grimac.utils.math.Vector3dm;
import com.github.retrooper.packetevents.util.Vector3d;

@CheckData(
        name = "SetbackGuard",
        stableKey = "cwanticheat.movement.setback_guard",
        experimental = false,
        description = "Immediately hard-setbacks horizontal or upward movement above half a block per server tick",
        decay = 0.0,
        setback = 0.0
)
public final class SetbackGuard extends Check {
    private static final double MAX_HORIZONTAL_PER_TICK = 0.5D;
    private static final double MAX_UPWARD_PER_TICK = 0.5D;
    private static final double MAX_VANILLA_STEP_UP = 0.6D;
    private static final double VELOCITY_EPSILON = 1.0E-6D;

    private int movementTick = Integer.MIN_VALUE;
    private int exemptMovementTick = Integer.MIN_VALUE;
    private double horizontalMovementThisTick;
    private double maximumUpwardThisTick;
    private double tickStartY;

    public SetbackGuard(GrimPlayer player) {
        super(player);
    }

    /**
     * Enforces a per-server-tick movement envelope. Horizontal travel is accumulated
     * across all position packets in the tick, while upward travel is measured from
     * the tick's starting Y so packet splitting cannot evade the limit.
     *
     * @return true when the packet triggered a hard setback and must be cancelled
     */
    public boolean enforceMovementLimits(Vector3d attemptedPosition) {
        if (attemptedPosition == null || !shouldModifyPackets()) return false;

        int tick = GrimAPI.INSTANCE.getTickManager().currentTick;
        if (movementTick != tick) {
            movementTick = tick;
            exemptMovementTick = Integer.MIN_VALUE;
            horizontalMovementThisTick = 0.0D;
            maximumUpwardThisTick = 0.0D;
            tickStartY = player.y;
        }
        if (exemptMovementTick == tick) return false;

        double dx = attemptedPosition.getX() - player.x;
        double dy = attemptedPosition.getY() - player.y;
        double dz = attemptedPosition.getZ() - player.z;
        if (!Double.isFinite(dx) || !Double.isFinite(dy) || !Double.isFinite(dz)) return false;

        horizontalMovementThisTick += Math.hypot(dx, dz);
        maximumUpwardThisTick = Math.max(maximumUpwardThisTick, attemptedPosition.getY() - tickStartY);

        boolean horizontalExceeded = horizontalMovementThisTick > MAX_HORIZONTAL_PER_TICK;
        boolean supportedStepUp = (player.onGround || player.lastOnGround)
                && horizontalMovementThisTick > 0.05D
                && maximumUpwardThisTick <= MAX_VANILLA_STEP_UP + VELOCITY_EPSILON;
        boolean upwardExceeded = maximumUpwardThisTick > MAX_UPWARD_PER_TICK && !supportedStepUp;
        if (!horizontalExceeded && !upwardExceeded) return false;

        if (hasServerAuthorizedImpulse(horizontalExceeded, upwardExceeded)) {
            // Preserve legitimate server velocity (knockback, explosions, tridents, etc.) for this tick.
            exemptMovementTick = tick;
            return false;
        }

        // SetbackGuard is intentionally silent: it is not a punishment or alert check.
        if (!executeViolationSetback()) {
            // The player may have an explicit no-setback permission or no safe position yet.
            exemptMovementTick = tick;
            return false;
        }
        return true;
    }

    private boolean hasServerAuthorizedImpulse(boolean horizontalExceeded, boolean upwardExceeded) {
        // Grim also tracks server-authorized impulses before and during prediction.
        // Keep ordinary PvP knockback and explosion movement outside this hard envelope,
        // even on packets where the selected predicted vector is not tagged as knockback.
        if (player.firstBreadKB != null || player.likelyKB != null
                || player.firstBreadExplosion != null || player.likelyExplosions != null) {
            return true;
        }

        var prediction = player.predictedVelocity;
        if (prediction.isKnockback() || prediction.isExplosion() || prediction.isTrident()) return true;

        Vector3dm expectedVelocity = prediction.vector;
        if (horizontalExceeded && Math.hypot(expectedVelocity.getX(), expectedVelocity.getZ())
                > MAX_HORIZONTAL_PER_TICK + VELOCITY_EPSILON) {
            return true;
        }
        return upwardExceeded && expectedVelocity.getY() > MAX_UPWARD_PER_TICK + VELOCITY_EPSILON;
    }
}
