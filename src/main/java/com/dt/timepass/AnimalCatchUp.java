package com.dt.timepass;

import net.minecraft.entity.Entity;
import net.minecraft.entity.passive.AnimalEntity;
import net.minecraft.entity.passive.PassiveEntity;

import java.util.ArrayList;
import java.util.List;

/**
 * Ages baby animals / villagers and runs down breeding cooldowns for time the world was closed.
 *
 * Each passive mob carries a command tag "timepass_<N>", where N is the world's cumulative offline-tick
 * counter the last time that mob was loaded. When the mob loads again, the difference between the world's
 * counter and its tag is exactly how much offline time it missed (this also covers mobs that sat in
 * chunks you didn't visit for several sessions). Mobs with no tag (new spawns, or mobs from before the
 * mod was installed) are just tagged, never fast-forwarded, so a newborn calf can't skip ahead.
 */
public final class AnimalCatchUp {
	private static final String TAG_PREFIX = "timepass_";
	/** Love mode lasts 600 ticks in vanilla. */
	private static final long LOVE_TICKS = 600;

	private AnimalCatchUp() {}

	public static void apply(Entity entity, Session session) {
		if (!(entity instanceof PassiveEntity passive)) {
			return;
		}

		List<String> oldTags = new ArrayList<>();
		long mark = -1;
		for (String tag : new ArrayList<>(entity.getCommandTags())) {
			if (tag.startsWith(TAG_PREFIX)) {
				oldTags.add(tag);
				try {
					mark = Math.max(mark, Long.parseLong(tag.substring(TAG_PREFIX.length())));
				} catch (NumberFormatException ignored) {
					// malformed tag, will be replaced below
				}
			}
		}

		if (mark == session.cumulativeTicks && oldTags.size() == 1) {
			return; // already up to date
		}

		for (String tag : oldTags) {
			entity.removeCommandTag(tag);
		}
		entity.addCommandTag(TAG_PREFIX + session.cumulativeTicks);

		if (mark < 0) {
			return; // first time we've seen this mob: tag it, don't fast-forward it
		}

		long missed = session.cumulativeTicks - mark;
		if (missed <= 0) {
			return;
		}

		// breedingAge: negative = baby (counts up to 0), positive = breeding cooldown (counts down to 0).
		int age = passive.getBreedingAge();
		if (age < 0) {
			passive.setBreedingAge((int) Math.min(0L, age + Math.min(missed, Integer.MAX_VALUE)));
		} else if (age > 0) {
			passive.setBreedingAge((int) Math.max(0L, age - Math.min(missed, Integer.MAX_VALUE)));
		}

		if (passive instanceof AnimalEntity animal && missed >= LOVE_TICKS && animal.isInLove()) {
			animal.resetLoveTicks();
		}
	}
}
