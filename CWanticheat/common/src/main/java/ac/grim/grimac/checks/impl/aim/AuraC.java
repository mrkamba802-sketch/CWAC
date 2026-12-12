package ac.grim.grimac.checks.impl.aim;

import ac.grim.grimac.api.config.ConfigManager;
import ac.grim.grimac.checks.Check;
import ac.grim.grimac.checks.CheckData;
import ac.grim.grimac.checks.type.PacketReceiveListener;
import ac.grim.grimac.checks.type.RotationListener;
import ac.grim.grimac.player.GrimPlayer;
import ac.grim.grimac.utils.anticheat.update.RotationUpdate;
import com.github.retrooper.packetevents.event.PacketReceiveEvent;
import com.github.retrooper.packetevents.protocol.packettype.PacketType;
import com.github.retrooper.packetevents.protocol.player.GameMode;
import com.github.retrooper.packetevents.wrapper.play.client.WrapperPlayClientInteractEntity;

@CheckData(name = "AuraC", stableKey = "cwanticheat.combat.aura_c", configName = "AuraC", description = "Detects yaw snap-back around attacks", experimental = false)
public class AuraC extends Check implements RotationListener, PacketReceiveListener {
    private static final int HISTORY_SIZE = 8;
    private static final long ATTACK_WINDOW_NANOS = 500_000_000L;

    private final float[] yawHistory = new float[HISTORY_SIZE];
    private int historyHead;
    private int historyFilled;

    private float snapThreshold = 30.0f;
    private float returnTolerance = 3.0f;
    private int returnWindow = 3;

    private long pendingAttackAtNanos;
    private int pendingAttackTicks = -1;
    private float preSpikeYaw;
    private boolean sawSpike;

    public AuraC(GrimPlayer player) {
        super(player);
    }

    @Override
    public void onReload(ConfigManager config) {
        snapThreshold = (float) config.getDoubleElse("AuraC.snap-threshold", 30.0);
        returnTolerance = (float) config.getDoubleElse("AuraC.return-tolerance", 3.0);
        returnWindow = Math.max(1, config.getIntElse("AuraC.return-window", 3));
    }

    @Override
    public void onPacketReceive(PacketReceiveEvent event) {
        if (event.isCancelled()) return;

        if (event.getPacketType() == PacketType.Play.Client.ATTACK) {
            pendingAttackAtNanos = System.nanoTime();
        } else if (event.getPacketType() == PacketType.Play.Client.INTERACT_ENTITY) {
            WrapperPlayClientInteractEntity packet = new WrapperPlayClientInteractEntity(event);
            if (packet.getAction() == WrapperPlayClientInteractEntity.InteractAction.ATTACK) {
                pendingAttackAtNanos = System.nanoTime();
            }
        }
    }

    @Override
    public void process(RotationUpdate rotationUpdate) {
        long now = System.nanoTime();
        float currentYaw = rotationUpdate.newYaw();

        if (pendingAttackAtNanos != 0L && pendingAttackTicks < 0) {
            long attackAge = now - pendingAttackAtNanos;
            pendingAttackAtNanos = 0L;

            if (attackAge >= 0L && attackAge <= ATTACK_WINDOW_NANOS
                    && player.gamemode != GameMode.CREATIVE
                    && player.gamemode != GameMode.SPECTATOR
                    && !player.inVehicle() && !player.isGliding
                    && System.currentTimeMillis() - player.joinTime >= 5000
                    && !player.packetStateData.lastPacketWasTeleport
                    && historyFilled >= 2) {
                int previousIndex = (historyHead - 1 + HISTORY_SIZE) % HISTORY_SIZE;
                preSpikeYaw = yawHistory[previousIndex];
                pendingAttackTicks = 0;
                sawSpike = false;
            }
        }

        if (pendingAttackTicks >= 0) {
            pendingAttackTicks++;

            float spikeAbs = Math.abs(rotationUpdate.deltaYaw());
            if (!sawSpike && spikeAbs > snapThreshold) {
                sawSpike = true;
            }

            if (sawSpike) {
                float diff = Math.abs(wrapDegrees(currentYaw - preSpikeYaw));
                if (diff < returnTolerance) {
                    flag(String.format("spike=%.1f return=%.2f window=%d",
                            spikeAbs, diff, pendingAttackTicks));
                    resetPending();
                } else if (pendingAttackTicks >= returnWindow) {
                    resetPending();
                }
            } else if (pendingAttackTicks >= returnWindow) {
                resetPending();
            }
        }

        yawHistory[historyHead] = currentYaw;
        historyHead = (historyHead + 1) % HISTORY_SIZE;
        if (historyFilled < HISTORY_SIZE) {
            historyFilled++;
        }
    }

    private void resetPending() {
        pendingAttackTicks = -1;
        sawSpike = false;
    }

    private static float wrapDegrees(float value) {
        value %= 360.0f;
        if (value >= 180.0f) value -= 360.0f;
        if (value < -180.0f) value += 360.0f;
        return value;
    }
}
