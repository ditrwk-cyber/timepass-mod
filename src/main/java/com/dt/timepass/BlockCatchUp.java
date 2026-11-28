package com.dt.timepass;

import net.minecraft.block.AbstractFurnaceBlock;
import net.minecraft.block.AbstractPlantStemBlock;
import net.minecraft.block.BambooBlock;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.CactusBlock;
import net.minecraft.block.CocoaBlock;
import net.minecraft.block.CropBlock;
import net.minecraft.block.NetherWartBlock;
import net.minecraft.block.PitcherCropBlock;
import net.minecraft.block.SaplingBlock;
import net.minecraft.block.StemBlock;
import net.minecraft.block.SugarCaneBlock;
import net.minecraft.block.SweetBerryBushBlock;
import net.minecraft.block.entity.AbstractFurnaceBlockEntity;
import net.minecraft.block.entity.BlockEntity;
import net.minecraft.block.entity.BrewingStandBlockEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.random.Random;
import net.minecraft.world.GameRules;
import net.minecraft.world.chunk.ChunkSection;
import net.minecraft.world.chunk.WorldChunk;

import java.util.ArrayList;
import java.util.List;

/**
 * Fast-forwards things that normally only advance while their chunk is loaded:
 * furnaces / brewing stands (by running their real tick method) and plants (by giving them the
 * random ticks they would have received).
 */
public final class BlockCatchUp {
	/** Upper bound on furnace ticks simulated per furnace (about 28 hours of burning). */
	private static final long MAX_FURNACE_TICKS = 2_000_000L;
	/** A brewing stand finishes a brew in 400 ticks, so there is no reason to simulate more. */
	private static final long MAX_BREWING_TICKS = 450L;
	/** Upper bound on random ticks given to a single plant. */
	private static final int MAX_RANDOM_TICKS_PER_BLOCK = 1500;

	private BlockCatchUp() {}

	public static void run(ServerWorld world, WorldChunk chunk, long ticks, TimePassConfig config) {
		if (ticks <= 0) {
			return;
		}
		if (config.catchUpMachines) {
			catchUpMachines(world, chunk, ticks);
		}
		if (config.catchUpCrops) {
			catchUpPlants(world, chunk, ticks);
		}
	}

	// ---------------------------------------------------------------- machines

	private static void catchUpMachines(ServerWorld world, WorldChunk chunk, long ticks) {
		List<BlockEntity> blockEntities = new ArrayList<>(chunk.getBlockEntities().values());
		for (BlockEntity be : blockEntities) {
			try {
				if (be instanceof AbstractFurnaceBlockEntity furnace) {
					fastForwardFurnace(world, furnace, ticks);
				} else if (be instanceof BrewingStandBlockEntity stand) {
					fastForwardBrewingStand(world, stand, ticks);
				}
			} catch (RuntimeException e) {
				TimePassMod.LOGGER.warn("Couldn't fast-forward block entity at {}", be.getPos(), e);
			}
		}
	}

	private static void fastForwardFurnace(ServerWorld world, AbstractFurnaceBlockEntity furnace, long ticks) {
		BlockPos pos = furnace.getPos();
		long limit = Math.min(ticks, MAX_FURNACE_TICKS);

		for (long i = 0; i < limit; i++) {
			if (furnace.isRemoved()) {
				return;
			}
			BlockState state = world.getBlockState(pos);
			if (!(state.getBlock() instanceof AbstractFurnaceBlock)) {
				return;
			}

			AbstractFurnaceBlockEntity.tick(world, pos, state, furnace);

			// Once the furnace is no longer lit it has nothing left to burn or cook, so stop.
			BlockState after = world.getBlockState(pos);
			if (!(after.getBlock() instanceof AbstractFurnaceBlock) || !after.get(AbstractFurnaceBlock.LIT)) {
				return;
			}
		}
	}

	private static void fastForwardBrewingStand(ServerWorld world, BrewingStandBlockEntity stand, long ticks) {
		BlockPos pos = stand.getPos();
		long limit = Math.min(ticks, MAX_BREWING_TICKS);

		for (long i = 0; i < limit; i++) {
			if (stand.isRemoved()) {
				return;
			}
			BlockState state = world.getBlockState(pos);
			if (!state.isOf(net.minecraft.block.Blocks.BREWING_STAND)) {
				return;
			}
			BrewingStandBlockEntity.tick(world, pos, state, stand);
		}
	}

	// ------------------------------------------------------------------ plants

	private static void catchUpPlants(ServerWorld world, WorldChunk chunk, long ticks) {
		int randomTickSpeed = world.getGameRules().getInt(GameRules.RANDOM_TICK_SPEED);
		if (randomTickSpeed <= 0) {
			return;
		}

		// Every block gets randomTickSpeed random ticks per game tick, spread over 4096 positions per section.
		double meanTicksPerBlock = ticks * (double) randomTickSpeed / 4096.0;
		Random random = world.getRandom();

		List<BlockPos> targets = collectPlants(chunk);
		for (BlockPos pos : targets) {
			BlockState first = world.getBlockState(pos);
			Block block = first.getBlock();
			int count = sampleCount(random, meanTicksPerBlock);

			for (int i = 0; i < count; i++) {
				BlockState state = world.getBlockState(pos);
				if (!state.isOf(block) || !state.hasRandomTicks()) {
					break;
				}
				if (state.getBlock() instanceof CropBlock crop && crop.isMature(state)) {
					break;
				}
				state.randomTick(world, pos, random);
			}
		}
	}

	private static List<BlockPos> collectPlants(WorldChunk chunk) {
		List<BlockPos> result = new ArrayList<>();
		ChunkSection[] sections = chunk.getSectionArray();
		int startX = chunk.getPos().getStartX();
		int startZ = chunk.getPos().getStartZ();
		int bottomSection = chunk.getBottomSectionCoord();

		for (int i = 0; i < sections.length; i++) {
			ChunkSection section = sections[i];
			if (section == null || section.isEmpty() || !section.hasRandomTicks()) {
				continue;
			}
			int baseY = (bottomSection + i) << 4;
			for (int y = 0; y < 16; y++) {
				for (int z = 0; z < 16; z++) {
					for (int x = 0; x < 16; x++) {
						BlockState state = section.getBlockState(x, y, z);
						if (state.hasRandomTicks() && isCatchUpPlant(state.getBlock())) {
							result.add(new BlockPos(startX + x, baseY + y, startZ + z));
						}
					}
				}
			}
		}
		return result;
	}

	/** Only things that grow. Random ticks also drive fire, leaf decay, ice, etc.; we leave those alone. */
	private static boolean isCatchUpPlant(Block block) {
		return block instanceof CropBlock          // wheat, carrots, potatoes, beetroots, torchflower
				|| block instanceof StemBlock       // pumpkin / melon stems
				|| block instanceof SaplingBlock
				|| block instanceof NetherWartBlock
				|| block instanceof CocoaBlock
				|| block instanceof SweetBerryBushBlock
				|| block instanceof SugarCaneBlock
				|| block instanceof CactusBlock
				|| block instanceof BambooBlock
				|| block instanceof AbstractPlantStemBlock // kelp, vines
				|| block instanceof PitcherCropBlock;
	}

	/** Roughly Binomial(ticks, p) without looping over every tick. */
	private static int sampleCount(Random random, double mean) {
		if (mean <= 0) {
			return 0;
		}
		int k;
		if (mean < 30) {
			// Poisson via Knuth
			double limit = Math.exp(-mean);
			double p = 1.0;
			int n = 0;
			do {
				n++;
				p *= random.nextDouble();
			} while (p > limit);
			k = n - 1;
		} else {
			k = (int) Math.round(mean + random.nextGaussian() * Math.sqrt(mean));
		}
		return Math.max(0, Math.min(k, MAX_RANDOM_TICKS_PER_BLOCK));
	}
}
