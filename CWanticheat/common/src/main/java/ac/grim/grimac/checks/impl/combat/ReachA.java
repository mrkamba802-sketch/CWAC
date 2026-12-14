package ac.grim.grimac.checks.impl.combat;

import ac.grim.grimac.GrimAPI;
import ac.grim.grimac.api.config.ConfigManager;
import ac.grim.grimac.checks.Check;
import ac.grim.grimac.checks.CheckData;
import ac.grim.grimac.checks.type.PacketReceiveListener;
import ac.grim.grimac.player.GrimPlayer;
import com.github.retrooper.packetevents.event.PacketReceiveEvent;
import com.github.retrooper.packetevents.protocol.packettype.PacketType;
import com.github.retrooper.packetevents.wrapper.play.client.WrapperPlayClientPlayerFlying;
import org.jetbrains.annotations.NotNull;

/**
 * Blocks combat packets while the client has stopped reporting movement in a
 * server-predicted fall. This closes the AirStuck packet-silence combat window.
 */
@CheckData(name = "ReachA", stableKey = "cwanticheat.combat.reach_a", configName = "ReachA",
        experimental = false, description = "Blocks attacks during suspicious airborne movement silence",
        setback = 3, decay = 0.02)
public class ReachA extends Check implements PacketReceiveListener {
    private int lastMovementPacketTick;
    private int packetSilenceTicks = 12;
    private int maximumPing = 250;
    private double minimumPredictedFallSpeed = 0.12;
    private int flagCooldownTicks = 4;
    private int lastFlagTick = Integer.MIN_VALUE;

    public ReachA(GrimPlayer player) {
        super(player);
        reload();
        lastMovementPacketTick = GrimAPI.INSTANCE.getTickManager().currentTick;
    }

    @Override
    public void onPacketReceive(PacketReceiveEvent event) {
        int now = GrimAPI.INSTANCE.getTickManager().currentTick;
        if (WrapperPlayClientPlayerFlying.isFlying(event.getPacketType())) {
            lastMovementPacketTick = now;
            return;
        }

        if (player.disableGrim || CombatCheckUtil.getAttackedEntityId(event) == null) {
            return;
        }

        int silentTicks = Math.max(0, now - lastMovementPacketTick);
        if (silentTicks < packetSilenceTicks || !isSuspiciousAirState()) {
            return;
        }

        if (shouldModifyPackets()) {
            event.setCancelled(true);
            player.onPacketCancel();
        }

        if (lastFlagTick == Integer.MIN_VALUE || now - lastFlagTick >= flagCooldownTicks) {
            flag("airborne movement silence=" + silentTicks
                    + " ticks, predictedY=" + player.predictedVelocity.vector.getY()
                    + ", ping=" + player.getTransactionPing() + "ms");
            lastFlagTick = now;
        }
    }

    private boolean isSuspiciousAirState() {
        return !player.onGround
                && !player.inVehicle()
                && !player.isFlying
                && !player.isGliding
                && !player.isSwimming
                && !player.wasTouchingWater
                && !player.wasTouchingLava
                && !player.isClimbing
                && !player.isSlowMovement
                && !player.isInBed
                && !player.getSetbackTeleportUtil().blockOffsets
                && !player.packetStateData.lastPacketWasTeleport
                && !player.uncertaintyHandler.wasAffectedByStuckSpeed()
                && !player.predictedVelocity.isKnockback()
                && !player.predictedVelocity.isExplosion()
                && !player.predictedVelocity.isTrident()
                && player.predictedVelocity.vector.getY() < -minimumPredictedFallSpeed
                && player.getTransactionPing() <= maximumPing;
    }

    @Override
    public void onReload(@NotNull ConfigManager config) {
        packetSilenceTicks = Math.max(8, config.getIntElse("Reach.ReachA.packet-silence-ticks", config.getIntElse(getConfigName() + ".packet-silence-ticks", 12)));
        maximumPing = Math.max(100, config.getIntElse("Reach.ReachA.maximum-ping-ms", config.getIntElse(getConfigName() + ".maximum-ping-ms", 250)));
        minimumPredictedFallSpeed = Math.max(0.06,
                config.getDoubleElse("Reach.ReachA.minimum-predicted-fall-speed", config.getDoubleElse(getConfigName() + ".minimum-predicted-fall-speed", 0.12)));
        flagCooldownTicks = Math.max(1, config.getIntElse("Reach.ReachA.flag-cooldown-ticks", config.getIntElse(getConfigName() + ".flag-cooldown-ticks", 4)));
    }
}
