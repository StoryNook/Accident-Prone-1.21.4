---
title: Crib
description: Display-entity cribs, and how cribs from the old plugin (1.2.4) are converted automatically.
---

# Crib

A placed 2-cell crib: an `ItemDisplay` (the model), an `Interaction` (hitbox, carries all saved data in its PDC and the `accidentprone.crib` tag) and an entry in `CribRegistry`. The bed is placed by the player afterwards; carrying a little to bed needs a whole bed in the crib (`Crib.hasBed()`). Placing, breaking and carrying live in `CribListener`, the carry classes and `CribContainmentTask`.

`CribSpawner.spawn` is the single place a crib is built. Hand placement and the old-crib conversion below both call it.

## Upgrading a world from the old plugin (1.2.4)

1.2.4 cribs were one invisible armor stand named `Crib`, wearing a `SLIME_BALL` with custom model data 627000-627009 as a helmet, in the air cell above the floor. They have no tags and no saved data. The current plugin only keeps them as an old fallback (they are not carried to).

On startup (chunks already loaded) and whenever a chunk's entities load, `LegacyFurnitureConverter` replaces each one with a current crib in the same cell, turned the same way, and removes the stand. Nothing is dropped. A bed already in the crib stays.

- An armor stand is converted only if it is invisible, named exactly `Crib`, has a slime ball helmet with model 627000-627009 and holds nothing else. A stand named `Crib` without the helmet is left alone.
- If a player is standing in the crib's two cells, or riding the stand, it is tried again the next time the chunk loads.
- If the floor is not solid or something other than air or a bed is in the two cells, the old stand stays as it was and one `[Crib]` line says why.
- Every conversion logs `[Crib] Converted old crib at <world> x y z`; startup logs one summary line.
- Turn it off with `Furniture.Convert_Old_Furniture: false` in `config.yml`. It is also off while `Settings_Menu.Crib_New_System` is false.

The diaper pail needs no conversion (same armor stand and `DiaperPails/` data in both versions); 1.2.4 had no working changing table or high chair. Old furnace washers are converted by the same switch, see [Washer](washer.md).

Code: `furniture/legacy/LegacyCribRules` (pure rules, unit-tested), `LegacyFurnitureConverter` (reads the world, acts). The washer has its own pair, `LegacyWasherRules` and `LegacyWasherConverter` (furnaces are block entities, so it works per chunk instead of per entity).
