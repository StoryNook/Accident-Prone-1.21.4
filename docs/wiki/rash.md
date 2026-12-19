---
title: Rash system
description: The staged rash meter — how it builds, what each stage does, and the config keys.
---

# Rash system

Rash is the cost of staying in a used diaper too long. It builds slowly, gives a warning before anything happens, and gets worse in stages. Getting changed resets it.

## How it builds

Each player has a **rash meter** from 0% to 300%.

- The meter only rises while the diaper **visibly looks used** — from the first point at which its icon changes. A diaper that still looks clean never causes rash.
- A fuller diaper builds faster: a half-wet diaper builds at half the speed of a fully wet one.
- Wet and messy add together.
- When the diaper no longer looks used, the meter falls again.
- A change resets it to 0.

Where "looks used" starts, by what is worn:

| Worn | Wet counts from | Mess counts from |
|---|---|---|
| Underwear | 100% | 100% |
| Pull-up | 34% | 100% |
| Diaper | 25% | 50% |
| Thick diaper | 20% | 34% |

With the default settings:

| Situation | Time to reach "rash" |
|---|---|
| 100% wet diaper | 20 minutes (one Minecraft day) |
| 50% wet diaper | 40 minutes |
| 100% messy diaper | 10 minutes |
| Recovering from 100% once clean | 5 minutes |

## Stages

| Meter | Stage | What the player notices |
|---|---|---|
| below 50% | None | Nothing |
| 50% | Irritated | A warning message. No effect. |
| 100% | Rash | Slowness I (if `rash_slowness` is on) |
| 200% | Bad rash | The health effect chosen by `mode`, plus the slowness |

A diaper that is **only wet** stops just short of "bad rash" unless `Wet_Only_Can_Go_Bad` is turned on. Mess is what makes a rash turn bad.

A message is sent each time a player moves up a stage, and once when the rash has cleared. `/stats` shows the current stage and percentage.

## What a bad rash does (`mode`)

| Mode | Behaviour |
|---|---|
| `none` | No health effect. The meter is still tracked and shown. |
| `poison` | Poison I. Cannot kill. |
| `damage` | `amount` HP of damage every 2 seconds, through armour. Stops at half a heart, so it cannot kill. |
| `health_reduction` | Maximum health is lowered by `amount` hearts until the rash is no longer bad. |

Rash slowness is a separate reason that the diaper reasons are combined with: the strongest one wins.

**One owner for slowness.** Diaper fullness and rash each register a reason with `PlayerSlow` (the Nanny's leash used to, and no longer slows) (pure rules in `SlowHold`). The effect is applied once at the highest level, refreshed at the same level shortly before it runs out (so the view never jumps), and removed only when no reason is left and only if it is the one the plugin put there; a vanilla or other plugin's slowness is never removed. Before 2026-12-19 the diaper code removed and re-added the effect every cycle, which made the view zoom in and out, and it also stripped the leash's slowness (the leash has no slowness since 2026-12-19).

**The leash line.** A leashed little (Nanny discipline, Nanny_Leash_Duration_Minutes, default 10) has a thin line of crit particles from the Nanny to the little, drawn on purpose so the leash can be seen (NannyCareEngine.leashStep; see "The leash" in nanny.md). There is no slowness from it.

## Config (`config.yml`)

```yaml
Rash:
  Wet_Full_Minutes: 20      # minutes for a 100% wet diaper to reach "rash"
  Mess_Full_Minutes: 10     # minutes for a 100% messy diaper to reach "rash"
  Recover_Minutes: 5        # minutes to recover from 100% once the diaper no longer looks used
  Irritated_At: 50
  Rash_At: 100
  Bad_At: 200
  Wet_Only_Can_Go_Bad: false
  mode: poison              # none | poison | damage | health_reduction
  amount: 1                 # damage: HP every 2 s | health_reduction: hearts removed
  rash_slowness: true
```

To make rash gentler, raise the two `..._Full_Minutes` values. To make the warning come earlier, lower `Irritated_At`.

## Upgrading from an older version

Older versions used "rash points" with a threshold of 250. The saved number is reused as the percentage, so a player who had a high point total may start at "bad rash". It then recovers on its own (down to the wet-only limit while the diaper is only wet, to zero once it looks clean), or is reset by a change. The old `threshold` key is no longer used and can be deleted from `config.yml`.

## For developers

| Concern | Where |
|---|---|
| The rules (pure, unit tested) | `PlayerStatsManagement/RashModel.java`, `RashModelTest` |
| Applying it every 2 seconds, messages, effects | `PlayerStatsManagement/UpdateStats.java` |
| Settings | `Plugin.getRashSettings(NannyCareEngine.leashStep)`, rebuilt on config reload |
| Stored value | `PlayerStats.rashPoints` (key `RashPoints` in the player file) |
| Reset on change | `Event_Listeners/Changing.java` |
| Messages | `messages.yml`: `Rash_Irritated`, `Rash`, `Rash_Poison`, `Rash_Damage`, `Rash_Health_Reduction`, `Rash_None`, `Rash_Clear` |
| Testing | `/debug rash <percent>`; the test event log records `rash_stage` |

Used diapers and underwear produced by a change still carry a "Rash Points" line in their lore: it is the meter percentage at the moment of the change.

A player with the Sagging Diaper setting on never reaches "bad rash": the meter stops just short of it, and their slowness follows the sag instead (see the sagging diaper section of the particle effects page).
