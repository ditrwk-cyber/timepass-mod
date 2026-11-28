package com.dt.timepass;

import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.text.Text;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.world.GameRules;
import net.minecraft.world.chunk.WorldChunk;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Set;

public class TimePassMod implements ModInitializer {
	public static final String MOD_ID = "timepass";
	public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

	/** How often (in ticks) to refresh the "last seen" stamp, so crashes don't lose it. 1200 = 1 min. */
	private static final int HEARTBEAT_TICKS = 1200;
	/** Plants/machines are caught up a few chunks at a time to avoid a lag spike. */
	private static final int CHUNK_SCAN_INTERVAL_TICKS = 5;
	private static final int CHUNKS_PER_SCAN = 2;

	private TimePassConfig config;
	private Session session;
	private Text pendingMessage = null;
	private int heartbeatCounter = 0;
	private int scanCounter = 0;
	private List<int[]> chunkOffsets = null;
	private int chunkOffsetsRadius = -1;

	@Override
	public void onInitialize() {
		config = TimePassConfig.load();

		ServerLifecycleEvents.SERVER_STARTING.register(server -> {
			// Computed before any chunks load so mobs in the spawn chunks get caught up too.
			pendingMessage = null;
			session = Session.start(server, config);
		});
		ServerLifecycleEvents.SERVER_STARTED.register(this::onServerStarted);
		ServerLifecycleEvents.SERVER_STOPPING.register(server -> {
			if (session != null) {
				session.writeStamp(server);
			}
		});
		ServerLifecycleEvents.SERVER_STOPPED.register(server -> {
			session = null;
			pendingMessage = null;
		});

		ServerEntityEvents.ENTITY_LOAD.register((entity, world) -> {
			if (!config.catchUpAnimals) {
				return;
			}
			Session s = currentSession(world.getServer());
			AnimalCatchUp.apply(entity, s);
		});

		ServerTickEvents.END_SERVER_TICK.register(this::onTick);

		ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> {
			if (pendingMessage != null && config.announce) {
				handler.getPlayer().sendMessage(pendingMessage, false);
			}
		});

		LOGGER.info("Time Pass loaded. The world keeps time while you're away.");
	}

	/** Normally set in SERVER_STARTING; this is a safety net in case an entity loads before that fires. */
	private Session currentSession(MinecraftServer server) {
		if (session == null) {
			session = Session.start(server, config);
		}
		return session;
	}

	private void onServerStarted(MinecraftServer server) {
		Session s = currentSession(server);
		if (s.awayTicks <= 0) {
			return;
		}

		ServerWorld overworld = server.getOverworld();
		boolean daylightCycle = overworld.getGameRules().getBoolean(GameRules.DO_DAYLIGHT_CYCLE);

		if (daylightCycle) {
			overworld.setTimeOfDay(overworld.getTimeOfDay() + s.awayTicks);
		} else {
			LOGGER.info("doDaylightCycle is off; leaving the clock alone.");
		}

		if (config.clearWeather) {
			// Clear for a long stretch so it doesn't instantly rain again.
			overworld.setWeather(12000 + overworld.getRandom().nextInt(168000), 0, false, false);
		}

		double gameDays = s.awayTicks / 24000.0;
		LOGGER.info("Away for {}s. Caught up {} ticks ({} game days).",
				s.awaySeconds, s.awayTicks, String.format("%.2f", gameDays));

		pendingMessage = Text.literal(String.format(
				"§6[Time Pass]§r You were away for %s. The world moved forward %.1f game day%s.",
				formatDuration(s.awaySeconds), gameDays, gameDays == 1.0 ? "" : "s"));
	}

	private void onTick(MinecraftServer server) {
		Session s = session;
		if (s == null) {
			return;
		}

		if (++heartbeatCounter >= HEARTBEAT_TICKS) {
			heartbeatCounter = 0;
			s.writeStamp(server);
		}

		if (s.awayTicks > 0 && (config.catchUpCrops || config.catchUpMachines)
				&& ++scanCounter >= CHUNK_SCAN_INTERVAL_TICKS) {
			scanCounter = 0;
			catchUpNearbyChunks(server, s);
		}
	}

	/**
	 * Fast-forwards plants and furnaces in chunks around each player, nearest first, the first time each
	 * chunk is seen this session. Chunks that are only loaded later (you walk somewhere new) get handled then.
	 */
	private void catchUpNearbyChunks(MinecraftServer server, Session s) {
		// Stay one chunk inside the view distance so neighbouring chunks are loaded (trees grow across borders).
		int radius = Math.max(2, server.getPlayerManager().getViewDistance() - 1);
		List<int[]> offsets = offsetsFor(radius);
		int budget = CHUNKS_PER_SCAN;

		for (ServerPlayerEntity player : server.getPlayerManager().getPlayerList()) {
			if (!(player.getWorld() instanceof ServerWorld world)) {
				continue;
			}
			Set<Long> done = s.processedFor(world.getRegistryKey().toString());
			ChunkPos center = player.getChunkPos();

			for (int[] offset : offsets) {
				int cx = center.x + offset[0];
				int cz = center.z + offset[1];
				long key = ((long) cx << 32) | (cz & 0xFFFFFFFFL);
				if (done.contains(key)) {
					continue;
				}

				// getWorldChunk does not force-load: it returns null if the chunk isn't loaded yet.
				WorldChunk chunk = world.getChunkManager().getWorldChunk(cx, cz);
				if (chunk == null) {
					continue;
				}

				done.add(key);
				BlockCatchUp.run(world, chunk, s.awayTicks, config);

				if (--budget <= 0) {
					return;
				}
			}
		}
	}

	private List<int[]> offsetsFor(int radius) {
		if (chunkOffsets == null || chunkOffsetsRadius != radius) {
			List<int[]> list = new ArrayList<>();
			for (int dx = -radius; dx <= radius; dx++) {
				for (int dz = -radius; dz <= radius; dz++) {
					list.add(new int[] {dx, dz});
				}
			}
			list.sort(Comparator.comparingInt(o -> o[0] * o[0] + o[1] * o[1]));
			chunkOffsets = list;
			chunkOffsetsRadius = radius;
		}
		return chunkOffsets;
	}

	private static String formatDuration(long totalSeconds) {
		long days = totalSeconds / 86400;
		long hours = (totalSeconds % 86400) / 3600;
		long minutes = (totalSeconds % 3600) / 60;

		StringBuilder sb = new StringBuilder();
		if (days > 0) sb.append(days).append("d ");
		if (hours > 0) sb.append(hours).append("h ");
		if (minutes > 0 || sb.length() == 0) sb.append(minutes).append("m");
		return sb.toString().trim();
	}
}
