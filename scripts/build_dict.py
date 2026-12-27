#!/usr/bin/env python3
"""
Builds the FKB2 memory-mapped binary dictionary for FastIOS Keyboard v1.1.1.
Uses real-world OpenSubtitles frequencies (ID 25k + EN 25k), real Indonesian chat slang,
real IndoNLU Indonesian bigrams + Google Web Corpus English bigrams (~35,000+ bigrams),
plus Consonant Skeleton and SymSpell Delete-1 indices.
"""
import os
import struct

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
OUT_PATH = os.path.join(ROOT, "app", "src", "main", "assets", "dict_id_en.bin")
EXTRA_DIR = os.path.join(ROOT, "scripts", "extra_words")

LANG_ID = 1
LANG_EN = 2
LANG_BOTH = 3

# Only genuine high-frequency Indonesian chat/slang words missing or under-ranked in formal/subtitle corpora
ID_SLANG_BOOST = {
    "yg": 54000, "ga": 54000, "gak": 53500, "nggak": 51000, "gk": 48000,
    "udah": 52000, "blm": 46000, "bgt": 49000, "bngt": 45000, "gmn": 46000,
    "gimana": 51000, "kpn": 44000, "knp": 46000, "skrg": 47000, "dgn": 46000,
    "tlg": 44000, "makasih": 51000, "mksih": 44000, "terimakasih": 49000,
    "bsk": 43000, "kmrn": 43000, "gpp": 46000, "gapapa": 47000, "gakpapa": 44000,
    "kalo": 51000, "krn": 44000, "tp": 47000, "jd": 46000, "jg": 47000,
    "aja": 51000, "doang": 44000, "cuman": 44000, "pengen": 48000, "pingin": 43000,
    "bikin": 49000, "liat": 47000, "denger": 44000, "cepet": 46000, "kenceng": 41000,
    "mantap": 48000, "mantul": 41000, "keren": 49000, "santuy": 40000, "santai": 45000,
    "ketawa": 47000, "ngakak": 46000, "ketemu": 48000, "kangen": 47000, "capek": 46000,
    "laper": 44000, "ngantuk": 45000, "bosen": 43000, "kesel": 44000, "bener": 47000,
    "emang": 47000, "kayaknya": 46000, "keknya": 43000, "sebenernya": 44000,
    "ntar": 45000, "lgsg": 43000, "nyampe": 44000, "tungguin": 42000, "kirimin": 42000,
    "kerjain": 42000, "ngetik": 43000, "temen": 46000, "hape": 42000, "duit": 45000,
    "ongkir": 42000, "wa": 46000, "gw": 48000, "gue": 49000, "lo": 48000, "lu": 48000,
    "km": 46000, "jgn": 46000, "utk": 45000, "dr": 45000, "sm": 44000, "org": 45000,
    "bnyk": 43000, "dpt": 44000, "bkn": 43000, "syg": 43000, "kbr": 41000,
    "selamat": 50000, "terima": 50000, "kasih": 51000, "banget": 52500, "sekarang": 50000,
}

# Curated high-priority Indonesian & English conversational bigrams
CURATED_BIGRAMS = [
    ("terima", "kasih", 62000), ("kasih", "banyak", 56000), ("kasih", "ya", 52000),
    ("makasih", "banyak", 58000), ("makasih", "ya", 55000), ("sama", "sama", 58000),
    ("mohon", "maaf", 60000), ("minta", "maaf", 55000), ("maaf", "ya", 52000),
    ("selamat", "pagi", 60000), ("selamat", "siang", 52000), ("selamat", "sore", 50000),
    ("selamat", "malam", 58000), ("selamat", "datang", 48000), ("ulang", "tahun", 54000),
    ("apa", "kabar", 60000), ("gimana", "kabarnya", 52000), ("hati", "hati", 56000),
    ("mau", "tanya", 58000), ("mau", "makan", 56000), ("mau", "bikin", 50000),
    ("mau", "coba", 48000), ("mau", "pergi", 46000), ("mau", "tidur", 45000),
    ("bisa", "ga", 56000), ("bisa", "gak", 54000), ("bisa", "banget", 52000),
    ("bisa", "tolong", 50000), ("bisa", "bantu", 48000), ("tidak", "bisa", 58000),
    ("tidak", "ada", 56000), ("tidak", "tahu", 52000), ("gak", "bisa", 58000),
    ("gak", "ada", 56000), ("gak", "usah", 54000), ("ga", "bisa", 58000),
    ("ga", "ada", 56000), ("ga", "usah", 52000), ("jangan", "lupa", 60000),
    ("jangan", "ketawa", 48000), ("udah", "makan", 54000), ("udah", "sampai", 52000),
    ("udah", "selesai", 54000), ("sudah", "selesai", 56000), ("lagi", "apa", 58000),
    ("lagi", "dimana", 54000), ("kalau", "bisa", 56000), ("kalo", "bisa", 56000),
    ("tolong", "bantu", 54000), ("minta", "tolong", 56000), ("hari", "ini", 64000),
    ("malam", "ini", 56000), ("pagi", "ini", 52000), ("oke", "siap", 56000),
    ("thank", "you", 64000), ("good", "morning", 60000), ("good", "night", 56000),
    ("how", "are", 60000), ("are", "you", 62000), ("let", "me", 58000),
    ("me", "know", 58000), ("see", "you", 58000), ("dont", "laugh", 50000),
    ("make", "me", 50000), ("me", "laugh", 52000), ("no", "problem", 56000),
]

VOWELS = set("aeiou")


def fnv1a_64(text: str) -> int:
    h = 0xCBF29CE484222325
    for b in text.encode("utf-8"):
        h ^= b
        h = (h * 0x100000001B3) & 0xFFFFFFFFFFFFFFFF
    return h


def consonant_skeleton(word: str) -> str:
    if len(word) < 3:
        return ""
    out = [word[0]]
    for ch in word[1:]:
        if ch not in VOWELS and ch != out[-1]:
            out.append(ch)
    skel = "".join(out)
    if len(skel) >= 2 and len(skel) < len(word):
        return skel
    return ""


def load_words():
    words = {}

    def add(w, freq, lang):
        w = w.strip().lower()
        if not w or len(w) < 2 or len(w.encode("utf-8")) > 32:
            return
        freq = min(65535, max(1, int(freq)))
        if w in words:
            words[w][0] = max(words[w][0], freq)
            words[w][1] |= lang
        else:
            words[w] = [freq, lang]

    # 1. Primary authority: real OpenSubtitles ID 25k + EN 25k frequencies
    id_file = os.path.join(EXTRA_DIR, "id_25k.txt")
    en_file = os.path.join(EXTRA_DIR, "en_25k.txt")
    for path, lang in [(id_file, LANG_ID), (en_file, LANG_EN)]:
        if os.path.isfile(path):
            with open(path, "r", encoding="utf-8") as f:
                for line in f:
                    parts = line.strip().split()
                    if not parts:
                        continue
                    w = parts[0]
                    freq = int(parts[1]) if len(parts) > 1 and parts[1].isdigit() else 5000
                    add(w, freq, lang)

    # 2. Genuine Indonesian daily chat slang boosts
    for w, freq in ID_SLANG_BOOST.items():
        add(w, freq, LANG_ID)

    # Ensure single-letter pronoun 'i' and 'a' exist for English bigrams
    words["i"] = [58000, LANG_EN]
    words["a"] = [58000, LANG_EN]

    return words


def load_bigrams(word_to_id):
    bigram_map = {}

    def put(p, n, freq):
        if p == "nya" or n == "nya":
            return
        if p in word_to_id and n in word_to_id:
            key = (word_to_id[p], word_to_id[n])
            bigram_map[key] = max(bigram_map.get(key, 0), min(65535, int(freq)))

    for path in [
        os.path.join(EXTRA_DIR, "id_bigrams.txt"),
        os.path.join(EXTRA_DIR, "en_bigrams.txt"),
    ]:
        if os.path.isfile(path):
            with open(path, "r", encoding="utf-8") as f:
                for line in f:
                    parts = line.strip().split()
                    if len(parts) == 3 and parts[2].isdigit():
                        put(parts[0].lower(), parts[1].lower(), int(parts[2]))

    for p, n, freq in CURATED_BIGRAMS:
        put(p.lower(), n.lower(), freq)

    return sorted(
        [(p, n, f) for (p, n), f in bigram_map.items()],
        key=lambda x: (x[0], -x[2], x[1]),
    )


def build():
    words = load_words()
    sorted_words = sorted(words.keys())
    word_to_id = {w: i for i, w in enumerate(sorted_words)}

    sorted_bigrams = load_bigrams(word_to_id)

    # Consonant Skeleton index (top 20,000 most frequent words)
    by_freq = sorted(range(len(sorted_words)), key=lambda i: -words[sorted_words[i]][0])
    skel_entries = []
    seen_skel = set()
    for wid in by_freq[:20000]:
        w = sorted_words[wid]
        sk = consonant_skeleton(w)
        if sk:
            pair = (fnv1a_64(sk), wid)
            if pair not in seen_skel:
                seen_skel.add(pair)
                skel_entries.append(pair)
    skel_entries.sort(key=lambda x: (x[0], -words[sorted_words[x[1]]][0]))

    # SymSpell Delete-1 index (top 12,000 most frequent words, len 3..18)
    del1_entries = []
    seen_del1 = set()
    for wid in by_freq[:12000]:
        w = sorted_words[wid]
        if len(w) < 3 or len(w) > 18:
            continue
        for pos in range(len(w)):
            d1 = w[:pos] + w[pos + 1:]
            pair = (fnv1a_64(d1), wid)
            if pair not in seen_del1:
                seen_del1.add(pair)
                del1_entries.append(pair)
    del1_entries.sort(key=lambda x: (x[0], -words[sorted_words[x[1]]][0]))

    word_count = len(sorted_words)
    bigram_count = len(sorted_bigrams)
    skel_count = len(skel_entries)
    del1_count = len(del1_entries)

    header_size = 32
    string_pool_offset = (
        header_size
        + word_count * 4
        + word_count * 2
        + word_count * 1
        + bigram_count * 10
        + skel_count * 12
        + del1_count * 12
    )

    pool = bytearray()
    offsets, freqs, langs = [], [], []
    for w in sorted_words:
        enc = w.encode("utf-8")
        offsets.append(len(pool))
        freqs.append(words[w][0])
        langs.append(words[w][1])
        pool.append(len(enc))
        pool.extend(enc)

    os.makedirs(os.path.dirname(OUT_PATH), exist_ok=True)
    with open(OUT_PATH, "wb") as f:
        f.write(b"FKB2")
        f.write(
            struct.pack(
                "<IIIII8s",
                word_count,
                bigram_count,
                skel_count,
                del1_count,
                string_pool_offset,
                b"\x00" * 8,
            )
        )
        for off in offsets:
            f.write(struct.pack("<I", off))
        for fr in freqs:
            f.write(struct.pack("<H", fr))
        f.write(bytes(langs))
        for p, n, fr in sorted_bigrams:
            f.write(struct.pack("<IIH", p, n, fr))
        for h, wid in skel_entries:
            f.write(struct.pack("<QI", h, wid))
        for h, wid in del1_entries:
            f.write(struct.pack("<QI", h, wid))
        f.write(pool)

    size_kb = os.path.getsize(OUT_PATH) / 1024.0
    print(
        f"Built FKB2 {OUT_PATH}: {word_count} words, {bigram_count} bigrams, "
        f"{skel_count} skeletons, {del1_count} del1 entries, {size_kb:.1f} KB"
    )


if __name__ == "__main__":
    build()
