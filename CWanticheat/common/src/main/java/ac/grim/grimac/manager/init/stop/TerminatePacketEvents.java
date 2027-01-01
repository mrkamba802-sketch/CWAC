package ac.grim.grimac.manager.init.stop;

import ac.grim.grimac.utils.anticheat.LogUtil;
import com.github.retrooper.packetevents.PacketEvents;
import com.github.retrooper.packetevents.PacketEventsAPI;
import com.github.retrooper.packetevents.protocol.player.User;
import com.github.retrooper.packetevents.util.adventure.AdventureConversionInjector;
import io.netty.channel.Channel;
import io.netty.channel.EventLoop;
import io.netty.util.concurrent.Future;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Set;
import java.util.concurrent.TimeUnit;

/**
 * Detaches PacketEvents from Netty before Paper closes this plugin's classloader.
 *
 * PacketEvents removes handlers by scheduling pipeline changes on each channel's
 * event loop. Waiting for an event-loop barrier is important: otherwise Paper can
 * close the plugin JAR while a queued Netty callback is still resolving our classes.
 */
public final class TerminatePacketEvents implements StoppableInitable {
    private static final long SHUTDOWN_DRAIN_TIMEOUT_NANOS = TimeUnit.SECONDS.toNanos(5);

    @Override
    public void stop() {
        LogUtil.info("Terminating PacketEvents...");

        PacketEventsAPI<?> api = PacketEvents.getAPI();
        if (api == null) return;

        Set<Channel> serverChannels = newChannelSet();
        Set<Channel> playerChannels = newChannelSet();
        collectServerChannels(api, serverChannels);
        collectPlayerChannels(api, playerChannels);

        boolean initialized = api.isInitialized();
        if (initialized) {
            try {
                api.terminate();
            } catch (Throwable throwable) {
                LogUtil.warn("PacketEvents termination reported an error; completing channel cleanup manually.");
                detachUninitializedApi(api, serverChannels, playerChannels);
            }
        } else {
            // PacketEvents.load() can inject the server connection hook before init().
            // The Spigot API's terminate() is a no-op until initialized, so undo that
            // early injection explicitly when startup is aborted before PacketManager.start().
            detachUninitializedApi(api, serverChannels, playerChannels);
        }

        // First drain the listening/server channels. This prevents an already-running
        // connection callback from creating another player channel after our snapshot.
        drainEventLoops(serverChannels);

        // A connection may have completed while the server-channel removal was queued.
        collectPlayerChannels(api, playerChannels);
        removePlayerHandlers(playerChannels);

        // Finish queued decoder/encoder removals before Paper closes this plugin's JAR.
        drainEventLoops(playerChannels);
    }

    private static void detachUninitializedApi(PacketEventsAPI<?> api,
                                               Set<Channel> serverChannels,
                                               Set<Channel> playerChannels) {
        if (!serverChannels.isEmpty()) {
            try {
                api.getInjector().uninject();
            } catch (Throwable ignored) {
                LogUtil.warn("Could not fully uninject PacketEvents server channels during startup rollback.");
            }
        }

        try {
            api.getEventManager().unregisterAllListeners();
        } catch (Throwable ignored) {
            LogUtil.warn("Could not unregister all PacketEvents listeners during startup rollback.");
        }

        try {
            AdventureConversionInjector.uninject();
        } catch (Throwable ignored) {
            // It may not have been injected if PacketEvents.load() failed early.
        }

        collectPlayerChannels(api, playerChannels);
        removePlayerHandlers(playerChannels);
    }

    private static Set<Channel> newChannelSet() {
        return Collections.newSetFromMap(new IdentityHashMap<>());
    }

    private static void collectPlayerChannels(PacketEventsAPI<?> api, Set<Channel> channels) {
        try {
            for (User user : api.getProtocolManager().getUsers()) {
                Object nativeChannel = user.getChannel();
                if (nativeChannel instanceof Channel channel) {
                    channels.add(channel);
                }
            }
        } catch (Throwable ignored) {
            LogUtil.warn("Could not enumerate all PacketEvents player channels during shutdown.");
        }
    }

    /**
     * SpigotChannelInjector exposes this set publicly, but it is a Spigot-specific
     * implementation detail rather than part of PacketEvents' common ChannelInjector API.
     * Reflection keeps this common source compatible with non-Bukkit platform modules.
     */
    private static void collectServerChannels(PacketEventsAPI<?> api, Set<Channel> channels) {
        try {
            Object injector = api.getInjector();
            Field field = injector.getClass().getField("injectedConnectionChannels");
            Object value = field.get(injector);
            if (value instanceof Collection<?> injected) {
                for (Object candidate : injected) {
                    if (candidate instanceof Channel channel) {
                        channels.add(channel);
                    }
                }
            }
        } catch (ReflectiveOperationException | RuntimeException ignored) {
            LogUtil.warn("Could not inspect PacketEvents server channels; player-channel cleanup will still run.");
        }
    }

    private static void removePlayerHandlers(Set<Channel> channels) {
        String decoder = PacketEvents.DECODER_NAME;
        String encoder = PacketEvents.ENCODER_NAME;

        for (Channel channel : channels) {
            if (decoder == null || encoder == null) continue;
            try {
                removeIfPresent(channel, decoder);
                removeIfPresent(channel, encoder);
                removeIfPresent(channel, "pre-" + decoder);
                removeIfPresent(channel, "pre-" + encoder);
            } catch (RuntimeException ignored) {
                // A channel may already be closing; its event loop is still drained below.
            }
        }
    }

    private static void removeIfPresent(Channel channel, String handlerName) {
        if (channel.pipeline().get(handlerName) != null) {
            channel.pipeline().remove(handlerName);
        }
    }

    private static void drainEventLoops(Set<Channel> channels) {
        Set<EventLoop> eventLoops = Collections.newSetFromMap(new IdentityHashMap<>());
        for (Channel channel : channels) {
            try {
                eventLoops.add(channel.eventLoop());
            } catch (RuntimeException ignored) {
                // Unregistered or already-closed channel.
            }
        }

        List<Future<?>> barriers = new ArrayList<>();
        for (EventLoop eventLoop : eventLoops) {
            if (eventLoop.inEventLoop()) continue;
            try {
                barriers.add(eventLoop.submit(() -> { }));
            } catch (RuntimeException ignored) {
                // The event loop is already shutting down; it cannot process more packets.
            }
        }

        long deadline = System.nanoTime() + SHUTDOWN_DRAIN_TIMEOUT_NANOS;
        for (Future<?> barrier : barriers) {
            long remaining = deadline - System.nanoTime();
            if (remaining <= 0L
                    || !barrier.awaitUninterruptibly(remaining, TimeUnit.NANOSECONDS)
                    || !barrier.isSuccess()) {
                LogUtil.warn("Timed out while draining a PacketEvents Netty event loop during shutdown.");
                break;
            }
        }
    }
}
