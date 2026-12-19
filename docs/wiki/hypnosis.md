---
title: Hypnosis subsystem
description: Trigger words, programming, persistence, and cursed items.
---

# Hypnosis subsystem

Fully shipped. Trigger-word system that fires accidents on chat messages.

## Lifecycle

- **Crafting:** cursed clock recipe (`Hypno.onPrepareCraft`) — clock + book of Curse of Binding → Hypnosis Clock with PDC keys `hypnosis` (byte), `crafted_by` (name), `crafted_by_uuid` (UUID string), and a default `HypnoTriggerWord` (random from `HyponosisWords.yml`).
- **Programming:** `/hypno <word> <type>` (type = `wetting`|`messing`) writes both `HypnoTriggerWord` and `HypnoType` PDC keys onto the held clock. The clock's lore shows `Trigger: <word>` + `Type: <type>` to the crafter only (UUID-matched, follows the laxative pattern via `InventoryOpenEvent` / `InventoryCloseEvent` / `EntityPickupItemEvent`); lore is null for everyone else.
- **Application:** caster right-clicks target with the clock; 5-second boss-bar cast (`handleRightClickHold`); on success `handleInteraction` enforces opt-in (`hypnoPermission` 0/1/2 = Off/CaregiversOnly/Anyone), caregiver gating, and the `Hypno_Max_Triggers` cap, then adds a `HypnoTrigger(word, type, expiry, casterUUID)` to the target's `PlayerStats.hypnoTriggers` list.
- **Triggering:** `Hypno.fireTriggers(message)` is the single entry point for chat triggers; called from `Hypno.onPlayerChat` (sync-scheduled from `AsyncPlayerChatEvent`, only when VentureChat is absent) and from `VentureChatHook.onVentureChat`. For each online opted-in player it cleans expired triggers, then for each trigger whose word appears in the message it resets the expiry to `now + Hypno_Duration_Days`, rolls a 20% silent chance, and calls `HandleAccident.handleAccident` with `MessageType` `Hypno_Wetting` / `Hypno_Messing` / `SILENT`. Wetting and messing flags are tracked separately so the same word configured for both types fires both accidents simultaneously, but a duplicated word of the same type fires only once per message.

## Persistence and config

- **Persistence:** `hypnoPermission` (int) and `hypnoTriggers` (`List<String>` of pipe-delimited `word|type|yyyy-MM-dd HH:mm:ss|casterUUID`) under the `Hypno` feature gate. `LoadStats` migrates legacy `messingHypnoWord` / `wettingHypnoWord` String fields into triggers with default duration on first load.
- **Settings UI:** `SettingsMenu` shows a CLOCK item (gated on global `Hypno` flag) — cycles `0 → 1 → 2 → 0` on click, but is locked while `stats.hasActiveHypnoTriggers()` returns true (lore shows max-expiry remaining as `Xd Yh`).
- **Config:** `Secret_Menu.Hypno_Duration_Days` (default 3) and `Secret_Menu.Hypno_Max_Triggers` (default 0 = unlimited) live under `Secret_Menu` and are loaded into `globalConfig` as `Hypno_Duration_Days` (Long) and `Hypno_Max_Triggers` (Integer).

## Phase 5b — Nanny integration

`Hypno.applyHypnosis(Player target, ItemStack clock)` is the static helper that lets a Nanny apply a hypnosis trigger autonomously. The 4th `HypnoTrigger` arg (`casterUUID`) is a **String**, not UUID — A Nanny passes her own UUID through the three-argument form `applyHypnosis(target, clock, caster)`; triggers saved before that have no caster. See `docs/wiki/nanny.md` Phase 5b for the dispatch path.

## Cursed items

`BindingDiaper` builds a cursed binding diaper (NamespacedKey `cursed`, `PersistentDataType.BYTE`, lore "Cursed: Binding Enchantment") gated by `Secret_Menu.Binding_Diapers`. `Hypno` adds the cursed clock recipe and rejects ingredients tagged with the `cursed` key. The `TutorialBook` references "Cursed Diapers" as a hidden setting.

## A Nanny using the word

A Nanny who is allowed hypnosis works her little's trigger word into what she says, rarely, so the little cannot easily tell which word it is.

- **Which words.** Only triggers she cast herself (or older ones with no caster recorded). A word another player set is not hers to use.
- **How many.** At most `Secret_Menu.Hypno_Nanny_Max_Active` (default 2, 0 = no limit of her own) words that she cast are active on one little at a time. `Hypno.mayCast` enforces it (so does the server-wide `Hypno_Max_Triggers`, default 0 = none), before she takes a clock or says her line, and `DisciplineDispatcher` counts her hypnosis as "running" only when she has that many (before, any word from anyone counted, so she could never add a second). She never casts a word the little already has active. Only her two newest words are ever used (`HypnoWords`).
- **When** (`TriggerWeave`, pure and tested; kept in memory, so a restart starts a new rest). Each line she says to the little has a chance of carrying a word: 1 in 10, 1 in 4 while a diaper punishment runs, times a boost for a stricter mood (Strict 1.3, Warden 1.6) and a worse band (Moderate 1.1, Serious 1.2, Severe and floor 1.4), at most 6 in 10. After the hypnosis and after each use she rests 3 to 9 minutes, shorter by the same boost. Never in two lines in a row (the line after a request is always left alone), never while the little sleeps, never without their hypnosis opt-in (permission 1 or 2; 0 means no words at all), and with two active words she alternates. She does not work a word in during the minute after a toilet trip she allowed.
- **How, AI tier.** The due word goes in the `wev` prompt section: use that exact word once, as an ordinary word. Her reply is not edited. If it does not contain the word (whole word, any case, `TriggerWeave.said`), nothing is counted and the word stays due (asked again two lines later; dropped after 15 minutes without success).
- **How, written tiers.** The same policy, with small carrier remarks per mood (`weave_carrier` in `nanny_messages.yml`, `{word}` in each, written to work with any word): they replace one of her idle lines, or follow a keyword reply.
- **Counting and firing.** Every line she says goes through `NannyChatEngine.broadcast`, which already calls `Hypno.fireTriggers(line)` for all tiers, so a word she says fires the little's reaction exactly once; the weave only counts it as a use when the line really contains it (`noteTriggerWordsSaid`). It never fires anything itself. A line that holds the word by chance counts as a use too (easy with words such as "please").

Test events: `nanny_trigger_weave_asked` and `nanny_trigger_weave_said`.

## Known problems in the hypnosis code (2026-12-19)

Fixed: a clock with no word and an empty `HyponosisWords.yml` made a trigger with a null word (`Hypno.handleInteraction`); the Nanny could cast the same word twice (`spawnHypnoClock`); a cast that the limits would refuse still made her speak her hypnosis line and use a clock (`doHypnotize`, now checks `Hypno.mayCast` first).

Not fixed (design or too big to change safely here): `fireTriggers` reacts for every online player to every line, including lines said far away and by the little themselves (`Hypno.java` `fireTriggers`); the chat handler does not skip cancelled or muted chat; a messing trigger fires on a player who has messing switched off (`HandleAccident` was not checked); many words in `HyponosisWords.yml` are common ("why", "big", "food", "tired", "please", "farm"), so she and everybody else set them off by accident; the permission cannot be changed in the settings while any word is active; `Hypno.handleInteraction` lets a player with permission 1 be hypnotised only by caregivers but a Nanny with permission 1 is always allowed (`applyHypnosis` only checks `> 0`).
