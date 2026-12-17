# Launch Readiness — Accident-Prone for Spigot 1.21.4

**Compiled:** 2026-06-01
**Plugin version target:** `Accident-Prone-1.2.5.jar` (against Spigot/Paper 1.21.4, Java 21)
**Scope:** Everything in this audit was implemented incrementally over the prior ~6 weeks. This document is the authoritative pre-ship readiness reference: what changed, what works, what still needs your eyes on a live server, and what's deliberately held back.

This is the "massive update" that bundles the Nanny NPC system, the furniture redesign, the Patreon-perks framework, the Jobs/BeautyQuests integration plumbing, the resource-pack 1.21.4 migration, and a substantial amount of polish into one release.

---

## Status update, 2026-12-17

Everything below this section was written on 2026-06-01 and is kept as the record of that audit. Since then about 115 commits of Nanny, home, hyper mess and release work have landed on `feat/test-tooling` (not yet merged to `dev`). What changed against this document:

**No longer true below**

- **Hyper mess (D3, §4.1).** The old stuck-diaper manager is still switched off (`HypermessManager.FEATURE_ENABLED = false`). A newer path now does the work: a sagging diaper model that grows with fullness, slowness that scales with it, and a Strict or Warden Nanny who may make the little wait. The visuals are per player and off by default. Whether this ships in 1.2.5 is still the owner's decision.
- **Test count.** "376 unit tests" is out of date; the suite has grown a lot and passes.
- **Resource pack.** The jar carries one pack only (the old pre-1.21.4 packs and the unpacked folder are gone). Players are offered the pack automatically from the release page; see `docs/wiki/resource-pack-1-21-4.md`.
- **`api-version`** in `plugin.yml` is now `1.21` (was `1.19`).

**New since June** (each is described in `docs/wiki/nanny.md` unless noted)

- Nanny: work by hand (crops, honey, wool, sugar cane), tidy chests, a home area that grows and shrinks with an outline view, bedtime in a crib, walking through fence gates, standing beside chests and tables, handing items over, using changing-table storage, skins by name, calling herself by her name.
- Hypnosis: she works the trigger word into her replies (`docs/wiki/hypnosis.md`).
- Players: size setting in the settings menu, a new incontinence scale (`docs/wiki/toilet-warnings.md`), rash capped while sagging (`docs/wiki/rash.md`).
- Also switched off in code: Nanny farm building (`BuildService.ENABLED = false`) and vein digging (`MineHelp.VEIN_DIGGING = false`; she points ore out and does not dig it, which is intended).

**Added to the release steps in §2**

- [ ] Merge `feat/test-tooling` into `dev`
- [ ] Test on a 26.x server (nothing from this period has run there)
- [ ] Create the release tag `v<version>` and upload `StoryNook-resource-pack.zip`, taken out of the released jar unchanged. Without it no server offers the pack to players.
- [ ] Recheck that `docs/sfw-1.21.4` still fits; it predates these wiki changes

**Still open from the code sweep of 2026-12-17**

- A deleted Nanny leaves about a dozen small per-Nanny records in memory.
- Seat markers (sitting, toilet), carried players and the home outline are not cleaned up when the server stops. Not reproduced.
- A Nanny reload may leave the old chat handler active. Not confirmed.
- `/stats` shows fullness past 100 as a number out of 100.

The in-game list in §6 has not been re-run. From the event log of the test server, these were seen working in December: change, refill, carry to toilet and table, the mercy break, and a hypnosis trigger firing.

---

## 0. TL;DR — what you must do before shipping

If you only read one section, read this.

### Decisions (5 minutes each)

| # | Decision | Why it matters |
|---|---|---|
| D1 | **Scoreboard balance display:** ship disabled (current state) OR uncomment to activate | A complete feature is sitting commented-out in the hot path; the `Show_Balance: true` config key currently does nothing. |
| D2 | **`accidentprone:behavior_score_changed` action:** wire it to fire, or document it as reserved | The action ID is declared + registered + listed in `integrations.yml` but never actually fired. Admins who map a Jobs payout to it get silent failure. |
| D3 | **Hypermess:** confirmed not shipping this release | Already disabled via `HypermessManager.FEATURE_ENABLED = false`. No action needed if you're aligned. |
| D4 | **Design unlock codes:** confirmed NOT in scope for this release | Spec exists, zero code. Document as future work. |
| D5 | **WorldGuard toilet integration:** confirmed NOT in scope for this release | Spec exists, zero code. The toilet *lid* itself is done. |
| D6 | **SFW docs publishing:** decide if the trimmed SFW wiki should go live with the jar release | The GitHub Pages site auto-deploys from `main`. Without merging the `docs/sfw-1.21.4` hold branch first, the public site will continue showing the NSFW-inclusive wiki. |

### In-game / live-server verification pass (the big block of work)

The plugin compiles and 376 unit tests pass, but the bulk of recent work is Bukkit-API-heavy code that cannot be tested headlessly. You need a manual RCON-driven test pass across at minimum the categories below. Memory note `project-full-nanny-test` already flags this for Nanny; **the same applies to furniture, integrations, and perks.**

Suggested test sweep (full detail in §6):

1. **Nanny end-to-end:** spawn, assign Little, mood states, all 10 standing tasks (Change, Equip, Feed, Hydrate, RefillBottle, DepositSoiled, LaundryRetrieve, LaundryLoad, Carry, Discipline), reactive discipline, binding-diaper removal via `<REWARD:unbind>`, potty-escort with mercy-break flow, AI chat with VentureChat present.
2. **Furniture:** crib placement/break/containment, highchair recipes + seat, changing-table laydown pose, paci wear+cursed binding, toilet sit + lid toggle, carry pickup/struggle/drop.
3. **Integrations:** Jobs Reborn AND AdvancedJobs payouts firing for the right actions; BeautyQuests stage progression; PlaceholderAPI if balance display is enabled.
4. **Membership:** Patreon OAuth tier resolution; Subscribestar; permission-only fallback; AlwaysLockedProvider when membership disabled.
5. **Perks:** every perk perm + paired toggle command (`/hypermess`, `/hyperwet`, `/intenselax`), `/backpack` tier sizing, `/forceaccident` permission gate, `/nannyhere` cooldown.
6. **/diaperreload sanity:** reload mid-session; confirm no orphan entities or duplicated listeners.

### Small cleanups worth doing with the release

- C1. Add the missing **integrations.yml coverage test** so a future new action can't silently ship without a YAML mapping. CLAUDE.md already (incorrectly) claims this test exists.
- C2. Update CLAUDE.md's *Custom items & recipes* section to document the **627xxx (paci) and 630xxx (changing-table)** CMD ranges. Right now only 626/628/629 are listed.
- C3. Strip the stale "Sub-handler stubs (filled in by T15/T16/T17)" comment at `ChangingTableListener.java:321` — handlers are fully implemented; comment misleads.
- C4. Update CLAUDE.md to delete the line claiming `JobsActionMapTest` + `BeautyQuestsTriggerMapTest` exist (they don't), unless you create them as part of C1.

---

## 1. The shape of the update

This release is best understood as five overlapping initiatives that landed together:

1. **The Nanny system reached feature-completeness.** Phases 1–6 of the Nanny spec are all in, the task-dispatch arbiter runs 10 standing tasks plus reactive discipline, and the entire ward→little terminology rename swept through code/YAML/docs. The biggest single body of work in the release.
2. **Furniture got placeable, persistent, and integrated.** Cribs, highchairs, changing tables, pacifiers, and toilets (with lids) became real first-class furniture instead of single-block items, with PDC-tagged entities, spawn-chunk re-registration, and integration with the Nanny carry/escort flows.
3. **Patreon perks shipped as a coherent system.** Permission node + per-player toggle command + runtime gate, applied to bladder/bowel rate multipliers, laxative intensity, `/backpack` tier sizing, `/nannyhere` summon, etc. Replaces ad-hoc one-off perks with a uniform pattern.
4. **Integrations infrastructure became usable.** `IntegrationsBus` with per-action descriptors, Jobs Reborn + AdvancedJobs + BeautyQuests + PlaceholderAPI hooks behind runtime detection, full `integrations.yml` action-map coverage.
5. **The 1.21.4 resource-pack migration replaced OptiFine CIT.** Vanilla `equippable` data component for worn armor, `range_dispatch` on `custom_model_data.floats[0]` for inventory icons, equipment definitions for every former CIT entry.

Plus a lot of polish: hypnosis dialogue gating, accident-floor math fixes, design availability gating, mercy-break flow for diaper punishment, laundry round-trip, binding-diaper removal via the Nanny AI, and the ward→little terminology rename.

---

## 2. Pre-launch checklist (consolidated)

Print or copy this; tick as you go.

### Decisions (must resolve before tagging the release)

- [x] D1. Decide scoreboard balance display — **Resolved 2026-06-01: Option C, strip dead code. PlaceholderAPIHook kept as a primitive for future use.** See §3.7.
- [x] D2. Decide `accidentprone:behavior_score_changed` fate — **Resolved 2026-06-01: Option B, documented as reserved. Block-level comments added in `integrations.yml` above both Jobs.Action_Map and BeautyQuests.Quest_Trigger_Map; per-key comment notes the same.** See §3.8.
- [x] D3. Confirm Hypermess stays disabled — **Resolved 2026-06-01: confirmed disabled** via `HypermessManager.FEATURE_ENABLED = false`. Memory note `project-hypermess-pinned` documents the geometry-tuning work that gates re-enabling. (§4.1)
- [x] D4. Decide Design Unlock Codes — **Resolved 2026-06-01: explicitly deferred to a separate session.** Realistic size is ~8–13h across the spec's 6 phases (codegen tool, CodePayload/verify, LicenseManager, /apunlock + file-drop scanner, DesignGate hook, pubkey bundling + plugin.yml). Treat as its own feature project, not a launch-buttoning task. Spec at `docs/superpowers/specs/2026-05-17-design-unlock-codes-design.md` is the starting point. (§4.2)
- [x] D5. Verify WorldGuard toilet status — **Resolved 2026-06-01: the spec is ALREADY fully implemented in `Toilet.java`.** §4.3 of this audit was wrong about "no code." Verified checkpoints: WG-safe placement at MONITOR + ignoreCancelled (line 38), empty-hand trapdoor toggle (lines 95-98 → `toggleTrapdoor` lines 119-123), closed-lid silent sit-block (lines 107-115), cauldron-below guard (lines 91-92), main-hand-only filter via `EquipmentSlot.HAND` (line 83). Live verification in §6.4. (§4.3)
- [x] D6. Decide SFW docs publishing sequence — **Resolved 2026-06-01: Option C, same-PR / atomic.** Bundle the `docs/sfw-1.21.4` hold-branch merge into the release PR so the public GitHub Pages site flips to SFW at the same instant the jar tags. (§5)

### Cleanup edits to land before tagging

- [x] C1. **Done 2026-06-01.** Added `JobsActionMapTest` + `BeautyQuestsTriggerMapTest` (one assertion each, both load `integrations.yml` from the test classpath and assert every `ActionId.ALL` constant appears as a key in their respective map). Both pass.
- [x] C2. **Done 2026-06-01.** Updated CLAUDE.md "Custom items & recipes" CMD section: added 627xxx (cribs 627000–627009 + pacis 627100–627126) and 630xxx (changing-table 630000/630001 base + 630100–630199 colored variants). *Note: CLAUDE.md is gitignored (local-only), so this edit does not appear in any commit; it lives in the working copy.*
- [x] C3. **Done 2026-06-01.** Removed the stale "Sub-handler stubs (filled in by T15/T16/T17)" comment at the (previously) `ChangingTableListener.java:321` location.
- [x] C4. **Automatically satisfied by C1.** The CLAUDE.md claim that `JobsActionMapTest` / `BeautyQuestsTriggerMapTest` exist is now factually correct.

### Live-server verification pass (the bulk of pre-ship work)

See §6 for the structured RCON checklist. At minimum: Nanny end-to-end, all furniture types, both Jobs plugins (if you support both), BeautyQuests, Membership OAuth, every Patreon perk.

### Release mechanics

- [ ] Bump pom.xml version if 1.2.5 isn't the final number
- [ ] Ensure `target/Accident-Prone-1.2.5.jar` is a clean rebuild (`mvn clean package`)
- [ ] Confirm `pack.mcmeta` shows pack_format 46 with `supported_formats: [46, 99]`
- [ ] Tag the release commit
- [ ] If publishing SFW docs simultaneously: merge `docs/sfw-1.21.4` to `main` AT THE RIGHT MOMENT (see §5)

---

## 3. Feature-by-feature audit

For each feature: what it is, the design intent, what changed, what's verified, what still needs verification.

### 3.1 The Nanny NPC system (Phases 1–6, fully landed)

**What it is.** An optional Citizens2-based AI caregiver NPC that a player can summon to take care of their "Little" (terminology rename of the original "ward" concept). The Nanny patrols a home radius, watches the Little's stats, and performs care tasks (change, feed, give bottle, escort to potty, do laundry, deposit soiled diapers, carry to furniture, dispense punishment).

**Design intent.** Move beyond "a caregiver is just another player with perms" toward a server-resident NPC that gives solo players (or RP players on PvE servers) the *experience* of having a caregiver around without requiring a second human. The Nanny is heavily configurable per-owner (mood, chat tier, crafting access, change/feed thresholds) so the same NPC can play "stern Mary Poppins" or "permissive aunt" depending on the owner's settings. AI chat is optional and tiered by membership.

**What changed.**
- Core: `NannyManager`, `NannyEntity`, `NannyData`, `NannyChatEngine`, `NannyNavigator`, behavior-words / personalities / messages YAML merged at startup. Citizens2 detected at boot — system disabled gracefully if absent.
- **Task-dispatch arbiter** (specs 2026-05-16): `NannyTaskArbiter` (single arbiter, 21 unit tests) registers 10 standing tasks. Each task is a `NannyTask` with a `Candidate`/`Result` evaluation. Transient tasks (e.g. `ReactiveDisciplineTask`) are enqueued by `BehaviorSignals` rather than registered.
- **Carry-to-furniture** (spec 2026-05-16): `CarryTask` + 4 destination strategies (`TableDestination`, `CribDestination`, `ToiletDestination`, plus `CarryDestination` interface). 3-phase state machine: seek → arrive → deposit.
- **Pants management / diaper punishment** (spec 2026-05-19): `DiaperPunishment` enforce loop, `DisciplineDispatcher`, `pantsstash/PantsStashService` for safely removing/restoring a Little's pants during punishment, `CoinFlipPolicy` for mercy breaks, `DiaperPunishmentTest`, `MercyBypassTest`.
- **Potty help & discovery** (spec 2026-05-19): `PottyHelpPolicy` four-gate decision (13 tests), `/pottyhelp` command, settings-menu toggle, toilet auto-discovery via bounded scan (`ToiletScanTest`).
- **Binding-diaper removal** (specs 2026-05-23/24): `BindingRemovalPolicy` (7 tests), `<REWARD:unbind>` AI tag parsing, `binding_removed` dialogue category, integration action `accidentprone:binding_removed`. AI judges if a Little has earned removal during a potty escort and removes the binding diaper as the reward.
- **Laundry/washer** (specs 2026-05-14 + 2026-05-24): `LaundryRetrieveTask` (priority 60) + `LaundryLoadTask` (priority 35) registered in the arbiter; `findNearestWasher` tile-entity scan; laundry item predicates; `LAUNDRY_STARTED` / `LAUNDRY_RETRIEVED` event-log types. Nanny rounds up dirty pants, runs them through the washer, restores them to the Little.
- **Situational awareness** (spec 2026-05-17): `NannyAwarenessHelper` (6 tests). Change-succeeded/interrupted hooks, refusal-unlock, overdose-dose rounding — so the Nanny "remembers" the recent past in a few useful spots without a full LLM context window.
- **Encouragement settings** (spec 2026-05-17): per-Nanny `Default_Accident_Encouragement` / `Default_Potty_Encouragement` settings (with custom-tone editor), persisted in `NannyData` (3 + 4 tests). Lets owners set tone independently for accident vs. potty events.
- **VentureChat broadcast** (spec 2026-05-16): `NannyVentureChatHook` registered only when VentureChat is detected; `Hypno` and the chat engine short-circuit `AsyncPlayerChatEvent` to avoid double-fire. Channel-resolution + dedup logic present.

**Verified.** All arbiter math + policy pure-functions covered by ~230 JUnit methods across 40+ test files. Build green.

**Needs in-game verification.** Citizens2 NPC spawn/navigation (cannot be MockBukkit'd), carry teleport, laundry furnace fuel consumption, VentureChat broadcast on a server with VentureChat actually loaded, AI chat tag parsing in the wild (especially `<REWARD:unbind>` from a real GPT response), discipline mercy-break flow end-to-end.

**Red flag.** Stale documentation in `2026-05-16-nanny-task-dispatch-pr1.md` says PRs 2–4 are "deferred" — they're actually all merged. Harmless except as a research trap for future you.

### 3.2 Furniture & custom items

#### Crib (spec 2026-05-03-crib-redesign)

**What it is.** A placeable, persistent crib with soft containment (you can't easily climb out unless a Caregiver lifts you out). PDC-tagged, survives chunk unloads, has a placement service.

**Design intent.** Cribs were originally a single-block item with no persistence. Redesign makes them real furniture with a registry, so a Nanny can navigate to "the crib" and so the world can have placed cribs that persist across restarts. Containment is "soft" (knockback rather than block-jail) so the experience doesn't feel like Minecraft-prison.

**What changed.** Full `com.storynook.furniture` subsystem: `Crib`, `CribRegistry`, `CribListener`, `CribPlacementService`, `CribContainmentTask`, `ContainmentEventListener`, `CribPdcKeys`, `CribLookupResult`. Recipe registered. Spawn-chunk re-registration walk on startup.

**Verified.** 9 test files (Registry, Placement, Lookup, KillSwitch, Containment persistence, …) — strong unit coverage.

**Needs in-game verification.** Place, break, soft-containment knockback, surviving a restart with a Little inside, Nanny carry-to-crib path.

#### Highchair (spec 2026-05-03-highchair)

**What it is.** Placeable seat-furniture used for feeding. Gated by `Nursery_Items` feature flag.

**Design intent.** Pair with the Nanny's Feed task — Nanny carries Little to highchair, feeds, dismisses. Without the highchair as a destination, "feeding" had no physical anchor.

**What changed.** `com.storynook.furniture.highchair` package: `Highchair`, `HighchairRegistry`, `HighchairListener`, `HighchairCraftingListener`, `HighchairPlacementService`, `HighchairItem`, `HighchairPdcKeys`, `RecipeMatrixValidator`. Recipe registered behind `Nursery_Items` flag.

**Verified.** 4 unit tests.

**Needs in-game verification.** Craft, place, sit, feed-by-Nanny.

#### Changing table (specs 2026-05-13)

**What it is.** Placeable 2-block furniture with a clean-diaper inventory and a "lay down" pose for the Little. A Caregiver right-clicks to change. 33% faster than a free-air change.

**Design intent.** Visualize a change rather than make it an invisible right-click event. The laydown pose uses a packet-NPC clone with `Pose.SLEEPING` and a fake-bed block update, while the real player is `setInvisible(true)` — this gives a stable visual without the bed-block placement headaches.

**What changed.** Largest single-furniture subsystem: 11 classes including `ChangingTable`, `LaydownPoseNpc`, `ChangingTableInventoryManager`, `ChangingTableInventoryFilter`, `ChangingTableRegistry`, `ChangingTablePlacementService`, `ChangingTableRecipes`, `ChangingTableCraftingListener`, `ChangingTableRecipeMatrixValidator`, `ChangingTableListener`, `ChangingTablePdcKeys`, `ChangingTableItem`. Viewer task for the laydown packet stream. Spawn-chunk re-registration. Recipes gated on `Nursery_Items`.

**Verified.** 5 unit tests (Filter, Recipe matrix, Placement, Registry, FindNearest).

**Needs in-game verification.** Place 2-block correctly oriented, recolor flow, laydown pose viewer-side, clean-diaper inventory persistence, change throughput (with speed bonus), the Nanny `CHANGE_ON_TABLE` integration action firing.

#### Pacifier / Paci (spec 2026-05-13)

**What it is.** 27 paci designs (CMD 627100–627126) worn in the helmet slot. Includes cursed-paci recipe and worn-from-helmet detection.

**Design intent.** Helmet-slot accessory rather than yet-another-inventory-slot, so it visually displays and uses an existing equipment slot without adding UI.

**What changed.** `PaciRegistry` (27 designs auto-loaded), `Paci.createPaci`, `PaciCheck`, `PaciBinding` listener (registered), cursed-paci recipe via `ItemManager.createCursedPaciRecipe()`. `/debug give paci <design>` for testing.

**Verified.** None (zero dedicated paci tests). Logic is simple registry lookup.

**Needs in-game verification.** This is the *least* verified furniture/item. Test: give each design, equip, see helmet slot, cursed binding behavior, resource-pack texture renders correctly for every CMD 627100–627126.

#### Toilet + lid (spec 2026-05-03-toilet-lid-and-worldguard, lid half only)

**What it is.** Empty cauldron (not water-filled) → toilet. Iron-trapdoor on top → lid that can be opened/closed. Sit on toilet to relieve bladder/bowels with the warning/intent system.

**Design intent.** Use vanilla cauldron + trapdoor combination rather than a custom block, so toilets work anywhere without resource-pack support for new block types.

**What changed.** `Event_Listeners/Toilet.java`: place, orient lid by facing, toggle open/close, break-cleanup, seating validation. Mounts player as passenger on a "ToiletArmor" named armor stand. Integrated with `Plugin.playersOnToilet` session-only set and the warning system.

**Verified.** 1 unit test (ToiletRegistry) — no automated tests for the trapdoor toggle or seat logic.

**Needs in-game verification.** Place cauldron + trapdoor, toggle lid, sit, `/pee` / `/poop` on toilet vs. off toilet, the auto-discovery scan from `ToiletDestination` (the Nanny path), the multiple bug-fix commits from late May (3e136f3, 9106613, 1da67ee, 9dc012f) all still resolved.

**Red flag.** WorldGuard integration as specced does **not** exist — see §4.3.

#### Carry system (furniture/carry/)

**What it is.** A Caregiver or Nanny can pick up a Little, hold them as a "passenger", carry them somewhere, drop them. Includes a struggle mechanic so the Little can resist.

**Design intent.** Required for the Nanny's `CarryTask` to actually transport a Little to a crib/highchair/toilet. Also enables player-to-player carry as a roleplay action.

**What changed.** `CarryManager`, `CarryPickupListener`, `CarryDropListener`, `StruggleState`. Many iterations this cycle (lots of "fix(nanny): carry-..." commits in late May).

**Verified.** 2 dedicated tests (`CarryManager`, `StruggleState`) plus `CarryTask` tests in the Nanny side.

**Needs in-game verification.** Pickup gesture (3s saddle), struggle to escape, drop in crib vs. in place, Nanny-initiated carry.

### 3.3 Patreon perks framework (spec 2026-05-16-patreon-permissions)

**What it is.** A uniform pattern for opt-in performance/QoL perks tied to Patreon tiers (or any permission grant).

**Design intent.** Earlier ad-hoc perks were "always on if you have the perm" which was a footgun — a 3× rate boost can't be switched off if you're tired of it (see memory `feedback-perk-multipliers-need-toggle`). New pattern: **permission grants the *ability*, a `/command` toggle persists the *intent*, runtime gates on BOTH**. So a hyperwet user can turn it off for a session without admin help.

**What changed.**
- Perk permissions declared in `plugin.yml` under `accidentprone.perk.*`.
- Commands: `/hypermess`, `/hyperwet`, `/intenselax` (toggle the persisted bool).
- `/backpack` (tier-scaled rows, capped by `Backpack.Max_Rows`, persisted via `BackpackManager` + `BackpackHolder` + `BackpackListener`).
- `/forceaccident` (gated by perk perm).
- `/nannyhere` (session cooldown via `lastCoinFlipMillis` map; default 60s).
- Runtime gating: `UpdateStats` reads `stats.getHyperMessEnabled() && player.hasPermission(...)` and applies `Perks.HyperMess_Multiplier`.
- Design-availability gating (commit 338e7d5) with login revalidation — if a player's tier drops, gated designs fall back at next login.

**Verified.** Plumbing only — no perk-specific unit tests.

**Needs in-game verification.** Every perk perm + toggle command combination. Especially: hyperwet toggle persists across logout; backpack row count matches highest tier perm; `/nannyhere` cooldown blocks correctly; design-availability gating revalidates.

### 3.4 Resource pack 1.21.4 migration (spec 2026-05-01)

**What it is.** Full rewrite of the resource-pack item-model resolution from OptiFine CIT to vanilla `equippable` data component + `range_dispatch` on `custom_model_data.floats[0]`.

**Design intent.** OptiFine was killed for 1.21.4 (and was always a third-party fragility). Vanilla now has all the primitives we need: `equippable` component points at `assets/minecraft/equipment/<id>.json` for worn-armor textures; `range_dispatch` on `floats[0]` lets one base item key serve N model variants by CMD. The legacy integer CMD is auto-mapped by the client.

**What changed.** `pack_format: 46` with `supported_formats: [46, 99]` for forward-compat. `items/slime_ball.json` (37 entries) and `items/leather_leggings.json` (27 CMD entries + nested `select` on `minecraft:trim_material` reproducing all 10 vanilla armor trims). 47 equipment definitions under `assets/minecraft/equipment/`. Bundled as `StoryNook1.2.4.zip` (5.4 MB).

Pre-1.21.4 client AND server support is **explicitly dropped**. The entire `optifine/` tree was removed.

**Verified.** The pack ships; the build embeds it; players on 1.21.4 see textures.

**Needs in-game verification.** Every CMD renders correctly. Especially Paci (627xxx) and Changing-table (630xxx) ranges since those aren't in CLAUDE.md's documented range list.

### 3.5 Jobs / BeautyQuests / PlaceholderAPI integration plumbing (spec 2026-05-02)

**What it is.** `IntegrationsBus` with per-action descriptors and runtime hooks for Jobs Reborn, AdvancedJobs, BeautyQuests, and PlaceholderAPI.

**Design intent.** Every player-visible gameplay event (change, feed, carry, accident, craft, …) is an opportunity for a Jobs payout or a BeautyQuests quest stage. Without a bus, every integration would need a one-off hook in every event source — instead, every event fires `fire(worker, ActionId.X, target, ctx)` through the bus, and the bus checks feature-flag gate + state predicate + cooldown + scope and dispatches to whichever hosts are loaded.

**What changed.** `IntegrationsBus` + `Descriptor` records, 37 action IDs in `ActionId.ALL`, full coverage in `integrations.yml` (Jobs.Action_Map and BeautyQuests.Quest_Trigger_Map). Hooks: `JobsRebornHook` (66 lines, registered behind detection), `AdvancedJobsHook` (93 lines, registered behind detection), `BeautyQuestsHook` (163 lines), `PlaceholderAPIHook`. Per-host enabled flag in `integrations.yml`. Master `Integrations.enabled` switch.

**Verified.** Compile-time + smoke test `IntegrationsActionIdTest` (asserts 5 specific constants in `ActionId.ALL`). **No coverage test that every `ActionId.ALL` constant appears in both YAML maps** — see cleanup C1.

**Needs in-game verification.** Each of the 37 action IDs firing on a real Jobs and BeautyQuests server. Both Jobs hosts (Reborn AND Advanced) if you advertise both.

### 3.6 Membership integration (spec 2026-04-30)

**What it is.** Patreon/Subscribestar OAuth-backed tier resolution, used to gate the Nanny AI chat tier (and conceptually anything else that wants paid-tier gating).

**Design intent.** Don't ship hard-wired "premium" features — instead provide a `MembershipProvider` interface with composable providers (permission-based, Patreon, Subscribestar) so the admin chooses how to recognize membership. Default-deny via `AlwaysLockedProvider` when nothing is configured.

**What changed.** Providers: `PermissionMembershipProvider`, `PatreonMembershipProvider`, `SubscribestarMembershipProvider`, `CompositeMembershipProvider`, plus `AlwaysLockedProvider` fallback. `OAuthHelper` for the OAuth dance. `Plugin.buildMembershipProvider()` composes per config. Per-player encrypted membership token storage (the `<dataFolder>/.crypto.key` is the encryption key — losing it makes all stored tokens permanently unreadable, per CLAUDE.md hardening note).

**Verified.** Unit-level: composition + provider selection logic. **No OAuth/HTTP tests** (hard headless).

**Needs in-game verification.** Live OAuth flow against Patreon and Subscribestar accounts. Tier resolution. Token persistence + decryption across restart. `/diaperreload` rebuilds the provider correctly.

### 3.7 Scoreboard balance display — RESOLVED (Option C, stripped)

**Resolution 2026-06-01:** Stripped the balance-display feature. Removed `BalanceFormatter` + its 23 tests, the `tryBuildBalanceLine` helper and `balanceLineWarned` field in `ScoreBoard.java`, the commented render block, the `Show_Balance` / `Balance_Placeholder` config keys, the `balance` welcomebook section, and the `CommandHandler` reset. **`PlaceholderAPIHook` and the PAPI probe are intentionally kept** as a primitive so future features can opt into PlaceholderAPI without redoing detection. PAPI log lines reworded from "balance display enabled" to "integration enabled."

Original audit text follows for archival:



**What it is.** A sidebar scoreboard line showing the player's economy balance via PlaceholderAPI.

**Design intent.** Light economy integration so servers running Vault see the player's balance on the existing sidebar without a separate UI.

**What changed.** Full implementation: `tryBuildBalanceLine()` helper in `ScoreBoard.java`, `BalanceFormatter` utility (23 unit tests), `Show_Balance` + `Balance_Placeholder` config keys, welcomebook `balance` section, `PlaceholderAPIHook`.

**Current state.** The actual render call at `ScoreBoard.java:246-261` is **fully commented out**. `Show_Balance: true` in config.yml does nothing. The supporting code is intentionally left in place "so re-enabling is just an uncomment."

**Why this matters for launch.** Either decide and ship one way, or document the disabled state — currently the config key is misleading.

**Decision options:**
- **A. Uncomment to enable.** Risk: untested in live PlaceholderAPI context; could spam the warning log on misconfig.
- **B. Leave disabled, mark config key.** Add a comment in config.yml that `Show_Balance` is currently inert (or remove the key from the shipped default).
- **C. Strip the dead code.** Lose the optionality; revert if you want it back.

### 3.8 Reserved/unwired integration action — RESOLVED (Option B, doc-as-reserved)

**Resolution 2026-06-01:** Documented the action as reserved. Added a block-level comment in `integrations.yml` above both `Jobs.Action_Map` and `BeautyQuests.Quest_Trigger_Map`, plus a per-key NOTE on each `behavior_score_changed` line, so an admin reading the file sees the warning before mapping it. ActionId / IntegrationsBus.TABLE / NannyEventLog entries kept intact for the eventual wire-up. When future work wires it, hook from `BehaviorScoreboard.record()` / `recordRaw()` via either the listener-callback shape (A2) or call-site fires (A1) — see launch-readiness D2 options.

Original audit text follows for archival:



**`accidentprone:behavior_score_changed`** is declared in `ActionId`, registered in `IntegrationsBus.TABLE` (line ~153), listed in both `Jobs.Action_Map` and `BeautyQuests.Quest_Trigger_Map` in integrations.yml (with empty values), and is a `NannyEventLog` enum entry — but **`.fire()` is never called for it.**

**Why it exists.** Originally reserved for "reactive Jobs payout on score change" but wasn't wired during the score-persistence work.

**Decision options:**
- **A. Wire it.** Fire from `BehaviorScoreboard.applyDelta` whenever a score actually changes. Useful for reward/punish event loops in Jobs/BQ.
- **B. Document it as reserved.** Add a `# RESERVED, not yet fired` comment in integrations.yml so admins don't waste time mapping it.
- **C. Remove it.** If it's not going to fire this release, deleting it now avoids a permanent "huh, why doesn't this work" trap.

### 3.9 Polish / fixes that landed this cycle

This is the "lots of little stuff" bucket. Each is fully merged.

- **ward → little terminology rename** (5 commits, merge 3293f03). Across Java identifiers, YAML messages, AI prompts, welcome book, config comments, the `{ward}` placeholder token, docs. Zero `ward` literals remain. `LegacyWardKeyMigrationTest` provides per-player YAML backward-compat (old `wards:` blocks still load and migrate).
- **Hypnosis dialogue/messing gate** (commit 05a89c9, c2bbb3a). Randomize hypno-clock trigger type; gate hypno messing on the `Messing` feature flag; floor bladder/bowels before a hypno-triggered accident.
- **Hypnosis config key fix** (commit 535f583). Renamed `Secret_Menu.Hyponsis` typo to `Hypnosis`. Closes a long-standing inert-config bug noted in CLAUDE.md.
- **Diaper-punishment hardening** — many late-May commits. AI-score floor during punishment, accident-during-punishment is positive scoring, chat lines for stash/restore, mercy-break grant/end events, mercy-break bypasses block guards in toilet/escort, deadlock fixes.
- **Potty escort UX fixes** (3e136f3, 9106613, 1da67ee, 9dc012f). Real sit path, cauldron-only check, three carry UX bugs, leggings-blocks-seat refusal.
- **Changing-table laydown fix** (3549879). Lay-down bed faces foot direction.
- **Nanny mood / streak refinements**: behavior-score persistence cleanup, sycophancy gate dampening, AI-judged binding-diaper removal at potty rise.
- **`Show_Undies` globalConfig key mismatch fix (2026-06-01)** — `Plugin.loadGlobalConfig` put the key as `Show_Undies` but `LoadStats`, `SavePlayerStats`, and `CreateDefaultStats` all read it as `ShowUndies`. Effect: every `/diaperreload` (and every restart) silently reset `visableUnderwear` to `false`, persistence never wrote it, and the "Show Undies" toggle in the settings menu was permanently inert. All three reader sites realigned to `Show_Undies`. Caught during §6.3 live test (worn-diaper visual didn't rebuild on accident).
- **`/debug give pants <color>` NPE fix (2026-06-01)** — `Material.getMaterial(variation + "_WOOL")` returned `null` for lowercase or missing variation (enum names are uppercase), then `pants.getColorFromWool(null)` crashed on the switch. Now uppercases the variation, defaults to `WHITE_WOOL`, and null-guards `getColorFromWool`.
- **Inventory icon dye tint (2026-06-01)** — 27 `range_dispatch` entries in `assets/minecraft/items/leather_leggings.json` were missing the `tints` array, so the dye color from `LeatherArmorMeta.setColor()` only applied to the worn-armor texture, not the inventory icon. Added `[{ "type": "minecraft:dye", "default": -1 }]` to every legacy-CMD entry. Worn texture was already correct.
- **RCON test affordances (2026-06-01)** — added four console-friendly debug controls so the §6 in-game sweep can be RCON-driven: `/debug accident <bladder|bowel|both> [player]`, `/debug incon <bladder|bowel|both> <value> [player]` (also auto-locks), `/debug forceaccident [player]` (random side), and `/pee` / `/poop` now accept `[player]` when run from console/RCON.

---

## 4. Deliberately held back (out of this release)

### 4.1 Hypermess (spec + plan 2026-05-16, commit 7b6cc15)

**What it would do.** Catastrophic-fullness lockdown — when a player wearing a real diaper (UnderwearType ≥ 2) crosses `Secret_Menu.Hypermess_Threshold`, they get mounted on an invisible armor stand with a soiled-diaper BlockDisplay visual and can't move until changed.

**Design intent.** A hidden-menu "you really should have changed" moment — the diaper visually fails catastrophically as a punishment for letting fullness pile up across many accidents.

**Status.** Fully built, merged to `main`, mechanics tested via unit tests (`HypermessGatingTest`). **Disabled in code** via `HypermessManager.FEATURE_ENABLED = false` because the in-world visual geometry (player Y vs. block stack) was not dialed in after several playtest iterations. Memory note `project-hypermess-pinned` has the full revisit context.

**To re-enable later.** Flip `FEATURE_ENABLED` to `true`. All machinery (manager, listener, seat, persistence, integration events `hypermess_triggered`/`hypermess_resolved`, config keys, welcomebook section, integrations.yml mappings, docs/wiki rows) is intact. Geometry tuning happens in `HypermessSeat.java`'s `LAYERS` table and `SEAT_Y_OFFSET` constant. A diagnostic log (`[Hypermess] mount geometry for …`) prints the actual mount delta on spawn — use it to pin `SEAT_Y_OFFSET` instead of guessing.

**Action for launch.** No code action. Maybe mention in release notes as "planned, coming in a later update."

### 4.2 Design unlock codes (spec 2026-05-17-design-unlock-codes-design)

**What it would do.** Ed25519-signed server-level entitlements for designs — admin drops a `.code` file into `<dataFolder>/codes/incoming/`, the plugin verifies the signature, and the design unlocks server-wide (vs. the current per-player permission gate). Comes with a standalone codegen tool and an `/apunlock` command.

**Design intent.** Lets you (as the dev) sell or grant per-server unlocks without needing per-player perm management. Useful for one-time-pay designs or server-wide promotions.

**Status.** Spec exists, "awaiting review", **zero code**. No `/apunlock` command, no `Ed25519` import, no codes directory, no codegen tool. `DesignGate` only has per-player permission gating.

**Action for launch.** Confirm explicitly out of scope, leave the spec for a future cycle.

### 4.3 WorldGuard toilet integration — RESOLVED (already implemented; this audit was wrong)

**Re-verification 2026-06-01.** The spec `2026-05-03-toilet-lid-and-worldguard-design.md` is misread by the original §4.3 entry below — the spec is **not** about region-aware/claimable toilets. It is a 3-edit fix to `Toilet.java` that (a) lets WorldGuard cancel the toilet *place* cleanly (no orphan trapdoor), (b) makes right-clicking the iron trapdoor toggle the lid open/closed, and (c) makes a closed lid silently block sitting. All three edits are already in code: line 38 (MONITOR+ignoreCancelled), lines 95-98 + 119-123 (toggle), lines 107-115 (closed-lid sit-block). The "Forward compatibility — caregiver lid lock" section of the spec is explicitly out of scope and not built (correctly).

The original §4.3 below is **archived** — its "no code" claim and its "region-aware toilet" framing are both wrong. Verify the toilet behavior live in §6.4.

Original audit text follows for archival:



### 4.4 Scoreboard balance display

See §3.7. Currently shipped-but-disabled. Decision D1 above resolves the disposition.

---

## 5. Documentation restructuring (separate track, won't block the jar)

Summary: you (the owner) are splitting the project's documentation — not the code — into two audiences. **One jar ships; only the docs fork.**

- **Public GitHub Pages wiki (SFW subset)**: bladder/wetting/toilets/diapers/rash/settings, framed as incontinence/regression-therapy. All adult content removed.
- **Gated story-nook.com wiki (full superset)**: SFW + NSFW (Nanny, hypnosis, caregivers, forced accidents, cursed items, pacis, discipline) with adult RP framing.

**Status snapshot:**

| Initiative | State |
|---|---|
| GitHub Pages docs site (Astro/Starlight) | **Live** on `main`, auto-deploys via `.github/workflows/docs.yml` |
| Two-wiki split (umbrella) | Plan only; decomposed into Phases 0–3 |
| Phase 0: source-of-truth audit | **Done.** The audit doc itself is tracked in git as the reference |
| Phase 1: GitHub SFW rewrite | **Done on hold branch** `docs/sfw-1.21.4` — unmerged to `main` |
| Phase 2a: StoryNook superset SFW pages | **Done on hold branch** in the *separate* Story-Nook repo |
| Phase 2b/2c: StoryNook superset NSFW pages | **Not started** |
| Phase 3: CLAUDE.md routing rule | **Not started** |

### Why this matters for THIS jar release

The jar itself is unaffected. But the GitHub Pages site auto-deploys whenever `main` changes under `docs/**` or `site/**`. **If you merge the gameplay update to `main` before merging `docs/sfw-1.21.4`, the public docs site will continue showing the current NSFW-inclusive wiki.**

### Sequencing options

| Option | Sequence | Public docs at launch |
|---|---|---|
| A. Docs-first | Merge `docs/sfw-1.21.4` to `main` → confirm SFW site live → tag jar release | SFW-only |
| B. Jar-first, docs catch-up | Tag jar release → merge `docs/sfw-1.21.4` later | NSFW-inclusive until catch-up |
| C. Same-PR | Bundle SFW docs merge into the release PR | SFW-only, atomic |
| D. Defer docs split | Ship jar; don't touch the docs split | NSFW-inclusive (current state) |

Memory note `project-hypermess-pinned` is unrelated to this — that's just a code feature flag.

---

## 6. The in-game test checklist

A structured RCON-driven sweep. Tick when each passes.

### 6.1 Bring-up sanity

- [x] Drop jar, restart server, no exceptions on enable (verified 2026-06-01)
- [x] All listeners register (no "Failed to register" warnings) (verified 2026-06-01)
- [x] `/diaperreload` runs clean; no orphan entities; merges any missing config keys (verified 2026-06-01)
- [ ] Resource pack auto-applied to a connecting client; no tofu/blank glyphs *(implicit pass — pack re-downloaded after each restart this session; deferred-to-fresh-client confirmation still useful)*
- [ ] Welcome book given on first join; sections gated by their `requires` flag *(skipped — existing player YAML; verify by clearing one player's file and re-joining)*

### 6.2 Stats + UI

- [ ] Bladder/bowels/hydration fill at config rates
- [x] Action-bar UI (`UI=2`) renders glyphs at correct positions (verified 2026-06-01 with bladder=70, bowels=60, wetness=50, fullness=40 — user confirmed visually)
- [x] Sidebar UI (`UI=1`) sprites match wetness/fullness/type/size combinations (verified 2026-06-01 — same test)
- [ ] Warnings fire at correct urgency thresholds with the probability scaling

### 6.3 Accident pipeline — partial (2026-06-01)

- [x] Random accident / `/forceaccident` / `/debug accident` / `/pee` (console-supported) all funnel through `HandleAccident` *(verified via /debug accident, /debug forceaccident, /pee from console)*
- [x] `accidentprone:accident_handled` integration action fires for involuntary accidents *(verified via code path at HandleAccident.java:264)*
- [x] Worn-diaper visual rebuild on `visableUnderwear=true` via `PantsCrafting.equipDiaperArmor` → `DesignRegistry.getVisibleCmd` *(verified 2026-06-01 after fixing the Show_Undies key mismatch; thick-diaper swapped to 626025 / `diapers_thick_wet` on accident)*
- [x] Inventory icons tint with dye color *(fixed 2026-06-01: added 27 `tints` arrays to leather_leggings.json range_dispatch entries)*
- [ ] Pants 626015 chain swap (not specifically retested after Show_Undies fix — same code path as the diaper chain, so very likely working)
- [ ] Binding-diaper redirect (`Binding_Diapers` flag on)
- [ ] Bedwetting (passive trigger; requires waiting or `Bedwetting=2` for during-day mode)
- [ ] Tickle accidents (requires triggering player)
- [ ] Laxative accidents (requires drinking the item)

**Known UX quirk discovered:** the client's worn-armor render appears to cache the previous slot item — after `equipDiaperArmor` rebuilds the leggings, the player has to re-equip the slot manually to see the swap. Possible vanilla rendering cache or missing `updateInventory()` packet. Filed as a follow-up.

### 6.4 Toilet + warnings

- [ ] Cauldron (not water-filled) sits as a toilet
- [ ] Iron-trapdoor lid placement orients to facing
- [ ] Lid open/close on right-click
- [ ] `/pee` and `/poop` on vs. off toilet behave correctly (relief vs. accident)
- [ ] Warning window (default 60s) gates toilet relief eligibility
- [ ] `playersOnToilet` cleans up on `PlayerQuitEvent` (no stale toilet state)

### 6.5 Furniture

- [ ] Craft + place each: crib, highchair, changing table, washer, diaper pail
- [ ] Break each (left-click + correct tool); inventory drops correctly
- [ ] Re-place in same chunk; PDC tags survive
- [ ] Restart server; furniture re-registers from spawn chunks
- [ ] Changing table laydown pose renders for other viewers
- [ ] Changing table speed bonus (33% faster) applies to changes

### 6.6 Carry

- [ ] Caregiver picks up Little (3s saddle gesture)
- [ ] Little struggles, can escape under N seconds
- [ ] Drop in crib places Little in the crib
- [ ] Drop in place releases at current location
- [ ] Nanny-initiated carry to crib/highchair/toilet completes

### 6.7 Nanny — every standing task

For each task, verify Nanny noticed, navigated, performed, and event-logged:

- [ ] **Change** (`ChangeTask`): Little above threshold, Nanny goes, change applies, log entry
- [ ] **EquipDiaper**: Little has no diaper, Nanny equips
- [ ] **Feed**: Little hunger/saturation low, Nanny feeds (with highchair routing)
- [ ] **Hydrate**: Little hydration low, Nanny gives bottle
- [ ] **RefillBottle**: Nanny refills empty bottle
- [ ] **DepositSoiled**: Nanny carries soiled diaper to pail
- [ ] **LaundryRetrieve** (priority 60): Nanny picks up wash output
- [ ] **LaundryLoad** (priority 35): Nanny loads dirty pants into washer
- [ ] **Carry**: Nanny picks up + transports as a general task
- [ ] **Discipline** (`DisciplineDispatcher`): naughty Little gets warning/punishment

### 6.8 Nanny — reactive, transient, and AI

- [ ] `ReactiveDisciplineTask` fires from `BehaviorSignals` on naughty chat
- [ ] `BehaviorScoreboard` deltas persist across `/diaperreload`
- [ ] AI chat (if enabled with a real API key) returns context-aware lines
- [ ] `<REWARD:unbind>` parsed from a real AI response → `BindingRemovalPolicy` triggers → binding diaper removed → `binding_removed` integration action fires
- [ ] Mercy-break flow: punishment running → coin flip → mercy granted → pants restored → toilet relief allowed → restore back to punishment
- [ ] VentureChat: NPC chat broadcasts to correct channel; no double-fire with vanilla chat

### 6.9 Hypnosis (Secret_Menu, now spelled correctly)

- [ ] Hypno-clock random trigger types fire
- [ ] Messing trigger gated by `Messing` global flag
- [ ] Bladder/bowels floor to 0 before a hypno-triggered accident (no over-bleed)
- [ ] Trigger persistence across restart (with the duration/max-triggers limits)

### 6.10 Membership + perks

- [ ] Patreon OAuth: sign in, tier returned, cached
- [ ] Subscribestar OAuth: same
- [ ] Permission provider: just the perm grants tier
- [ ] No membership configured → `AlwaysLockedProvider` denies all gated content
- [ ] Per-player encrypted token survives restart + decrypt
- [ ] `/diaperreload` rebuilds provider correctly

For each perk: perm + toggle + runtime:

- [ ] `accidentprone.perk.hypermess` + `/hypermess on` + UpdateStats multiplier applied
- [ ] `accidentprone.perk.hyperwet` + `/hyperwet on` + UpdateStats multiplier applied
- [ ] `accidentprone.perk.laxative.intense` + `/intenselax on` + Laxative duration and rate multipliers applied
- [ ] `accidentprone.perk.pail.bonus` + diaper-pail initial yield × `Pail_Bonus_Multiplier`
- [ ] `accidentprone.perk.backpack.t1..t6` + `/backpack` rows scale (capped by `Backpack.Max_Rows`)
- [ ] `accidentprone.perk.nannyhere` + `/nannyhere` summons Nanny + 60s cooldown
- [ ] `accidentprone.perk.forceaccident` + `/forceaccident` works
- [ ] Design-availability gating: lose a tier perm → next login revalidates → gated design falls back

### 6.11 Integrations

- [ ] Jobs Reborn on the server → at least one payout fires per category (caregiver, crafter, little) on the right action
- [ ] AdvancedJobs on the server → same
- [ ] BeautyQuests on the server → at least one quest stage advances on the right action
- [ ] PlaceholderAPI (if enabling balance display, D1) → balance line renders

### 6.12 Edge / regression

- [ ] Toggle `Accidents` global flag mid-session, save, toggle back; no per-player data corruption
- [ ] Player logs out stuck-on-toilet → rejoin, no ghost
- [ ] Cross-world TP while stuck/seated → state migrates or releases cleanly
- [ ] Encryption key file replaced → plugin refuses to decrypt rather than silently re-key
- [ ] `/diaperreload` during an active change / carry / discipline → no crash

---

## 7. Known cleanups / tech debt (not blockers but worth knowing)

- **Static-`plugin`-field anti-pattern** in ~13 classes (`HandleAccident`, `Warnings`, `PlaySounds`, `PantsCrafting`, `Changing`, `Hypno`, `PlayerInteractWithEntity`, `VentureChatHook`, `EquipArmor`, `LoadStats`, `SavePlayerStats`, `CreateDefaultStats`, `LoadSelectedSounds`). New code should not use this pattern; the Nanny + furniture subsystems correctly use constructor injection. Not worth a sweep before launch.
- **NPE risk on `getPlayerStats`** — ~73 unchecked call sites. New code should null-check. Pre-existing.
- **YAML persistence drift** — every `PlayerStats` field needs explicit `set`/`get` in `LoadStats` + `SavePlayerStats` + `CreateDefaultStats`. There's no shared schema. New fields are easy to half-add.
- **Feature-flag-toggle data loss** — toggling a feature flag OFF can drop gated data on next save; toggling ON later loads defaults. Documented in CLAUDE.md.
- **Class-name inconsistencies** — `pants`, `underwear`, `cribs`, `washer`, `Stuffies` use lower-case names. Pre-existing; don't fix on a whim.
- **Package-name typo** — `com.storynook.AccidentsANDWanrings` (sic). Don't sweep.
- **Resource folder with space** — `src/main/java/com/storynook/JSON Files/`. Pre-existing.

---

## 8. Risk register

Ranked by likelihood × impact on the launch.

| Risk | Likelihood | Impact | Mitigation |
|---|---|---|---|
| Integration action coverage drift (new action added later without YAML mapping → silent failure) | Med | Med | Implement C1 (the missing test) |
| Paci texture / model resolution broken for a CMD that's not documented | Low | Low–Med | C2 + verify each design's render in §6.5 |
| A Nanny task class registered in dispatcher but a Bukkit dependency missing on user's server | Low | High | §6.7 covers each task on a live server |
| Membership OAuth fails for a niche Patreon tier name change | Med | Low | §6.10 covers tier resolution; document fallback in admin guide |
| Scoreboard balance D1 left ambiguous → admin reports "doesn't work" | High if not decided | Low | Decide D1 |
| `behavior_score_changed` mapped by an admin → silent | Med if mentioned | Low | Decide D2 |
| Public docs show NSFW content on launch | Depends on D6 | Audience-dependent | §5 sequencing |
| Hypermess accidentally re-enabled because someone flips the flag without reading the memo | Very Low | Med | The `FEATURE_ENABLED` comment is loud; no action needed |

---

## 9. Where the source of truth lives

- **Plugin behavior:** the code, with the gating rules from `CLAUDE.md`.
- **Subsystem references:** `docs/wiki/*.md` (currently NSFW-inclusive on `main`; SFW-trimmed on `docs/sfw-1.21.4`).
- **Design intent for each feature:** `docs/superpowers/specs/<date>-<topic>-design.md` (local-only, gitignored).
- **Implementation plans:** `docs/superpowers/plans/<date>-<topic>.md` (local-only, gitignored).
- **Persistent context across Claude sessions:** the project memory files under `~/.claude/projects/.../memory/` — notably `project-hypermess-pinned`, `project-full-nanny-test`, and the various `feedback-*` rules.

If you want this doc to be the index that ties them together — link them from §3 by feature next time you edit.
