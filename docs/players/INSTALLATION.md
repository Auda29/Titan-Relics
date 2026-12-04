# Installation and support

## Pick the right files

Download one player JAR from the
[published Beta 7 release](https://github.com/Auda29/Titan-Relics/releases/tag/v1.0.0-beta.7).
Match both the Minecraft version and loader; Fabric and NeoForge JARs are separate.
Use the release's `SHA256SUMS.txt` if you need to verify a download.
Builds from the current source are named `titan-relics-<version>+mc<minecraft>.jar`
on Fabric and add `-neoforge` before `.jar` on NeoForge. Their mod ID is `titan_relics`.
The [repository](https://github.com/Auda29/Titan-Relics), beta release and
issue tracker are public. Submitting an issue requires a GitHub account.

These are the repository's pinned/tested dependency versions, not a claim that
every newer version works. Dependencies are not bundled.

| Game | Loader baseline | Java | Required dependencies |
|---|---|---|---|
| 1.21.1 | Fabric Loader 0.19.5 | 21+ | Fabric API 0.116.17+1.21.1; Lithostitched 1.8.0–1.8.1 (`1.8.x`) Fabric 1.21/1.21.1 |
| 26.2 | Fabric Loader 0.19.5 | 25+ | Fabric API 0.161.0+26.2; Lithostitched 1.8.0 Fabric 26.2 |
| 1.21.1 | NeoForge 21.1.256 | 21+ | Lithostitched 1.8.0–1.8.1 (`1.8.x`) NeoForge 1.21/1.21.1 |
| 26.2 | NeoForge 26.2.0.88 | 25+ | Lithostitched 1.8.0 NeoForge 26.2 |
| 1.21.11 | Fabric Loader 0.19.5 | 21+ | Fabric API 0.141.6+1.21.11; Lithostitched 1.7.2 Fabric 21.11 |
| 1.21.11 | NeoForge 21.11.48 | 21+ | Lithostitched 1.7.2 NeoForge 21.11 |
| 26.3 | Fabric Loader 0.19.5 | 25+ | Fabric API 0.165.2+26.3; Lithostitched 2.0.6 Fabric 26.3 |
| 26.3 | NeoForge 26.3.0.101 | 25+ | Lithostitched 2.0.6 NeoForge 26.3 |

Dependency projects: [Fabric API](https://modrinth.com/mod/fabric-api),
[Lithostitched](https://modrinth.com/mod/lithostitched). Select their matching
game/loader files. Fabric API is only required on Fabric. Mod Menu is optional
on Fabric; biome, terrain, shader and LOD mods are optional.

1. Install the selected game version and loader in your launcher.
2. Exit Minecraft. Put the matching Titan Relics JAR and dependencies into that
   profile's `mods/` directory. Remove the previous Titan Relics JAR when updating.
3. For multiplayer, install the matching mod/dependencies on the server and
   each client. Client rendering add-ons do not automatically belong on a server.
4. Start Minecraft and check that the loader recognizes the mod. Create a new
   Overworld with structure generation enabled for the complete current selection.
5. Set your preset under **Create World → World → Relic generation**, then create
   the world. Continue with the [player guide](PLAYER_GUIDE.md).

Use player JARs, never development checks, validation mods or sources archives.
There is no universal JAR for both loaders or both game versions.

## Updating and existing worlds

Back up the world and its mod/configuration setup before changing them. Update
within the same supported game/loader target. Downgrading a 26.2 save to 1.21.1
and cross-loader save conversion are not supported migration paths.

Create a new world when moving from a published Beta 1–7 build to a build
with the `titan_relics` mod ID. Keep the original mod setup for Beta 1–7 saves.
When using the same namespace, existing worlds retain their saved relic
selection, distribution settings and unique Colossus destination/search progress,
including in unexplored chunks.
New defaults do not rewrite them. Old relics and finite shared containers or
archaeology are not moved, refilled or regenerated for later players.

Changing biome mods, datapacks or mod lists can change the environment recorded
by a frozen relic plan. Beta 7 can suspend new relic planning and preserve an
incompatible or damaged journal while ordinary chunks continue to generate.
Check the server log or run `/titanrelicsdistribution status` in a renamed build
for details. Restore the original mod setup and keep the saved plan.

## Known limits

- The beta's [compatibility notes](../technical/MOD_COMPATIBILITY.md)
  list exact tested modpacks and versions. They do not certify every dependency
  update, seed, shader, pack configuration or NeoForge variant of a Fabric pack.
- DH 3.3.3 `FEATURES` can omit relic starts in distant generation.
  `INTERNAL_SERVER` passed for new distant generation. Changing modes has not
  been established as a repair for old incomplete LOD caches.
- Voxy World Gen V2 2.4.3 requires client LWJGL in the tested setup and fails on
  a dedicated server even without Relic. Keep that add-on out of that server setup.
- Relic raises measured process memory. High-radius Voxy generation and long-term
  FPS/memory behavior remain unverified; there is no general performance guarantee.
- 1.21.1 uses ferns and ordinary reward chests where 26.2 blocks are unavailable.
- Natural travel effort and the everyday value/cost of rewards await the user's
  full Survival playthrough. No maximum travel distance is promised.

## Reporting a problem

Use the [bug report form](https://github.com/Auda29/Titan-Relics/issues/new?template=bug_report.yml).
Supply the complete Relic filename/version, Minecraft version, loader/version,
Java version, operating system and relevant mod versions. Explain what you did,
what you expected, what happened and whether it repeats after a restart.

Attach `logs/latest.log` from immediately after the failure. For a crash, also
attach the relevant `crash-reports/crash-*.txt` if one exists. For multiplayer,
include server logs and the affected client log. A screenshot alone usually
cannot explain a crash or world-load rejection.

For generation/map problems include the seed, dimension, coordinates, preset,
biome settings and whether the world predates the update. Say whether the area
was normally generated or prepared by DH/Voxy. For performance reports include
heap allocation, view/simulation distances, LOD generator settings and the action
being measured. Only claim a minimal-setup reproduction if you actually tested it.

Review attachments before posting publicly. Remove access tokens, server
addresses you want to keep private, chat and identifying local paths as needed,
while retaining the error message and stack trace. Never upload account files.
If the issue tracker already contains the same failure on the same version,
add your evidence there.
