#!/usr/bin/env python3
# Copyright (c) 2026 Saad <reach.saad@outlook.com> (@saad2134)
# Licensed under the MIT License. See LICENSE in the project root for license information.
"""
Builds the bundled offline US medicine reference list used by the Add Medicine
search & autofill (app/src/main/assets/medicines/us_medicines.tsv).

Source: openFDA NDC Directory (https://open.fda.gov/data/ndc/), U.S. FDA.
openFDA data is public domain (CC0 1.0): https://open.fda.gov/license/

Usage (standard library only, needs internet):
    python3 build_us_medicines.py [--input drug-ndc.json.zip] [--output path.tsv]

The output is a small tab-separated file read at runtime fully offline; the app
never contacts openFDA or any other server.
"""

import argparse
import datetime
import io
import json
import re
import sys
import urllib.request
import zipfile
from pathlib import Path

NDC_URL = "https://download.open.fda.gov/drug/ndc/drug-ndc-0001-of-0001.json.zip"
DEFAULT_OUTPUT = Path(__file__).resolve().parents[2] / "app/src/main/assets/medicines/us_medicines.tsv"

INCLUDED_PRODUCT_TYPES = {"HUMAN PRESCRIPTION DRUG", "HUMAN OTC DRUG"}
# Bulk ingredients and homeopathic listings are not medicines patients schedule.
EXCLUDED_MARKETING_CATEGORIES = {
    "BULK INGREDIENT",
    "BULK INGREDIENT FOR HUMAN PRESCRIPTION COMPOUNDING",
    "UNAPPROVED HOMEOPATHIC",
    "EMERGENCY USE AUTHORIZATION",
}
# OTC listings made only of these ingredients are hand sanitizers, antiseptic wipes, sunscreens,
# antiperspirants, toothpastes and dandruff shampoos: thousands of personal-care entries that
# would bury real medicines in search results. Prescription listings are never filtered.
NON_MEDICINE_INGREDIENTS = {
    "ALCOHOL", "ETHYL ALCOHOL", "ISOPROPYL ALCOHOL", "BENZALKONIUM CHLORIDE",
    "BENZETHONIUM CHLORIDE", "CHLOROXYLENOL", "TRICLOSAN", "HYDROGEN PEROXIDE",
    "TITANIUM DIOXIDE", "ZINC OXIDE", "AVOBENZONE", "OCTINOXATE", "OCTOCRYLENE",
    "HOMOSALATE", "OCTISALATE", "OXYBENZONE", "ENSULIZOLE",
    "ALUMINUM CHLOROHYDRATE", "ALUMINUM SESQUICHLOROHYDRATE", "ALUMINUM CHLORIDE",
    "SODIUM FLUORIDE", "STANNOUS FLUORIDE", "SODIUM MONOFLUOROPHOSPHATE", "PYRITHIONE ZINC",
}
NON_MEDICINE_INGREDIENT_PREFIXES = ("ALUMINUM ZIRCONIUM",)


def is_non_medicine_ingredient(name: str) -> bool:
    return name in NON_MEDICINE_INGREDIENTS or name.startswith(NON_MEDICINE_INGREDIENT_PREFIXES)
SMALL_WORDS = {"and", "or", "of", "with", "in", "for", "the", "a", "an", "to"}
KEEP_UPPER = {"HCL", "HBR", "ER", "XR", "SR", "CR", "DR", "XL", "ODT", "PM", "AM", "DM", "HC", "USP", "II", "III", "IV"}


def smart_title(text: str) -> str:
    """Title-cases ALL-CAPS FDA strings while keeping mixed-case brand names as published."""
    text = " ".join(text.split())
    if not text:
        return text
    if text == text.lower():
        # All-lowercase listings ("ibuprofen") only get a capital first letter
        return text[0].upper() + text[1:]
    if text != text.upper():
        return text

    def fix(word: str, index: int) -> str:
        core = re.sub(r"[^A-Za-z]", "", word)
        if core in KEEP_UPPER:
            return word
        lower = word.lower()
        if index > 0 and lower in SMALL_WORDS:
            return lower
        # Capitalise after hyphens/slashes too: "PSEUDOEPHEDRINE-FREE" -> "Pseudoephedrine-Free"
        return re.sub(r"(^|[-/(])([a-z])", lambda m: m.group(1) + m.group(2).upper(), lower)

    return " ".join(fix(w, i) for i, w in enumerate(text.split(" ")))


def sentence_case(text: str) -> str:
    text = " ".join(text.split()).lower()
    return text[:1].upper() + text[1:] if text else text


def normalize_strength(strength: str) -> str:
    """'500 mg/1' -> '500 mg'; '160 mg/5mL' -> '160 mg/5 mL'."""
    s = " ".join((strength or "").split())
    s = re.sub(r"/1$", "", s)
    s = re.sub(r"(?<![\d])\.(\d)", r"0.\1", s)  # ".5 mg" -> "0.5 mg"
    s = re.sub(r"/(\d*\.?\d+)(mL|L|g|mg|h)\b", r"/\1 \2", s)
    s = re.sub(r"\bug\b", "mcg", s)
    s = s.replace("[USP'U]", "USP units").replace("[iU]", "IU")
    return s


def clean(field: str) -> str:
    # Tabs/newlines and the variant separators (| ^) would corrupt the row structure.
    return re.sub(r"[\t\r\n|^]+", " ", field or "").strip()


def strength_sort_key(strength: str) -> float:
    match = re.match(r"\d+(?:\.\d+)?", strength)
    return float(match.group(0)) if match else float("inf")


def load_records(input_path: str | None) -> tuple[list[dict], str]:
    if input_path:
        raw = Path(input_path).read_bytes()
    else:
        print(f"Downloading {NDC_URL} ...", file=sys.stderr)
        with urllib.request.urlopen(NDC_URL, timeout=300) as response:
            raw = response.read()
    with zipfile.ZipFile(io.BytesIO(raw)) as archive:
        name = next(n for n in archive.namelist() if n.endswith(".json"))
        payload = json.loads(archive.read(name))
    return payload.get("results", []), payload.get("meta", {}).get("last_updated", "")


def build_rows(records: list[dict], today: str) -> tuple[list[tuple], dict]:
    stats = {"total": len(records), "skipped_type": 0, "skipped_category": 0, "skipped_ended": 0,
             "skipped_unfinished": 0, "skipped_non_medicine": 0, "skipped_no_name": 0}
    rows: dict[tuple, tuple] = {}
    for rec in records:
        if rec.get("product_type") not in INCLUDED_PRODUCT_TYPES:
            stats["skipped_type"] += 1
            continue
        if rec.get("marketing_category") in EXCLUDED_MARKETING_CATEGORIES:
            stats["skipped_category"] += 1
            continue
        if rec.get("finished") is False:
            stats["skipped_unfinished"] += 1
            continue
        end_date = rec.get("marketing_end_date")
        if end_date and end_date < today:
            stats["skipped_ended"] += 1
            continue

        ingredients = rec.get("active_ingredients") or []
        ingredient_names = {(i.get("name") or "").upper().strip() for i in ingredients}
        if (rec.get("product_type") == "HUMAN OTC DRUG" and ingredient_names
                and all(is_non_medicine_ingredient(n) for n in ingredient_names)):
            stats["skipped_non_medicine"] += 1
            continue

        brand = smart_title(clean(rec.get("brand_name", "")))
        generic = smart_title(clean(rec.get("generic_name", "")))
        if not brand and not generic:
            stats["skipped_no_name"] += 1
            continue

        ingredient_text = "; ".join(
            f"{smart_title(clean(i.get('name', '')))} {normalize_strength(clean(i.get('strength', '')))}".strip()
            for i in sorted(ingredients, key=lambda i: (i.get("name") or ""))
            if i.get("name")
        )
        # Single-ingredient strength gets its own column so the app can show "Lisinopril 10 mg" without re-parsing
        strength = normalize_strength(clean(ingredients[0].get("strength", ""))) if len(ingredients) == 1 else ""
        form = sentence_case(clean(rec.get("dosage_form", "")))
        route = sentence_case(clean(", ".join(rec.get("route") or [])))
        is_rx = "R" if rec.get("product_type") == "HUMAN PRESCRIPTION DRUG" else "O"

        # One product per name; its strengths/forms become variants (deduplicated by strength + form)
        name = brand or generic
        product = rows.setdefault(name.lower(), {"name": name, "generics": {}, "variants": {}})
        product["generics"][generic] = product["generics"].get(generic, 0) + 1
        # Single-ingredient variants keep only the strength; combinations keep the full ingredient list
        variant_ingredients = "" if strength else ingredient_text
        variant_key = (strength.lower(), form.lower(), variant_ingredients.lower())
        if variant_key not in product["variants"]:
            product["variants"][variant_key] = [strength, form, route, is_rx, variant_ingredients, generic]

    out = []
    for product in rows.values():
        # The most common generic name represents the product; variants note theirs only when it differs
        product_generic = max(product["generics"].items(), key=lambda kv: (kv[1], -len(kv[0])))[0]
        variants = sorted(product["variants"].values(),
                          key=lambda v: (strength_sort_key(v[0]), v[1].lower(), v[4].lower()))
        encoded = []
        for v in variants:
            generic_override = "" if v[5].lower() == product_generic.lower() else v[5]
            encoded.append("|".join(v[:5] + [generic_override]))
        out.append((product["name"], product_generic, "^".join(encoded)))
    stats["products"] = len(out)
    stats["variants"] = sum(len(p["variants"]) for p in rows.values())
    out.sort(key=lambda r: (r[0].lower(), r[1].lower()))
    return out, stats


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--input", help="Local openFDA drug-ndc .json.zip (skips download)")
    parser.add_argument("--output", default=str(DEFAULT_OUTPUT))
    args = parser.parse_args()

    records, last_updated = load_records(args.input)
    today = datetime.date.today().strftime("%Y%m%d")
    rows, stats = build_rows(records, today)

    output = Path(args.output)
    output.parent.mkdir(parents=True, exist_ok=True)
    with output.open("w", encoding="utf-8", newline="\n") as handle:
        handle.write(f"# Dosezy offline US medicine reference. Source: openFDA NDC Directory (U.S. FDA), "
                     f"public domain CC0 1.0. Data last updated: {last_updated}. Generated: {today}. "
                     f"Regenerate with patient/android/tools/medicine-db/build_us_medicines.py\n")
        handle.write("# name\tgeneric\tvariants: strength|dosage_form|route|R=prescription,O=OTC|combination_ingredients|generic_if_different joined by ^\n")
        for row in rows:
            handle.write("\t".join(row) + "\n")

    for key, value in stats.items():
        print(f"{key}: {value}", file=sys.stderr)
    print(f"Wrote {output} ({output.stat().st_size / 1024:.0f} KiB)", file=sys.stderr)
    return 0


if __name__ == "__main__":
    sys.exit(main())
