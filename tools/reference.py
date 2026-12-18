"""Writes docs/reference.md: every id the mod ships (effects, perks, pools, boosters, cards, finishes, ...) from the data
files themselves, so the list can't drift from the data.

    python tools/reference.py           # rewrite docs/reference.md
    python tools/reference.py --check   # exit 1 if docs/reference.md is out of date (used by the unit tests)
"""
import json
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
DATA = ROOT / "src/main/resources/data/cobbleboosters/cobbleboosters"
LANG = json.loads((ROOT / "src/main/resources/assets/cobbleboosters/lang/en_us.json").read_text(encoding="utf-8"))
OUT = ROOT / "docs/reference.md"


def files(folder):
    d = DATA / folder
    return sorted((p.stem, json.loads(p.read_text(encoding="utf-8"))) for p in d.glob("*.json")) if d.exists() else []


def short(id_):
    return id_.split(":", 1)[1] if isinstance(id_, str) and id_.startswith("cobbleboosters:") else id_


def requires(o):
    r = o.get("requires")
    if not r:
        return ""
    return ", ".join(r if isinstance(r, list) else [r])


def cell(v):
    return str(v).replace("|", "\\|").replace("\n", " ")


def table(header, rows):
    out = ["| " + " | ".join(header) + " |", "|" + "---|" * len(header)]
    out += ["| " + " | ".join(cell(c) for c in r) + " |" for r in rows]
    return "\n".join(out)


def effect_name(eid):
    text = LANG.get(f"cobbleboosters.effect.cobbleboosters.{eid}", "")
    return text.replace("%s", "N").replace("%%", "%")


def detail(o):
    t = short(o.get("type", ""))
    keys = {
        "attribute": ("attribute", "operation"),
        "mob_effect": ("effect",),
        "battle": ("stat",),
        "ride_stat": ("stat", "mode"),
        "bait": ("bait", "subcategory", "card_value", "amount"),
        "wild_size": ("scale",),
        "perfect_ivs": ("count",),
        "cosmetic": ("kind", "particle", "aspect"),
        "card_drop_chance": ("trigger",),
        "card_drop_luck": ("trigger",),
    }.get(t, ())
    parts = [f"{k}={o[k]}" for k in keys if k in o]
    if o.get("elemental_type"):
        parts.append(f"type={o['elemental_type']}")
    return ", ".join(parts)


def value(o):
    if "values" in o:
        return "by rarity: " + ", ".join(f"{k} {v}" for k, v in o["values"].items())
    v = o.get("value")
    return "" if v is None else v


def main():
    pools = files("effect_pool")
    in_pools = {}
    for pid, p in pools:
        for e in p.get("entries", []):
            ref = e.get("effect") or e.get("perk")
            if ref:
                in_pools.setdefault(short(ref), set()).add(pid + (" (foil)" if e.get("foil_only") else ""))

    lines = ["# Reference: everything the mod ships", "",
             "Every id in the mod's own data, for datapacks that change or add to it. Generated from the data files by "
             "`tools/reference.py`; don't edit by hand. Ids are written without the `cobbleboosters:` namespace, which is "
             "what a file means when it leaves the namespace out. How each kind of file works is in [data.md](data.md) and "
             "[economy.md](economy.md).", ""]

    lines += ["## Rarities", "", table(
        ["id", "order", "weight", "effects", "effect scale", "perk level"],
        [(i, o.get("order"), o.get("weight"), o.get("effect_rolls"), o.get("effect_scale"), o.get("perk_level", ""))
         for i, o in sorted(files("rarity"), key=lambda x: x[1].get("order", 0))]), ""]

    effects = files("effect")
    player = [(i, o) for i, o in effects if short(o.get("type")) not in
              ("battle", "pokemon_experience", "exp_share", "ev_gain", "friendship_gain", "cosmetic")]
    party = [(i, o) for i, o in effects if (i, o) not in player]

    def effect_rows(items):
        return [(f"`{i}`", effect_name(i), short(o.get("type")), detail(o), value(o), o.get("cap", ""),
                 ("curse" if o.get("curse") else ""), requires(o), ", ".join(sorted(in_pools.get(i, []))))
                for i, o in items]

    hdr = ["id", "shows as", "type", "settings", "value", "cap", "curse", "needs mod", "in pools"]
    lines += ["## Effects", "",
              f"{len(effects)} effects. *Value* is for a card of a rarity with effect scale 1; *cap* is the most all cards "
              "together give. *In pools* lists the effect pools that roll it (`(foil)`: only as a finish's extra effect); "
              "effects in no pool only come from trainer cards, item cards, perks or datapacks.", "",
              "### Player effects (Pokémon cards and trainer cards)", "", table(hdr, effect_rows(player)), "",
              "### Party effects (item cards)", "", table(hdr, effect_rows(party)), ""]

    perk_rows = []
    for i, o in files("perk"):
        levels = o.get("levels") or []
        gives = sorted({k for lv in levels for k in lv} | set((o.get("per_level") or {}).keys()))
        perk_rows.append((f"`{i}`", o.get("name", ""), o.get("max_level", len(levels)), o.get("stacking", "sum"),
                          ", ".join(gives), requires(o), ", ".join(sorted(in_pools.get(i, [])))))
    lines += ["## Perks", "", "Perks are used in pools and on cards like effects (same id space).", "",
              table(["id", "name", "max level", "stacking", "gives", "needs mod", "in pools"], perk_rows), ""]

    pool_rows = []
    for i, o in pools:
        sel = json.dumps(o.get("selector", {}), separators=(",", ":"))
        entries = [short(e.get("effect") or e.get("perk")) + ("*" if e.get("foil_only") else "") for e in o.get("entries", [])]
        pool_rows.append((f"`{i}`", f"`{sel}`", ", ".join(entries)))
    lines += ["## Effect pools", "", "`*`: foil only.", "", table(["id", "selector", "entries"], pool_rows), ""]

    lines += ["## Species rules", "", table(["id", "selector", "min", "max"], [
        (f"`{i}`", f"`{json.dumps(o.get('selector', {}), separators=(',', ':'))}`", o.get("min_rarity", ""), o.get("max_rarity", ""))
        for i, o in files("species_rule")]), ""]

    booster_rows = [(f"`{i}`", o.get("name", ""), sum(s.get("count", 1) for s in o.get("slots", [])),
                     (o.get("god_pack") or {}).get("chance", "")) for i, o in files("booster")]
    gen_rows = [(f"`{o.get('id_format', '').replace('%s', '<' + o.get('for_each', '') + '>')}`", o.get("for_each", ""), o.get("name_format", ""))
                for i, o in files("booster_generator")]
    lines += ["## Boosters", "", table(["id", "name", "cards", "god pack chance"], booster_rows), "",
              "Generated boosters (one per generation 1-9, or per type):", "",
              table(["id", "one per", "name"], gen_rows), ""]

    def custom_rows(folder):
        return [(f"`{i}`", o.get("name", ""), o.get("rarity", ""),
                 ", ".join(f"{short(e.get('effect') or e.get('perk'))} {e.get('value', e.get('level', ''))}".strip() for e in o.get("effects", [])),
                 requires(o)) for i, o in files(folder)]

    lines += ["## Trainer cards", "", table(["id", "name", "rarity", "effects", "needs mod"], custom_rows("trainer_card")), "",
              "## Item cards", "", table(["id", "name", "rarity", "effects", "needs mod"], custom_rows("item_card")), ""]

    def meta_row(i, o):
        a = o.get("action") if isinstance(o.get("action"), dict) else {"type": o.get("action", "")}
        extra = ", ".join(f"{k} {v}" for k, v in a.items() if k not in ("type", "targets"))
        return (f"`{i}`", o.get("name", ""), a.get("type", ""), extra, ", ".join(a.get("targets", o.get("targets", [])) or []))

    lines += ["## Meta cards", "", table(["id", "name", "action", "settings", "targets"], [meta_row(i, o) for i, o in files("meta_card")]), ""]

    lines += ["## Finishes", "", table(["id", "name", "multiplier", "dust multiplier", "foil effects", "pattern"], [
        (f"`{i}`", o.get("name", ""), o.get("multiplier", ""), o.get("dust_multiplier", ""), o.get("foil_effects", ""), o.get("pattern", ""))
        for i, o in files("foil")]), ""]

    lines += ["## Binder add-ons", "", table(["id", "name", "unlocks"], [
        (f"`{i}`", o.get("name", ""), ", ".join(o.get("unlocks", []))) for i, o in files("binder_addon")]), ""]

    lines += ["## Card drops", "", table(["id", "trigger", "chance"], [
        (f"`{i}`", o.get("trigger", ""), o.get("chance", "")) for i, o in files("card_drop")]), ""]

    lines += ["## Booster sources", "", table(["id", "trigger", "tables", "chance", "needs mod"], [
        (f"`{i}`", o.get("trigger", "loot"), ", ".join(o.get("tables", [])), o.get("chance", ""), requires(o))
        for i, o in files("booster_source")]), ""]

    lines += ["## Wandering trader offers", "", table(["id", "rolls", "chance", "sells"], [
        (f"`{i}`", o.get("rolls", 1), o.get("chance", 1), ", ".join(o.get("sells", {}).keys())) for i, o in files("trader_offer")]), ""]

    lines += ["## Other files", "",
              "- `economy/default.json`: dust, crafting, merging, trade-ups, grading, shiny, auto-dust and card forms ([economy.md](economy.md)).",
              "- `legacy/cobblemon_cards.json`: how Cobblemon Cards items convert ([migration.md](migration.md)).",
              "- `remap/`: none shipped; see [data.md](data.md#retiring-ids-remapnamejson).", ""]

    text = "\n".join(lines)
    if "--check" in sys.argv:
        if not OUT.exists() or OUT.read_text(encoding="utf-8") != text:
            print("docs/reference.md is out of date: run python tools/reference.py")
            sys.exit(1)
        return
    OUT.write_text(text, encoding="utf-8")
    print(f"wrote {OUT} ({len(effects)} effects)")


if __name__ == "__main__":
    main()
