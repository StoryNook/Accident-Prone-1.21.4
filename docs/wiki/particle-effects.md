---
title: Accident visual effects
description: Leak drops, stink lines and puddles - rules, config keys and the debug command.
---

# Accident visual effects

Three optional visuals, built on display entities and particles. They are **off by default**; a server owner switches them on in `config.yml`. Code lives in `com.storynook.effects` (`PlayerEffects` runs one shared task, `EffectMath` holds the pure maths).

## The effects

- **Leak drops.** While a player's diaper wetness is 100 or more: when the player stands still (under 0.03 blocks of horizontal movement over 6 ticks, on the ground) small honey drops hang at the leg holes: on the front of the thighs just below the waist (0.14 blocks in front of the body centre, anywhere across both legs), each placed once at its spot. Up to three drops hang at once, a little apart from side to side: a new one appears 0.5 to 2.5 seconds after the last, and each lets go on its own timer after 2 to 5 seconds, when the vanilla falling honey particle is spawned where it hung. The moment the player starts moving the drops are removed at once (no particle); while moving, one falling honey particle drips from between the legs, a little to the front, every 1.2 to 2.2 seconds and stays where it lands. "Behind" uses the body direction (Paper's `getBodyYaw`, falling back to the head yaw). Hidden while sneaking, swimming, gliding, sleeping, invisible or in spectator mode.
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

## Sagging diaper (hyper mess)

A diaper that visibly sags as it fills. It is **off for every player until they switch it on**: Settings menu > **Sagging Diaper**. It applies to diapers and thick diapers only.

**Wet.** A small sag that follows the diaper's wet states: damp, wet, and soaked. The soaked one is the biggest, and it is the point where the leak drops start (if the player has those on). A wet diaper swells in the middle: it droops under the crotch and puffs out by the same amount front and back, where a messy one hangs behind. Wetness never stops a player from walking.

**Messy.** Nothing shows until the diaper is full (fullness 100). From there it grows through levels 0 to 6 as fullness climbs towards `Secret_Menu.Hypermess_Threshold` (default 300). At the threshold (level 7) the diaper lifts the player off the ground and they cannot move until they are changed. It keeps growing at 1.25, 1.5 and 2 times the threshold (levels 8 to 10). A full mess adds about 50 in a diaper and 25 in a thick diaper, so the default is about 8 unchanged messes. `Hypermess_Threshold: 0` switches the whole feature off. Servers that already have a config file keep their old value (1000) until it is changed by hand.

- The player is warned when they switch the setting on, and again at levels 5 and 6.
- While stuck, a change takes `Hypermess_Change_Multiplier` times longer (default 3). A change removes the sag and sets the player down.
- Messy takes priority over wet when both apply.

**Who sees it.** Settings menu > **See Sagging Diapers** lets a player hide other players' sags (on by default). A sag that has lifted its wearer is always shown, or they would seem to float on nothing.

**Pace, rash and slowness with the setting on.** A player who switches Sagging Diaper on gets three changes, so the lift can really be reached and the way there is not a punishment:

- Their diaper takes a whole mess (a thick diaper half of one) where it normally takes half (a quarter). At the default threshold of 300 the lift comes after about three unchanged messes: roughly an hour of play (3 Minecraft days), twice that in a thick diaper, and about a third of it with the hyper mess perk. Laxatives hurry it.
- Their rash stops just short of "bad rash": slowness, but never the health effect.
- Their slowness follows the sag: none under half full, Slowness I up to level 1, II at levels 2 to 3, III at 4 to 5, IV at 6, and at 7 they cannot move.

Players with the setting off keep the normal rules. Code: `BulgeMath.messShare`, `BulgeMath.sagSlowness`, `SagDriver.on`.

**A Nanny and a stuck player.** She does not try to carry a little who is lifted (they cannot be picked up). She changes them where they sit, also during a diaper punishment, which otherwise waits for the diaper to be both wet and messy.

**Strict and Warden let it happen.** With a little who has Sagging Diaper on, a Strict or Warden Nanny does not change them while a laxative is working and the diaper already has something in it, so it can fill until they are stuck. Once they are stuck she leaves them sitting there until the laxatives have worn off, and for `Nanny.Hypermess_Hold_Seconds` (default 90) at least, and then changes them where they sit; so the diaper can go on growing to its largest. A little who is a brat meanwhile (their behaviour score falls by 8 or more) is given another dose, at most three and at least a minute apart, if she is allowed to give laxatives. She says so at each step: when she decides not to change them, when they get stuck, and when she comes to change them. She does not carry them to the table or the toilet meanwhile. When the laxative wears off before they are stuck, the ordinary change rules apply again. Sweet and Caring Nannies change as usual. Code: `nanny/HyperMessWait` (the rule is pure and tested). Test event: `nanny_hypermess_wait`.

**How it is drawn.** One item display per player shows a model from the resource pack (`assets/storynook`: `items/bulge_0.json` to `bulge_10.json` and `bulge_wet_1.json` to `bulge_wet_3.json`, with matching `models/item/` files and one shared texture `textures/item/bulge.png`). Every level is its own model, so the diaper itself stays the size of the player and only the sag grows. All of them are generated by `tools/bulge_model.py`; change the numbers there and run it again. While walking, game clients are told the model rides the player while the server keeps it separate, so it is smooth and teleports keep working. Once lifted it rests on the ground and the player sits on a hidden seat.

**Testing.** `/debug bulge <0-10|grow|off|glue|follow|turn|tp> [player]` shows any level by hand and ignores the settings. A bulge made this way stays until `/debug bulge off`.
