package ac.grim.grimac.checks.impl.groundspoof;

import ac.grim.grimac.api.config.ConfigManager;
import ac.grim.grimac.api.storage.verbose.Verbose;
import ac.grim.grimac.checks.Check;
import ac.grim.grimac.checks.CheckData;
import ac.grim.grimac.checks.type.PostPredictionListener;
import ac.grim.grimac.player.GrimPlayer;
import ac.grim.grimac.utils.anticheat.update.PredictionComplete;
import java.util.ArrayDeque;
import java.util.Deque;

@CheckData(name = "NoFallB", stableKey = "cwanticheat.groundspoof.no_fall_b", configName = "NoFall",
        experimental = false, description = "Detects repeated intermittent ground claims while still falling",
        setback = 8, decay = 0.02)
public class NoFallB extends Check implements PostPredictionListener {
    private static final Verbose V = Verbose.of("fallDistance={f64}, predictedY={f64}, actualY={f64}, offset={f64}, evidence={uint}");
    private final Deque<Boolean> samples = new ArrayDeque<>();
    private int window = 8, requiredSamples = 4, maximumPing = 250;
    private double minimumFallDistance = 1.75, minimumOffset = 0.0025;

    public NoFallB(GrimPlayer player) { super(player); }

    @Override
    public void onPredictionComplete(PredictionComplete complete) {
        if (!complete.isChecked() || complete.getData() == null || complete.getData().isTeleport()
                || player.exemptOnGround() || player.getSetbackTeleportUtil().blockOffsets
                || player.packetStateData.lastPacketWasTeleport || player.inVehicle() || player.isFlying
                || player.isGliding || !player.cameraEntity.isSelf() || !player.isTickingReliablyFor(3)
                || player.getTransactionPing() > maximumPing) {
            samples.clear();
            reward();
            return;
        }

        double predictedY = player.predictedVelocity.vector.getY();
        double actualY = player.actualMovement.getY();
        boolean falseGround = player.clientClaimsLastOnGround && !player.onGround
                && player.fallDistance >= minimumFallDistance && predictedY < -0.08
                && actualY < -0.025 && complete.getOffset() >= minimumOffset;
        samples.addLast(falseGround);
        while (samples.size() > window) samples.removeFirst();

        int evidence = 0;
        for (boolean sample : samples) if (sample) evidence++;
        if (samples.size() == window && evidence >= requiredSamples) {
            player.checkManager.getNoFall().flipPlayerGroundStatus = true;
            flagWithSetback(V.write(verbose()).f64(player.fallDistance).f64(predictedY)
                    .f64(actualY).f64(complete.getOffset()).uint(evidence));
            samples.clear();
        } else if (!falseGround) {
            reward();
        }
    }

    @Override
    public void onReload(ConfigManager config) {
        window = Math.max(6, config.getIntElse(getConfigName() + ".window", 8));
        requiredSamples = Math.min(window, Math.max(3, config.getIntElse(getConfigName() + ".required-samples", 4)));
        minimumFallDistance = Math.max(1.0, config.getDoubleElse(getConfigName() + ".minimum-fall-distance", 1.75));
        minimumOffset = Math.max(0.0005, config.getDoubleElse(getConfigName() + ".minimum-offset", 0.0025));
        maximumPing = Math.max(100, config.getIntElse(getConfigName() + ".maximum-ping-ms", 250));
        samples.clear();
    }
}
