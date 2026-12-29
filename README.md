# Cobble & Crown Core
Cobble & Crown Core is the mod behind the **Cobble & Crown** modpack for Minecraft 1.21.1 (NeoForge). It joins Cobblemon and Create into one adventure: grow crops, put your Pokémon to work, earn coins, and explore caves full of secrets.

- **Farm and trade.** Water your crops, let your Pokémon harvest, mine and make power, and sell what you make.
- **Earn badges.** Open a dungeon gate and take on 18 trials, one for each type, with puzzles, parkour, monsters and trainers. Every new badge raises your level cap, up to the final Masters trial.
- **Fight bosses.** With the Masters Badge, 19 boss dungeons open up.
- **Call legendaries.** Gather offerings and summon them at a huge altar. A smaller altar helps with any other Pokémon that won't spawn.

It is made for the Cobble & Crown modpack. It needs Cobblemon and Create, and many items and dungeons use the pack's other mods.

## What it adds
- The Legendary Altar: 88 legendaries and the 3 Galarian birds, each with its own summon item and offerings, and a screen that shows the costs.
- The Pity Altar: the first stage of every other Pokémon, with a choice of form, paid for with the souls of Pokémon you defeat.
- Pokémon jobs: workers that farm, mine, craft, make power and stand guard.
- Crop watering, an economy with coins, a selling bin with changing prices, a market stall run by the Smith and a board that asks for Pokémon, dungeon gates that lead into cave systems with fights, Unown puzzles and a boss each, boss essences and flight rules.
- Trials: 18 badge dungeons, one for each type, and the Trial of the Untouched Heart. Badges raise the level cap (`badges.json`). The battles need Radical Cobblemon Trainers API.
- Every dungeon mixes at least two puzzles, two fights, two parkour rooms and (in trials) two trainers in random order, up to 13 rooms, with a warden or boss at the end. One of the fights is about surviving for two and a half minutes, and a finished parkour room gets a bridge (`dungeons.json`).
- 95 monsters, five for each type with powers of their own, 19 wardens, and 58 trainers who each have their own look.
- A story to find in the dungeons: books in side caves, and lost letters behind marked walls that add to the vault (`lore.json`).
- Speed fixes for Cobblemon's name tag check, the F3 screen and far signs, pots and spawners, and Voxy's start (`performance.json`).

Everything can be changed in `config/cobblecrown/`. Use `/cobblecrown reload` afterwards.

## Building
The build compiles against the pack's own mods, so it needs a folder with them. Set `pack_mods` in `gradle.properties`
(default: `../minecraft/mods`). Java 21 is required.

- Build: `./gradlew build`. The jar is in `build/libs`. Close the game before you replace the jar in `mods`.
- Default settings: `src/main/resources/defaults`. They are copied to `config/cobblecrown` when missing.
- Recipe conversions of other mods stay in the pack's `kubejs` folder.
