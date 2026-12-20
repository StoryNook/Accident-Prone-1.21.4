---
title: Laxative and diuretic
description: What the laxative and the diuretic do, how they stack, the faster hunger and thirst, and how the Nanny uses them.
---

# Laxative and diuretic

Two items that change how fast the body fills. The **laxative** speeds up the bowels. The **diuretic** speeds up the bladder. Both are made the same way, both are eaten or drunk, and both stack the same way.

## The diuretic

- **The item:** a Diuretic (glowstone dust with the diuretic picture, model 626013). Craft one from a single melon slice. `/debug give <number> <player> diuretic` gives some.
- **Putting it in food or a drink:** craft a Diuretic together with one food, or brew it into a potion at a brewing stand (the same as the laxative). Only whoever made the food or drink sees the "Has Diuretic" line; to everyone else it looks normal. A caregiver can feed it to a little in the usual way.
- **The effect:** after about 1 to 3 minutes the bladder fills **3 times** as fast (`Diuretic.Bladder_Fill_Multiplier`), and the thirst bar also goes down 1.5 times as fast (`Diuretic.Thirst_Drain_Multiplier`). The player gets one small message when it starts. Each dose adds about one minute; doses add up to `Diuretic.Max_Minutes` (default 30, the same as the laxative) and anything beyond is lost. It is saved with the player, so it survives a relog.
- **Switch:** `Diuretic.Enabled`. There is no per-player switch for wetting, so unlike the laxative (which follows the player's messing setting) the diuretic follows only this server switch (and a player who has not opted in is not affected at all).

## Faster hunger and thirst

- While a **laxative** works, the food bar goes down faster (`Laxative.Hunger_Drain_Multiplier`, default 1.5). It is done by adding a little vanilla hunger exhaustion every 2 seconds, so the normal rules still apply: nothing happens in creative, spectator or peaceful, and it never takes a player below 6 food points, so it cannot starve anybody.
- While a **diuretic** works, the plugin's thirst (hydration) goes down faster (`Diuretic.Thirst_Drain_Multiplier`, default 1.5).
- 1.0 turns either one off.

## The Nanny

- **The "use your diaper" order:** when a little held it after she told them to use their diaper, a Warden (or a Strict or Caring one at the second scolding) may dose them. If the need they named was **pee** it is a diuretic; for **poop** or either it is a laxative. She says one line that only says she is helping them along. The same dose gap (`Laxative_Redose_Gap_Minutes`) and her own cap (`Diuretic_Nanny_Max_Minutes`, default 20) apply.
- **Back to back:** when she is extra naughty (the behaviour score is Severe or worse) and the little is trapped (Locking Pants on, or she has them in a crib, a trap hold, a high chair or on her leash) and they ignored the order, the gap is waived and she may give up to 3 doses (Warden), 2 (Strict) or 1 (Caring) at once, never past her own cap. One dose is about one minute, so 3 doses use 3 of the 20 minutes. `Nanny.Behavior.Diaper_Order_Burst_Max_Doses` sets the most (1 turns it off). She speaks once.
- **Punishment:** the diuretic is also a punishment on her ladder (capability `FORCE_FEED_DIURETIC`, on in the Advanced tab for a Custom Nanny, on by default for a Warden), treated like the laxative: the same score bands, the same re-dose exception at Serious or worse, and her own cap. A laxative and a diuretic can work at the same time. It does nothing if accidents are switched off on the server. A diuretic she gave counts as a punishment running on the little. She conjures the dose herself: no stock is used.
