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
- **Triggering:** `Hypno.fireTriggers(message, hearers, speaker)` is the single entry point for chat triggers. A word only fires on a player who actually received the line (`HypnoAudience.hears`, pure and tested):
  - Plain chat (no VentureChat): `Hypno.onPlayerChat`, priority MONITOR with `ignoreCancelled` (so muted or cancelled lines are skipped and the recipient list is final); the recipients are `AsyncPlayerChatEvent.getRecipients()`.
  - VentureChat present: `VentureChatHook.onVentureChat` (the plain handler stands down). The recipients are the event's own `getRecipients()` (players in range who listen to the channel), narrowed again to those whose `MineverseChatPlayer.isListening(channel)` is true, so a player who left the channel is never reached. The code compiles against the VentureChat jar like the other VentureChat hooks (listener classes that mention VentureChat types are only registered when the plugin is installed); nothing in the shared code needs it. Any exception while working out the audience means nobody heard it.
  - A Nanny's line (she speaks through code, not a chat event): `NannyChatEngine.broadcast` passes the set of players the line was really delivered to (the VentureChat local-channel audience, or the direct owner / littles in radius / addressed player), with no speaker.
  - A player's own line does not fire their own word unless `Secret_Menu.Hypno_Self_Trigger` is true (default false).
  - For each such opted-in player it cleans expired triggers, then for each trigger whose word appears in the message (whole-word, case-insensitive; `HypnoMatcher`) it resets the expiry to `now + Hypno_Duration_Days`, rolls a 20% silent chance, and calls `HandleAccident.handleAccident`. A messing trigger is skipped for a player who has messing switched off, or when the server's Messing feature is off (`HypnoAudience.typeAllowed`); wetting has no switch of its own. Wetting and messing flags are tracked separately so the same word configured for both types fires both accidents simultaneously, but a duplicated word of the same type fires only once per message.

## Persistence and config

- **Persistence:** `hypnoPermission` (int) and `hypnoTriggers` (`List<String>` of pipe-delimited `word|type|yyyy-MM-dd HH:mm:ss|casterUUID`) under the `Hypno` feature gate. `LoadStats` migrates legacy `messingHypnoWord` / `wettingHypnoWord` String fields into triggers with default duration on first load.
- **Settings UI:** `SettingsMenu` shows a CLOCK item (gated on global `Hypno` flag) — cycles `0 → 1 → 2 → 0` on click, but is locked while `stats.hasActiveHypnoTriggers()` returns true (lore shows max-expiry remaining as `Xd Yh`).
- **Config:** `Secret_Menu.Hypno_Self_Trigger` (default false; read with that default on old servers), `Secret_Menu.Hypno_Duration_Days` (default 3) and `Secret_Menu.Hypno_Max_Triggers` (default 0 = unlimited) live under `Secret_Menu` and are loaded into `globalConfig` as `Hypno_Duration_Days` (Long) and `Hypno_Max_Triggers` (Integer).

## Phase 5b — Nanny integration

`Hypno.applyHypnosis(Player target, ItemStack clock)` is the static helper that lets a Nanny apply a hypnosis trigger autonomously. The 4th `HypnoTrigger` arg (`casterUUID`) is a **String**, not UUID — A Nanny passes her own UUID through the three-argument form `applyHypnosis(target, clock, caster)`; triggers saved before that have no caster. See `docs/wiki/nanny.md` Phase 5b for the dispatch path.

## Cursed items

`BindingDiaper` builds a cursed binding diaper (NamespacedKey `cursed`, `PersistentDataType.BYTE`, lore "Cursed: Binding Enchantment") gated by `Secret_Menu.Binding_Diapers`. `Hypno` adds the cursed clock recipe and rejects ingredients tagged with the `cursed` key. The `TutorialBook` references "Cursed Diapers" as a hidden setting.

## A Nanny using the word

A Nanny who is allowed hypnosis works her little's trigger word into what she says, rarely. The words she casts are everyday words that fit any sentence ("now", "just", "still", "keep"), so she never has to change the subject to say one and the little cannot tell which word it is.

- **Which words.** Only triggers she cast herself (or older ones with no caster recorded). A word another player set is not hers to use.
- **How many.** At most `Secret_Menu.Hypno_Nanny_Max_Active` (default 2, 0 = no limit of her own) words that she cast are active on one little at a time. `Hypno.mayCast` enforces it (so does the server-wide `Hypno_Max_Triggers`, default 0 = none), before she takes a clock or says her line, and `DisciplineDispatcher` counts her hypnosis as "running" only when she has that many (before, any word from anyone counted, so she could never add a second). She never casts a word the little already has active. Only her two newest words are ever used (`HypnoWords`).
- **When** (`TriggerWeave`, pure and tested; kept in memory, so a restart starts a new rest). Each line she says to the little has a chance of carrying a word: 1 in 10, 1 in 4 while a diaper punishment runs, times a boost for a stricter mood (Strict 1.3, Warden 1.6) and a worse band (Moderate 1.1, Serious 1.2, Severe and floor 1.4), at most 6 in 10. After the hypnosis and after each use she rests 3 to 9 minutes, shorter by the same boost. Never in two lines in a row (the line after a request is always left alone), never while the little sleeps, never without their hypnosis opt-in (permission 1 or 2; 0 means no words at all), and with two active words she alternates. She does not work a word in during the minute after a toilet trip she allowed.
- **How, AI tier.** The due word goes in the `wev` prompt section: use that exact word once, as an ordinary word inside what she was going to say anyway; do not change the subject for it, not first or last, no quotes or capitals, no repeat, never mention words, triggers or hypnosis. Her reply is not edited. If it does not contain the word (whole word, any case, `TriggerWeave.said`), nothing is counted and the word stays due (asked again two lines later; dropped after 15 minutes without success).
- **How, written tiers.** Same policy, but nothing is added to a line. When a word is due and she is about to say a line from a category that may carry one, she prefers a line of that category and mood that already contains the word (`NannyChatEngine.pickBasicLine` with the little, `LinePicker.pickWith`, `WeaveLines`; placeholders such as `{little}` do not count as words, and a line she used lately is skipped). If no line does, she says a normal line and the word stays due. Categories that never carry a word: refusals and redirects, her laxative talk, toilet answers, care-request answers, urgent warnings and the line she says while casting (`WeaveLines.eligible`). The old `weave_carrier` remarks are gone.
- **Counting and firing.** Every line she says goes through `NannyChatEngine.broadcast`, which calls `Hypno.fireTriggers(line, heardBy, null)` for all tiers (only the players the line was delivered to can be reached), so a word she says fires the little's reaction exactly once; the weave only counts it as a use when the line really contains it (`noteTriggerWordsSaid`). It never fires anything itself. A line that holds the word by chance counts as a use too.

- **How, AI tier: the code makes sure.** The model is asked to use the word once (the `wev` sentence). Models obey only some of the time (2 to 5 of 8 turns in a long test), so when she reacts to an EVENT (a diaper check, a change, an accident, an idle remark) and the reply lacks the word, `TriggerSwap` swaps the reply for a written line of that event's category and mood that already contains the word (same rules and deny list as the written tiers). A reply to something the little typed is never swapped, because a canned line would not answer them: the word just stays due. A reply that carried a punishment, reward, care or permission tag that code accepted, or that another guard already replaced, is also left alone. If no written line holds the word, the reply stays and the word stays due.

Test events: `nanny_trigger_weave_asked`, `nanny_trigger_weave_said` and `nanny_trigger_weave_swapped` (how often the swap happens).

## Trigger word list

`HyponosisWords.yml` has two lists.

- `words`: what players' clocks and `/hypno` tab completion use. It deliberately holds everyday and topic words ("why", "big", "food", "tired", "please", "carrot", ...): the owner wants some players to be triggered very often, so it is left as it is (an earlier tidy-up that swapped them for rare words was reverted on the owner's instruction).
- `nanny_words`: the only list a Nanny casts from (`Plugin.getRandomNannyHypnoWord`). About 30 topic-neutral words that she already says all the time in every mood (adverbs, common verbs, fillers: now, just, still, right, again, soon, well, good, time, keep, see, need, come, like, stay, hold, back, here, there, look, out, get, some, while, more, away, over, take, something, nothing, make). A server whose file has no `nanny_words` key (or an empty one) uses the list bundled in the jar (`NannyWordList.resolve`). The words came from `tools/nanny_word_stats.py`, which reports in what share of her written lines (per mood) each word appears. `NannyWordsYamlTest` keeps the list honest: every word is in at least 3 written lines of every mood, none is a topic word or one of her constant words, and none fires on a different word she says through the cute-spelling matching (it would turn "wet" into "let" and "of" into "off", which is why those two, and "all" ("aw"), are not in the list). If the written lines change a lot, run the script again.

Matching is whole word, case-insensitive (`HypnoMatcher`, `Hypno_Whole_Word_Matching`, default true; `HypnoWordListTest` checks that no bundled word fires inside a longer word), with optional cute spellings. A word already set on a player lives in the player's data and keeps working whatever the lists say.

## Notes on the hypnosis code

Fixed 2026-12-19: a clock with no word and an empty `HyponosisWords.yml` made a trigger with a null word; the Nanny could cast the same word twice; a cast that the limits would refuse still made her speak her hypnosis line (`doHypnotize` now checks `Hypno.mayCast` first); words fired for every online player on every line, including lines said far away or in a channel they had left, by the little themselves, and from cancelled chat (see Triggering); a messing trigger fired on a player with messing off;  a Nanny could hypnotise a little whose permission is "caregivers only" (1) even when her owner is not one of their caregivers (`doHypnotize` now asks `HypnoAudience.nannyMayHypnotize`).

Left as designed: the permission cannot be changed in the settings while any word is active ("Hypnosis: Active - Cannot Disable", `SettingsMenu`): it stops a hypnotised player undoing it in a click, and each trigger expires after `Hypno_Duration_Days` anyway.
