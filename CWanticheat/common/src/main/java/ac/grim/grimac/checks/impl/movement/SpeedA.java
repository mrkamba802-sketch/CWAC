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
 * Detects sustained horizontal movement excess against the server's vanilla
 * prediction, using a stricter threshold and evidence counter than StrafeA.
 */
@CheckData(
        name = "SpeedA",
        stableKey = "cwanticheat.movement.speed_a",
        configName = "SpeedA",
        experimental = false,
        description = "Detects sustained horizontal speed excess against vanilla movement prediction",
        setback = 3,
        decay = 0.02
)
public class SpeedA extends Check implements PostPredictionListener {
    private static final Verbose V = Verbose.of(
            "actualSpeed={f64}, predictedSpeed={f64}, excess={f64}, offset={f64}, evidence={uint}");

    private double minimumActualSpeed = 0.12;
    private double horizontalExcessThreshold = 0.045;
    private double predictionOffsetThreshold = 0.018;
    private int requiredEvidence = 5;
    private int evidence;

    public SpeedA(GrimPlayer player) {
        super(player);
    }

    @Override
    public void onPredictionComplete(PredictionComplete complete) {
        if (!complete.isChecked() || complete.getData() == null || complete.getData().isTeleport()
                || !player.cameraEntity.isSelf()
                || player.getSetbackTeleportUtil().blockOffsets || player.packetStateData.lastPacketWasTeleport
                || player.inVehicle() || player.isFlying || player.isGliding || player.isSwimming
                || player.wasTouchingWater || player.wasTouchingLava || player.isClimbing
                || player.isSlowMovement || player.isInBed
                || player.uncertaintyHandler.wasAffectedByStuckSpeed()
                || player.predictedVelocity.isKnockback() || player.predictedVelocity.isExplosion()
                || player.predictedVelocity.isTrident()
                || !player.isTickingReliablyFor(3) || player.getTransactionPing() > 250) {
            evidence = 0;
            reward();
            return;
        }

        double actualSpeed = Math.hypot(player.actualMovement.getX(), player.actualMovement.getZ());
        double predictedSpeed = Math.hypot(
                player.predictedVelocity.vector.getX(), player.predictedVelocity.vector.getZ());
        double excess = actualSpeed - predictedSpeed;
        boolean abnormalSpeed = actualSpeed >= minimumActualSpeed
                && excess >= horizontalExcessThreshold
                && complete.getOffset() >= predictionOffsetThreshold;

        if (abnormalSpeed) {
            evidence++;
            if (evidence >= requiredEvidence) {
                flagWithSetback(V.write(verbose()).f64(actualSpeed).f64(predictedSpeed)
                        .f64(excess).f64(complete.getOffset()).uint(evidence));
                evidence = 0;
            }
        } else {
            evidence = Math.max(0, evidence - 1);
            reward();
        }
    }

    @Override
    public void onReload(@NotNull ConfigManager config) {
        minimumActualSpeed = Math.max(0.05,
                config.getDoubleElse(getConfigName() + ".minimum-actual-speed", 0.12));
        horizontalExcessThreshold = Math.max(0.015,
                config.getDoubleElse(getConfigName() + ".horizontal-excess-threshold", 0.045));
        predictionOffsetThreshold = Math.max(0.005,
                config.getDoubleElse(getConfigName() + ".prediction-offset-threshold", 0.018));
        requiredEvidence = Math.max(2,
                config.getIntElse(getConfigName() + ".required-evidence", 5));
    }
}
