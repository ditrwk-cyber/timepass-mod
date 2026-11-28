package com.dt.timepass;

import net.fabricmc.loader.api.FabricLoader;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;

/**
 * Tiny properties-file config at config/timepass.properties.
 */
public class TimePassConfig {
	/** 1.0 = away time passes at normal speed (1 real second = 20 ticks). 0.5 = half speed, etc. */
	public double speedMultiplier = 1.0;
	/** Cap on how much away time counts, in hours. 0 = no cap. */
	public double maxAwayHours = 0;
	/** Ignore absences shorter than this many seconds (so quick restarts don't jump time). */
	public long minAwaySeconds = 60;
	/** Also clear the weather when time skips. */
	public boolean clearWeather = false;
	/** Tell players how much time passed when they join. */
	public boolean announce = true;

	/** Babies grow up, breeding cooldowns run out, love mode expires. */
	public boolean catchUpAnimals = true;
	/** Crops, saplings, cane, cactus, kelp, etc. get the random ticks they missed. */
	public boolean catchUpCrops = true;
	/** Furnaces, smokers, blast furnaces and brewing stands keep working. */
	public boolean catchUpMachines = true;

	public static TimePassConfig load() {
		TimePassConfig cfg = new TimePassConfig();
		Path path = FabricLoader.getInstance().getConfigDir().resolve("timepass.properties");
		Properties props = new Properties();

		if (Files.exists(path)) {
			try (InputStream in = Files.newInputStream(path)) {
				props.load(in);
			} catch (IOException e) {
				TimePassMod.LOGGER.warn("Couldn't read config, using defaults", e);
			}
		}

		cfg.speedMultiplier = parseDouble(props, "speedMultiplier", cfg.speedMultiplier);
		cfg.maxAwayHours = parseDouble(props, "maxAwayHours", cfg.maxAwayHours);
		cfg.minAwaySeconds = (long) parseDouble(props, "minAwaySeconds", cfg.minAwaySeconds);
		cfg.clearWeather = parseBool(props, "clearWeather", cfg.clearWeather);
		cfg.announce = parseBool(props, "announce", cfg.announce);
		cfg.catchUpAnimals = parseBool(props, "catchUpAnimals", cfg.catchUpAnimals);
		cfg.catchUpCrops = parseBool(props, "catchUpCrops", cfg.catchUpCrops);
		cfg.catchUpMachines = parseBool(props, "catchUpMachines", cfg.catchUpMachines);

		// Write it back so the file always exists and shows every option.
		Properties out = new Properties();
		out.setProperty("speedMultiplier", String.valueOf(cfg.speedMultiplier));
		out.setProperty("maxAwayHours", String.valueOf(cfg.maxAwayHours));
		out.setProperty("minAwaySeconds", String.valueOf(cfg.minAwaySeconds));
		out.setProperty("clearWeather", String.valueOf(cfg.clearWeather));
		out.setProperty("announce", String.valueOf(cfg.announce));
		out.setProperty("catchUpAnimals", String.valueOf(cfg.catchUpAnimals));
		out.setProperty("catchUpCrops", String.valueOf(cfg.catchUpCrops));
		out.setProperty("catchUpMachines", String.valueOf(cfg.catchUpMachines));
		try (OutputStream os = Files.newOutputStream(path)) {
			out.store(os, "Time Pass config. maxAwayHours=0 means no cap.");
		} catch (IOException e) {
			TimePassMod.LOGGER.warn("Couldn't write config", e);
		}

		return cfg;
	}

	private static double parseDouble(Properties p, String key, double fallback) {
		try {
			return Double.parseDouble(p.getProperty(key, String.valueOf(fallback)).trim());
		} catch (NumberFormatException e) {
			return fallback;
		}
	}

	private static boolean parseBool(Properties p, String key, boolean fallback) {
		return Boolean.parseBoolean(p.getProperty(key, String.valueOf(fallback)).trim());
	}
}
