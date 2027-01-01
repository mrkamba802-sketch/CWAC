package ac.grim.grimac.checks.impl.combat;

import ac.grim.grimac.api.config.ConfigManager;
import ac.grim.grimac.checks.Check;
import ac.grim.grimac.checks.CheckData;
import ac.grim.grimac.checks.type.PacketReceiveListener;
import ac.grim.grimac.player.GrimPlayer;
import com.github.retrooper.packetevents.event.PacketReceiveEvent;
import org.jetbrains.annotations.NotNull;

import java.util.HashMap;
import java.util.Map;

/**
 * Detects repeated attacks while the server-side target advances but its
 * compensated client hitbox remains almost stationary.
 */
@CheckData(name = "BackTrackA", stableKey = "cwanticheat.combat.backtrack_a", configName = "BackTrackA",
        experimental = false, description = "Detects repeatedly frozen target updates during combat",
        setback = 3, decay = 0.02)
public class BackTrackA extends Check implements PacketReceiveListener {
    private final Map<Integer, TargetState> previousTargets = new HashMap<>();
    private final Map<Integer, Evidence> evidenceByTarget = new HashMap<>();
    private double minimumServerMovement = 0.35;
    private double maximumClientMovement = 0.08;
    private double minimumPositionGap = 0.65;
    private double maximumClientReachExcess = 0.15;
    private double minimumServerReachExcess = 0.40;
    private double hitboxMargin = 0.10;
    private int maximumPing = 180;
    private int requiredSamples = 2;
    private int evidenceWindowTicks = 6;
    private int flagCooldownTicks = 3;
    private int lastFlagTick = Integer.MIN_VALUE;

    public BackTrackA(GrimPlayer player) {
        super(player);
        reload();
    }

    @Override
    public void onPacketReceive(PacketReceiveEvent event) {
        if (player.disableGrim) return;

        Integer entityId = CombatCheckUtil.getAttackedEntityId(event);
        if (entityId == null) return;

        var target = player.compensatedEntities.entityMap.get(entityId);
        if (player.getTransactionPing() > maximumPing
                || !CombatCheckUtil.isEligibleCombatTarget(player, target)) {
            previousTargets.remove(entityId);
            evidenceByTarget.remove(entityId);
            return;
        }

        CombatCheckUtil.TargetSnapshot snapshot = CombatCheckUtil.measureTarget(player, target, hitboxMargin);
        int now = ac.grim.grimac.GrimAPI.INSTANCE.getTickManager().currentTick;
        TargetState previous = previousTargets.put(entityId, new TargetState(
                snapshot.serverX(), snapshot.serverY(), snapshot.serverZ(),
                snapshot.clientX(), snapshot.clientY(), snapshot.clientZ(), now
        ));

        double maximumReach = snapshot.maximumReach();
        boolean staleHit = snapshot.positionGap() >= minimumPositionGap
                && snapshot.clientDistance() <= maximumReach + maximumClientReachExcess
                && snapshot.serverDistance() > maximumReach + minimumServerReachExcess;

        boolean serverAdvancedWhileClientBoxStayedStill = false;
        if (previous != null && now - previous.tick() > 0
                && now - previous.tick() <= evidenceWindowTicks) {
            double serverMovement = CombatCheckUtil.distance(
                    previous.serverX(), previous.serverY(), previous.serverZ(),
                    snapshot.serverX(), snapshot.serverY(), snapshot.serverZ()
            );
            double clientMovement = CombatCheckUtil.distance(
                    previous.clientX(), previous.clientY(), previous.clientZ(),
                    snapshot.clientX(), snapshot.clientY(), snapshot.clientZ()
            );

            serverAdvancedWhileClientBoxStayedStill = serverMovement >= minimumServerMovement
                    && clientMovement <= maximumClientMovement
                    && staleHit;
        }

        if (!serverAdvancedWhileClientBoxStayedStill) {
            Evidence evidence = evidenceByTarget.get(entityId);
            if (evidence != null && now - evidence.lastTick() > evidenceWindowTicks) {
                evidenceByTarget.remove(entityId);
            }
            return;
        }

        Evidence previousEvidence = evidenceByTarget.get(entityId);
        int count = previousEvidence != null && now - previousEvidence.lastTick() <= evidenceWindowTicks
                ? previousEvidence.count() + 1 : 1;
        evidenceByTarget.put(entityId, new Evidence(count, now));

        if (count >= requiredSamples && shouldModifyPackets()) {
            event.setCancelled(true);
            player.onPacketCancel();
        }

        if (count >= requiredSamples
                && (lastFlagTick == Integer.MIN_VALUE || now - lastFlagTick >= flagCooldownTicks)) {
            flag(String.format(
                    "target=%d, position-gap=%.3f, client-distance=%.3f, server-distance=%.3f, frozen-samples=%d",
                    entityId, snapshot.positionGap(), snapshot.clientDistance(),
                    snapshot.serverDistance(), count
            ));
            lastFlagTick = now;
            evidenceByTarget.remove(entityId);
        }

        if (previousTargets.size() > 256) {
            previousTargets.entrySet().removeIf(entry -> now - entry.getValue().tick() > evidenceWindowTicks);
        }
        if (evidenceByTarget.size() > 256) {
            evidenceByTarget.entrySet().removeIf(entry -> now - entry.getValue().lastTick() > evidenceWindowTicks);
        }
    }

    @Override
    public void onReload(@NotNull ConfigManager config) {
        minimumServerMovement = Math.max(0.15,
                config.getDoubleElse("BackTrack.BackTrackA.minimum-server-movement", config.getDoubleElse(getConfigName() + ".minimum-server-movement", 0.35)));
        maximumClientMovement = Math.max(0.01,
                config.getDoubleElse("BackTrack.BackTrackA.maximum-client-movement", config.getDoubleElse(getConfigName() + ".maximum-client-movement", 0.08)));
        minimumPositionGap = Math.max(0.25,
                config.getDoubleElse("BackTrack.BackTrackA.minimum-position-gap", config.getDoubleElse(getConfigName() + ".minimum-position-gap", 0.65)));
        maximumClientReachExcess = Math.max(0.0,
                config.getDoubleElse("BackTrack.BackTrackA.maximum-client-reach-excess", config.getDoubleElse(getConfigName() + ".maximum-client-reach-excess", 0.15)));
        minimumServerReachExcess = Math.max(0.20,
                config.getDoubleElse("BackTrack.BackTrackA.minimum-server-reach-excess", config.getDoubleElse(getConfigName() + ".minimum-server-reach-excess", 0.40)));
        hitboxMargin = Math.max(0.0,
                config.getDoubleElse("BackTrack.BackTrackA.hitbox-margin", config.getDoubleElse(getConfigName() + ".hitbox-margin", 0.10)));
        maximumPing = Math.max(75, config.getIntElse("BackTrack.BackTrackA.maximum-ping-ms", config.getIntElse(getConfigName() + ".maximum-ping-ms", 180)));
        requiredSamples = Math.max(2,
                config.getIntElse("BackTrack.BackTrackA.required-samples", config.getIntElse(getConfigName() + ".required-samples", 2)));
        evidenceWindowTicks = Math.max(2,
                config.getIntElse("BackTrack.BackTrackA.evidence-window-ticks", config.getIntElse(getConfigName() + ".evidence-window-ticks", 6)));
        flagCooldownTicks = Math.max(1,
                config.getIntElse("BackTrack.BackTrackA.flag-cooldown-ticks", config.getIntElse(getConfigName() + ".flag-cooldown-ticks", 3)));
        if (previousTargets != null) previousTargets.clear();
        if (evidenceByTarget != null) evidenceByTarget.clear();
    }

    private record TargetState(
            double serverX, double serverY, double serverZ,
            double clientX, double clientY, double clientZ,
            int tick
    ) {
    }

    private record Evidence(int count, int lastTick) {
    }
}
