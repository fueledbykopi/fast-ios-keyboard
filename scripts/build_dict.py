#!/usr/bin/env python3
"""
Builds the FKB3 memory-mapped binary dictionary for FastIOS Keyboard v1.3.0.

FKB3 Binary Layout (all Little-Endian):
  [0..32) Header (32 bytes):
    magic[4]         = b'FKB3'
    wordCount        (u32)
    bigramCount      (u32)
    trigramCount     (u32)
    skelCount        (u32)
    del1Count        (u32)
    stringPoolOffset (u32)
    reserved[4]      (4 bytes = 0)
  Tables in order:
    wordOffsets: u32 * wordCount   (relative to stringPoolOffset)
    wordFreqs:   u16 * wordCount   (1..65535)
    wordLangs:   u8  * wordCount   (1=ID, 2=EN, 3=BOTH)
    bigrams:     (prevId u32, nextId u32, freq u16) * bigramCount                (10 bytes each)
    trigrams:    (w1Id u32, w2Id u32, w3Id u32, freq u16) * trigramCount         (14 bytes each)
    skeletons:   (hash64 u64, wordId u32) * skelCount                            (12 bytes each)
    del1Index:   (hash64 u64, wordId u32) * del1Count                            (12 bytes each)
    stringPool:  [len u8][utf8 bytes] * wordCount
"""
import os
import struct

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
OUT_PATH = os.path.join(ROOT, "app", "src", "main", "assets", "dict_id_en.bin")
EXTRA_DIR = os.path.join(ROOT, "scripts", "extra_words")

LANG_ID = 1
LANG_EN = 2
LANG_BOTH = 3

ID_SLANG_BOOST = {
    "yg": 54000, "ga": 54000, "gak": 53500, "nggak": 51500, "enggak": 49000, "gk": 48000,
    "udah": 52500, "blm": 46500, "bgt": 49500, "bngt": 45500, "gmn": 46500,
    "gimana": 51500, "kpn": 44500, "knp": 46500, "skrg": 47500, "dgn": 46500,
    "tlg": 44500, "makasih": 51500, "mksih": 44500, "terimakasih": 49500,
    "bsk": 43500, "kmrn": 43500, "gpp": 46500, "gapapa": 47500, "gakpapa": 44500,
    "kalo": 51500, "krn": 44500, "tp": 47500, "jd": 46500, "jg": 47500,
    "aja": 51500, "doang": 44500, "cuman": 44500, "pengen": 48500, "pingin": 43500,
    "bikin": 49500, "liat": 47500, "denger": 44500, "cepet": 46500, "kenceng": 41500,
    "mantap": 48500, "mantul": 41500, "keren": 49500, "santuy": 40500, "santai": 45500,
    "ketawa": 47500, "ngakak": 46500, "ketemu": 48500, "kangen": 47500, "capek": 46500,
    "laper": 44500, "ngantuk": 45500, "bosen": 43500, "kesel": 44500, "bener": 47500,
    "beneran": 45500, "emang": 47500, "kayaknya": 46500, "keknya": 43500, "sebenernya": 44500,
    "soalnya": 47000, "bentar": 45500, "sebentar": 46500, "keliatan": 44000, "dibilang": 44000,
    "ntar": 45500, "lgsg": 43500, "nyampe": 44500, "tungguin": 43000, "kirimin": 43000,
    "kerjain": 43000, "bantuin": 44000, "cobain": 44000, "gokil": 42000, "wkwk": 46000,
    "haha": 45000, "hehe": 42000, "ngetik": 43500, "temen": 46500, "hape": 42500, "duit": 45500,
    "ongkir": 42500, "wa": 46500, "gw": 48500, "gue": 49500, "lo": 48500, "lu": 48500,
    "km": 46500, "jgn": 46500, "utk": 45500, "dr": 45500, "sm": 44500, "org": 45500,
    "bnyk": 43500, "dpt": 44500, "bkn": 43500, "syg": 43500, "kbr": 41500,
    "selamat": 50500, "terima": 50500, "kasih": 51500, "banget": 52500, "sekarang": 50500,
}

EN_DAILY_BOOST = {
    "dont": 49000, "cant": 47000, "wont": 45000, "im": 50000, "ive": 44000,
    "youre": 45000, "theyre": 43000, "thats": 47000, "whats": 45000, "didnt": 46000,
    "doesnt": 44000, "isnt": 43000, "wasnt": 42000, "wouldnt": 42000, "couldnt": 42000,
    "shouldnt": 41000, "keyboard": 41000, "suggestion": 36000, "prediction": 34000,
    "completion": 33000, "autofill": 32000, "clipboard": 36000, "settings": 38000,
    "android": 38000, "iphone": 36000, "laugh": 44000, "laughing": 40000,
}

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

CURATED_TRIGRAMS = [
    # High-frequency Indonesian conversational trigrams
    ("terima", "kasih", "banyak", 63000), ("terima", "kasih", "ya", 58000),
    ("terima", "kasih", "kak", 54000), ("terima", "kasih", "pak", 52000),
    ("selamat", "ulang", "tahun", 62000), ("selamat", "pagi", "semua", 52000),
    ("selamat", "malam", "semua", 50000), ("apa", "kabar", "hari", 50000),
    ("lagi", "di", "rumah", 58000), ("lagi", "di", "jalan", 56000),
    ("lagi", "di", "kantor", 54000), ("lagi", "di", "luar", 50000),
    ("saya", "mau", "tanya", 58000), ("saya", "mau", "makan", 54000),
    ("saya", "mau", "pesan", 52000), ("aku", "mau", "makan", 56000),
    ("aku", "mau", "tidur", 52000), ("aku", "mau", "pergi", 50000),
    ("aku", "lagi", "di", 54000), ("kamu", "lagi", "apa", 58000),
    ("kamu", "lagi", "dimana", 54000), ("kamu", "udah", "makan", 56000),
    ("tidak", "bisa", "masuk", 54000), ("tidak", "bisa", "buka", 52000),
    ("tidak", "bisa", "ikut", 50000), ("gak", "bisa", "ikut", 52000),
    ("gak", "bisa", "masuk", 52000), ("ga", "bisa", "ikut", 50000),
    ("jangan", "lupa", "makan", 56000), ("jangan", "lupa", "istirahat", 50000),
    ("jangan", "lupa", "bawa", 52000), ("mohon", "maaf", "lahir", 54000),
    ("mohon", "maaf", "atas", 52000), ("mohon", "maaf", "ya", 54000),
    ("minta", "tolong", "bantu", 54000), ("minta", "tolong", "kirim", 52000),
    ("kalau", "bisa", "hari", 50000), ("kalo", "bisa", "hari", 50000),
    ("udah", "sampai", "rumah", 54000), ("baru", "sampai", "rumah", 54000),
    ("mau", "makan", "apa", 58000), ("mau", "makan", "banget", 50000),
    ("mau", "tanya", "dulu", 54000), ("mau", "tanya", "dong", 54000),
    ("sama", "sama", "kak", 52000), ("sama", "sama", "ya", 52000),
    # High-frequency English conversational trigrams
    ("thank", "you", "so", 62000), ("thank", "you", "very", 58000),
    ("you", "so", "much", 64000), ("you", "very", "much", 60000),
    ("how", "are", "you", 64000), ("are", "you", "doing", 58000),
    ("are", "you", "okay", 54000), ("are", "you", "free", 52000),
    ("what", "are", "you", 62000), ("where", "are", "you", 60000),
    ("i", "dont", "know", 64000), ("i", "dont", "think", 58000),
    ("i", "dont", "want", 56000), ("i", "dont", "have", 56000),
    ("i", "want", "to", 62000), ("i", "need", "to", 60000),
    ("i", "have", "to", 60000), ("i", "would", "like", 58000),
    ("let", "me", "know", 64000), ("let", "me", "see", 56000),
    ("let", "me", "check", 54000), ("see", "you", "soon", 60000),
    ("see", "you", "later", 58000), ("see", "you", "tomorrow", 56000),
    ("have", "a", "good", 60000), ("have", "a", "great", 58000),
    ("have", "a", "nice", 58000), ("a", "good", "day", 58000),
    ("a", "nice", "day", 56000), ("on", "my", "way", 62000),
    ("by", "the", "way", 62000), ("at", "the", "moment", 56000),
    ("in", "the", "morning", 56000), ("for", "a", "while", 52000),
    ("as", "soon", "as", 58000), ("soon", "as", "possible", 60000),
    ("do", "you", "want", 58000), ("do", "you", "know", 58000),
    ("do", "you", "have", 58000), ("can", "you", "help", 56000),
    ("can", "you", "please", 56000), ("would", "you", "like", 56000),
    ("no", "problem", "at", 52000), ("problem", "at", "all", 54000),
    ("make", "me", "laugh", 56000), ("dont", "laugh", "at", 52000),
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

    for w, freq in ID_SLANG_BOOST.items():
        add(w, freq, LANG_ID)
    for w, freq in EN_DAILY_BOOST.items():
        add(w, freq, LANG_EN)

    words["i"] = [58000, LANG_EN]
    words["a"] = [58000, LANG_EN]
    return words


def load_bigrams(word_to_id):
    bigram_map = {}

    def put(p, n, freq):
        if p in ("nya", "username") or n in ("nya", "username"):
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


def load_trigrams(word_to_id):
    tri_map = {}

    def put(w1, w2, w3, freq):
        if "nya" in (w1, w2, w3) or "username" in (w1, w2, w3):
            return
        if w1 in word_to_id and w2 in word_to_id and w3 in word_to_id:
            key = (word_to_id[w1], word_to_id[w2], word_to_id[w3])
            tri_map[key] = max(tri_map.get(key, 0), min(65535, int(freq)))

    tri_path = os.path.join(EXTRA_DIR, "id_trigrams.txt")
    if os.path.isfile(tri_path):
        with open(tri_path, "r", encoding="utf-8") as f:
            for line in f:
                parts = line.strip().split()
                if len(parts) == 4 and parts[3].isdigit():
                    put(parts[0].lower(), parts[1].lower(), parts[2].lower(), int(parts[3]))

    for w1, w2, w3, freq in CURATED_TRIGRAMS:
        put(w1.lower(), w2.lower(), w3.lower(), freq)

    return sorted(
        [(w1, w2, w3, f) for (w1, w2, w3), f in tri_map.items()],
        key=lambda x: (x[0], x[1], -x[3], x[2]),
    )


def build():
    words = load_words()
    sorted_words = sorted(words.keys())
    word_to_id = {w: i for i, w in enumerate(sorted_words)}

    sorted_bigrams = load_bigrams(word_to_id)
    sorted_trigrams = load_trigrams(word_to_id)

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
    trigram_count = len(sorted_trigrams)
    skel_count = len(skel_entries)
    del1_count = len(del1_entries)

    header_size = 32
    string_pool_offset = (
        header_size
        + word_count * 4
        + word_count * 2
        + word_count * 1
        + bigram_count * 10
        + trigram_count * 14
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
        f.write(b"FKB3")
        f.write(
            struct.pack(
                "<IIIIII4s",
                word_count,
                bigram_count,
                trigram_count,
                skel_count,
                del1_count,
                string_pool_offset,
                b"\x00" * 4,
            )
        )
        for off in offsets:
            f.write(struct.pack("<I", off))
        for fr in freqs:
            f.write(struct.pack("<H", fr))
        f.write(bytes(langs))
        for p, n, fr in sorted_bigrams:
            f.write(struct.pack("<IIH", p, n, fr))
        for w1, w2, w3, fr in sorted_trigrams:
            f.write(struct.pack("<IIIH", w1, w2, w3, fr))
        for h, wid in skel_entries:
            f.write(struct.pack("<QI", h, wid))
        for h, wid in del1_entries:
            f.write(struct.pack("<QI", h, wid))
        f.write(pool)

    size_kb = os.path.getsize(OUT_PATH) / 1024.0
    print(
        f"Built FKB3 {OUT_PATH}: {word_count} words, {bigram_count} bigrams, "
        f"{trigram_count} trigrams, {skel_count} skeletons, {del1_count} del1 entries, {size_kb:.1f} KB"
    )


if __name__ == "__main__":
    build()
