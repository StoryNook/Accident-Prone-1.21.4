---
title: Accident visual effects
description: Leak drops, stink lines and puddles - rules, config keys and the debug command.
---

# Accident visual effects

Three optional visuals, built on display entities and particles. They are **off by default**; a server owner switches them on in `config.yml`. Code lives in `com.storynook.effects` (`PlayerEffects` runs one shared task, `EffectMath` holds the pure maths).

## The effects

- **Leak drops.** While a player's diaper wetness is 100 or more: when the player stands still (under 0.03 blocks of horizontal movement over 6 ticks, on the ground) a small honey drop hangs at the back of the legs (0.12 blocks behind the body centre), placed once at that spot. Up to three drops hang at once, a little apart from side to side: a new one appears 0.5 to 2.5 seconds after the last, and each lets go on its own timer after 2 to 5 seconds, when the vanilla falling honey particle is spawned where it hung. The moment the player starts moving the drops are removed at once (no particle); while moving, one falling honey particle drips from the centre of the body, between the legs, every 1.2 to 2.2 seconds and stays where it lands. "Behind" uses the body direction (Paper's `getBodyYaw`, falling back to the head yaw). Hidden while sneaking, swimming, gliding, sleeping, invisible or in spectator mode.
- **Stink lines.** While diaper fullness is 100 or more, three stink lines come from just behind the hips, using the same hide rules as the drop. Two styles (`Effects.Stink_Style`): `lines` (default) draws each line as a text display showing one wavy olive character from the built-in font (no resource pack): it appears small behind the hips, rises in place about 0.9 blocks and grows while fading out over about 1.6 seconds, with a new line every 8 ticks (at most 6 per player); `dust` uses olive dust particles that rise in a wavy trail.
- **Puddles.** A flat puddle appears under the player when a wetting happens while the diaper is already full, when it pushes wetness past 100, or when there is no protection at all (plain underwear). It needs solid floor within 3 blocks below the feet. A new leak within 0.45 blocks (horizontally, same floor level) of the player's own puddle makes that puddle grow (up to 1.8 wide) and resets its timer; a leak further away makes a new puddle, even if it overlaps an existing one. Each puddle sits 0.002 to 0.016 blocks above the floor (8 steps in creation order) so overlapping puddles do not flicker. Limits: 5 puddles per player and 150 on the server; the oldest goes first. A puddle goes away in four ways: its timer runs out (`Puddle_Seconds`); rain falls on it (storm, open sky above, a biome where it rains), which shrinks it a little every 2 seconds until it is gone, about 20 seconds for a fresh one and 50 for the largest; water flows over it or its spot is waterlogged, which removes it at once; or a dry sponge is placed within 2.5 blocks (2 up or down), which soaks up every puddle in reach and turns into a wet sponge.

## Player setting

Settings menu > Particle Effects (needs opt-in): 0 none, 1 leaking (drops and puddles), 2 stink lines, 3 both.

## Config (`Effects:` in config.yml)

| Key | Default | Meaning |
|---|---|---|
| `Leak_Drops` | `false` | Enable the hanging drop. |
| `Stink_Lines` | `false` | Enable stink lines. |
| `Stink_Style` | `lines` | `lines` (drawn wavy lines) or `dust` (particles). |
| `Puddles` | `false` | Enable puddles. |
| `Puddle_Seconds` | `90` | How long a puddle stays before it shrinks away. |
| `Puddle_Material` | `YELLOW_STAINED_GLASS` | Block used for the puddle. |

`/diaperreload` re-reads these keys.

## Clean-up

Every display is non-persistent and tagged `ap_fx`. They are removed on plugin disable, on player quit, death, world change (drops and stink lines), and any stray tagged display is removed on enable and when entities load.

## Debug command

`/debug fx <drops|stink [dust|lines]|puddle|off> [player]` (permission `accidentprone.debug`). `stink` shows the configured style unless `dust` or `lines` is given, so the two can be compared without editing config. `drops` and `stink` force the effect on for 60 seconds regardless of config, setting and diaper state; `puddle` places one puddle at the player now; `off` clears the player's forced effects and puddles.
