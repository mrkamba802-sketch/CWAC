package ac.grim.grimac.checks.impl.breaking;

import ac.grim.grimac.api.config.ConfigManager;
import ac.grim.grimac.api.storage.verbose.Verbose;
import ac.grim.grimac.checks.Check;
import ac.grim.grimac.checks.CheckData;
import ac.grim.grimac.checks.impl.verbose.VerboseCodecs;
import ac.grim.grimac.checks.type.BlockBreakListener;
import ac.grim.grimac.checks.type.PacketReceiveListener;
import ac.grim.grimac.player.GrimPlayer;
import ac.grim.grimac.utils.anticheat.update.BlockBreak;
import ac.grim.grimac.utils.math.GrimMath;
import ac.grim.grimac.utils.nmsutil.BlockBreakSpeed;
import ac.grim.grimac.utils.viaversion.ViaVersionUtil;
import com.github.retrooper.packetevents.PacketEvents;
import com.github.retrooper.packetevents.event.PacketReceiveEvent;
import com.github.retrooper.packetevents.protocol.player.ClientVersion;
import com.github.retrooper.packetevents.protocol.player.DiggingAction;
import com.github.retrooper.packetevents.protocol.world.states.WrappedBlockState;
import com.github.retrooper.packetevents.protocol.world.states.type.StateType;
import com.github.retrooper.packetevents.util.Vector3i;
import com.github.retrooper.packetevents.wrapper.play.client.WrapperPlayClientPlayerFlying;
import org.jetbrains.annotations.NotNull;

import java.util.Set;

// Based loosely off of Hawk BlockBreakSpeedSurvival and NoCheatPlus FastBreak.
// Suspected FastBreak packets are cancelled without moving or rotating the player.
@CheckData(name = "FastBreak", stableKey = "grim.breaking.fast_break", description = "Breaking blocks too quickly")
public class FastBreak extends Check implements BlockBreakListener, PacketReceiveListener {
    private static final Verbose V =
            Verbose.of("[delay={ulong}ms|diff={f64:%.1f}ms, balance={f64:%.1f}ms], type={block}");

    // Exempt states which are known to have inconsistent client/server mining speeds.
    private static final Set<StateType> EXEMPT_STATES = Set.of();

    // Once FastBreak is confirmed, reject further digging packets for the same block for one second.
    // This is packet-only correction: it does not teleport the player or modify camera rotation.
    private static final long HARD_BLOCK_CANCEL_NANOS = 1_000_000_000L;
    private Vector3i hardBlockedPosition;
    private long hardBlockedUntilNanos;

    public FastBreak(GrimPlayer player) {
        super(player);
    }

    private record Target(Vector3i position, int serverStateId, StateType clientType) {}

    private Target target;
    private boolean awaitingSwing;
    double maximumBlockDamage;
    long lastFinishBreak = 0;
    long startBreak = 0;

    double blockBreakBalance = 0;
    double blockDelayBalance = 0;

    private double breakThreshold;
    private double delayThreshold;

    private boolean cancelHardBlockedPacket(BlockBreak blockBreak) {
        if (hardBlockedPosition == null) return false;

        long now = System.nanoTime();
        if (now >= hardBlockedUntilNanos) {
            hardBlockedPosition = null;
            hardBlockedUntilNanos = 0L;
            return false;
        }

        if (!hardBlockedPosition.equals(blockBreak.position)
                || blockBreak.action == DiggingAction.CANCELLED_DIGGING) {
            return false;
        }

        blockBreak.cancel();
        return true;
    }

    private void hardCancel(BlockBreak blockBreak) {
        hardBlockedPosition = blockBreak.position;
        hardBlockedUntilNanos = System.nanoTime() + HARD_BLOCK_CANCEL_NANOS;
        blockBreak.cancel();
    }

    @Override
    public void onBlockBreak(BlockBreak blockBreak) {
        if (cancelHardBlockedPacket(blockBreak)) return;

        if (blockBreak.action == DiggingAction.START_DIGGING) {
            long now = System.currentTimeMillis();
            StateType type = clientMiningBlockType(blockBreak.block);
            if (type.isAir() || EXEMPT_STATES.contains(type)) {
                clearTarget();
                return;
            }

            double damage = BlockBreakSpeed.getBlockDamage(player, player.inventory.getHeldItem(), type);
            if (damage < 1) {
                startBreak = now - (target == null ? 50 : 0);
                target = new Target(blockBreak.position, blockBreak.block.getGlobalId(), type);
                awaitingSwing = false;
                maximumBlockDamage = damage;
            } else if (player.getClientVersion().isOlderThan(ClientVersion.V_1_14_4)) {
                clearTarget();
            }

            double breakDelay = now - lastFinishBreak;
            if (breakDelay >= 275) {
                blockDelayBalance *= 0.9;
            } else {
                blockDelayBalance += 300 - breakDelay;
            }

            if (blockDelayBalance > delayThreshold) {
                int verboseType = VerboseCodecs.block(blockBreak.block.getType(), player.getClientVersion());
                if (flag(V.write(verbose()).bool(true).ulong((long) breakDelay).f64(0).f64(0).sint(verboseType))
                        && shouldModifyPackets()) {
                    hardCancel(blockBreak);
                }
            }

            clampBalance();
            return;
        }

        if (target == null || !target.position.equals(blockBreak.position)) return;
        if (blockBreak.action == DiggingAction.CANCELLED_DIGGING) {
            awaitingSwing = true;
            startBreak = System.currentTimeMillis();
            maximumBlockDamage = 0;
            return;
        }
        if (blockBreak.action != DiggingAction.FINISHED_DIGGING) return;
        StateType finishedType = observedType(blockBreak.block);
        if (finishedType.isAir()) return;
        if (finishedType == target.clientType) {
            scoreFinish(blockBreak);
        } else {
            target = new Target(blockBreak.position, blockBreak.block.getGlobalId(), finishedType);
        }
        lastFinishBreak = System.currentTimeMillis();
        maximumBlockDamage = 0;
        if (player.getClientVersion().isNewerThanOrEquals(ClientVersion.V_1_14_4)) {
            startBreak = lastFinishBreak;
            awaitingSwing = false;
        } else {
            clearTarget();
        }
    }

    private void scoreFinish(BlockBreak blockBreak) {
        maximumBlockDamage = Math.max(maximumBlockDamage, currentDamage());
        double predictedTime = Math.ceil(1 / maximumBlockDamage) * 50;
        double realTime = System.currentTimeMillis() - startBreak;
        double diff = predictedTime - realTime;

        clampBalance();

        if (diff < 25) {
            blockBreakBalance *= 0.9;
        } else {
            blockBreakBalance += diff;
        }

        if (blockBreakBalance > breakThreshold) {
            int type = VerboseCodecs.block(blockBreak.block.getType(), player.getClientVersion());
            if (flag(V.write(verbose()).bool(false).ulong(0).f64(diff).f64(blockBreakBalance).sint(type))
                    && shouldModifyPackets()) {
                hardCancel(blockBreak);
            }
        }
    }

    @Override
    public void onPacketReceive(PacketReceiveEvent event) {
        if (target == null) return;
        boolean animation = isAnimation(event.getPacketType());
        boolean supportsAnimation = player.getClientVersion().isNewerThanOrEquals(ClientVersion.V_1_9);
        if (awaitingSwing && supportsAnimation && !animation) return;
        if ((WrapperPlayClientPlayerFlying.isFlying(event.getPacketType()) || supportsAnimation && animation)
                && observedType(player.compensatedWorld.getBlock(target.position)) == target.clientType) {
            if (awaitingSwing && supportsAnimation) {
                startBreak = System.currentTimeMillis() - 50;
            }
            awaitingSwing = false;
            maximumBlockDamage = Math.max(maximumBlockDamage, currentDamage());
        }
    }

    private void clearTarget() {
        target = null;
        awaitingSwing = false;
        maximumBlockDamage = 0;
    }

    private StateType clientMiningBlockType(WrappedBlockState state) {
        StateType type = state.getType();
        ClientVersion version = player.getClientVersion();
        if (type.isAir()
                || version.isNewerThanOrEquals(PacketEvents.getAPI().getServerManager().getVersion().toClientVersion())) {
            return type;
        }
        if (!ViaVersionUtil.isAvailable || player.getViaUserConnection() == null) {
            return WrappedBlockState.getDefaultState(version, type).getType();
        }
        return WrappedBlockState.getByGlobalId(
                version,
                player.getViaTranslatedClientBlockID(state.getGlobalId())
        ).getType();
    }

    private StateType observedType(WrappedBlockState state) {
        return state.getGlobalId() == target.serverStateId ? target.clientType : clientMiningBlockType(state);
    }

    private double currentDamage() {
        return BlockBreakSpeed.getBlockDamage(player, player.inventory.getHeldItem(), target.clientType);
    }

    private void clampBalance() {
        double breakBalance = Math.max(breakThreshold, player.getTransactionPing());
        double delayBalance = Math.max(delayThreshold, player.getTransactionPing());
        blockBreakBalance = GrimMath.clamp(blockBreakBalance, -breakBalance, breakBalance);
        blockDelayBalance = GrimMath.clamp(blockDelayBalance, -delayBalance, delayBalance);
    }

    @Override
    public void onReload(@NotNull ConfigManager config) {
        breakThreshold = config.getDoubleElse(getConfigName() + ".break-threshold", 1000);
        delayThreshold = config.getDoubleElse(getConfigName() + ".delay-threshold", 1000);
    }
}
