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
 * Detects attacks which are only in range when the target's older,
 * client-compensated position is used instead of the latest server position.
 */
@CheckData(name = "BackTrack", stableKey = "cwanticheat.combat.backtrack", configName = "BackTrack",
        experimental = false, description = "Detects attacks against stale target positions",
        setback = 3, decay = 0.02)
public class BackTrack extends Check implements PacketReceiveListener {
    private final Map<Integer, Evidence> evidenceByTarget = new HashMap<>();
    private double minimumPositionGap = 1.25;
    private double minimumServerReachExcess = 0.75;
    private double maximumClientReachExcess = 0.15;
    private double minimumDistanceGap = 0.75;
    private double hitboxMargin = 0.10;
    private int maximumPing = 180;
    private int requiredAttacks = 2;
    private int evidenceWindowTicks = 6;
    private int flagCooldownTicks = 3;
    private int lastFlagTick = Integer.MIN_VALUE;

    public BackTrack(GrimPlayer player) {
        super(player);
        reload();
    }

    @Override
    public void onPacketReceive(PacketReceiveEvent event) {
        if (player.disableGrim) return;

        Integer entityId = CombatCheckUtil.getAttackedEntityId(event);
        if (entityId == null) return;

        if (player.getTransactionPing() > maximumPing
                || !CombatCheckUtil.isEligibleCombatTarget(
                        player, player.compensatedEntities.entityMap.get(entityId))) {
            evidenceByTarget.remove(entityId);
            return;
        }

        var target = player.compensatedEntities.entityMap.get(entityId);
        CombatCheckUtil.TargetSnapshot snapshot = CombatCheckUtil.measureTarget(player, target, hitboxMargin);
        double maximumReach = snapshot.maximumReach();

        boolean staleHit = snapshot.positionGap() >= minimumPositionGap
                && snapshot.clientDistance() <= maximumReach + maximumClientReachExcess
                && snapshot.serverDistance() > maximumReach + minimumServerReachExcess
                && snapshot.serverDistance() - snapshot.clientDistance() >= minimumDistanceGap;

        int now = ac.grim.grimac.GrimAPI.INSTANCE.getTickManager().currentTick;
        if (!staleHit) {
            Evidence previous = evidenceByTarget.get(entityId);
            if (previous != null && now - previous.lastTick() > evidenceWindowTicks) {
                evidenceByTarget.remove(entityId);
            }
            return;
        }

        Evidence previous = evidenceByTarget.get(entityId);
        int count = previous != null && now - previous.lastTick() <= evidenceWindowTicks
                ? previous.count() + 1 : 1;
        evidenceByTarget.put(entityId, new Evidence(count, now));

        // Do not cancel a single unusual hit (for example, immediately after a legitimate teleport).
        // Require repeated stale-position attacks before modifying packets.
        if (count >= requiredAttacks && shouldModifyPackets()) {
            event.setCancelled(true);
            player.onPacketCancel();
        }

        if (evidenceByTarget.size() > 256) {
            evidenceByTarget.entrySet().removeIf(entry -> now - entry.getValue().lastTick() > evidenceWindowTicks);
        }

        if (count >= requiredAttacks
                && (lastFlagTick == Integer.MIN_VALUE || now - lastFlagTick >= flagCooldownTicks)) {
            flag(String.format(
                    "target=%d, stale-gap=%.3f, client-distance=%.3f, server-distance=%.3f, evidence=%d",
                    entityId, snapshot.positionGap(), snapshot.clientDistance(),
                    snapshot.serverDistance(), count
            ));
            lastFlagTick = now;
            evidenceByTarget.remove(entityId);
        }
    }

    @Override
    public void onReload(@NotNull ConfigManager config) {
        minimumPositionGap = Math.max(0.5,
                config.getDoubleElse(getConfigName() + ".minimum-position-gap", 1.25));
        minimumServerReachExcess = Math.max(0.25,
                config.getDoubleElse(getConfigName() + ".minimum-server-reach-excess", 0.75));
        maximumClientReachExcess = Math.max(0.0,
                config.getDoubleElse(getConfigName() + ".maximum-client-reach-excess", 0.15));
        minimumDistanceGap = Math.max(0.25,
                config.getDoubleElse(getConfigName() + ".minimum-distance-gap", 0.75));
        hitboxMargin = Math.max(0.0,
                config.getDoubleElse(getConfigName() + ".hitbox-margin", 0.10));
        maximumPing = Math.max(75, config.getIntElse(getConfigName() + ".maximum-ping-ms", 180));
        requiredAttacks = Math.max(1,
                config.getIntElse(getConfigName() + ".required-attacks", 2));
        evidenceWindowTicks = Math.max(2,
                config.getIntElse(getConfigName() + ".evidence-window-ticks", 6));
        flagCooldownTicks = Math.max(1,
                config.getIntElse(getConfigName() + ".flag-cooldown-ticks", 3));
        if (evidenceByTarget != null) evidenceByTarget.clear();
    }

    private record Evidence(int count, int lastTick) {
    }
}
