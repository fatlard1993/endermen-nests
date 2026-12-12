# Development

For what the mod is and how it plays, see [README.md](README.md).

## Building and testing

```
./gradlew build
mc-test --full endermen-nests
```

Compiles against Pandorical's working tree as a subproject. The client gametests (`src/gametest`) run their bodies only at `-Ptest.level=full`; `-Ppictures` retakes the readme's screenshots through `Showcase`. `generate_textures.py` draws the icon from vanilla's textures. Version targets live in `gradle.properties`.

## Installing

Server-side, alongside Pandorical. A resident is sent to every client as a plain enderman, and bartering is items on the ground. [Loot Ender](https://github.com/fatlard1993/loot-ender) is a `suggests`, never a dependency.

## How it works

### The nests (`nest/`)

Two structures, `den` and `warren`, both of the type `ender_nest` (`NestStructure`), in the biome tag `has_structure/ender_nest` (End highlands and midlands, so never the main island). Their structure sets space dens 20 chunks apart (separation 9) and warrens 48 (separation 20), about one warren for every 5.8 dens, each kept 3 chunks from End cities by an exclusion zone.

`NestStructure.findGenerationPoint` takes the chunk's middle as the floor's centre, at the top of the island there, and turns it down if that top is below y 45 or if the island's top under any column of the footprint is more than 5 below the floor. A nest's foundation reaches 8 blocks down, so every column stands on land. Fewer samples are not enough: five a chamber, its middle and the four ends of its radius, passed a den with a corner out over a 15-block drop between two of them. A site that fails stops at its first low column, so only a nest that is placed pays for the whole footprint.

The whole nest is one `NestPiece`, which saves only its kind, origin and seed and rebuilds its `NestLayout` from them. The layout decides everything without the chunk's random: each choice is `roll(x, y, z, salt)`, a SplitMix hash of the seed and the block, so each chunk builds its share of the same nest. Chambers are domes, ellipsoids cut at the floor, with a block-thick shell (`Cell.SHELL`) round a room (`ROOM`). The main chamber's doorway and the tunnels to side chambers are `PASSAGE`, carved through whatever shells they cross. A warren's side chambers are centred `radius + 4 - 1` from the main one's, so their shells overlap it and a room always wins over a shell. Every block of it but the stash barrels is in `#minecraft:enderman_holdable`: walls from `Stolen.wall`, floor and foundation from `Stolen.floor`, sand and gravel swapped for coarse dirt wherever the layout has no wall or floor under them, so a roof never falls in. Outside tops get a flower 30% of the time, where it can grow. Kept things (`Stolen.kept`: flowers, mushrooms, fungus, pumpkins, melons, clay) go on the room's floor beside a wall, never beside a passage or a stash, a plant only where it survives and a pumpkin otherwise.

Stash barrels carry their loot table unrolled (`setLootTable` with a hashed seed), which Loot Ender treats as its own. The tables are under `data/endermen-nests-justfatlard/loot_table/chests/`.

### The hoard (`HoardWatch`)

Fabric's `UseBlockCallback` and `PlayerBlockBreakEvents.BEFORE`, for any block entity that is a `Container`. It is a hoard when a living `Resident` has its home within `NEST_REACH` (16). If any such resident is within `SIGHT` (32) of the player with a line of sight, and the player is a valid enemy and not wearing a gaze disguise (`LivingEntity.PLAYER_NOT_WEARING_DISGUISE_ITEM`, the carved pumpkin), every one of them `angerAt`s the player: target, persistent anger target, and the enderman's own anger timer. Ownership is by residents, not by the structure manager, so it holds for nests that tests build directly and ends when the household is gone.

### The residents (`resident/`)

`Resident` extends `Enderman` and adds no synced data, so Pandorical draws it as the enderman (`vanillaFallback()`, no skin). `registerGoals` drops vanilla's `EndermanTakeBlockGoal` and `EndermanLeaveBlockGoal` by class name and adds:

- `HoldStillWhileExamining` (1) and `TakeOffering` (3): bartering, below.
- `BringHome` (5): carries a fetched block to `placing` and sets it there once within 3.5 blocks, blinking beside the spot if it cannot walk there in 10 seconds.
- `GoHome` (6): back toward home past `HOME_RANGE` (10), by teleport past `TELEPORT_HOME` (32) or when stuck. `setHomeTo` holds its random strolls to the same radius.

**Trips.** `customServerAiStep` counts ticks at home with no target, nothing being examined and nothing to place, while `mobGriefing` is on. At `TRIP_INTERVAL` (12000) times 75 to 125% it teleports away for 3 to 10 seconds, then teleports home holding a `Stolen.wall` block (holdable, like the rest of the nest) and picks a spot from `growthSpot`: air in the layout's `growth` band (up to `GROWTH`, 2 blocks, outside the first walls, nothing in front of the doorway), resting on a sturdy face or against one over solid ground, lowest first. It counts only while the entity ticks, which is only while somebody is near. `useTripInterval` sets it for the test. A resident from a spawn egg has no nest and makes no trips.

**Bartering.** `Resident.judge` sorts a thrown stack: not a `BlockItem` is `IGNORE`; in `#endermen-nests-justfatlard:refused` (TNT, wither rose), an `EntityBlock`, or with a door's or bed's half property, `REFUSE`; in `#endermen-nests-justfatlard:coveted`, `COVET`, checked first so a coveted block may be any shape or hold a block entity; in `#minecraft:enderman_holdable`, `KEEP`; otherwise a full collision cube is `PAY` and anything else `REFUSE`. `TakeOffering` (3) looks every 10 ticks for an `ItemEntity` within `BARTER_REACH` (10) that `wants` accepts: not `IGNORE`, its owner a player (so not a block dropped from a broken wall, nor one a resident threw), and not a player it is after. Within 2.5 blocks a refused stack is thrown back whole, a copy of the stack with its components. Otherwise it splits off one, carries it and examines it for `EXAMINE` (50) ticks, held still by `HoldStillWhileExamining` (1). Then `decide` either pays, rolling `gameplay/barter` (a `minecraft:barter` table, rolled as the piglins' is) toward the player and dropping the block; or for `COVET` pays from `gameplay/coveted_barter` and keeps the block, for `spotFor` to set in the treasure pile: the three by three about the main chamber's centre, two high, clear of the stashes, on the floor or on another coveted block, and on the walls once that is full. A resident holding something coveted makes no trips, and looks for a spot every five seconds until it has one; or keeps it and, with `mobGriefing` on and a nest, sends it to a growth spot where the block can survive. Being set on somebody mid-examination ends the deal unpaid. Home, nest and trip state are saved; an examination in progress is not.

### Sounds

Data only, played by Pandorical's ambience on its clients: `ambience/nest_murmur.json` (enderman ambient, low, while `approach` a nest and not yet inside one) and `ambience/nest_rummage.json` (gravel and grass steps inside one), both through the structure tag `nests`, and the first-entry motifs `composed/motif/den.json` and `warren.json`.
