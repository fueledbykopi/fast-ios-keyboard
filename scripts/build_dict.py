#!/usr/bin/env python3
"""
Builds the FKB2 memory-mapped binary dictionary for FastIOS Keyboard v1.1.0.

FKB2 Binary Layout (all Little-Endian):
  [0..32) Header (32 bytes):
    magic[4]         = b'FKB2'
    wordCount        (u32)
    bigramCount      (u32)
    skelCount        (u32)  # sorted (skelHash64, wordId) pairs for O(log N) consonant-skeleton lookup
    del1Count        (u32)  # sorted (del1Hash64, wordId) pairs for O(log N) SymSpell delete-1 lookup
    stringPoolOffset (u32)
    reserved[8]      (8 bytes = 0)
  Tables in order:
    wordOffsets: u32 * wordCount   (relative to stringPoolOffset)
    wordFreqs:   u16 * wordCount   (1..65535)
    wordLangs:   u8  * wordCount   (1=ID, 2=EN, 3=BOTH)
    bigrams:     (prevId u32, nextId u32, freq u16) * bigramCount  (10 bytes each, sorted by prevId, -freq)
    skeletons:   (hash64 u64, wordId u32) * skelCount              (12 bytes each, sorted by hash64)
    del1Index:   (hash64 u64, wordId u32) * del1Count              (12 bytes each, sorted by hash64)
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

# High-priority Indonesian daily chat, slang, and core words
ID_CORE = """
yang yg dan di ke dari untuk buat dengan dgn ini itu tidak tak ga gak nggak gk
ada aku saya gue gw kamu km lo lu dia mereka kita kami kalian sini situ sana
sudah udah dah belum blm sedang lagi masih akan bakal mau ingin pengen pingin
bisa dapat dpt boleh harus wajib perlu butuh suka cinta sayang
jadi jd karena krn soalnya tapi tp tetapi namun atau jika kalau kalo bila
juga jg saja aja doang cuma cuman hanya lebih paling sangat banget bgt bngt sekali terlalu
apa siapa mana kapan mengapa kenapa knp bagaimana gimana gmn berapa brp
ya iya iyalah oke ok sip siap baik bagus mantap keren mantul gokil parah
bukan jangan jgn usah gausah gakpapa gapapa gpp santai santuy
halo hai hei hallo pagi siang sore malam selamat makasih terima kasih terimakasih mksih
maaf sori sorry permisi tolong tlg bantu bantuan mohon silakan silahkan
tanya nanya jawab kasih beri ambil kirim kirimin lihat liat nonton dengar denger
baca tulis ketik ngetik bikin kerja kerjain belajar main jalan pulang pergi
datang sampai nyampe tunggu tungguin tidur bangun makan minum mandi beli bayar
uang duit harga murah mahal diskon promo gratis ongkir paket kurir
rumah kantor sekolah kampus kamar meja kursi pintu mobil motor grab gojek
hari besok lusa kemarin tadi nanti ntar sekarang skrg jam menit detik
senin selasa rabu kamis jumat sabtu minggu bulan tahun tanggal waktu
orang teman temen sahabat keluarga ayah bapak ibu mama papa kakak kak adik dek
abang bang mas mbak om tante bos pak bu dokter guru dosen mahasiswa anak
hp hape ponsel layar baterai charger cas kabel wifi kuota sinyal internet
aplikasi app game foto video gambar pesan chat wa whatsapp ig instagram tiktok
email gmail password sandi akun login daftar masuk keluar buka tutup hapus
simpan salin tempel copy paste edit ubah ganti pasang install download unduh
tema warna gelap terang hitam putih biru merah hijau kuning abu
cepat cepet kenceng ringan hemat kecil besar panjang pendek tinggi rendah
baru lama awal akhir depan belakang atas bawah kiri kanan tengah dalam luar
satu dua tiga empat lima enam tujuh delapan sembilan sepuluh seratus seribu
pertama kedua ketiga terakhir semua seluruh banyak sedikit beberapa sebagian
benar bener betul salah keliru pasti yakin mungkin kayaknya keknya kayanya
emang memang ternyata padahal sebenarnya sebenernya bahkan malah justru
langsung lgsg segera cepetan pelan sabar tenang aman lancar beres kelar
masalah error rusak gagal sukses berhasil cocok pas sesuai
ketawa ngakak ketemu kangen capek cape lelah lapar laper haus ngantuk bosen bosan
senang seneng sedih marah kesel bingung takut kaget malu bangga syukur
""".split()

EN_CORE = """
the be to of and a in that have i it for not on with he as you do at this but
his by from they we say her she or an will my one all would there their what
so up out if about who get which go me when make can like time no just him
know take people into year your good some could them see other than then now
look only come its over think also back after use two how our work first well
way even new want because any these give day most us are was were been has had
is am did does done doing going got getting made making said saying went gone
hi hey hello thanks thank please sorry yes yeah yep nope ok okay sure great
nice cool awesome good morning afternoon evening night today tomorrow yesterday
tonight later soon right left here where why how what when who laugh laughing
laughed smile happy sad angry tired hungry sleepy busy ready free
app keyboard theme themes fast speed light dark mode emoji search clipboard
pin pinned text copy paste save edit delete remove add create build update
code file folder github release apk android ios iphone screen phone battery
ram cpu gpu memory cache storage data backup restore export import settings
help need want love like hate feel think understand remember forget
try check test run start stop open close show hide change switch select
pick choose set reset clear undo redo back next done cancel confirm apply
""".split()

# Rich daily Indonesian + English conversational & formal bigrams
CURATED_BIGRAMS = [
    # Indonesian greetings & politeness
    ("terima", "kasih", 62000), ("kasih", "banyak", 56000), ("kasih", "ya", 52000),
    ("kasih", "kak", 48000), ("kasih", "pak", 46000), ("kasih", "bu", 45000),
    ("makasih", "banyak", 58000), ("makasih", "ya", 55000), ("makasih", "kak", 50000),
    ("sama", "sama", 58000), ("mohon", "maaf", 60000), ("minta", "maaf", 55000),
    ("maaf", "ya", 52000), ("maaf", "kak", 48000), ("maaf", "baru", 46000),
    ("selamat", "pagi", 60000), ("selamat", "siang", 52000), ("selamat", "sore", 50000),
    ("selamat", "malam", 58000), ("selamat", "datang", 48000), ("selamat", "ulang", 46000),
    ("ulang", "tahun", 54000), ("selamat", "jalan", 44000), ("selamat", "tidur", 46000),
    ("selamat", "makan", 45000), ("selamat", "beraktivitas", 42000), ("selamat", "istirahat", 44000),
    ("apa", "kabar", 60000), ("gimana", "kabarnya", 52000), ("kabar", "baik", 48000),
    ("hati", "hati", 56000), ("sampai", "jumpa", 50000), ("sampai", "ketemu", 48000),
    ("sampai", "nanti", 46000), ("permisi", "kak", 44000), ("permisi", "pak", 42000),
    # Indonesian verbs & daily chat phrases
    ("mau", "tanya", 58000), ("mau", "makan", 54000), ("mau", "bikin", 50000),
    ("mau", "coba", 48000), ("mau", "pergi", 46000), ("mau", "tidur", 45000),
    ("mau", "beli", 46000), ("mau", "pulang", 45000), ("mau", "ketemu", 44000),
    ("mau", "pesan", 44000), ("mau", "ikut", 43000), ("mau", "kerja", 42000),
    ("bisa", "ga", 56000), ("bisa", "gak", 54000), ("bisa", "banget", 52000),
    ("bisa", "tolong", 50000), ("bisa", "coba", 46000), ("bisa", "bantu", 48000),
    ("bisa", "dikirim", 44000), ("bisa", "ketemu", 43000), ("bisa", "aja", 46000),
    ("tidak", "bisa", 58000), ("tidak", "ada", 56000), ("tidak", "tahu", 52000),
    ("tidak", "perlu", 48000), ("tidak", "mau", 48000), ("tidak", "jadi", 46000),
    ("tidak", "apa", 46000), ("tidak", "usah", 46000), ("tidak", "cocok", 42000),
    ("gak", "bisa", 58000), ("gak", "ada", 56000), ("gak", "usah", 54000),
    ("gak", "apa", 50000), ("gak", "tau", 50000), ("gak", "mau", 48000),
    ("gak", "jadi", 46000), ("gak", "enak", 45000), ("gak", "papa", 48000),
    ("ga", "bisa", 58000), ("ga", "ada", 56000), ("ga", "usah", 52000),
    ("ga", "tau", 50000), ("ga", "mau", 48000), ("ga", "jadi", 46000),
    ("ga", "papa", 48000), ("ga", "enak", 44000), ("ga", "kagok", 40000),
    ("nggak", "bisa", 52000), ("nggak", "ada", 50000), ("nggak", "usah", 48000),
    ("jangan", "lupa", 60000), ("jangan", "ketawa", 46000), ("jangan", "sampai", 48000),
    ("jangan", "marah", 46000), ("jangan", "sedih", 45000), ("jangan", "takut", 45000),
    ("jangan", "telat", 44000), ("jangan", "begitu", 43000), ("jangan", "dulu", 44000),
    ("udah", "makan", 54000), ("udah", "sampai", 52000), ("udah", "selesai", 54000),
    ("udah", "bisa", 50000), ("udah", "tidur", 46000), ("udah", "pulang", 46000),
    ("udah", "dikirim", 45000), ("udah", "jalan", 45000), ("udah", "lama", 46000),
    ("sudah", "selesai", 56000), ("sudah", "ada", 54000), ("sudah", "bisa", 52000),
    ("sudah", "dikirim", 48000), ("sudah", "masuk", 46000), ("sudah", "diterima", 46000),
    ("belum", "ada", 52000), ("belum", "bisa", 50000), ("belum", "selesai", 48000),
    ("belum", "makan", 46000), ("belum", "tau", 46000), ("belum", "masuk", 44000),
    ("lagi", "apa", 58000), ("lagi", "dimana", 54000), ("lagi", "kerja", 50000),
    ("lagi", "makan", 48000), ("lagi", "di", 52000), ("lagi", "sibuk", 46000),
    ("lagi", "jalan", 46000), ("lagi", "tidur", 44000), ("lagi", "santai", 44000),
    ("kalau", "bisa", 56000), ("kalau", "ada", 54000), ("kalau", "mau", 52000),
    ("kalau", "sudah", 50000), ("kalau", "belum", 48000), ("kalau", "tidak", 48000),
    ("kalo", "bisa", 56000), ("kalo", "ada", 54000), ("kalo", "mau", 52000),
    ("kalo", "udah", 50000), ("kalo", "belum", 48000), ("kalo", "gak", 48000),
    ("tolong", "bantu", 54000), ("tolong", "kirim", 52000), ("tolong", "cek", 50000),
    ("tolong", "balas", 44000), ("tolong", "kabar", 42000), ("minta", "tolong", 56000),
    ("kasih", "tau", 54000), ("kasih", "tahu", 52000), ("kasih", "kabar", 48000),
    ("baru", "bangun", 48000), ("baru", "sampai", 48000), ("baru", "pulang", 46000),
    ("baru", "saja", 50000), ("baru", "aja", 50000), ("baru", "bisa", 46000),
    # Time, place, modifiers
    ("hari", "ini", 64000), ("malam", "ini", 56000), ("pagi", "ini", 52000),
    ("siang", "ini", 48000), ("sore", "ini", 48000), ("besok", "pagi", 50000),
    ("besok", "siang", 46000), ("besok", "malam", 46000), ("nanti", "malam", 50000),
    ("nanti", "sore", 46000), ("minggu", "depan", 50000), ("bulan", "depan", 48000),
    ("tahun", "ini", 50000), ("tahun", "depan", 46000), ("sekarang", "lagi", 46000),
    ("di", "rumah", 56000), ("di", "kantor", 54000), ("di", "sini", 54000),
    ("di", "sana", 50000), ("di", "mana", 52000), ("di", "jalan", 50000),
    ("di", "luar", 48000), ("di", "dalam", 48000), ("di", "atas", 46000),
    ("di", "bawah", 46000), ("di", "depan", 46000), ("di", "belakang", 44000),
    ("ke", "rumah", 54000), ("ke", "kantor", 52000), ("ke", "sana", 48000),
    ("ke", "sini", 48000), ("ke", "mana", 50000), ("ke", "depan", 46000),
    ("dari", "rumah", 50000), ("dari", "kantor", 48000), ("dari", "tadi", 52000),
    ("dari", "kemarin", 48000), ("dari", "mana", 50000), ("dari", "sini", 46000),
    ("yang", "terbaik", 52000), ("yang", "lain", 52000), ("yang", "baru", 50000),
    ("yang", "penting", 50000), ("yang", "mana", 50000), ("yang", "sama", 48000),
    ("yg", "lain", 50000), ("yg", "baru", 50000), ("yg", "mana", 50000),
    ("yg", "penting", 48000), ("yg", "terbaik", 48000), ("yg", "sama", 46000),
    ("sangat", "bagus", 52000), ("sangat", "cepat", 50000), ("sangat", "penting", 48000),
    ("sangat", "mirip", 46000), ("sangat", "nyaman", 46000), ("sangat", "mudah", 46000),
    ("bagus", "banget", 54000), ("keren", "banget", 54000), ("mantap", "banget", 52000),
    ("enak", "banget", 52000), ("cepat", "banget", 50000), ("lucu", "banget", 50000),
    ("capek", "banget", 50000), ("kangen", "banget", 48000), ("suka", "banget", 50000),
    ("bikin", "ketawa", 46000), ("bikin", "ngakak", 46000), ("bikin", "bingung", 44000),
    ("berapa", "lama", 50000), ("berapa", "harganya", 52000), ("berapa", "orang", 46000),
    ("oke", "siap", 56000), ("ok", "siap", 54000), ("siap", "kak", 50000),
    ("siap", "pak", 48000), ("siap", "bos", 46000), ("iya", "nih", 48000),
    ("iya", "kak", 50000), ("iya", "sama", 46000), ("iya", "bener", 48000),
    # English conversational & common bigrams
    ("thank", "you", 64000), ("thanks", "a", 52000), ("a", "lot", 56000),
    ("you", "are", 58000), ("you", "can", 54000), ("you", "want", 52000),
    ("you", "know", 54000), ("you", "have", 52000), ("you", "need", 50000),
    ("good", "morning", 60000), ("good", "night", 56000), ("good", "afternoon", 50000),
    ("good", "evening", 48000), ("good", "idea", 52000), ("good", "luck", 52000),
    ("good", "job", 50000), ("how", "are", 60000), ("are", "you", 62000),
    ("how", "about", 52000), ("how", "much", 52000), ("how", "many", 50000),
    ("i", "am", 62000), ("i", "have", 58000), ("i", "think", 56000),
    ("i", "want", 56000), ("i", "need", 54000), ("i", "will", 54000),
    ("i", "can", 52000), ("i", "know", 52000), ("i", "like", 50000),
    ("i", "love", 52000), ("i", "just", 50000), ("i", "dont", 52000),
    ("dont", "know", 56000), ("dont", "worry", 54000), ("dont", "laugh", 50000),
    ("dont", "forget", 50000), ("dont", "think", 48000), ("dont", "care", 46000),
    ("let", "me", 58000), ("me", "know", 58000), ("see", "you", 58000),
    ("you", "soon", 52000), ("you", "later", 52000), ("you", "tomorrow", 48000),
    ("on", "the", 56000), ("in", "the", 58000), ("of", "the", 58000),
    ("to", "the", 56000), ("for", "the", 54000), ("at", "the", 52000),
    ("with", "the", 50000), ("from", "the", 50000), ("by", "the", 48000),
    ("the", "way", 54000), ("the", "best", 54000), ("the", "same", 50000),
    ("it", "is", 58000), ("this", "is", 58000), ("that", "is", 56000),
    ("there", "is", 54000), ("here", "is", 50000), ("what", "is", 56000),
    ("where", "are", 52000), ("who", "is", 48000), ("when", "is", 46000),
    ("can", "you", 58000), ("could", "you", 54000), ("would", "you", 52000),
    ("do", "you", 58000), ("did", "you", 54000), ("will", "you", 50000),
    ("have", "a", 56000), ("a", "good", 54000), ("a", "great", 50000),
    ("make", "me", 50000), ("me", "laugh", 50000), ("so", "funny", 50000),
    ("so", "good", 52000), ("so", "fast", 50000), ("so", "much", 54000),
    ("very", "good", 52000), ("very", "fast", 50000), ("pretty", "good", 48000),
    ("right", "now", 54000), ("just", "now", 48000), ("of", "course", 54000),
    ("no", "problem", 56000), ("no", "worries", 52000), ("sounds", "good", 54000),
    ("looks", "good", 52000), ("makes", "sense", 52000), ("take", "care", 52000),
    ("fast", "theme", 46000), ("dark", "mode", 50000), ("light", "mode", 48000),
    ("copy", "paste", 48000), ("caps", "lock", 46000),
]

VOWELS = set("aeiou")


def fnv1a_64(text: str) -> int:
    h = 0xCBF29CE484222325
    for b in text.encode("utf-8"):
        h ^= b
        h = (h * 0x100000001B3) & 0xFFFFFFFFFFFFFFFF
    return h


def consonant_skeleton(word: str) -> str:
    """First char + remaining consonants (deduped consecutive). E.g. 'ketawa' -> 'ktw', 'selamat' -> 'slmt'."""
    if len(word) < 3:
        return ""
    out = [word[0]]
    for ch in word[1:]:
        if ch not in VOWELS:
            if ch != out[-1]:
                out.append(ch)
    skel = "".join(out)
    # Only useful if it actually dropped at least 1 vowel and has >= 2 chars
    if len(skel) >= 2 and len(skel) < len(word):
        return skel
    return ""


def load_words():
    # word -> [freq, lang_mask]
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

    # Core high-priority words first
    for idx, w in enumerate(ID_CORE):
        add(w, max(25000, 58000 - idx * 60), LANG_ID)
    for idx, w in enumerate(EN_CORE):
        add(w, max(24000, 56000 - idx * 60), LANG_EN)

    # Extra 25k ID + 25k EN frequency lists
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

    for p, n, _ in CURATED_BIGRAMS:
        if p not in words:
            add(p, 22000, LANG_BOTH)
        if n not in words:
            add(n, 22000, LANG_BOTH)

    return words


def build():
    words = load_words()
    sorted_words = sorted(words.keys())
    word_to_id = {w: i for i, w in enumerate(sorted_words)}

    # 1. Bigrams sorted by (prevId, -freq, nextId)
    bigram_map = {}
    for p, n, freq in CURATED_BIGRAMS:
        p, n = p.lower(), n.lower()
        if p in word_to_id and n in word_to_id:
            key = (word_to_id[p], word_to_id[n])
            bigram_map[key] = max(bigram_map.get(key, 0), min(65535, freq))

    sorted_bigrams = sorted(
        [(p, n, f) for (p, n), f in bigram_map.items()],
        key=lambda x: (x[0], -x[2], x[1]),
    )

    # 2. Consonant Skeleton index (for top 18,000 most frequent words)
    by_freq = sorted(range(len(sorted_words)), key=lambda i: -words[sorted_words[i]][0])
    top_for_skel = by_freq[:18000]
    skel_entries = []
    seen_skel_pairs = set()
    for wid in top_for_skel:
        w = sorted_words[wid]
        sk = consonant_skeleton(w)
        if sk:
            h = fnv1a_64(sk)
            pair = (h, wid)
            if pair not in seen_skel_pairs:
                seen_skel_pairs.add(pair)
                skel_entries.append(pair)
        # Also index full word without vowels if length >= 4 (e.g. "ketawa" -> "ktw", and "ktwa" -> "ktw")
    skel_entries.sort(key=lambda x: (x[0], -words[sorted_words[x[1]]][0]))

    # 3. SymSpell Delete-1 index (for top 10,000 most frequent words, len 3..18)
    # Enables O(log N) instant typo detection even when the FIRST letter is wrong!
    top_for_del1 = by_freq[:10000]
    del1_entries = []
    seen_del1_pairs = set()
    for wid in top_for_del1:
        w = sorted_words[wid]
        if len(w) < 3 or len(w) > 18:
            continue
        for pos in range(len(w)):
            d1 = w[:pos] + w[pos + 1:]
            h = fnv1a_64(d1)
            pair = (h, wid)
            if pair not in seen_del1_pairs:
                seen_del1_pairs.add(pair)
                del1_entries.append(pair)
    del1_entries.sort(key=lambda x: (x[0], -words[sorted_words[x[1]]][0]))

    word_count = len(sorted_words)
    bigram_count = len(sorted_bigrams)
    skel_count = len(skel_entries)
    del1_count = len(del1_entries)

    header_size = 32
    offsets_size = word_count * 4
    freqs_size = word_count * 2
    langs_size = word_count * 1
    bigrams_size = bigram_count * 10
    skels_size = skel_count * 12
    del1_size = del1_count * 12
    string_pool_offset = (
        header_size + offsets_size + freqs_size + langs_size + bigrams_size + skels_size + del1_size
    )

    pool = bytearray()
    offsets = []
    freqs = []
    langs = []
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
