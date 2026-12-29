# Utility Tools (Java Mod — GitHub Actions Build)

Compiled Java version of **Utility Tools** (`author: Tinn`, `version: 1.0`, `java: true`, `minGameVersion: 146`) with native-speed **1:1 exact tile-resolution `PATH`** for single-player, multiplayer, Serpulo, and Erekir (ported from MindustryTool's `ClientPathfinder.java`).

## What's included
- **Exact 1:1 Multiplayer & Single-player `PATH`:**
  - Uses native `Vars.pathfinder.getField(...)` in SP/host.
  - Uses exact 1:1 `ClientPathfinder` (`Vars.pathfinder.get(x, y)` + `Pathfinder.costTypes`) in multiplayer clients.
  - Draws wave spawn paths (collinear-compressed), live ground/hover/legs/naval unit paths, flying straight-to-core lines, commanded unit lines + dots, and enemy factory rally targets (`b.commandPos`).
  - **Crux rule:** When playing on `crux`, hides flow-fields and uncommanded unit lines—shows only straight lines + dots to command targets and enemy factory targets.
  - Invalidates client flow-fields immediately on `BlockBuildEndEvent` and `TileChangeEvent`.
- **Automatic Android `.jar` build via GitHub Actions** (`.github/workflows/build.yml`).

## How to build on Android (no PC needed)
1. Create a new repository on GitHub (for example `utility-tools-java`).
2. Extract this zip and upload **all files and folders** (make sure the hidden `.github/workflows/build.yml` file is included) to the repository.
3. Open the **Actions** tab on GitHub and wait ~2 minutes for **Build Utility Tools Mod** to finish with a green checkmark.
4. Click the finished workflow run and download the **UtilityTools** artifact zip.
5. Extract `UtilityTools.jar` and import it into Mindustry (**Mods -> Import Mod**).
