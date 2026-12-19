---
title: Washer
description: The washing machine as a barrier block plus a model, run by the plugin instead of a furnace, and the automatic conversion of old furnace washers.
---

# Washer

The washing machine turns soiled cloth pants and undies into clean ones. Since this redesign it is **not a furnace block any more**: it is one `BARRIER` block with an `ItemDisplay` showing the existing washer model (a `FURNACE` item with custom model data 626014, `item/washer` in the resource pack) and one `Interaction` entity as the click box, built the same way as the changing table. The plugin runs the washing itself.

## What players see (unchanged)

- Craft it as before; place it by right-clicking a block with it. It faces the player who placed it, like the furnace did.
- Right-click opens a furnace screen titled **Furnace** with input, fuel and output. Washable items go in the input (soiled pants 626016-626018 and soiled undies 626019-626021, as before; any other leather leggings with a custom model are accepted too, and come out unchanged), a fuel (coal, charcoal, planks...) in the fuel slot. The result slot is take-only.
- One wash takes 10 seconds. Fuel is burned only when there is something to wash and room in the output, and lasts as long as in a furnace (coal washes 8 items). Soiled pants (626016-626018) come out as clean pants (626015), soiled undies (626019-626021) as clean undies (626002), and the lore is cleared.
- Left-click (punch) it or break the barrier to take it down: contents and the Washing Machine item drop once, nothing is lost. Protection plugins are asked first with a look-alike break event, as for the changing table.

## What changed on purpose

- **Hoppers no longer work with it.** A barrier is not a container, so a hopper cannot fill or empty it (a real furnace took items from a hopper above and gave to one below). Hoppers are not emulated. Nothing in the plugin or the Nanny used hoppers with the washer.
- It no longer glows or crackles like a lit furnace by itself; a running washer plays a soft furnace crackle now and then.
- Items that do not belong (anything but washable things in the input, non-fuel in the fuel slot, anything put into the output) are refused instead of just sitting there.
- One wash makes exactly one item (the old code copied the whole input stack's size into the result).

## How it works

Package `furniture/washer`:

| Class | Job |
|---|---|
| `WasherRules` (pure) | marker rule for old washers, facing to yaw, the display transform constants, placement verdict |
| `WashProgress` (pure) | the burn/cook timer, stepped event to event |
| `WasherFuel` (pure) | burn ticks per fuel material |
| `WasherStore` | `<dataFolder>/Washers/<id>.yml` (items and timer), written atomically |
| `Washer`, `WasherRegistry`, `WasherPdcKeys` | the placed washer, the index by block/chunk/id, own PDC keys (`washer_id`, `washer_yaw`, `washer_anchor_x/y/z`, `washer_display_uuid`, `washer_owner_uuid`), tag `accidentprone.washer` |
| `WasherSpawner` | the one place a washer is built (barrier, display, click box) and taken down |
| `WasherListener` | placing, opening, breaking (left click, block break, explosion), registering washers when a chunk's entities load, re-creating a lost model |
| `WasherManager` | the virtual furnace GUI, the slot rules, and the **single shared task** |

**GUI.** `Bukkit.createInventory(holder, InventoryType.FURNACE, "Furnace")`: the furnace's own screen with no block behind it. A virtual inventory has no furnace rules, so `WasherManager` enforces which items go into which slot (clicks, shift-clicks and drags) and moves the flame/arrow for viewers each visit.

**Ticking.** One repeating task for all washers, every 20 ticks. It only visits washers in an *active* set (burning, part-way through a wash, or loaded and ready to start); a washer leaves the set when it has nothing to do, so idle washers cost nothing. A washer's state is read when its chunk's entities load and saved and dropped when the chunk unloads, so time passes for it only while its chunk is loaded, as with a furnace. State is also saved when a wash finishes, when the screen closes, and every 30 visits for washers that moved, and on plugin disable.

**Where it sits.** All the look constants are in `WasherRules` (`DISPLAY_SCALE`, `DISPLAY_FORWARD_SHIFT`, `DISPLAY_LIFT`, `DISPLAY_YAW_OFFSET_DEGREES`, hitbox size). The old look came from the model's own `fixed` display transform inside the item frame: scale 2.15 x the frame's 0.5 = 1.075 blocks, centred 0.034 blocks in front of the furnace's centre, front towards the player. The new display reproduces exactly that (scale 1.075, shift 0.034 along the front, lifted 0.5 to the cell middle, `NONE` transform, rotated so the model's north-facing front points back at the placer). It could not be checked in game: if the front shows to the wrong side, change `DISPLAY_YAW_OFFSET_DEGREES` to 180; if it looks too big, set `DISPLAY_SCALE` to 1.0.

## Nanny

`LaundryLoadTask` and `LaundryRetrieveTask` find washers through the registry (`NannyCareEngine.findNearestWasherAny`, which also still finds old furnace washers), stand on the spot beside it (`StandBeside`, which now treats a barrier as a block she works at) and use `WasherManager.load` / `takeOutput` instead of a furnace inventory. `HomeScanner` remembers a registered barrier as a washer; `HomeBlockListener` counts opening one as using that place.

## Upgrading a world: converting old washers

Old washers were a `FURNACE` block whose tile-entity data held the marker `CustomModelData = 626014`, plus an invisible item frame in front holding the model. `LegacyWasherConverter` (decisions in the pure `LegacyWasherRules`) replaces each one with a current washer **in the same spot and facing, keeping the items and the wash in progress**.

- A furnace is converted only if it is a plain `FURNACE` with the marker. Two markers count: under the current plugin's namespace (`accident-prone:custommodeldata`) and under the first plugin version's name (`diaperplugin:custommodeldata`; worlds from 1.2.4 carry only that one). A furnace without the marker is never touched.
- Block entities are not entities, so each chunk's furnaces are looked at when the chunk loads (on Paper only furnaces are listed) and once over the loaded chunks at startup. A chunk is checked when both its blocks and its entities are loaded, because the item frame is an entity.
- Steps: read input, fuel, output, burn time, cook progress and facing; write the new washer's state file; empty the furnace (so replacing it cannot drop anything), place the barrier, spawn the display and click box, register; then remove the item frame(s) holding the washer model at the stored frame cell and the cell in front. Anything that fails puts the furnace back with its items.
- A furnace somebody has open is retried a few times, then on the next chunk load. Running it twice does nothing (idempotent).
- Every conversion logs `[Washer] Converted old washer at <world> x y z`; startup logs one `[Washer] Enable scan` line; a washer that cannot be converted safely stays as it was and one line says why.
- Turn it off with `Furniture.Convert_Old_Furniture: false` (the same switch as the crib). With it off, old furnace washers keep working through the old `Event_Listeners/washer` code, but note that worlds from 1.2.4 carry the old namespace, which that old code never recognised.

See also [Crib](crib.md) for the same mechanism on cribs.
