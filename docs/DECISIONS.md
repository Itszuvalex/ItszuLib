# Port decisions

Each entry: context, options, trade-offs, recommendation, and status. **BLOCKING** entries shape large amounts of work and wait for the maintainer.

---

## D1. Language: Kotlin with Kotlin for Forge — DECIDED

**Context.** The mod was Scala 2.11 on Forge 1.7.10's built-in Scala language adapter. NeoForge has no Scala adapter for 26.1, and the maintainer ruled Scala out: "if NeoForge supports Kotlin, port to Kotlin; otherwise port to Java."

**Evidence that Kotlin works on NeoForge 26.1.2.112 / Java 25 (checked 2026-09-30):**
- Adapter: **Kotlin for Forge (KFF)**, `thedarkcolour:kotlinforforge-neoforge`, latest **6.3.0** (published 2026-06-28, Maven `https://thedarkcolour.github.io/KotlinForForge/`, branch `6.x`). Its `kffmod` metadata declares `minecraft` `[1.21.9,26.3)`, so 26.1.2 is in range. It bundles Kotlin stdlib/reflect **2.4.0**, coroutines 1.11.0 and serialization 1.11.0 as jar-in-jar.
- Smoke test (scratch project in `%TEMP%\kffprobe`, a NeoForge 26.1.2 build plus the Kotlin JVM plugin 2.4.0 and KFF 6.3.0, `modLoader="kotlinforforge"`): a Kotlin `object` annotated `@Mod` registering a game test through `DeferredRegister` + `RegisterGameTestsEvent`.
  - `./gradlew build runGameTestServer`: BUILD SUCCESSFUL, "All 2 required tests passed" (`kffprobe:kotlin_smoke` + vanilla's built-in one).
  - Negative check: making the Kotlin test call `fail("deliberate")` made `runGameTestServer` exit 1 with `kffprobe:kotlin_smoke failed ... deliberate`. So the Kotlin mod really loads and its tests run.
- The same setup now builds this repo (commit `30ecc56`).

**Decision.** Kotlin 2.4.0 (JVM toolchain 25) with KFF 6.3.0 as a required dependency (`modLoader="kotlinforforge"`, `loaderVersion="[6.3,)"`). Players need the Kotlin for Forge mod installed alongside ItszuLib.

## D2. Source branch: GitLab `develop-1.12.2-types` — DECIDED (changed 2026-09-30)

**First choice (superseded).** The port started from GitHub `develop` (2016-03-20, Minecraft 1.7.10), the newest branch
on GitHub: `develop-refactoring` pointed at the same commit, `develop-customrender`/`develop-network` were older side
branches and `master` only added README edits.

**Why it changed.** The maintainer pointed out that GitHub is a stale mirror and the real history is on GitLab, where
the newest branch is `develop-1.12.2-types` (2020-11-03, Minecraft 1.12.2, ~266 Scala files).

**What that changes.** Not the framework: B1 already replaced the legacy API with a fragment/module framework whose
fragments descend from this same 1.12.2 code's "modules". So:

- `neoforge-26.1` records `gitlab/develop-1.12.2-types` as an ancestor with `git merge -s ours` (e08a911). The tree is
  unchanged; history now shows where the code comes from, and later merges from that branch would be no-ops.
- The 1.12.2 features the framework lacks (fluid storage, multiblocks, menu sync, sided connections, ...) are ported on
  top in the framework's style. The list is [PORTING.md, 1.12.2 features](PORTING.md#1122-features-to-port).

## D3. Mod id, package, version, license — DECIDED (non-blocking)

- Mod id `itszulib` (NeoForge requires lowercase; the 1.7.10 id was `ItszuLib`). Package stays `com.itszuvalex.itszulib`.
- Version `0.2.0` (the last published line was `0.1.0-x`); Maven coordinates `com.itszuvalex.itszulib:itszulib`.
- License `GPL-2.0-or-later`, from the repo's `LICENSE` (GPL v2) and the "version 2 or later" source headers.
- Dropped the dead Artifactory publishing, CircleCI and GitLab CI configs. `maven-publish` to `./repo` stays.

## D4. How mods consume ItszuLib — DECIDED (non-blocking)

The coordinates are `com.itszuvalex.itszulib:itszulib:<version>`. A mod developed alongside a local checkout can use
it as a Gradle composite build (`includeBuild('../ItszuLib')`), which Gradle substitutes for that dependency, so
ItszuLib changes are picked up without publishing. Alternatives: `mavenLocal()` (a publish step after every change)
or a published Maven repo (none exists yet). Under a composite build, ItszuLib's dev-only content and game tests also
load in the consuming mod's dev runs.

## D5. Legacy sources — DECIDED (non-blocking)

Scala sources stay in `src/main/scala` / `src/test/scala` as reference while porting (not compiled, since the Scala plugin is not applied) and are deleted area by area as the Kotlin replacement lands, so `git log` shows each area's old and new form.

## D6. Menus keep vanilla slots — DECIDED (maintainer, 2026-10-01)

1.12.2 dropped vanilla `Slot` syncing in favour of its own `ISync` slots (`SyncItemStorageItemStack`,
`MessageIItemStackSyncClick`). 26.1 menus keep vanilla `Slot`s over `WrapperContainerIItemStorage`: vanilla already
syncs slot contents, handles every click type and drag, and works with recipe viewers. The `ISync` idea is kept for
values that are not slots (power, progress, fluids, side configuration): `MenuCore.addSync` with a `StreamCodec`,
sent by one payload.

Implemented in F5 (`menu/MenuCore`, `MenuSync`, `MenuSyncPayload`). 1.12.2 screens used `SyncItemStorageItemStack`
for every slot; on 26.1 those are plain `StorageSlot`/`OutputSlot`s.

The maintainer confirmed vanilla slots on 2026-10-01. What 1.12.2's synced slots offered over vanilla: clicks went
through the `IItemStorage` API, so storages that return copies from `get` worked, and slots were not tied to the
menu's fixed slot list (scrolling or paged views, slots larger than an item's stack size). The first is now covered on
vanilla slots: `StorageSlot` honours `canInsert` (REVIEW R17) and `MenuCore` writes changed slots back (R18). Paged
views or oversized slots would need a dedicated slot or widget type; nothing uses them yet.

## D7. Menu actions go through one payload to the open menu — DECIDED (non-blocking)

1.12.2 mods had one message per control (`MessageSidedInventoryConfigChange`, `...IOChange` and similar), each naming a block by position and applied by the server without checking that the sender had that block's
menu open or was near it. 26.1 has one `MenuActionPayload(containerId, action, data)`: the server routes it only to the
sender's open `MenuCore` with that container id, and only while `stillValid(player)`; the menu decides what the action
means. Vanilla's `ServerboundContainerButtonClickPacket` does the same for a single int; the payload adds `data`.

## D8. Framework hooks added for F6 and F9 — DECIDED (non-blocking)

Two generic hooks were needed so fragments can react to the world without each block class forwarding calls:

- `IBlockEntityBlockEventHandler.onLoad(level, pos)` and `onNeighborChanged(level, pos)` (default no-ops), forwarded by
  `BlockEntityFragmentCollection`; `BlockEntityCore.onLoad()` (NeoForge's deferred load hook) and
  `EntityBlockCore.neighborChanged` call them. 26.1's `neighborChanged` no longer says which neighbour changed, so the
  hook has no neighbour position.
- `EntityBlockCore.useWithoutItem` opens the `Modules.MENU` host the block entity exposes on the clicked face.

## D9. Wires reconcile their faces on load — DECIDED (non-blocking)

1.12.2 wires trusted their saved connection flags on load and only checked neighbours when placed or when a neighbour
changed. `FragNetworkedWire` checks every face whose neighbour is loaded on load too (faces towards unloaded chunks keep
their flag and are joined when the neighbour loads). This fixes stale connections to blocks removed while the chunk was
unloaded, at the cost of up to six neighbour lookups per wire per load.

## D10. Teams and per-team data — DECIDED (maintainer, 2026-10-01)

Research (and any other per-team data a mod registers) belongs to teams. Every player is always in exactly one team;
a new player gets a solo team they own. Joining is by invite and accept and merges the joiner's data into the team
(research: union); leaving or being removed gives the player a solo team with a copy; disbanding gives every member a
copy. Roles: one owner, who created the team and alone promotes or demotes officers; officers, who invite and remove
anyone but the owner; members. A basic first version, to be refined later.

Default until decided: the owner cannot leave a shared team without handing ownership to another member first.
Invites do not expire.

Persistence deliberately avoids vanilla `SavedData`, whose load path replaces unreadable data with a fresh, empty
instance that is later saved over the file. `TeamStore` decodes strictly, falls back to a backup, refuses to save when
neither file reads, and writes through a verified temporary file and an atomic move (see `team/TeamStore.kt`).

**Addendum (maintainer, 2026-10-02): membership events.** Mods need to react when players change team (a machine that
works for its owner's team, a claim that should follow its owner). After any change to `ItszuLib.TEAMS`, each player
whose team differs gets a `TeamMembershipChangedEvent` on the game bus: joining, leaving, removal, each member of a
disbanded team, and a new player's first solo team (`from` null). It is posted after the change, so team data has been
merged (joining) or copied (leaving). The diff is `TeamState.membershipChanges(old, new)`, testable without a game.

## D11. Multiblocks: controller-less, with home-held state — DECIDED (maintainer, 2026-10-02)

The 1.12.2 port kept multiblock state on a controller block; a part in another chunk lost its state, menu and
capabilities while the controller's chunk was unloaded (REVIEW O3). The maintainer chose controller-less multiblocks
with shared state designed on top, replacing the 1.12.2
system (`MultiBlockInfo`, `IBlockPattern`/`BlockPatternStatic`, `MultiblockStatic`, `FragMultiBlockInfo`,
`FragMultiblockState`, `MultiblockUtils`).

The base model: shapes of offset -> role (`MultiblockShape`), members that save their own membership
(`IMultiblockMember`, `FragMultiblockPart`), formation driven by members loading, a structure id minted once, and break
policies (`DISSOLVE`, `DESTROY_ALL`). On top of it:

- **Home slot.** Every shape has a slot at (0,0,0), its home. A stateful shape's `IMultiblockState` lives on the home
  member and is saved with its chunk. A level-wide store was considered and rejected: it would keep every structure's
  data in memory whenever the level is loaded, so large multiblocks would bloat the whole level (maintainer).
- **Home chunk ticket.** While a stateful structure has a member outside the home chunk whose own chunk ticks, the
  manager keeps the home chunk loaded, not ticking, with an `itszulib:multiblock` ticket (radius 0, 60-tick timeout,
  refreshed every 20 ticks). When the player leaves, members stop ticking, the ticket lapses and the home chunk unloads
  normally. Only ticking chunks refresh it, so two structures cannot keep each other's chunks loaded; a structure
  within one chunk never takes one. A member in another chunk sees no state for the moment the home chunk takes to
  load.
- **Verification.** A member that loads remembering a structure is checked against the home member once the home
  position is loaded; if the home member left (the structure broke or was disbanded while this member was unloaded),
  the member leaves. This closes the gap where a `DISSOLVE` break went unseen by unloaded members, without keeping a record of
  structures.
- **Explicit formation.** `MultiblockManager.form(level, shape, anchor)` forms at a given anchor, and members with
  `autoForm = false` only join that way (for structures built by an item or a process rather than by placing blocks).
  `disband` ends a structure without break effects (no `onBreak`, nothing destroyed), e.g. before replacing its
  blocks.
- **Break hook.** `IMultiblockState.onBreak(level, anchor, brokenAt)` runs once when a member's removal breaks the
  structure, so the state drops its contents.
- **Ticking.** `FragMultiblockTickable` runs the structure once per game tick from whichever member ticks first.
- **Menus and sync.** Membership is synced to clients (DESCRIPTION scope). `FragMenu(..., multiblock = part)` opens on
  any formed member, over the shared state; client side each part keeps a scratch copy of the state for menus to sync
  into.

Dropped: pattern rotation (register one shape per orientation if needed).

## D12. Screens built from components, with side configuration and energy defaults — DECIDED (maintainer, 2026-10-02)

A consumer mod built a 3D side configuration view (the machine and its neighbours, rotated by dragging, faces clicked
to configure, after Ender IO). The maintainer asked for it in ItszuLib, not as a fixed screen but as components that
show or hide behind buttons, with sensible defaults for item, fluid and energy handling (energy through ItszuLib
batteries or NeoForge's energy handler, though no consumer uses it yet).

- **Screens.** `client/screen/ComponentScreen` is an `AbstractContainerScreen` made of `ScreenComponent`s: components
  placed in the image (`addComponent`) and `SidePanel`s toggled by tab buttons on the image's right edge, one open at a
  time (`togglePanel`; widgets are rebuilt so a closed panel's buttons go away). Components keep their state across
  re-inits, may add vanilla widgets, take mouse input before the screen, and draw in the background pass. Clicks on
  the open panel or the tabs do not count as outside the screen. Default look: `ScreenStyle` (plain grey panel, slot
  frames); `extractPanel` replaces it. Default components: `EnergyGauge` (over an `EnergyView`), `FluidGauge`,
  `ProgressBar`, `Label`.
- **3D blocks in a screen.** `client/scene`: `BlockSceneRenderState`/`BlockSceneRenderer`, a NeoForge
  picture-in-picture element drawing blocks from their models plus flat face overlays (registered by
  `client/ItszuLibClient`, on every client); `BlockSceneGeometry` (view space, picking, pure math, unit tested);
  `BlockSceneView` (drag to rotate, press without a drag is a click). Blocks drawn only by block entity renderers show
  as faint boxes.
- **Side configuration.** `MenuCore.enableSideConfig(be, modes)` keeps the `SideConfigMode`s the block entity has
  (default `SideConfigModes.ITEM`, `FLUID`, `ENERGY`, each a configuration module plus a `SideConfigCycler`: `IO`,
  `STORAGE` or `IO_THEN_STORAGE`) and handles `MenuCore.ACTION_SIDE_CONFIG`. ItszuLib's own actions use negative ids,
  routed by `MenuCore.dispatchAction` before `handleAction`. `ComponentScreen` adds `SideConfigPanel` (the 3D view,
  faces shaded by automatic IO, a mode button) as a default panel whenever the menu has side configuration.
- **Energy parity.** `SidedEnergyStorageConfiguration`, `Modules.ENERGY_STORAGE` and `ENERGY_STORAGE_CONFIGURABLE`,
  `FragEnergyStorage` + `addEnergyStorage` (the battery per side and NeoForge's energy capability), `FragEnergyAutoIO`.
  Menus sync energy into an `EnergyView` with `syncEnergy` (a battery) or `syncEnergyHandler` (a NeoForge handler).

Recipe viewers draw beside the screen too: JEI's ingredient list covered the side panel, so its faces could not be
clicked. `ComponentScreen.extraAreas()` reports the tab column and the open panel, and an optional JEI plugin
(`compat/jei/ItszuLibJeiPlugin`, compiled against JEI's API only and loaded only when JEI is installed) hands them to
JEI for every `ComponentScreen`, so JEI keeps clear of them.

**Addendum (maintainer, 2026-12-31): a scrolling selector.** `SelectorList` picks one of any number of `SelectorEntry`s
(name, second line, tooltip, picture): a column of themed buttons that scrolls by wheel, scrollbar or arrow keys once there
are more entries than rows. For pictures of blocks that are not in the world, `BlockSceneBlock.of` takes a state with
`BlockSceneBlock.nowhere(level)` as its position and the sides its neighbours hide, and `BlockSceneGeometry.fitScale` sizes
a box to an area.

The dev machine uses all of it (`DevScreen`: tank and energy gauges, the "IO" tab). Not done: textured styles.

**Addendum (maintainer, 2026-10-03): layout helpers.** Screens no longer have to hand-place every coordinate
(`client/screen/Layout.kt`):

- `Row`, `Column` and `Grid` are components holding components: they lay their children out (gap, alignment; a grid in
  equal cells, children centred), pass drawing and input on, and take their size from their children. Hidden children
  take no space. `Spacer` is empty space.
- `addComponent(component, Anchor.X, dx, dy, inContent)` anchors a component in the image or in `contentArea()` (inside
  the border, between the title and the inventory label); margins move inwards from the anchored edges.
- Sizes are worked out each time the screen inits: `ScreenComponent.measure(host)` runs before placement (`Label`
  measures its text unless given a `fixedWidth`; containers measure their children), then `init` once, so children add
  their widgets once.
- The arithmetic is `LayoutMath` (pure, unit tested). Slots stay where menus put them (both sides must agree).

**Addendum (maintainer, 2026-10-02): multiblocks in the side configuration view.** A member of a formed multiblock
showed only its own block, so configuring a structure meant opening each member's screen. Now the menu's side
configuration covers the structure: `MenuSideConfig.members()` is the block entity plus the other loaded members with
the same structure id, `ACTION_SIDE_CONFIG` data carries the member's offset from the menu's block (6 bits per axis,
signed; data without one means the menu's own block, as before), and the server refuses offsets that are not a
member. `SideConfigPanel` draws the whole structure, centred and scaled to fit however it is turned, with every
member's outer faces shaded by its own configuration; faces between members are not drawn (multiblock configurations
lock them). Neighbours outside the structure are not shown in this view. The dev multiblock's menu has it (game test
`multiblock_side_config_reaches_every_member`).

## D13. Tech trees: datapack technologies, team research with progress — DECIDED (maintainer, 2026-10-02)

The maintainer asked for the 1.7.10 Femtocraft tech tree (technologies with prerequisites, a research screen laid out
as a layered graph) in ItszuLib, noting the layout may change. Its 61 technologies stay Femtocraft content; ItszuLib
keeps only the mechanism.

- **Definitions.** Technologies are entries of the synced datapack registry `itszulib:technology`
  (`data/<ns>/itszulib/technology/*.json`, `research/Technology.kt`): tree, prerequisites, cost, icon, optional name,
  description, position, `hidden`, `unlocked_by_default`. A registry (loaded at world load, synced to clients, ids
  shared) rather than a reloadable resource listener, so a `/reload` cannot change what a team can research mid-game.
  Mistakes (unknown prerequisites, cycles) are logged at server start (`Technologies.problems()`), not fatal.
- **Research belongs to teams** (D10), not players: a solo player's team is theirs alone, and joining shares research.
  `Research` team data gained `progress` (partial progress per technology; positive, never for an unlocked id). Its
  codec still reads the old list-only form, so saves from before progress load. Merging keeps the larger progress.
- **Rules** (`research/TechTree.kt`, pure `Technologies`): researched (stored, or `unlocked_by_default`); available
  (every prerequisite researched); locked (shown, not available); hidden (`hidden` and not available). The
  1.7.10 "discovered" state is replaced by available/locked, so locked technologies show what is coming unless hidden.
- **Progress.** What produces it is the mod's choice. `TechTree.addProgress(server, team, id, amount)` takes only what
  the cost still needs (returned, so a machine keeps the rest), unlocks at the cost and posts
  `TechnologyResearchedEvent`; `TechTree.unlock` forces. Every change syncs the team, so mods add progress in batches.
  Gating: `TechTree.isResearched(player, id)` on either side (the client reads its synced team).
- **Layout** (`research/TechTreeLayout.kt`): the 1.7.10 layered layout, reimplemented: columns by longest prerequisite
  path (left to right), waypoints on links that skip columns, barycentre ordering sweeps keeping the fewest crossings
  (the 1.7.10 code hill-climbed with an O(n⁴) crossing count), then rows pulled towards neighbours with a minimum gap.
  A technology's `position` overrides it, which leaves room for a different layout later.
- **Screen.** `client/screen/TechTreeView`, a `ScreenComponent`: icons framed by state, progress bars, links, tooltips
  (name, description, progress, missing prerequisites), drag or scroll to pan, click to select (`onSelect`). Mods put
  it in their own screens; there is no standalone research screen or item.
- **Commands.** `/itszulib research unlock <player> <id>` and `progress <player> <id> <amount>` (operators).
- **Dev data.** Test technologies ship in the jar but load only in dev, through the load condition
  `itszulib:dev_environment` (`util/DevEnvironmentCondition.kt`, registered in production so the files are skipped
  there rather than failing).

Not done: research screens beyond the component.

**Addendum (maintainer, 2026-10-02): costs beyond one number, and rewards.**

- A technology may also need `resources` (named amounts the mod produces, such as computation; `TechTree.addResource`)
  and `items` to hand in (NeoForge `SizedIngredient`s; `TechTree.deliver` takes them from any `IItemStack`s and
  `deliverFrom` from vanilla stacks, a player's inventory or a machine's slots). The rule is pure
  (`Technologies.deliver`): a plain ingredient matches by item id through the `IItemStack` seam, so it is unit tested
  without a game; custom ingredients go through the vanilla stack. It unlocks when its progress, every resource and every item are complete,
  whichever contribution completes it. `Technologies.remaining` says what is left. Progress on these is kept per
  requirement in `Research.requirements` (merged by the larger amount, like progress); the codec reads saves without it.
- `rewards` (`ItemStackTemplate`s: item stacks cannot be decoded while datapack registries load) go to every member of
  the team once: at unlock to those online, otherwise when they log in, and to players joining the team later
  (`TechTree.claimRewards`). Claims are recorded per player in `Research.claimed`; they travel with the player
  (joining unions them, leaving copies them), so moving between teams does not pay out twice. Rewards are items only;
  mods do anything else from `TechnologyResearchedEvent`.
- `TechTreeView` lists resources and items with what is in, and the rewards. Commands:
  `/itszulib research resource <player> <id> <resource> <amount>` and `deliver <player> <id>` (from the player's
  inventory). Resource names translate as `research_resource.<namespace>.<path>`.

**Addendum (maintainer, 2026-10-02): a team research queue.** A mod asked for one shared research focus per team that
every research machine works on, chosen from anywhere, instead of each machine keeping its own choice. That is generic,
so it lives here:

- `Research` gained `queue`: technologies to research next, in order (no duplicates, nothing unlocked). Unlocking takes
  a technology off it; merging puts the team's queue first, then the joiner's additions; the codec reads saves without
  one.
- `Technologies.pathTo(id, research)` is what getting `id` takes (unresearched prerequisites, each after its own, then
  `id`; empty if unreachable). `TechTree.queue(server, team, id)` appends that path, so queueing a far technology
  queues its prerequisites first. `TechTree.unqueue` removes a technology and the queued ones that need it.
- `Technologies.focus(tree, research)` / `TechTree.focus(server, team, tree)` is the first queued technology of a tree
  the team can research now: what a machine should work on. A queue can span trees; each tree has its own focus.
- `TechTreeView` shows queue places as badges and in tooltips, and takes right-clicks (`onAlternate`), so a screen can
  queue on click and unqueue on right-click.
- Commands: `/itszulib research queue|unqueue <player> <id>`.

## D14. Crash-safe server data stores, generalised from teams — DECIDED (maintainer, 2026-10-02)

Teams were persisted by `TeamStore` rather than vanilla `SavedData` (D10), and other server data (saved places,
registries of things in the world) needs the same protection. The mechanism is now generic (`store/`):

- `SafeStore<T>(file, format)`: one immutable value in one file, with a `StoreFormat<T>` (empty value, encode,
  strict decode). Backup fallback, the unreadable file moved aside, refusal to save for the session when neither file
  reads, and temp-file + read-back + atomic-move saves, exactly as teams had.
- `StoreManager<T>`: the value's one place of change: `change { old -> new }` on the server thread (an exception
  changes nothing), change listeners, dirty tracking, `save`.
- `ServerStores.register(id, manager, format)`: loads at server start from `<world>/data/<namespace>/<path>`, saves
  with the overworld, saves and unloads at server stop.

`TeamStore` is now a `SafeStore<TeamState>` (its format repairs what `TeamState.repaired` can), `TeamManager` a
`StoreManager<TeamState>`, registered as `itszulib:teams.dat`; the file and its behaviour are unchanged.

## D15. Producer/consumer distribution over networks — DECIDED (maintainer, 2026-10-02)

Several systems move an amount between producers, storage and consumers over a network each tick (power over
conduits, and later computation over cables). This is energy-style distribution, not the task/worker matching some
mods build. ItszuLib now has one resource-agnostic algorithm for it (`core/Distribution.kt`):

- `Distributable` (max, amount, room, per-tick `transferMax`, add, remove) and `DistributableBattery` for an
  `IBattery`.
- `DistributionAlgorithm(producers, storage, consumers).distribute()`: producers (then storage) give to consumers
  (then storage), within transfer limits; producers with the least room give first, consumers with the least fill
  first; surplus fills storage, shortfall drains it. Each step removes from the source only what the sink accepted.
- `DistributingTileNetwork`: a `TileNetwork` that distributes over its participants at the end of every tick. Nodes
  that are `IDistributionNode`s bring `DistributionParticipant(key, role, resource)`s; a key takes part once, so a
  block (or multiblock) reached through several nodes is not counted twice. `lastResult` keeps what moved.

Not done: per-connection throughput caps (every participant has its own transfer limit; the network has none).

**Addendum (2026-10-02): priority.** `Distributable.priority` (default 0) orders participants within a role before
the usual order: higher gives (or takes) first. Computation uses it to spend the most efficient computers first; it
also suits renewable generators before fuel burners.

---

## D16. Screen themes, grain and slot looks — DECIDED (maintainer, 2026-10-02)

The maintainer asked for screens that are not only vanilla grey: a dark mode like the old Femtocraft GUIs, as a theme
system that mods and others can extend; the old GUIs' faint per-pixel grain, as a toggle; and slots that always show
where items go, since generated screens draw no art.

- **Themes** (`client/screen/ScreenTheme.kt`): a `ScreenTheme` is a palette (panel and its bevel and outline, slot
  face and inset edges, output ring, gauge frame and well, text and muted text, progress, energy) plus grain
  strength. Built in: `itszulib:light` (vanilla's grey with its bevel and inset slots) and `itszulib:dark` (sampled
  from the old Femtocraft art: panel `#1E1E1E`, `#3E4040` bevel, slots `#292929` inset `#0F0F0F`/`#3E4040`).
- **Defining themes.** Mods and resource packs add JSON files at `assets/<namespace>/itszulib/themes/<path>.json`
  (id `<namespace>:<path>`, reloaded with resources): `parent` (default `itszulib:light`; may be another file),
  `colors` (any of `panel`, `panel_light`, `panel_dark`, `outline`, `slot`, `slot_shadow`, `slot_light`,
  `slot_output`, `frame`, `well`, `text`, `text_muted`, `progress`, `energy`, `button`, `button_hover`, as `#RRGGBB` or `#AARRGGBB`; unknown
  names are an error) and `grain`. A file may replace a theme of the same id, built-ins included. Code can
  `ScreenThemes.register`. Parent cycles and unknown parents are logged and the theme skipped.
- **Choosing.** Each `ComponentScreen` kind has a default (`defaultTheme()`, `itszulib:light` unless overridden). The
  client config (`config/itszulib-client.toml`, editable from the Mods screen) can force one theme for every screen
  (`theme`) and turn grain off (`grain`); both apply live. Components draw through `ScreenStyle`, which the screen
  points at its theme before drawing, so existing components follow it; `Label`, `ProgressBar` and `EnergyGauge` use
  the theme's colours unless given one.
- **Grain** (`ScreenGrain`): per-pixel value noise like the old GUIs' (most pixels a shade lighter or darker, about
  one in 160 a stronger speck), as a 128x128 tile drawn white or black with alpha, tiled over panels at the theme's
  strength, so it changes value but not hue.
- **Slots.** Every slot is drawn as an inset. Take-only slots (`OutputSlot`, or any slot whose `SlotLook.isOutput`)
  get a ring in the theme's output colour, drawn under all insets so neighbouring outputs share one outline. A slot
  may give a hint (`SlotLook.hint()`; `addStorageSlots(..., hint = stack)`) shown faded while it is empty, to say
  what goes there. Screens with hand-drawn art can still call `extractSlots` for these.
- Title and inventory labels use the theme's text colour.
- **Side configuration background** (maintainer): the 3D side configuration view has its own background toggle (the
  "Bg" button beside the mode button), dark (the theme's well) or light, whichever shows the blocks better; it is
  remembered in the client config (`sideConfigLight`).

- **Buttons** (maintainer, 2026-10-02): side panel tabs and the side configuration buttons are `ThemedButton`s, drawn
  by `ScreenStyle.button` in the theme: raised in the theme's `button` colour, `button_hover` while hovered, pressed in
  (a slot's inset) while selected (the open panel's tab, the light background toggle), flat with muted text while
  inactive. Both colours are optional in code and JSON (they default to the panel and its light bevel). Mods use
  `ThemedButton` for their own buttons; a `SidePanel` may give an item `icon` for its tab instead of a label.
- **Accents** (maintainer, 2026-10-02): a `ThemedButton` (and a `SidePanel` tab) may name an accent that tints its
  face, so the same kind of button looks the same on every screen: `ButtonAccents.IO` (blue; the side configuration
  tab has it), `UPGRADE` (green), `DANGER` (red), `INFO` (amber). Themes recolour or add accents (`accents` in a theme
  file, a map of name to colour, merged over the parent's); mods add their own names with defaults through
  `ButtonAccents.register`. The tint is stronger while hovered, faint while inactive, and laid over the inset while
  selected.

Not done: themes for screens other than `ComponentScreen`s.

## D17. Indexed storage, cross-storage indexes and storage terminals — DECIDED (maintainer, 2026-10-03)

The maintainer asked for storage that is "efficient and searchable": finding items across many storages without
scanning every slot, and multiblock storage screens that page and search, by several things.

- **Indexed storages** (`api/storage/IndexedStorages.kt`): `IndexedItemStorage`/`IndexedFluidStorage` wrap a storage
  and keep a `SlotIndex` (ids to sorted slot sets, the empty slots) current one slot at a time through every write
  (`setSlot` and `setSlotQuietly`, so the NeoForge adapters' transactional writes keep it right too). The index is by
  item id only; slots of one item with different components are told apart by a matcher when counting or
  extracting. A storage changed behind the wrapper's back needs `slotChanged`/`rebuild`; a size change rebuilds.
- **Indexes across storages**: `ItemStorageIndex`/`FluidStorageIndex` listen for ids appearing in and leaving each
  storage, so `storagesWith(id)` is a map lookup and a search asks only the storages that hold the id. Insertion
  prefers storages already holding the item.
- **Fill order hook**: `IndexedFluidStorage.fillOrder(resource)` (tanks holding the fluid, then empty ones) is open,
  so a storage can prefer some empty tanks, e.g. ones reserved for the fluid.
- **Search** (`StorageSearch`): space-separated terms, all of which must match, `-` negating; prefixes as JEI and AE2
  use them (`@` mod, `#` tooltip, `$` tag, `*` id), unprefixed terms in the chosen mode (default: name). Mod, tag
  and id terms depend on the item only and are checked against the index's item list before any slot is read.
- **Terminals** (`menu/StorageTerminal.kt`, `client/screen/StorageTerminalView.kt`): the server lists every kind of
  stack in the index with its total (only slots that hold something are read) and syncs the list while it changes
  (checked every 10 ticks and after each take or put); the **client** searches, sorts and pages it. Searching on the
  server was the first plan, but the server has no mod translations (names would be translation keys) and every
  keystroke would be a round trip; a list of kinds is small next to the slots behind it. Takes name an entry by its
  place in the synced list; ItszuLib's terminal action ids are -10 and -11.
- **Paging a slot storage**: `ItemStorageWindow` shows a page of a big storage as real slots, for screens that want
  vanilla slots rather than a terminal.

## D18. Resource filters: allow and deny lists — DECIDED (maintainer, 2026-10-03)

The maintainer asked for the allowlist/denylist logic a mod's logistics had grown to live in ItszuLib, for reuse.

- **`ResourceFilter<T>`** (`api/filter/ResourceFilter.kt`): an immutable list of `size` entries of a `FilterKind<T>`,
  a mode (`ALLOW`: only listed things pass; `DENY`: listed things are kept out) and whether entries must match data
  components (`matchComponents`, default true; off matches the thing alone). Nothing listed lets everything pass in
  either mode. `only()` names the things an allowlist lets through, so a lookup (e.g. `ItemStorageIndex.extract(filter,
  amount)`) asks for exactly those instead of scanning. `map` converts a filter to another kind. Saved with
  `ResourceFilter.codec(kind, size)` (`entries` only when one is set, `mode`, `match_components`).
- **`FilterKind<T>`**: how to tell things apart (`same`), make an entry (`entryOf`, one of it), read one from a held
  item (`fromHeld`: an empty hand clears, null means the held item names nothing), save and compare them. Built in
  (`FilterKinds`): `ITEM` (`ItemStack`; a click lists the held item), `FLUID` (`FluidStack`; a click lists the fluid
  in the held container) and `I_ITEM` (`IItemStack`, for storages and tests without a game). Mods add kinds for
  anything else they move.
- **Click to set** (as in AE2): `FilterActions` packs an action (set a cell, toggle the mode, toggle component
  matching) in `FilterActions.BITS` bits of a menu action's data; the menu applies it with the carried stack through
  `ResourceFilter.apply(action, held)`. The client part is `FilterRow` (`client/screen/FilterRow.kt`): an Allow/Deny
  button (IO and danger accents), an Exact/Any data button and a row of cells, with tooltips; it reads the filter every
  frame (null dims it) and calls back with the action to send. Item and fluid entries draw themselves; other kinds
  pass a drawer and a namer.

## B1. Shape of the ported ItszuLib API — DECIDED: a fragment/module framework (option 2)

**Context.** ItszuLib's 2015–16 API is built around mechanisms that no longer exist (`IInventory`/`ISidedInventory`, `IFluidHandler`, `IExtendedEntityProperties`, block metadata, `SimpleNetworkWrapper`, immediate-mode GL). Mods written against the old API have to be rewritten against whatever shape ItszuLib takes.

**Options.**

1. **Faithful port.** Keep ItszuLib's own API shape (class names, `TileEntityBase`/`TileContainer`, `IItemAccess`/`IItemCollectionAccess`, `@Saveable` reflection, trait mixins such as `TileInventory`/`TileFluidTank`), re-implemented on 26.1 mechanisms. Easiest mapping for old code; `IItemAccess` returning mutable backing stacks does not fit the transactional transfer API.
2. **A fragment/module framework.** Block entities composed of fragments exposing modules on `BlockEntityCore`, `IScopedSerialization` (LEVEL/DESCRIPTION/ITEM), `IItemStack`/`IItemStorage` with transfer-API wrappers, `IBattery`, networks; ItszuLib-specific parts (multiblocks, menus/screens, ...) on top. One coherent modern design; the largest departure from the original.
3. **Hybrid.** Keep the public shape where existing code leans on it (`TileEntityBase`-style bases, `@Saveable` fields, container bases, networks, `Loc4`) with modern implementations underneath (`Loc4` with a dimension `ResourceKey` and codec, `IItemStorage` + `ResourceHandler`/`EnergyHandler` adapters, Value I/O). No fragments.

**Recommendation was** option 3.

**Decision (maintainer, 2026-09-30): option 2.** ItszuLib is rewritten in Kotlin as a fragments/modules framework. The legacy 2016 ItszuLib APIs (`TileEntityBase`/`TileContainer`, `IItemAccess`, `@Saveable` reflection, trait mixins) are not ported.

- **Kotlin idioms:** lookups return nullable `T?`, collections of locations/nodes are `Sequence`s, simple accessors on `Loc4`, `IModule`, `Color` are properties; storage and battery classes are `open`. Registries use ItszuLib's namespace (`Components.FRAGMENT_DATA` = `itszulib:fragment_data`, `Modules.COLORABLE` = `itszulib:colorable`).
- **Details worth knowing:** `Loc4.distSqr` computes in doubles (int arithmetic overflows for coordinates about 46k apart; regression test `DistSqr_FarApartCoordinates_DoesNotOverflow`); `TileNetwork.clear()` also clears its location tracker; `TileNetworkNode` keeps its network in `currentNetwork` (a Kotlin property named `network` clashes with `getNetwork()`).

## D19. Network statistics and side panel building blocks — DECIDED (maintainer, 2026-10-03)

Machines show their network's statistics, and configuration that is not part of the main page, in side panel tabs
(`SidePanel`, next to the side configuration tab) rather than as text on the main page. ItszuLib provides the parts so
each mod's tabs look and work alike:

- `DistributionStatistics`: last tick's participants by role, produced and consumed, storage change and its average
  over 10 seconds, stored and capacity. Every `DistributingTileNetwork` records it (`statistics`); networks running
  `DistributionAlgorithm` themselves call `record`.
- `MenuCore.syncDistribution(statistics, nodes)` syncs it, with the network's block count, into a `DistributionView`.
- `TitledPanel`: the theme's panel with a title over one component, for a tab's content.
- `StatRow`: a muted label with a right-aligned value, for statistics.
- `ButtonComponent`: a `ThemedButton` that goes in layouts, its label and enabled state re-read every frame.
- `ButtonAccents.ENERGY` for energy and power network tabs and buttons.
- `RequirementSlot` (`MenuCore.addRequirementSlots`): a slot that collects one wanted stack and gives nothing back.
  The screen shows the wanted item faded while it is empty, with how many are still needed (red) as its stack size,
  then once met drops the slot's inset and shows the full amount (green); hovering an empty one shows the wanted
  item's tooltip. Clicking one that holds some, while carrying more, tops it up (vanilla only adds to slots it may
  take from). With nothing wanted the slot is inactive (hidden).
- `FragMenu` can take its title as a supplier, read when the menu opens.

Tabs stay added the existing way (`addPanel`, or `defaultPanels()` for every screen of a kind); no registry is needed
yet.

## D20. Break behaviour, and checks over everything a mod registers — DECIDED (maintainer, 2026-10-05)

The maintainer asked for plumbing so some block entities drop their contents into the world when broken, like a
vanilla chest, and others keep them until the block is placed again, like a shulker box; and for systematic checks
over a mod's registered content.

- **`BreakBehavior`** (`core/BreakBehavior.kt`): `DROP` (contents spill as item entities; items only), `KEEP` (contents
  travel on the dropped block item and are restored when it is placed) and `DISCARD` (lost). A fragment that holds
  contents implements `IBreakContents` (`breakBehavior`, `isContentEmpty()`): `FragItemStorage` (default `DROP` for
  storage it owns, `DISCARD` for views), `FragFluidStorage` and `FragEnergyStorage` (`KEEP` or `DISCARD`, default
  `DISCARD`), and `FragDropInventory` (`DROP`, or `DISCARD` with `shouldDrop = false`). Mods add their own contents the
  same way (Femtocraft's `FragNaniteTank`).
- **How `KEEP` works.** The storage fragment also saves in the ITEM scope, which `BlockEntityCore` already carried on the
  item as `itszulib:fragment_data` (`collectImplicitComponents`/`applyImplicitComponents`, so pick-block and loot
  `copy_components` work too). `EntityBlockCore.getDrops` puts that data on the block's own item whatever the loot
  table says, so a block cannot forget to; `BlockEntityCore.collectImplicitComponents` leaves it off when nothing is
  kept, so an empty block drops a plain item and stacks. Only a block broken so that it drops keeps its contents:
  creative breaking, replacing it, or `/setblock` lose them, as with a shulker box.
- **Per fragment, not per block.** A machine can keep its battery and drop its inputs. `BlockEntityCore.contentFragments()`
  and `keepsContents()` summarise it.
- **Multiblocks** keep their contents in shared state (`IMultiblockState.onBreak`), not here.

Checks (`verify/`, for a mod's own game tests; each returns readable problems, empty when sound, and each was shown to
fail when its rule was broken on purpose):

| Check | Finds |
|---|---|
| `ContentIntegrity` | blocks and items without blockstate or item definition, models, textures, translations or loot tables; block entity types without blocks, entity blocks without a type |
| `BlockEntityRoundTrip` | a block entity that cannot be saved and loaded (holding contents, `BlockEntityContents.fill`), or whose client copy differs from what the server sent |
| `BreakChecks` | contents that are dropped, kept or lost differently from what each fragment declares; items in an exposed item storage that no fragment drops, keeps or discards |
| `TickChecks` | a block entity that throws from its ticker, alone or beside chests; a battery out of range; contents that no longer save |
| `MenuChecks` | a click (left, right, shift, swap, throw, double) on any slot of any menu that makes items appear or vanish |
| `CapabilityChecks` | a module that is not reachable as its NeoForge capability (a block entity type never registered with `ModuleCapabilities`), a storage module without its handler |
| `Reachability` | pure: what can be obtained from base items through producers (recipes from `recipeProducers`, machines, drops); a mod collects its own producers |

`BlockEntityContents` fills and measures what a block entity holds (items, fluids, energy; mods add a `Probe`). It
needs `IBreakContents` fragments to find contents, so contents held outside a fragment of that kind are not checked.
`ContentBlockItem` is a block item whose tooltip shows what its block keeps, used out of capacity (`IBreakContents.describe`).
The dev content has a chest (`DROP`) and a keeper (`KEEP`: items, fluid, energy) to exercise the plumbing, with game tests for
what drops, what the tooltip says, and placing the dropped item with a player.

**Addendum: wrenches (maintainer, 2026-10-05).** `ItszuLibTags.WRENCHES` (`itszulib:wrenches`): a sneaking player using
an item in the tag on an `EntityBlockCore` block breaks it at once, as if mined (`destroyBlock` with drops: kept
contents on the item, a multiblock drops as it does when broken, whatever the tool rules or mining time). Mods add
their wrench to the tag in their own data. The dev content has a `dev_wrench` and a game test.

## D21. Channels — DECIDED (maintainer, 2026-10-05)

Channels are named, per resource, so blocks can send and receive a resource (power, items, fluid, nanites, anything a
mod names with an id) between them without being connected. This is the framework only (`channel/`, `MenuChannels`,
`ChannelPanel`); the blocks that move resources over channels come later. The logistics chips do not use it: the point
of the conduit is to do the transfer, and conduit-wide channels are left for later.

- **Whose.** A channel is a player's (`ChannelScope.PLAYER`: only they see, use and delete it) or a team's
  (`TEAM`: any member may see, use, make and delete it). Team channels belong to the team's id and go when the team
  does (`ChannelState.withoutTeamsNotIn`, on every team change); leaving a team does not take them along, joining does not
  bring the old solo team's.
- **Identity.** Names are unique per owner, scope and resource (ignoring case; 1-32 characters, no control
  characters), and blocks join **by name** (maintainer, 2026-10-05, replacing a first version that joined by id): a channel
  that is deleted and made again under the same name takes its blocks back, so an accidental delete can be undone and a
  naming pattern can join blocks as they load and unload. Each channel still has a UUID, for requests from a screen.
- **Binding.** A block's join is `ChannelBinding(player, scope, name)` (`FragChannel`, one per resource it offers, saved
  with it, module `Modules.CHANNELS` = `IChannelHost`). It reaches the channel of that name among the player's own
  channels, or among the channels of the team the player is in now (`ChannelState.resolve`); if there is none (deleted, or
  the player left the team that had it) the block has no channel (`IChannelHost.channel` is null) and moves nothing. The
  binding is kept, not cleared: the block joins again when a channel of that name appears, loaded or not, and the screen
  shows it as waiting. Because a team binding follows the player's current team, a player who joins another team that
  has a channel of the same name reaches that one.
- **Counts.** `ChannelUsers` keeps the loaded blocks that are joined (server side), so a screen shows how many loaded
  blocks are on each channel. Blocks register when added to a level (`rehydrateFrags`; `onLoad` is not called for a block
  placed at runtime) and leave when removed or unloaded.
- **Data.** `ChannelState` is an immutable value with the rules (pure, unit-tested); the server's copy is
  `ItszuLib.CHANNELS` (`ChannelManager`, a `StoreManager`), saved by `ChannelStore` (`<world>/data/itszulib/channels.dat`,
  strict decoding like the team data) and wired by `ChannelEvents`. `ChannelResources` names the kinds of resource for
  screens.
- **Menu.** `MenuCore.enableChannels(host)` adds a channel tab beside the screen (`ChannelPanel`, a default panel like the
  IO tab). The server holds what is being looked at (resource, scope), checks every request and syncs a `ChannelView`
  (resources, channels with counts, what the block is on now, the last refusal); the screen draws it and sends requests:
  select (a channel id, or empty to leave), delete, create (a name; the block joins the new channel), resource and
  scope. Text goes in the new `MenuTextActionPayload` (the payload version is now 2). Deleting asks first: the panel says
  whether loaded blocks are using the channel and how many, and that they will have no channel until one of that name is
  made again.
- The dev channel block (`dev_channel`, power and items) exercises it; six game tests cover making, joining and counting,
  deleting and making it again, team changes and disbanding, permissions, saving and loading, and the view. The panel itself has not been
  looked at in a client.

## D22. Any tree in the tech tree's view — DECIDED (maintainer, 2026-10-07)

Mods have trees that are not research (a player's skills or talents) and want them drawn like the tech tree. The tech
tree view's drawing and input (frames by state, icons, progress, badges, links, pan, select) and its layout did not
depend on technologies, only the node looks and tooltips did, so they are split out:

- `TechTreeLayout.layoutGraph(prerequisites, fixed)` lays out any graph; `layout(technologies)` is that graph of their
  prerequisites and positions.
- `NodeTreeView` draws a `NodeTreeModel` (a layout, a `NodeLook` per node: icon, `NodeState` done/available/locked,
  progress, badge, or null to hide it; tooltips). `recentre()` reopens it on its selection, for views that switch
  trees.
- `TechTreeView` is a `NodeTreeView` over a tech tree (`TechTreeView.model(tree, research)`), with the same
  constructor and behaviour as before.
- A node's `glow` and the model's `rimGlow` pulse a colour (`Pulse`) around a node or the view's rim: something is about to
  happen there (asked for by the maintainer, 2026-12-31). The frame keeps its state's colour.
- An `expandable` view has a button in its corner that lets it fill the screen's inside, and puts it back (asked for by the
  maintainer, 2026-12-31). `ComponentScreen.toggleExpanded` does this for any placed component: the others and the slots
  are hidden meanwhile, on the client only, and side panels stay.

## D23. Colour effects and the colour tab — DECIDED (maintainer's request, 2026-12-02; details proposed)

The maintainer wants colourable blocks to work like small RGB lights, set from a side tab next to IO and power: a
solid colour, a pulse (black to the colour and back) or a fade between two colours, an adjustable cycle length, a colour
picker, and the block's own colour (a mod's crystal, say) as a choice.

- `ColorEffect` (`api/color/`) is the pure rule: a `ColorMode` (`SOLID`, `PULSE`, `FADE`), two opaque colours each
  either chosen or taken from the block's source, and a period in ticks (half a second to five minutes; screens step
  through `ColorEffect.PERIODS`). `colorAt(time, source)` eases with a cosine; time is the level's game time, so blocks
  with the same period run in step. Null when a source colour is wanted and there is none. Unit tested, with `Hsv`.
- `FragColorEffect(source, sourceName)` is the block's colour (`Modules.COLORABLE`, an `IColorEffectHost`), saved and
  synced as `effect` but not kept on the block's item (that would make every broken machine drop an item with data).
  Without a source every colour is chosen and the tab hides the source buttons. Its colour is `missing` (by default
  `Color.TRANSPARENT`) when the source is missing, so tints can fall back to their default.
- Block tints are baked into chunk meshes. Added with `addColorEffect`, the fragment ticks on the client and asks for
  its section to be rebuilt when its colour changes, ten times a second while animated and twice a second otherwise.
  That is a section rebuild per animated section, ten times a second: fine for a room of machines, and the reason a
  smooth effect on many blocks should be drawn by a block entity renderer from `colorAt(time + partialTick)` instead.
- `MenuCore.enableColorEffect { host }` syncs a `ColorEffectView` and takes five actions (mode, first, second, source
  flags, period; ids -20 to -24). `ComponentScreen` adds `ColorEffectPanel` as the "Col" tab (accent `color`): mode
  buttons, a running preview, colour 1 and 2 with swatches, chosen or from the source, a saturation and brightness
  square with a hue bar and a hex box, and the cycle length. A picked colour is sent when the click or drag ends.
- Tested in `DevMenuGameTests` (`color_effect_menu_sets_saves_and_syncs`, on the dev machine, whose "source" is a fixed
  colour).
- Scenes (`BlockSceneBlock`, the side configuration panel's 3D view) draw block models only. A mod that draws part
  of a block with a renderer (a light layer, say) adds it with `BlockSceneBlock.registerExtra(block) { level, pos,
  state -> BlockSceneExtra(parts, tints) }` (2026-12-02).

## D24. Data registries, matchers, area sweeps and team knowledge — PROPOSED details (maintainer's request, 2026-12-30)

Femtocraft's hives (its DECISIONS D29) need several pieces that are not about hives, so they are here:

- `DataRegistry` (`api/data/`): technologies and Femtocraft's talents repeated the same code (register a synced datapack
  registry, build a rules object per registry, log its problems at server start). Technologies now use it. Rules are
  cached per registry instance rather than only for the last one asked for: in single player the server's and the
  client's registries alternate, which rebuilt the rules on every switch.
- `Matcher` and `MatcherIndex` (`api/match/`): which datapack entry is about a block, entity type or item. An id beats a
  tag; among equals the lowest entry id wins, and `ties()` reports it. Matchers hold plain ids rather than registry
  holders, so an entry naming a mod that is not installed is a logged problem and not a world that fails to load.
  Answers are remembered until `TagsUpdatedEvent`, since `/reload` changes tags but not datapack registries. A tag that
  does not exist cannot be told from an empty one and is not reported.
- `AreaSweep` (`api/utility/`): steps through a cube or sphere in a scattered order made from a stride that shares no
  factor with the volume, so it needs no stored list; it saves its place and never loads chunks.
- `Knowledge` (`team/`): ids a team has learned, by category, and counts. Team data like `Research`: joining unions what
  is known and keeps the larger counts. `/itszulib knowledge list|learn|forget` for testing.
- `NodeTreeView`: `NodeLook.requirements` (icons with numbers under the node, green or red, repeated in the tooltip) and
  `exclusiveGroup` (a dashed bracket beside nodes of which only one can be had).

## D25. What runs every tick stays cheap — DECIDED (maintainer, 2027-01-02; details proposed)

"We don't want to overload clients with data on login, and we don't want to slow the server down." Measured with Femtocraft's
`tools/bench.sh` (a base of 2,300 conduits and 300 machines); what ItszuLib changed for it:

- `BlockEntityCore.markDirty()` flags the chunk for saving and has comparators look again only if the block has an analog
  output (`hasAnalogOutputSignal`). Vanilla's `setChanged()` always does, which cost machines that call it every tick more than
  their own work. So blocks beside it no longer get NeoForge's `onNeighborChange` when contents change, unless the block has an
  analog output; call `setChanged()` where that is wanted.
- Tickers wrap their level once and not every tick.
- `TileNetwork.revision` goes up with every node or connection added or removed: compare it instead of the network's shape
  when something worked out from it (a spanning tree) is kept. A split gives each piece its connections without going
  through all of them per piece, and a wire that links two networks keeps the larger.
