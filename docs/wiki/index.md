---
title: Subsystems overview
description: Index of subsystem reference pages.
---

> 📖 These pages are also published at **[storynook.github.io/Accident-Prone-1.21.4](https://storynook.github.io/Accident-Prone-1.21.4/)** — same content, with sidebar nav, search, and the Story Nook theme. The version you're reading now is the raw source.

# Accident-Prone Wiki

Detailed reference docs that don't need to live in `CLAUDE.md`. Open the relevant page when you're working on that subsystem.

## Subsystems

- [Nanny NPC system](nanny.md) — full per-phase component reference (Phases 1–6, all shipped). Includes Citizens2 wiring, care behaviors, navigation, chat engine, discipline tiers, membership integration, and the OAuth/encryption stack.
- [Hypnosis subsystem](hypnosis.md) — Hypnosis Clock crafting, programming, application, triggering, persistence, and config. Includes the related "Cursed" items.
- [Toilet & Warning system](toilet-warnings.md) — intent-driven toilet relief eligibility (`canRelieveOnToilet`), probability-scaled warnings, session-only Plugin maps, `/pee`/`/poop` context branching, config keys, and the `relieveOnToilet` vs `handleAccident` distinction.
- [Paci system](paci.md) — cosmetic head-slot pacifier items + optional Curse of Binding.
- [Laxative and diuretic](laxative-diuretic.md) — what both do, the faster hunger and thirst, stacking and caps, and how the Nanny doses them (order dose, back-to-back burst, punishment ladder).
- [Rash system](rash.md) — the staged rash meter (irritated → rash → bad rash), how fast it builds, health effects (none/poison/damage/health_reduction), and config keys.
- [Design Registry](design-registry.md) — adding new visual design variants (e.g. Goodnite Pull-Up Stars). Auto-detect script + `/add-design` skill — drop PNGs in a folder, run two commands, done.
- [Resource pack — 1.21.4 format](resource-pack-1-21-4.md) — technical reference for the post-migration pack layout: `range_dispatch` items, equipment definitions, and the nested-`select`-on-trim leather_leggings shape.
- [Accident visual effects](particle-effects.md) — leak drops, stink lines and puddles: rules, `Effects:` config keys (off by default), `/debug fx`.
- [Plugin dependencies](dependencies.md) — Maven dependencies, `plugin.yml` softdepends, and runtime detection logic (VentureChat / Citizens / PlaceholderAPI).
- [Integrations](integrations.md) — Jobs Reborn / AdvancedJobs / BeautyQuests bridge: `AccidentProneActionEvent`, the 14-action catalog, and how to wire jobs/quests on top.
- [Crib](crib.md) — display-entity crib, the shared `CribSpawner`, and the automatic conversion of cribs from the old plugin (1.2.4) when a world is brought over (`Furniture.Convert_Old_Furniture`).
- [Washer](washer.md) — the washing machine as a barrier block plus a model, washed by one shared plugin task with a virtual furnace screen (no furnace block, so no hoppers), and the automatic conversion of old furnace washers (`Furniture.Convert_Old_Furniture`).
- [Changing Table](changing-table.md) — placeable 2-block furniture: lie-down (packet NPC clone in `Pose.SLEEPING`), 9-slot clean-only storage, recolor, dual-interaction hitbox, placement-transform tuning.
- [Nanny AI chat allowances](ai-usage.md) — server-host guide: tiers with a dollar allowance and a permission, prices, guest charges, starter credit, purchased credit (`/nanny credit`), `/nanny usage`.
- [Nanny AI Membership](membership.md) — Permission node / Patreon OAuth / Subscribestar OAuth as a composite OR. Master switch, persistence rules, Campaign_ID lookup with example response, OAuth helper page, and the common-pitfalls list.

## Other docs in this repo

- `docs/superpowers/specs/` — design specs (read before planning a phase).
- `docs/security/hardening.md` — admin hardening guide for at-rest encryption.
- `docs/security/oauth-redirect.html` — reference static helper page for OAuth code-paste flow.
- `docs/membership-setup.md` — admin setup guide for Patreon / Subscribestar / Permission paths.

## Skins on an offline test server

An offline-mode server shows everyone the default skin. Put a `skins.yml` in the plugin folder with an entry per player name (`value` and `signature` of a signed texture from Mojang) and that skin is put on the player when they join. It does nothing on an online-mode server, without the file, or on a server that is not Paper. A Nanny whose skin setting is the name of an entry in this file wears that skin (on any server); any other name is taken as a player name. Code: `debug/OfflineSkins`.

## Player size

The Settings menu has a **Player Size** button (armour stand): left click for the next size, right click for the previous. The default sizes are 0.25, 0.5, 0.75, 1 and 1.25 times normal. It uses the game's own scale attribute, so the hitbox, eye height and reach change with it, and it is put back on each join. `Settings_Menu.Player_Size: false` removes the button and returns players to normal size; `Settings_Menu.Player_Sizes` lists the sizes offered (0.1 to 2.0). What is drawn on or around a player follows their size: the sagging diaper and the seat of a lifted one, leak drops, stink lines, and the lying-down double shown on a changing table. Seats on furniture and being carried are placed by the game itself. Code: `PlayerSize` (the choosing is pure and tested).
