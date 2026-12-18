# Screenshot Journal

A lightweight, client-side-only Fabric mod for Minecraft Java Edition that turns your screenshots into an organized, searchable local journal with world, biome, and coordinate metadata.

## Features
- **Automatic Screenshot Capture:** Detects vanilla `F2` screenshots and records world name, dimension, biome, coordinates, rotation, game time, weather, and Minecraft version at capture time.
- **100% Local & Private:** Never uploads images or metadata. Original screenshots in `screenshots/` are never modified, renamed, moved, or deleted. Raw multiplayer server addresses are disabled by default.
- **Custom Dark Gallery (`G`):** Browse screenshots in Grid or List mode with fast thumbnail caching, search, sorting, filters, descriptions, tags, favorites, and a full-resolution zoomable detail viewer.
- **Timeline & Locations:** Browse screenshots chronologically or grouped automatically by nearby world coordinates.
- **Existing Screenshot Indexing:** Safely indexes existing screenshots in your `screenshots/` folder without fabricating missing location metadata.

## Compatibility
- **Minecraft:** `26.1.x`, `26.2`, `26.3` (single universal JAR)
- **Mod Loader:** Fabric Loader `>=0.18.0` + Fabric API
- **Java:** Java `25` or newer

## Building from Source
```bash
./gradlew build
```
The compiled universal JAR will be located in `build/libs/`.

## License
Licensed under the [MIT License](LICENSE).
