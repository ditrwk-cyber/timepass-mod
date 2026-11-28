package com.dt.timepass;

import net.minecraft.server.MinecraftServer;
import net.minecraft.util.WorldSavePath;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * Everything we know about "how long was the player gone" for one server run.
 * Created once per server start, thrown away when the server stops.
 */
public final class Session {
	private static final String STAMP_FILE = "timepass_last_session.txt";

	/** Real seconds the world was closed (after min-threshold and cap). 0 if nothing to catch up. */
	public final long awaySeconds;
	/** Game ticks to catch up for this session (awaySeconds * 20 * speedMultiplier). */
	public final long awayTicks;
	/** Running total of offline ticks ever credited to this world, including this session. */
	public final long cumulativeTicks;
	/** Chunks (per dimension) whose blocks have already been caught up this session. */
	public final Map<String, Set<Long>> processedChunks = new HashMap<>();

	private Session(long awaySeconds, long awayTicks, long cumulativeTicks) {
		this.awaySeconds = awaySeconds;
		this.awayTicks = awayTicks;
		this.cumulativeTicks = cumulativeTicks;
	}

	public static Session start(MinecraftServer server, TimePassConfig config) {
		long lastSeenMs = -1;
		long cumulative = 0;

		Path path = stampPath(server);
		if (Files.exists(path)) {
			try {
				String[] lines = Files.readString(path, StandardCharsets.UTF_8).trim().split("\\R");
				lastSeenMs = Long.parseLong(lines[0].trim());
				if (lines.length > 1) {
					cumulative = Long.parseLong(lines[1].trim());
				}
			} catch (IOException | NumberFormatException e) {
				TimePassMod.LOGGER.warn("Couldn't read last-session stamp; skipping catch-up this load", e);
				lastSeenMs = -1;
			}
		} else {
			TimePassMod.LOGGER.info("No previous session stamp for this world; nothing to catch up on.");
		}

		long awaySeconds = 0;
		long awayTicks = 0;

		if (lastSeenMs > 0) {
			long awayMs = System.currentTimeMillis() - lastSeenMs;
			if (awayMs < 0) {
				TimePassMod.LOGGER.warn("Last-session stamp is in the future (system clock changed?). Skipping.");
			} else {
				awaySeconds = awayMs / 1000;
				if (awaySeconds < config.minAwaySeconds) {
					awaySeconds = 0;
				} else if (config.maxAwayHours > 0) {
					awaySeconds = Math.min(awaySeconds, (long) (config.maxAwayHours * 3600));
				}
				awayTicks = (long) (awaySeconds * 20.0 * config.speedMultiplier);
				if (awayTicks <= 0) {
					awaySeconds = 0;
					awayTicks = 0;
				}
			}
		}

		cumulative += awayTicks;
		Session session = new Session(awaySeconds, awayTicks, cumulative);
		// Stamp right away so a crash during this session still has a reference point.
		session.writeStamp(server);
		return session;
	}

	public void writeStamp(MinecraftServer server) {
		Path path = stampPath(server);
		try {
			Files.createDirectories(path.getParent());
			Files.writeString(path, System.currentTimeMillis() + "\n" + cumulativeTicks + "\n", StandardCharsets.UTF_8);
		} catch (IOException e) {
			TimePassMod.LOGGER.warn("Couldn't write last-session stamp", e);
		}
	}

	private static Path stampPath(MinecraftServer server) {
		return server.getSavePath(WorldSavePath.ROOT).resolve(STAMP_FILE);
	}

	public Set<Long> processedFor(String dimensionKey) {
		return processedChunks.computeIfAbsent(dimensionKey, k -> new HashSet<>());
	}
}
