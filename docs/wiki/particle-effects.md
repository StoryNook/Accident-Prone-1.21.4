---
title: Accident visual effects
description: Leak drops, stink lines and puddles - rules, config keys and the debug command.
---

# Accident visual effects

Three optional visuals, built on display entities and particles. They are **off by default**; a server owner switches them on in `config.yml`. Code lives in `com.storynook.effects` (`PlayerEffects` runs one shared task, `EffectMath` holds the pure maths).

## The effects

- **Leak drops.** While a player's diaper wetness is 100 or more, a small honey drop hangs behind the hips and moves with the player (it rides the player as a passenger and is offset by the body yaw). Every 3 to 5 seconds it falls: the vanilla falling honey particle is spawned where the drop hung, the drop is hidden briefly, then it returns. It is hidden while sneaking, swimming, gliding, sleeping, invisible or in spectator mode.
- **Stink lines.** While diaper fullness is 100 or more, three wavy lines of olive dust particles rise from just behind the hips. They use the same hide rules as the drop.
- **Puddles.** A flat puddle appears under the player when a wetting happens while the diaper is already full, when it pushes wetness past 100, or when there is no protection at all (plain underwear). It needs solid floor within 3 blocks below the feet. A new leak within 1.2 blocks of the player's own puddle enlarges it (up to 1.8 wide) and resets its timer. Limits: 3 puddles per player and 150 on the server; the oldest goes first.

## Player setting

Settings menu > Particle Effects (needs opt-in): 0 none, 1 leaking (drops and puddles), 2 stink lines, 3 both.

## Config (`Effects:` in config.yml)

| Key | Default | Meaning |
|---|---|---|
| `Leak_Drops` | `false` | Enable the hanging drop. |
| `Stink_Lines` | `false` | Enable stink lines. |
| `Puddles` | `false` | Enable puddles. |
| `Puddle_Seconds` | `90` | How long a puddle stays before it shrinks away. |
| `Puddle_Material` | `YELLOW_STAINED_GLASS` | Block used for the puddle. |

`/diaperreload` re-reads these keys.

## Clean-up

Every display is non-persistent and tagged `ap_fx`. They are removed on plugin disable, on player quit, death, world change and teleport (drops), and any stray tagged display is removed on enable and when entities load.

## Debug command

`/debug fx <drops|stink|puddle|off> [player]` (permission `accidentprone.debug`). `drops` and `stink` force the effect on for 60 seconds regardless of config, setting and diaper state; `puddle` places one puddle at the player now; `off` clears the player's forced effects and puddles.
