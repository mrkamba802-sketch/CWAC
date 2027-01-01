package ac.grim.grimac.checks.impl.combat;

import ac.grim.grimac.player.GrimPlayer;
import ac.grim.grimac.utils.collisions.datatypes.SimpleCollisionBox;
import ac.grim.grimac.utils.data.packetentity.PacketEntity;
import ac.grim.grimac.utils.nmsutil.ReachUtils;
import com.github.retrooper.packetevents.protocol.attribute.Attributes;
import com.github.retrooper.packetevents.protocol.entity.type.EntityTypes;
import com.github.retrooper.packetevents.protocol.packettype.PacketType;
import com.github.retrooper.packetevents.protocol.player.GameMode;
import com.github.retrooper.packetevents.util.Vector3d;
import com.github.retrooper.packetevents.event.PacketReceiveEvent;
import com.github.retrooper.packetevents.wrapper.play.client.WrapperPlayClientAttack;
import com.github.retrooper.packetevents.wrapper.play.client.WrapperPlayClientInteractEntity;

/** Shared, conservative helpers for the additional combat checks. */
final class CombatCheckUtil {
    private CombatCheckUtil() {
    }

    static Integer getAttackedEntityId(PacketReceiveEvent event) {
        if (event.getPacketType() == PacketType.Play.Client.ATTACK) {
            return new WrapperPlayClientAttack(event).getEntityId();
        }

        if (event.getPacketType() == PacketType.Play.Client.INTERACT_ENTITY) {
            WrapperPlayClientInteractEntity packet = new WrapperPlayClientInteractEntity(event);
            if (packet.getAction() == WrapperPlayClientInteractEntity.InteractAction.ATTACK) {
                return packet.getEntityId();
            }
        }

        return null;
    }

    static boolean isEligibleCombatTarget(GrimPlayer player, PacketEntity target) {
        return target != null
                && target.isLivingEntity
                && !target.isDead
                && target.riding == null
                && player.cameraEntity.isSelf()
                && player.gamemode != GameMode.CREATIVE
                && player.gamemode != GameMode.SPECTATOR
                && !player.inVehicle()
                && target.getType() != EntityTypes.ARMOR_STAND;
    }

    static double getMaximumReach(GrimPlayer player) {
        return player.compensatedEntities.self.getAttributeValue(Attributes.ENTITY_INTERACTION_RANGE);
    }

    static SimpleCollisionBox copyAndExpand(SimpleCollisionBox source, double margin) {
        return new SimpleCollisionBox(
                source.minX, source.minY, source.minZ,
                source.maxX, source.maxY, source.maxZ
        ).expand(Math.max(0.0, margin));
    }

    static TargetSnapshot measureTarget(GrimPlayer player, PacketEntity target, double margin) {
        SimpleCollisionBox clientBox = target.getPossibleCollisionBoxes();
        Vector3d serverPosition = target.trackedServerPosition.getPos();

        double clientX = (clientBox.minX + clientBox.maxX) * 0.5;
        double clientY = clientBox.minY;
        double clientZ = (clientBox.minZ + clientBox.maxZ) * 0.5;

        double dx = serverPosition.getX() - clientX;
        double dy = serverPosition.getY() - clientY;
        double dz = serverPosition.getZ() - clientZ;
        double positionGap = Math.sqrt(dx * dx + dy * dy + dz * dz);

        SimpleCollisionBox serverBox = new SimpleCollisionBox(
                clientBox.minX + dx, clientBox.minY + dy, clientBox.minZ + dz,
                clientBox.maxX + dx, clientBox.maxY + dy, clientBox.maxZ + dz
        );

        double clientDistance = ReachUtils.getMinReachToBox(player, copyAndExpand(clientBox, margin));
        double serverDistance = ReachUtils.getMinReachToBox(player, copyAndExpand(serverBox, margin));
        double maximumReach = getMaximumReach(player);

        return new TargetSnapshot(
                clientX, clientY, clientZ,
                serverPosition.getX(), serverPosition.getY(), serverPosition.getZ(),
                clientDistance, serverDistance, positionGap, maximumReach
        );
    }

    static double distance(double x1, double y1, double z1, double x2, double y2, double z2) {
        double dx = x2 - x1;
        double dy = y2 - y1;
        double dz = z2 - z1;
        return Math.sqrt(dx * dx + dy * dy + dz * dz);
    }

    record TargetSnapshot(
            double clientX, double clientY, double clientZ,
            double serverX, double serverY, double serverZ,
            double clientDistance, double serverDistance,
            double positionGap, double maximumReach
    ) {
    }
}
