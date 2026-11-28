# Time Pass (Fabric, Minecraft 1.21.1)

While you're not playing, the world keeps going. When you load back in, the clock jumps forward by
however long you were gone, and mobs, crops and furnaces catch up too.

## What catches up
- **Clock**: overworld time of day advances by `away seconds x 20 ticks x speedMultiplier`
  (a day is 20 real minutes, so 8 hours away is about 24 game days).
- **Animals and villagers**: baby cows (and every other baby passive mob) grow up, breeding
  cooldowns run out, and love mode expires. Breed your cows, log off, come back to adults.
- **Plants**: wheat, carrots, potatoes, beetroot, nether wart, cocoa, sweet berries, melon/pumpkin
  stems, saplings, sugar cane, cactus, bamboo, kelp and vines get the random ticks they missed.
- **Machines**: furnaces, blast furnaces, smokers and brewing stands keep cooking/brewing with the
  fuel and items they had.

## How it works
- Every minute while the world is open (and on exit) a real-world timestamp is written to
  `<world>/timepass_last_session.txt`, so even a crash leaves an accurate "last seen".
- On start-up the away time is worked out before any chunks load.
- Each passive mob carries a tag like `timepass_123456` (the world's running total of offline ticks
  when it was last loaded). When it loads again, the difference is exactly the time it missed, even
  if it sat in a chunk you didn't visit for several sessions. Mobs with no tag (new spawns, or mobs
  from before you installed the mod) just get tagged, never fast-forwarded, so newborn calves can't
  skip ahead. You can see the tag with `/tag @e[type=cow,limit=1] list`.
- Plants and machines are caught up a couple of chunks at a time around each player, nearest first,
  right after you load in (a few seconds), so there's no big lag spike.

## Build
Needs JDK 21.

    gradle wrapper --gradle-version 8.10.2   (one time, if you don't have the wrapper)
    ./gradlew build

The jar lands in `build/libs/timepass-1.0.0.jar`. Put it in your `mods` folder with Fabric Loader
0.16+ and Fabric API for 1.21.1.

## Config (`config/timepass.properties`, created on first launch)
| Key | Default | What it does |
|---|---|---|
| speedMultiplier | 1.0 | 1.0 = real-time pace. 0.5 = half pace, 2.0 = double. Applies to everything. |
| maxAwayHours | 0 | Cap on counted away time. 0 = no cap. |
| minAwaySeconds | 60 | Ignore absences shorter than this. |
| clearWeather | false | Clear weather when time skips. |
| announce | true | Chat message on join. |
| catchUpAnimals | true | Grow babies, expire cooldowns. |
| catchUpCrops | true | Give plants their missed random ticks. |
| catchUpMachines | true | Fast-forward furnaces and brewing stands. |

## Known limits
- Animals don't breed *while you're offline*. Breed them before you leave; the babies grow up.
- Plants are caught up under the lighting at the moment you load in. Crops need light to grow, so
  loading in at night means less growth than a full day would give. Loading in during the day is best.
- Plants and machines only catch up for the most recent absence, and only in chunks that load this
  session. A farm you didn't visit for several sessions gets just the latest one. (Mobs do track
  every missed session.)
- Chickens don't lay eggs while you're away, and turtle/frog/sniffer eggs don't hatch. Mobs don't
  move or fight, hoppers/redstone don't run, and nothing despawns.
- If `doDaylightCycle` is off, the clock isn't moved (mobs/plants/machines still catch up).
- Works in singleplayer and on dedicated servers (on a server, it's time since the server last ran).
