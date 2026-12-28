#!/usr/bin/env python3
"""
Builds app/src/main/assets/emoji_id_en.tsv from official Unicode 15.1 emoji-test.txt
and Unicode CLDR English + Indonesian annotations, plus Indonesian daily slang tags.
Format per line: <catId>\t<emoji>\t<lowercase search keywords>
Categories:
  1=Smileys, 2=People, 3=Animals, 4=Food, 5=Travel, 6=Activity, 7=Objects, 8=Symbols, 9=Flags
"""
import os
import re
import xml.etree.ElementTree as ET

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
OUT_PATH = os.path.join(ROOT, "app", "src", "main", "assets", "emoji_id_en.tsv")

GROUP_TO_CAT = {
    "Smileys & Emotion": 1,
    "People & Body": 2,
    "Animals & Nature": 3,
    "Food & Drink": 4,
    "Travel & Places": 5,
    "Activities": 6,
    "Objects": 7,
    "Symbols": 8,
    "Flags": 9,
}

SKIN_TONES = {"\U0001F3FB", "\U0001F3FC", "\U0001F3FD", "\U0001F3FE", "\U0001F3FF"}

ID_SLANG_TAGS = {
    "😂": "ngakak ketawa lucu lol wkwk",
    "🤣": "ngakak ketawa lucu banget rofl wkwk",
    "😭": "nangis sedih banget galau",
    "😢": "sedih nangis",
    "🙏": "makasih terima kasih maaf tolong mohon",
    "👍": "jempol oke ok sip mantap mantul bagus",
    "🔥": "api keren mantap lit panas gokil",
    "❤️": "hati cinta sayang love bucin",
    "🥰": "sayang cinta bucin gemes",
    "😍": "cinta suka banget bucin",
    "☕": "kopi ngopi pagi santai",
    "💰": "duit uang gaji cuan",
    "😴": "tidur ngantuk mager gabut",
    "🤔": "mikir bingung hmm",
    "😎": "keren santuy cool",
    "😡": "marah kesel emosi",
    "✨": "estetik kilau keren cantik",
    "🚀": "roket cepat ngebut gas",
    "⚡": "cepat petir kilat fast",
    "🎉": "selamat pesta ultah",
}


def parse_cldr(xml_path):
    tags = {}
    if not os.path.isfile(xml_path):
        return tags
    tree = ET.parse(xml_path)
    root = tree.getroot()
    for ann in root.findall(".//annotation"):
        cp = ann.attrib.get("cp", "")
        text = (ann.text or "").strip().lower()
        if not cp or not text:
            continue
        # Strip variation selector for matching
        clean_cp = cp.replace("\ufe0f", "")
        parts = [p.strip() for p in text.replace("|", " ").split() if len(p.strip()) >= 2]
        if clean_cp in tags:
            tags[clean_cp].update(parts)
        else:
            tags[clean_cp] = set(parts)
    return tags


def build():
    en_tags = parse_cldr("/tmp/cldr_en.xml")
    id_tags = parse_cldr("/tmp/cldr_id.xml")

    rows = []
    seen = set()
    cur_cat = 0

    with open("/tmp/emoji_test.txt", "r", encoding="utf-8") as f:
        for line in f:
            line = line.strip()
            if line.startswith("# group:"):
                grp = line.split(":", 1)[1].strip()
                cur_cat = GROUP_TO_CAT.get(grp, 0)
                continue
            if not line or line.startswith("#") or cur_cat == 0:
                continue
            if "; fully-qualified" not in line:
                continue

            # Extract emoji and English CLDR name after '#'
            parts = line.split("#", 1)
            if len(parts) < 2:
                continue
            right = parts[1].strip()
            tokens = right.split(" ", 2)
            if len(tokens) < 3:
                continue
            emoji = tokens[0].strip()
            # Skip skin-tone variants and complex gender/family ZWJ duplicates to keep grid crisp (~1,800 base emojis)
            if any(st in emoji for st in SKIN_TONES):
                continue
            if emoji.count("\u200d") >= 2:
                continue
            if emoji in seen:
                continue
            seen.add(emoji)

            fallback_name = re.sub(r"[^a-z0-9 ]+", " ", tokens[2].lower()).strip()
            clean_cp = emoji.replace("\ufe0f", "")
            kw_set = set()
            if clean_cp in id_tags:
                kw_set.update(id_tags[clean_cp])
            if clean_cp in en_tags:
                kw_set.update(en_tags[clean_cp])
            if emoji in ID_SLANG_TAGS:
                kw_set.update(ID_SLANG_TAGS[emoji].split())
            for w in fallback_name.split():
                if len(w) >= 2:
                    kw_set.add(w)

            # Cap keywords per emoji to keep file tiny & search instant
            kw_str = " ".join(sorted(kw_set)[:14])
            rows.append((cur_cat, emoji, kw_str))

    os.makedirs(os.path.dirname(OUT_PATH), exist_ok=True)
    with open(OUT_PATH, "w", encoding="utf-8") as out:
        for cat, em, kw in rows:
            out.write(f"{cat}\t{em}\t{kw}\n")

    size_kb = os.path.getsize(OUT_PATH) / 1024.0
    print(f"Built {OUT_PATH}: {len(rows)} emojis across 9 categories, {size_kb:.1f} KB")


if __name__ == "__main__":
    build()
