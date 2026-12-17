#!/usr/bin/env python3
"""Writes the 1.21.4 item definitions (assets/minecraft/items/<item>.json) that the pack is missing.

Before 1.21.4 an item's custom textures were chosen by "overrides" inside models/item/<item>.json. From
1.21.4 the game ignores those and reads items/<item>.json instead, so an item without that file shows its
plain vanilla look (a diaper stuffer showed as a barrier). For every model that has custom_model_data
overrides and no items file yet, this writes one with the same choices. Existing files are left alone.
usage: pack_items.py <pack_root>          (stdlib only)"""
import json, os, re, sys

# vanilla model for the plain item, where it is not minecraft:item/<name>
PLAIN = {"furnace": "minecraft:block/furnace"}

def main():
    root = os.path.join(sys.argv[1], "assets/minecraft")
    models, items = os.path.join(root, "models/item"), os.path.join(root, "items")
    for name in sorted(os.listdir(models)):
        if not name.endswith(".json"): continue
        item = name[:-5]
        out = os.path.join(items, item + ".json")
        if os.path.exists(out): continue
        text = open(os.path.join(models, name)).read()
        try:
            data = json.loads(text)
        except ValueError:
            data = json.loads(re.sub(r",(\s*[\]}])", r"\1", text))      # tolerate a trailing comma
        picks = {}
        for o in data.get("overrides", []):
            cmd = o.get("predicate", {}).get("custom_model_data")
            if cmd is None: continue
            model = o["model"]
            picks[int(cmd)] = model if ":" in model else "minecraft:" + model
        if not picks: continue
        plain = {"type": "minecraft:model", "model": PLAIN.get(item, "minecraft:item/" + item)}
        entries = []
        for cmd in sorted(picks):
            entries.append({"threshold": float(cmd), "model": {"type": "minecraft:model", "model": picks[cmd]}})
            if cmd + 1 not in picks:                                     # the next number is the plain item again
                entries.append({"threshold": float(cmd + 1), "model": plain})
        json.dump({"model": {"type": "minecraft:range_dispatch", "property": "minecraft:custom_model_data",
                             "scale": 1.0, "fallback": plain, "entries": entries}},
                  open(out, "w"), indent=2)
        print("wrote items/%s.json (%d custom looks)" % (item, len(picks)))

main()
