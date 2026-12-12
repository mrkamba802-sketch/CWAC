package ac.grim.grimac.checks.impl.movement;

import ac.grim.grimac.api.config.ConfigManager;
import ac.grim.grimac.api.storage.verbose.Verbose;
import ac.grim.grimac.checks.Check;
import ac.grim.grimac.checks.CheckData;
import ac.grim.grimac.checks.type.PostPredictionListener;
import ac.grim.grimac.player.GrimPlayer;
import ac.grim.grimac.utils.anticheat.update.PredictionComplete;
import java.util.ArrayDeque;
import java.util.Deque;

@CheckData(name = "AirStuckC", stableKey = "cwanticheat.movement.air_stuck_c", configName = "AirStuck",
        experimental = false, description = "Detects repeated vertical movement suppression while airborne",
        setback = 8, decay = 0.02)
public class AirStuckC extends Check implements PostPredictionListener {
    private static final Verbose V = Verbose.of("predictedY={f64}, actualY={f64}, offset={f64}, evidence={uint}");
    private final Deque<Boolean> samples = new ArrayDeque<>();
    private int window = 7, requiredSamples = 5, maximumPing = 250;
    private double predictedYThreshold = 0.12, maximumActualY = 0.025, minimumOffset = 0.003;

    public AirStuckC(GrimPlayer player) { super(player); }

    @Override
    public void onPredictionComplete(PredictionComplete complete) {
        if (!complete.isChecked() || complete.getData() == null || complete.getData().isTeleport()
                || player.getSetbackTeleportUtil().blockOffsets || player.packetStateData.lastPacketWasTeleport
                || !player.cameraEntity.isSelf() || player.onGround || player.inVehicle() || player.isFlying
                || player.isGliding || player.isSwimming || player.wasTouchingWater || player.wasTouchingLava
                || player.isClimbing || player.isSlowMovement || player.isInBed
                || player.uncertaintyHandler.wasAffectedByStuckSpeed() || player.predictedVelocity.isKnockback()
                || player.predictedVelocity.isExplosion() || player.predictedVelocity.isTrident()
                || !player.isTickingReliablyFor(3) || player.getTransactionPing() > maximumPing) {
            samples.clear();
            reward();
            return;
        }

        double predictedY = player.predictedVelocity.vector.getY();
        double actualY = player.actualMovement.getY();
        boolean suppressed = predictedY < -predictedYThreshold && actualY > -maximumActualY
                && complete.getOffset() >= minimumOffset;
        samples.addLast(suppressed);
        while (samples.size() > window) samples.removeFirst();

        int evidence = 0;
        for (boolean sample : samples) if (sample) evidence++;
        if (samples.size() == window && evidence >= requiredSamples) {
            flagWithSetback(V.write(verbose()).f64(predictedY).f64(actualY)
                    .f64(complete.getOffset()).uint(evidence));
            samples.clear();
        } else if (!suppressed) {
            reward();
        }
    }

    @Override
    public void onReload(ConfigManager config) {
        window = Math.max(6, config.getIntElse(getConfigName() + ".c-window", 7));
        requiredSamples = Math.min(window, Math.max(4, config.getIntElse(getConfigName() + ".c-required-samples", 5)));
        predictedYThreshold = Math.max(0.08, config.getDoubleElse(getConfigName() + ".c-predicted-y-threshold", 0.12));
        maximumActualY = Math.max(0.005, config.getDoubleElse(getConfigName() + ".c-maximum-actual-y", 0.025));
        minimumOffset = Math.max(0.0005, config.getDoubleElse(getConfigName() + ".c-minimum-offset", 0.003));
        maximumPing = Math.max(100, config.getIntElse(getConfigName() + ".maximum-ping-ms", 250));
        samples.clear();
    }
}
