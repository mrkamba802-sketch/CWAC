package ac.grim.grimac.checks.impl.movement;

import ac.grim.grimac.api.config.ConfigManager;
import ac.grim.grimac.api.storage.verbose.Verbose;
import ac.grim.grimac.checks.Check;
import ac.grim.grimac.checks.CheckData;
import ac.grim.grimac.checks.type.PostPredictionListener;
import ac.grim.grimac.player.GrimPlayer;
import ac.grim.grimac.utils.anticheat.update.PredictionComplete;
import org.jetbrains.annotations.NotNull;

/**
 * Detects sustained upward/hovering movement that contradicts the server's
 * gravity prediction. Ordinary near-zero falling is handled by the AirStuck
 * family; this check requires a larger vertical prediction error.
 */
@CheckData(
        name = "FlyA",
        stableKey = "cwanticheat.movement.fly_a",
        configName = "FlyA",
        experimental = false,
        description = "Detects sustained vertical movement that contradicts gravity prediction",
        setback = 8,
        decay = 0.02
)
public class FlyA extends Check implements PostPredictionListener {
    private static final Verbose V = Verbose.of(
            "predictedY={f64}, actualY={f64}, excess={f64}, offset={f64}, evidence={uint}");

    private double predictedFallSpeedThreshold = 0.12;
    private double maximumActualFallSpeed = 0.035;
    private double verticalExcessThreshold = 0.16;
    private double predictionOffsetThreshold = 0.025;
    private int requiredEvidence = 4;
    private int evidence;

    public FlyA(GrimPlayer player) {
        super(player);
    }

    @Override
    public void onPredictionComplete(PredictionComplete complete) {
        if (!complete.isChecked() || complete.getData() == null || complete.getData().isTeleport()
                || !player.cameraEntity.isSelf()
                || player.getSetbackTeleportUtil().blockOffsets || player.packetStateData.lastPacketWasTeleport
                || player.onGround || player.inVehicle() || player.isFlying || player.isGliding
                || player.isSwimming || player.wasTouchingWater || player.wasTouchingLava
                || player.isClimbing || player.isSlowMovement || player.isInBed
                || player.uncertaintyHandler.wasAffectedByStuckSpeed()
                || player.predictedVelocity.isKnockback() || player.predictedVelocity.isExplosion()
                || player.predictedVelocity.isTrident()
                || !player.isTickingReliablyFor(3) || player.getTransactionPing() > 250) {
            evidence = 0;
            reward();
            return;
        }

        double predictedY = player.predictedVelocity.vector.getY();
        double actualY = player.actualMovement.getY();
        double verticalExcess = actualY - predictedY;
        boolean unexplainedLift = predictedY <= -predictedFallSpeedThreshold
                && actualY >= -maximumActualFallSpeed
                && verticalExcess >= verticalExcessThreshold
                && complete.getOffset() >= predictionOffsetThreshold;

        if (unexplainedLift) {
            evidence++;
            if (evidence >= requiredEvidence) {
                flagWithSetback(V.write(verbose()).f64(predictedY).f64(actualY)
                        .f64(verticalExcess).f64(complete.getOffset()).uint(evidence));
                evidence = 0;
            }
        } else {
            evidence = Math.max(0, evidence - 1);
            reward();
        }
    }

    @Override
    public void onReload(@NotNull ConfigManager config) {
        predictedFallSpeedThreshold = Math.max(0.06,
                config.getDoubleElse(getConfigName() + ".predicted-fall-speed-threshold", 0.12));
        maximumActualFallSpeed = Math.max(0.005,
                config.getDoubleElse(getConfigName() + ".maximum-actual-fall-speed", 0.035));
        verticalExcessThreshold = Math.max(0.08,
                config.getDoubleElse(getConfigName() + ".vertical-excess-threshold", 0.16));
        predictionOffsetThreshold = Math.max(0.005,
                config.getDoubleElse(getConfigName() + ".prediction-offset-threshold", 0.025));
        requiredEvidence = Math.max(2,
                config.getIntElse(getConfigName() + ".required-evidence", 4));
    }
}
