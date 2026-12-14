package ac.grim.grimac.checks.impl.combat;

import ac.grim.grimac.api.config.ConfigManager;
import ac.grim.grimac.api.storage.verbose.Verbose;
import ac.grim.grimac.checks.Check;
import ac.grim.grimac.checks.CheckData;
import ac.grim.grimac.checks.type.PacketReceiveListener;
import ac.grim.grimac.player.GrimPlayer;
import ac.grim.grimac.utils.collisions.datatypes.SimpleCollisionBox;
import ac.grim.grimac.utils.nmsutil.ReachUtils;
import com.github.retrooper.packetevents.event.PacketReceiveEvent;
import com.github.retrooper.packetevents.protocol.player.ClientVersion;
import com.github.retrooper.packetevents.util.Vector3d;
import org.jetbrains.annotations.NotNull;

/**
 * A conservative lower-bound reach guard. If even the closest point of the
 * compensated target box is outside interaction range, no look direction can
 * make the attack valid.
 */
@CheckData(name = "ReachB", stableKey = "cwanticheat.combat.reach_b", configName = "ReachB",
        experimental = false, description = "Detects attacks whose closest possible target point is out of reach",
        setback = 3, decay = 0.02)
public class ReachB extends Check implements PacketReceiveListener {
    private double hitboxMargin = 0.18;
    private double extraReachTolerance = 0.08;
    private int flagCooldownTicks = 3;
    private int lastFlagTick = Integer.MIN_VALUE;

    public ReachB(GrimPlayer player) {
        super(player);
        reload();
    }

    @Override
    public void onPacketReceive(PacketReceiveEvent event) {
        if (player.disableGrim) return;

        Integer entityId = CombatCheckUtil.getAttackedEntityId(event);
        if (entityId == null) return;

        // Native item attack-range components are handled by the core Reach check.
        if (player.getClientVersion().isNewerThanOrEquals(ClientVersion.V_1_21_11)) return;

        var target = player.compensatedEntities.entityMap.get(entityId);
        if (!CombatCheckUtil.isEligibleCombatTarget(player, target)) return;
        if (target.riding != null) return;

        SimpleCollisionBox expanded = CombatCheckUtil.copyAndExpand(
                target.getPossibleCollisionBoxes(),
                hitboxMargin + player.getMovementThreshold()
                        + (player.getClientVersion().isOlderThan(ClientVersion.V_1_9) ? 0.1 : 0.0)
        );

        double minimumDistance = ReachUtils.getMinReachToBox(player, expanded);
        double maximumReach = CombatCheckUtil.getMaximumReach(player);
        double excess = minimumDistance - maximumReach;

        if (excess <= extraReachTolerance) return;

        if (shouldModifyPackets()) {
            event.setCancelled(true);
            player.onPacketCancel();
        }

        int now = ac.grim.grimac.GrimAPI.INSTANCE.getTickManager().currentTick;
        if (lastFlagTick == Integer.MIN_VALUE || now - lastFlagTick >= flagCooldownTicks) {
            flag(Verbose.of("closest={f64} blocks, maximum={f64}, excess={f64}")
                    .write(verbose()).f64(minimumDistance).f64(maximumReach).f64(excess));
            lastFlagTick = now;
        }
    }

    @Override
    public void onReload(@NotNull ConfigManager config) {
        hitboxMargin = Math.max(0.05, config.getDoubleElse("Reach.ReachB.hitbox-margin", config.getDoubleElse(getConfigName() + ".hitbox-margin", 0.18)));
        extraReachTolerance = Math.max(0.0,
                config.getDoubleElse("Reach.ReachB.extra-reach-tolerance", config.getDoubleElse(getConfigName() + ".extra-reach-tolerance", 0.08)));
        flagCooldownTicks = Math.max(1, config.getIntElse("Reach.ReachB.flag-cooldown-ticks", config.getIntElse(getConfigName() + ".flag-cooldown-ticks", 3)));
    }
}
