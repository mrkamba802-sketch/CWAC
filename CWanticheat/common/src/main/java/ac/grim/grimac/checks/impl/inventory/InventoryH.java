package ac.grim.grimac.checks.impl.inventory;

import ac.grim.grimac.api.config.ConfigManager;
import ac.grim.grimac.checks.CheckData;
import ac.grim.grimac.checks.type.InventoryCheck;
import ac.grim.grimac.player.GrimPlayer;
import com.github.retrooper.packetevents.event.PacketReceiveEvent;
import com.github.retrooper.packetevents.protocol.packettype.PacketType;
import com.github.retrooper.packetevents.wrapper.play.client.WrapperPlayClientEntityAction;
import com.github.retrooper.packetevents.wrapper.play.client.WrapperPlayClientPlayerFlying;
import java.util.ArrayDeque;
import java.util.Deque;

@CheckData(name = "InventoryH", stableKey = "cwanticheat.inventory.gui_move_h", configName = "Inventory",
        experimental = false, description = "Detects repeated click, sprint and movement combinations while a GUI is open")
public class InventoryH extends InventoryCheck {
    private final Deque<Long> clicks = new ArrayDeque<>(), movingPackets = new ArrayDeque<>(), sprintToggles = new ArrayDeque<>();
    private long windowNanos = 1_000_000_000L, lastEvaluationAt;
    private int minimumClicks = 18, minimumMovementPackets = 6, minimumSprintToggles = 2;
    private int requiredWindows = 2, suspiciousWindows, maximumPing = 250;
    private double minimumMovement = 0.015;

    public InventoryH(GrimPlayer player) { super(player); }

    @Override
    public void onPacketReceive(PacketReceiveEvent event) {
        super.onPacketReceive(event);
        if (!isGuiOpen()) { clearEvidence(); return; }
        if (event.isCancelled() || player.packetStateData.lastPacketWasTeleport || player.inVehicle()
                || !player.cameraEntity.isSelf()) {
            clearEvidence();
            return;
        }
        if (!player.isTickingReliablyFor(3) || player.getTransactionPing() > maximumPing) {
            clearEvidence();
            return;
        }

        long now = System.nanoTime();
        if (event.getPacketType() == PacketType.Play.Client.CLICK_WINDOW) {
            clicks.addLast(now);
        } else if (WrapperPlayClientPlayerFlying.isFlying(event.getPacketType())) {
            double horizontal = Math.hypot(player.actualMovement.getX(), player.actualMovement.getZ());
            if (horizontal >= minimumMovement || Math.abs(player.actualMovement.getY()) >= minimumMovement) {
                movingPackets.addLast(now);
            }
        } else if (event.getPacketType() == PacketType.Play.Client.ENTITY_ACTION) {
            WrapperPlayClientEntityAction.Action action = new WrapperPlayClientEntityAction(event).getAction();
            if (action == WrapperPlayClientEntityAction.Action.START_SPRINTING
                    || action == WrapperPlayClientEntityAction.Action.STOP_SPRINTING) {
                sprintToggles.addLast(now);
            }
        }

        trim(clicks, now);
        trim(movingPackets, now);
        trim(sprintToggles, now);
        if (lastEvaluationAt == 0L) { lastEvaluationAt = now; return; }
        if (now - lastEvaluationAt < windowNanos) return;
        lastEvaluationAt = now;

        boolean combined = clicks.size() >= minimumClicks && movingPackets.size() >= minimumMovementPackets
                && sprintToggles.size() >= minimumSprintToggles;
        if (combined) suspiciousWindows++;
        else suspiciousWindows = Math.max(0, suspiciousWindows - 1);

        if (suspiciousWindows >= requiredWindows) {
            flag("gui-clicks=" + clicks.size() + " moving-packets=" + movingPackets.size()
                    + " sprint-toggles=" + sprintToggles.size() + " confirmed-windows=" + suspiciousWindows);
            if (!isNoSetbackPermission()) closeInventory();
            if (event.getPacketType() == PacketType.Play.Client.CLICK_WINDOW && shouldModifyPackets()) {
                event.setCancelled(true);
                player.onPacketCancel();
            }
            clearEvidence();
        }
    }

    private boolean isGuiOpen() { return player.hasInventoryOpen || player.inventory.openWindowID != 0; }

    private void trim(Deque<Long> times, long now) {
        while (!times.isEmpty() && now - times.peekFirst() > windowNanos) times.removeFirst();
    }

    private void clearEvidence() {
        clicks.clear(); movingPackets.clear(); sprintToggles.clear();
        suspiciousWindows = 0;
        lastEvaluationAt = 0L;
    }

    @Override
    public void onReload(ConfigManager config) {
        super.onReload(config);
        windowNanos = Math.max(750, config.getIntElse(getConfigName() + ".h-window-ms", 1000)) * 1_000_000L;
        minimumClicks = Math.max(12, config.getIntElse(getConfigName() + ".h-minimum-clicks", 18));
        minimumMovementPackets = Math.max(4, config.getIntElse(getConfigName() + ".h-minimum-movement-packets", 6));
        minimumSprintToggles = Math.max(2, config.getIntElse(getConfigName() + ".h-minimum-sprint-toggles", 2));
        requiredWindows = Math.max(2, config.getIntElse(getConfigName() + ".h-required-windows", 2));
        maximumPing = Math.max(100, config.getIntElse(getConfigName() + ".maximum-ping-ms", 250));
        minimumMovement = Math.max(0.005, config.getDoubleElse(getConfigName() + ".h-minimum-movement", 0.015));
        clearEvidence();
    }
}
