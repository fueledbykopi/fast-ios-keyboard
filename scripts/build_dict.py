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
    "yg": 54500, "ga": 54500, "gak": 54000, "nggak": 52000, "ngga": 51000, "enggak": 49500, "gk": 48500,
    "udah": 53000, "udh": 47000, "blm": 47000, "belum": 51000, "bgt": 50000, "bngt": 46000, "gmn": 47000,
    "gimana": 52500, "kpn": 45000, "knp": 47000, "kenapa": 51500, "dimana": 51500, "kemana": 49000,
    "skrg": 48000, "sekarang": 51500, "dgn": 46500, "tlg": 45000, "tolong": 51500,
    "makasih": 52000, "mksih": 45000, "terimakasih": 50000, "sama": 51500, "maaf": 51500,
    "bsk": 44500, "besok": 50500, "kmrn": 44500, "kemarin": 49500, "nanti": 51500, "ntar": 47000,
    "tadi": 50000, "barusan": 47000, "gpp": 47500, "gapapa": 48500, "gakpapa": 45000,
    "kalo": 52500, "kalau": 52500, "krn": 45000, "karena": 50500, "tp": 48500, "tapi": 52000,
    "jd": 47000, "jadi": 52000, "jg": 48000, "juga": 52000, "aja": 52500, "saja": 50500,
    "doang": 46000, "cuma": 50000, "cuman": 46000, "pengen": 49500, "pingin": 44500,
    "bikin": 50500, "liat": 48500, "lihat": 49500, "denger": 45500, "dengar": 47000,
    "cepet": 47500, "cepat": 49500, "kenceng": 43000, "lambat": 44000, "lama": 49500,
    "mantap": 49500, "mantul": 42000, "keren": 50000, "bagus": 50500, "santuy": 41500, "santai": 46500,
    "ketawa": 48500, "ngakak": 47000, "ketemu": 49000, "kangen": 48000, "capek": 48000,
    "laper": 45500, "lapar": 46000, "ngantuk": 46500, "bosen": 44500, "kesel": 45500,
    "bener": 48500, "benar": 49500, "beneran": 46500, "emang": 48500, "memang": 49500,
    "kayaknya": 47500, "keknya": 44500, "kayak": 48000, "kyk": 46500, "sebenernya": 46000, "sebenarnya": 47500,
    "soalnya": 48500, "bentar": 47000, "sebentar": 48000, "keliatan": 45000, "dibilang": 45500,
    "lgsg": 44500, "langsung": 50000, "nyampe": 45500, "sampai": 50500, "sampe": 48000,
    "tungguin": 44000, "tunggu": 49000, "kirimin": 44500, "kirim": 49500, "kerjain": 44500,
    "bantuin": 45500, "bantu": 49500, "cobain": 45000, "coba": 50500, "gokil": 43000,
    "wkwk": 47500, "wkwkwk": 46500, "haha": 46000, "hahaha": 45000, "hehe": 43500,
    "ngetik": 45000, "temen": 47500, "teman": 49500, "hape": 44000, "duit": 46500, "uang": 48500,
    "ongkir": 44000, "wa": 47500, "gw": 49500, "gue": 50500, "lo": 49000, "lu": 49000,
    "km": 47500, "kamu": 53000, "aku": 53500, "saya": 53000, "kita": 52000, "mereka": 50000,
    "jgn": 47500, "jangan": 52000, "utk": 46500, "untuk": 52000, "dr": 46500, "dari": 52000,
    "sm": 45500, "org": 46500, "orang": 51500, "bnyk": 45000, "banyak": 51500,
    "dpt": 45500, "dapat": 50000, "dapet": 47500, "bkn": 44500, "bukan": 51000,
    "syg": 44500, "sayang": 48000, "kbr": 42500, "kabar": 49000,
    "selamat": 51500, "terima": 51500, "kasih": 52500, "banget": 53000,
    "yaudah": 49000, "yasudah": 46000, "gabisa": 48000, "gatau": 48500, "gausah": 47000,
    "gitu": 50500, "gini": 49000, "begitu": 48500, "begini": 47000, "apaan": 46000,
    "siapa": 50000, "kapan": 50000, "berapa": 50000, "bagaimana": 49500,
    "oke": 51500, "okey": 44000, "siap": 50500, "gas": 46500, "otw": 47000,
    "serius": 47500, "parah": 47000, "waduh": 45000, "astaga": 44000,
    "alhamdulillah": 47500, "insyaallah": 46500, "bismillah": 46000,
    "assalamualaikum": 46500, "waalaikumsalam": 45000,
    "pagi": 50500, "siang": 49500, "sore": 49000, "malam": 50500, "malem": 47000,
    "rumah": 51000, "kantor": 49500, "jalan": 50000, "kerja": 50500, "tidur": 49500,
    "makan": 51500, "minum": 48500, "beli": 49500, "bayar": 48500, "transfer": 47500,
    "paket": 47500, "alamat": 48000, "nomor": 48500, "aplikasi": 47500, "baterai": 45500,
    "jaringan": 45500, "sinyal": 45500, "kuota": 45000, "pulsa": 45000,
    "kak": 49500, "bang": 48500, "mas": 48500, "mbak": 47000, "pak": 49500, "bu": 48500,
    "bro": 48500, "guys": 47500, "min": 45500, "gan": 44000, "cuy": 43000,
    "silakan": 47000, "silahkan": 47500, "permisi": 46000, "mungkin": 50500,
    "pasti": 50000, "harus": 51000, "perlu": 49500, "butuh": 49000, "ingin": 49500,
    "tahu": 50500, "tau": 50500, "paham": 48000, "ngerti": 48000, "mengerti": 47500,
    "lupa": 49500, "ingat": 49000, "inget": 47000, "pikir": 48000, "rasa": 48500,
    "bilang": 49500, "ngomong": 48000, "tanya": 50500, "jawab": 48500, "balas": 47500,
    "buka": 49500, "tutup": 48000, "masuk": 50500, "keluar": 49500, "pulang": 49500,
    "pergi": 50000, "datang": 49500, "balik": 48500, "ikut": 49500, "ajak": 47000,
    "kasih": 51500, "ambil": 49000, "bawa": 49000, "taruh": 46000, "simpan": 47500,
    "hapus": 48000, "ubah": 47500, "ganti": 49000, "tambah": 48500, "kurang": 49000,
    "lebih": 51000, "paling": 49500, "sangat": 50500, "sekali": 50000, "banget": 53000,
    "semua": 51500, "semuanya": 48500, "sendiri": 49500, "bersama": 48500,
    "masih": 51500, "baru": 51000, "lagi": 52500, "dulu": 51500, "terus": 51000,
    "sini": 50500, "situ": 48500, "sana": 49000, "atas": 49000, "bawah": 49000,
    "depan": 48500, "belakang": 48000, "dalam": 50000, "luar": 49000,
    "hari": 51500, "minggu": 49000, "bulan": 49500, "tahun": 50500, "jam": 50000, "menit": 48000,
}

EN_DAILY_BOOST = {
    "dont": 51000, "cant": 49500, "wont": 47500, "im": 52000, "ive": 47000, "ill": 46500,
    "youre": 48000, "youve": 45000, "youll": 44500, "theyre": 46000, "weve": 45000,
    "thats": 49500, "whats": 47500, "whos": 44000, "heres": 45500, "theres": 46500,
    "didnt": 48500, "doesnt": 47000, "isnt": 46000, "arent": 45000, "wasnt": 45000,
    "werent": 43000, "wouldnt": 45000, "couldnt": 45000, "shouldnt": 44500,
    "havent": 45500, "hasnt": 44000, "lets": 47000,
    "really": 50000, "actually": 48000, "probably": 47500, "definitely": 46000,
    "literally": 45500, "basically": 45000, "especially": 45000, "usually": 45500,
    "already": 48500, "always": 49500, "never": 49500, "maybe": 49000, "please": 50500,
    "thanks": 50500, "thank": 51000, "sorry": 50500, "hello": 49000, "hey": 48500,
    "okay": 50000, "sure": 49500, "nice": 49000, "great": 50000, "awesome": 47000,
    "better": 49500, "best": 50000, "good": 51500, "love": 50000, "like": 51500,
    "want": 51500, "need": 51000, "know": 51500, "think": 51000, "feel": 49500,
    "make": 50500, "take": 50000, "give": 49500, "come": 50000, "going": 50500,
    "doing": 49500, "working": 48500, "trying": 48000, "looking": 48500, "waiting": 47500,
    "today": 50500, "tomorrow": 49500, "yesterday": 47500, "tonight": 48500, "weekend": 47000,
    "morning": 49500, "night": 49500, "later": 49000, "soon": 49000, "right": 50500,
    "something": 49500, "everything": 48500, "nothing": 48500, "anything": 48500,
    "everyone": 48000, "someone": 48500, "anyone": 48000, "because": 50000,
    "understand": 47500, "remember": 48000, "important": 47500, "different": 47500,
    "available": 46500, "problem": 49000, "question": 48000, "message": 47500,
    "keyboard": 46500, "suggestion": 42000, "prediction": 40000, "completion": 39000,
    "autofill": 38000, "clipboard": 42000, "settings": 44000, "performance": 43000,
    "update": 46000, "upgrade": 43000, "download": 45500, "install": 44500,
    "feature": 44500, "theme": 45000, "dark": 46500, "black": 47000, "fast": 47500,
    "android": 45000, "iphone": 44500, "google": 46000, "whatsapp": 45000,
    "laugh": 46500, "laughing": 43000, "btw": 45000, "idk": 45500, "imo": 42000,
    "tbh": 45000, "ngl": 43500, "lol": 46500, "lmao": 44500, "omg": 45000, "asap": 43500,
}

# Words that dominate the Bandung restaurant review corpus or web-scraping forums
NOISY_REVIEW_TOKENS = {
    "nya", "username", "anger", "bandung", "restoran", "resto", "pelayanan", "pelayan",
    "waiters", "waitress", "porsi", "suasana", "kuliner", "dago", "lembang", "braga",
    "riau", "pasteur", "ciumbuleuit", "kafe", "cafe", "prasmanan", "menu", "kasir",
    # English forum/Craigslist scraping noise
    "listing", "listings", "posted", "sitemap", "unsubscribe", "copyright", "disclaimer",
    "permalink", "forum", "forums", "moderator", "thread", "threads", "faq", "rss",
}

ID_AFFIX_BOOST = {
    "rumahnya": 45000, "harganya": 46500, "orangnya": 46500, "tempatnya": 46000,
    "waktunya": 47000, "hasilnya": 46500, "masalahnya": 46500, "maksudnya": 47500,
    "bedanya": 45500, "caranya": 47000, "jadinya": 47000, "akhirnya": 48000,
    "awalnya": 46500, "biasanya": 48500, "katanya": 47500, "rasanya": 47000,
    "kayaknya": 48000, "soalnya": 48500, "sebenarnya": 48000, "sebenernya": 46500,
    "sepertinya": 47000, "kabarnya": 46500, "namanya": 47500, "nomornya": 46000,
    "alamatnya": 45500, "linknya": 45500, "filenya": 45500, "chatnya": 45000,
    "fotonya": 46000, "videonya": 45500, "aplikasinya": 45500, "keyboardnya": 45000,
    "hpnya": 45000, "baterainya": 44500, "sinyalnya": 44500, "paketnya": 45500,
    "bantuin": 46500, "kirimin": 46000, "tungguin": 45500, "kerjain": 45500,
    "cobain": 46000, "cariin": 45000, "beliin": 45000, "bukain": 44500,
    "balasin": 44500, "kabarin": 46500, "jelasin": 45500, "pastikan": 46500,
    "pastiin": 45000, "ingetin": 45000, "biarin": 45500, "liatin": 45000,
    "temenku": 45000, "rumahku": 45500, "menurutku": 47500, "menurutmu": 46000,
    "setahuku": 45000, "seingatku": 44500, "sayangnya": 46000, "untungnya": 46000,
    "makanya": 47500, "pokoknya": 47000, "intinya": 47500, "ternyata": 49000,
    "padahal": 49000, "walaupun": 48000, "meskipun": 47500, "sehingga": 47500,
    "makin": 48000, "semakin": 48000, "lumayan": 47500, "cukup": 48500,
    "terlalu": 49000, "kurang": 49000, "hampir": 48000, "malah": 47500,
    "malahan": 45000, "justru": 47500, "apalagi": 47500, "sekaligus": 45500,
}

CURATED_BIGRAMS = [
    # --- Everyday Indonesian conversational bigrams ---
    ("aku", "mau", 62000), ("aku", "lagi", 61000), ("aku", "udah", 60000), ("aku", "gak", 59000),
    ("aku", "juga", 58000), ("aku", "bisa", 57000), ("aku", "baru", 56000), ("aku", "belum", 56000),
    ("aku", "kirim", 58000), ("aku", "coba", 57000), ("aku", "tunggu", 56000),
    ("saya", "mau", 62000), ("saya", "sudah", 60000), ("saya", "tidak", 60000), ("saya", "bisa", 59000),
    ("saya", "juga", 58000), ("saya", "lagi", 57000), ("saya", "belum", 57000), ("saya", "akan", 56000),
    ("saya", "coba", 57000), ("saya", "kirim", 57000),
    ("kamu", "lagi", 62000), ("kamu", "udah", 61000), ("kamu", "mau", 60000), ("kamu", "bisa", 59000),
    ("kamu", "dimana", 58000), ("kamu", "sudah", 57000), ("kamu", "jangan", 56000),
    ("gue", "mau", 60000), ("gue", "lagi", 59000), ("gue", "udah", 59000), ("gue", "gak", 58000),
    ("gw", "mau", 59000), ("gw", "lagi", 58000), ("gw", "udah", 58000), ("gw", "ga", 57000),
    ("kita", "bisa", 60000), ("kita", "mau", 59000), ("kita", "harus", 58000), ("kita", "ketemu", 56000),
    ("terima", "kasih", 64000), ("kasih", "banyak", 60000), ("kasih", "ya", 58000), ("kasih", "kak", 56000),
    ("makasih", "banyak", 62000), ("makasih", "ya", 60000), ("makasih", "kak", 57000),
    ("sama", "sama", 62000), ("sama", "kamu", 56000), ("sama", "aku", 55000), ("sama", "aja", 57000),
    ("mohon", "maaf", 63000), ("minta", "maaf", 60000), ("maaf", "ya", 59000), ("maaf", "baru", 57000),
    ("selamat", "pagi", 63000), ("selamat", "siang", 58000), ("selamat", "sore", 57000),
    ("selamat", "malam", 61000), ("selamat", "datang", 56000), ("selamat", "ulang", 59000),
    ("ulang", "tahun", 60000), ("apa", "kabar", 63000), ("apa", "ya", 58000), ("apa", "aja", 59000),
    ("gimana", "kabarnya", 58000), ("gimana", "ya", 58000), ("gimana", "kalau", 57000), ("gimana", "kalo", 57000),
    ("hati", "hati", 60000), ("mau", "tanya", 61000), ("mau", "makan", 60000), ("mau", "bikin", 57000),
    ("mau", "coba", 57000), ("mau", "pergi", 56000), ("mau", "tidur", 56000), ("mau", "beli", 56000),
    ("mau", "ke", 58000), ("mau", "pulang", 56000), ("mau", "ikut", 55000), ("mau", "cek", 59000),
    ("bisa", "ga", 60000), ("bisa", "gak", 60000), ("bisa", "banget", 58000), ("bisa", "tolong", 57000),
    ("bisa", "bantu", 57000), ("bisa", "jadi", 58000), ("bisa", "aja", 57000), ("bisa", "kok", 56000),
    ("tidak", "bisa", 62000), ("tidak", "ada", 61000), ("tidak", "tahu", 59000), ("tidak", "usah", 58000),
    ("tidak", "apa", 57000), ("tidak", "perlu", 58000), ("tidak", "mau", 58000),
    ("gak", "bisa", 62000), ("gak", "ada", 61000), ("gak", "usah", 60000), ("gak", "tau", 60000),
    ("gak", "mau", 58000), ("gak", "papa", 58000), ("gak", "jadi", 57000), ("gak", "kok", 56000),
    ("ga", "bisa", 62000), ("ga", "ada", 61000), ("ga", "usah", 59000), ("ga", "tau", 59000),
    ("ga", "mau", 58000), ("ga", "papa", 57000), ("ga", "jadi", 57000),
    ("nggak", "bisa", 60000), ("nggak", "ada", 59000), ("nggak", "usah", 58000), ("nggak", "tau", 58000),
    ("jangan", "lupa", 63000), ("jangan", "dulu", 59000), ("jangan", "sampai", 58000),
    ("jangan", "bilang", 56000), ("jangan", "ketawa", 54000), ("jangan", "gitu", 57000),
    ("udah", "makan", 60000), ("udah", "sampai", 59000), ("udah", "selesai", 60000), ("udah", "lama", 58000),
    ("udah", "ya", 57000), ("udah", "bisa", 58000), ("udah", "di", 58000), ("udah", "pulang", 56000),
    ("sudah", "selesai", 61000), ("sudah", "sampai", 59000), ("sudah", "bisa", 59000), ("sudah", "ada", 58000),
    ("belum", "bisa", 59000), ("belum", "ada", 59000), ("belum", "tahu", 58000), ("belum", "makan", 57000),
    ("lagi", "apa", 62000), ("lagi", "dimana", 60000), ("lagi", "di", 61000), ("lagi", "kerja", 58000),
    ("lagi", "makan", 57000), ("lagi", "sibuk", 57000), ("lagi", "jalan", 57000), ("lagi", "meeting", 58000),
    ("kalau", "bisa", 61000), ("kalau", "ada", 60000), ("kalau", "mau", 59000), ("kalau", "tidak", 58000),
    ("kalau", "sudah", 58000), ("kalau", "boleh", 57000),
    ("kalo", "bisa", 61000), ("kalo", "ada", 60000), ("kalo", "mau", 59000), ("kalo", "gak", 59000),
    ("kalo", "udah", 59000), ("kalo", "ga", 58000),
    ("tolong", "bantu", 60000), ("tolong", "kirim", 59000), ("tolong", "cek", 58000), ("tolong", "ya", 57000),
    ("minta", "tolong", 61000), ("hari", "ini", 64000), ("malam", "ini", 60000), ("pagi", "ini", 58000),
    ("besok", "pagi", 58000), ("besok", "siang", 56000), ("nanti", "malam", 60000), ("nanti", "sore", 57000),
    ("nanti", "aku", 58000), ("nanti", "kalau", 57000), ("nanti", "kalo", 57000), ("nanti", "ya", 58000),
    ("oke", "siap", 61000), ("oke", "makasih", 58000), ("oke", "deh", 58000), ("oke", "banget", 56000),
    ("siap", "kak", 57000), ("siap", "pak", 57000), ("siap", "bos", 56000), ("siap", "laksanakan", 54000),
    ("di", "rumah", 62000), ("di", "jalan", 60000), ("di", "kantor", 59000), ("di", "sini", 60000),
    ("di", "sana", 58000), ("di", "luar", 58000), ("di", "dalam", 57000), ("di", "atas", 57000),
    ("di", "bawah", 57000), ("ke", "rumah", 59000), ("ke", "kantor", 58000), ("ke", "sana", 57000),
    ("ke", "sini", 57000), ("dari", "tadi", 59000), ("dari", "rumah", 58000), ("dari", "mana", 58000),
    ("yang", "mana", 60000), ("yang", "ini", 61000), ("yang", "itu", 60000), ("yang", "lain", 59000),
    ("yang", "penting", 59000), ("yang", "bagus", 58000), ("yang", "paling", 58000), ("yang", "bisa", 59000),
    ("yg", "mana", 60000), ("yg", "ini", 61000), ("yg", "itu", 60000), ("yg", "lain", 59000),
    ("yg", "penting", 58000), ("yg", "bagus", 58000), ("yg", "bisa", 58000),
    ("yaudah", "nanti", 57000), ("yaudah", "oke", 57000), ("yaudah", "deh", 58000), ("yaudah", "kalau", 56000),
    ("lebih", "baik", 60000), ("lebih", "cepat", 58000), ("lebih", "bagus", 58000), ("lebih", "enak", 57000),
    ("masih", "ada", 60000), ("masih", "di", 59000), ("masih", "lama", 58000), ("masih", "bisa", 58000),
    ("baru", "sampai", 59000), ("baru", "bangun", 58000), ("baru", "selesai", 58000), ("baru", "mau", 58000),
    # --- Everyday English conversational bigrams ---
    ("i", "am", 61000), ("i", "have", 61000), ("i", "want", 61000), ("i", "think", 61000),
    ("i", "know", 60000), ("i", "need", 60000), ("i", "will", 60000), ("i", "can", 60000),
    ("i", "dont", 62000), ("i", "cant", 60000), ("i", "would", 59000), ("i", "just", 59000),
    ("im", "not", 60000), ("im", "going", 60000), ("im", "just", 59000), ("im", "sorry", 59000),
    ("im", "good", 58000), ("im", "fine", 57000), ("im", "here", 58000), ("im", "on", 58000),
    ("you", "are", 62000), ("you", "can", 61000), ("you", "have", 60000), ("you", "want", 60000),
    ("you", "know", 60000), ("you", "need", 59000), ("you", "should", 58000), ("you", "dont", 59000),
    ("can", "you", 62000), ("can", "i", 61000), ("can", "we", 59000), ("could", "you", 60000),
    ("would", "you", 60000), ("do", "you", 62000), ("did", "you", 61000), ("are", "you", 63000),
    ("will", "you", 59000), ("will", "be", 60000), ("would", "be", 60000), ("should", "be", 59000),
    ("thank", "you", 64000), ("thanks", "for", 61000), ("thanks", "so", 59000), ("thanks", "a", 58000),
    ("good", "morning", 62000), ("good", "night", 60000), ("good", "luck", 59000), ("good", "idea", 58000),
    ("how", "are", 63000), ("how", "about", 59000), ("how", "much", 59000), ("how", "long", 58000),
    ("what", "are", 61000), ("what", "do", 61000), ("what", "is", 61000), ("what", "about", 59000),
    ("where", "are", 61000), ("when", "are", 59000), ("why", "not", 59000),
    ("let", "me", 62000), ("let", "us", 58000), ("me", "know", 62000), ("see", "you", 62000),
    ("dont", "know", 62000), ("dont", "think", 60000), ("dont", "want", 60000), ("dont", "worry", 60000),
    ("dont", "forget", 59000), ("dont", "laugh", 55000), ("make", "sure", 60000), ("make", "it", 58000),
    ("make", "me", 56000), ("me", "laugh", 55000), ("no", "problem", 61000), ("no", "worries", 60000),
    ("of", "course", 61000), ("right", "now", 61000), ("at", "least", 59000), ("in", "the", 61000),
    ("on", "the", 61000), ("for", "the", 60000), ("to", "the", 60000), ("to", "be", 60000),
    ("want", "to", 62000), ("need", "to", 62000), ("have", "to", 62000), ("going", "to", 62000),
    ("trying", "to", 60000), ("able", "to", 59000), ("used", "to", 59000), ("looks", "like", 59000),
    ("sounds", "good", 60000), ("feel", "like", 59000), ("pretty", "good", 58000),
    ("makes", "sense", 60000), ("late", "reply", 59000), ("few", "minutes", 59000),
    ("looking", "forward", 59000), ("forward", "to", 59000), ("sorry", "for", 60000),
    ("from", "the", 60000), ("for", "you", 60000), ("with", "you", 60000), ("about", "it", 59000),
    ("think", "about", 59000), ("talk", "to", 59000), ("wait", "for", 58000), ("work", "on", 58000),
    # --- Bilingual ID-EN daily chat bigrams ---
    ("thanks", "ya", 60000), ("sorry", "baru", 59000), ("sorry", "ya", 59000),
    ("udah", "update", 57000), ("bisa", "download", 57000), ("tolong", "check", 57000),
    ("bentar", "lagi", 60000), ("maaf", "telat", 58000), ("baru", "balas", 59000),
    ("baru", "baca", 58000), ("nanti", "kabarin", 58000), ("bisa", "kirim", 58000),
    ("gimana", "nih", 58000), ("kayaknya", "sih", 57000), ("kayaknya", "gak", 58000),
    ("kayaknya", "bisa", 58000), ("makan", "siang", 60000), ("makan", "malam", 60000),
    ("sampai", "ketemu", 59000), ("ketemu", "lagi", 58000), ("ketemu", "besok", 57000),
]

CURATED_TRIGRAMS = [
    # --- High-frequency Indonesian conversational trigrams ---
    ("terima", "kasih", "banyak", 64000), ("terima", "kasih", "ya", 61000),
    ("terima", "kasih", "kak", 58000), ("terima", "kasih", "pak", 57000),
    ("terima", "kasih", "atas", 58000), ("makasih", "banyak", "ya", 61000),
    ("selamat", "ulang", "tahun", 63000), ("selamat", "pagi", "semua", 57000),
    ("selamat", "malam", "semua", 56000), ("apa", "kabar", "hari", 55000),
    ("apa", "kabar", "kamu", 57000), ("apa", "kabar", "semua", 56000),
    ("lagi", "di", "rumah", 61000), ("lagi", "di", "jalan", 60000),
    ("lagi", "di", "kantor", 59000), ("lagi", "di", "luar", 57000),
    ("saya", "mau", "tanya", 61000), ("saya", "mau", "makan", 58000),
    ("saya", "mau", "pesan", 57000), ("saya", "mau", "beli", 57000),
    ("saya", "tidak", "bisa", 61000), ("saya", "tidak", "tahu", 59000),
    ("aku", "mau", "makan", 60000), ("aku", "mau", "tidur", 58000),
    ("aku", "mau", "pergi", 57000), ("aku", "mau", "tanya", 59000),
    ("aku", "mau", "pulang", 57000), ("aku", "lagi", "di", 60000),
    ("aku", "gak", "bisa", 60000), ("aku", "gak", "tau", 59000),
    ("aku", "udah", "sampai", 59000), ("aku", "udah", "makan", 59000),
    ("aku", "udah", "di", 58000), ("kamu", "lagi", "apa", 62000),
    ("kamu", "lagi", "dimana", 60000), ("kamu", "udah", "makan", 60000),
    ("kamu", "mau", "kemana", 58000), ("kamu", "mau", "makan", 58000),
    ("tidak", "bisa", "masuk", 58000), ("tidak", "bisa", "buka", 57000),
    ("tidak", "bisa", "ikut", 57000), ("tidak", "ada", "yang", 59000),
    ("gak", "bisa", "ikut", 58000), ("gak", "bisa", "masuk", 58000),
    ("gak", "bisa", "buka", 57000), ("gak", "usah", "repot", 56000),
    ("ga", "bisa", "ikut", 57000), ("ga", "bisa", "masuk", 57000),
    ("jangan", "lupa", "makan", 60000), ("jangan", "lupa", "istirahat", 57000),
    ("jangan", "lupa", "bawa", 57000), ("jangan", "lupa", "ya", 59000),
    ("mohon", "maaf", "lahir", 58000), ("mohon", "maaf", "atas", 58000),
    ("mohon", "maaf", "ya", 59000), ("minta", "maaf", "ya", 59000),
    ("maaf", "baru", "balas", 61000), ("sorry", "baru", "balas", 60000),
    ("minta", "tolong", "bantu", 59000), ("minta", "tolong", "kirim", 58000),
    ("bisa", "tolong", "kirim", 58000), ("bisa", "tolong", "cek", 58000),
    ("tolong", "bantu", "cek", 59000), ("mau", "cek", "dulu", 59000),
    ("bentar", "lagi", "sampai", 60000), ("udah", "di", "jalan", 60000),
    ("udah", "di", "rumah", 60000), ("udah", "di", "update", 58000),
    ("bisa", "di", "download", 58000), ("bisa", "di", "coba", 59000),
    ("kalau", "bisa", "hari", 56000), ("kalo", "bisa", "hari", 56000),
    ("kalau", "ada", "apa", 57000), ("kalo", "ada", "apa", 57000),
    ("udah", "sampai", "rumah", 60000), ("baru", "sampai", "rumah", 60000),
    ("mau", "makan", "apa", 61000), ("mau", "makan", "siang", 59000),
    ("mau", "makan", "malam", 59000), ("mau", "makan", "banget", 56000),
    ("mau", "tanya", "dulu", 59000), ("mau", "tanya", "dong", 59000),
    ("sama", "sama", "kak", 58000), ("sama", "sama", "ya", 59000),
    ("hati", "hati", "di", 59000), ("hati", "hati", "ya", 59000),
    ("nanti", "aku", "kabarin", 57000), ("nanti", "aku", "kirim", 57000),
    ("nanti", "kalau", "udah", 58000), ("nanti", "kalo", "udah", 58000),
    ("sampai", "ketemu", "besok", 59000), ("sampai", "ketemu", "lagi", 59000),
    # --- High-frequency English conversational trigrams ---
    ("thank", "you", "so", 64000), ("thank", "you", "very", 61000),
    ("thank", "you", "for", 62000), ("you", "so", "much", 64000),
    ("you", "very", "much", 61000), ("thanks", "a", "lot", 61000),
    ("thanks", "so", "much", 62000), ("how", "are", "you", 64000),
    ("are", "you", "doing", 61000), ("are", "you", "okay", 58000),
    ("are", "you", "free", 57000), ("are", "you", "sure", 59000),
    ("are", "you", "ready", 58000), ("what", "are", "you", 63000),
    ("where", "are", "you", 62000), ("what", "do", "you", 63000),
    ("do", "you", "think", 61000), ("do", "you", "want", 61000),
    ("do", "you", "know", 61000), ("do", "you", "have", 61000),
    ("do", "you", "need", 60000), ("do", "you", "mean", 59000),
    ("i", "dont", "know", 64000), ("i", "dont", "think", 61000),
    ("i", "dont", "want", 60000), ("i", "dont", "have", 60000),
    ("i", "dont", "care", 58000), ("i", "dont", "mind", 58000),
    ("i", "want", "to", 63000), ("i", "need", "to", 62000),
    ("i", "have", "to", 62000), ("i", "have", "a", 60000),
    ("have", "a", "question", 59000), ("i", "would", "like", 61000),
    ("i", "will", "be", 60000), ("i", "will", "let", 60000),
    ("will", "let", "you", 61000), ("let", "you", "know", 63000),
    ("i", "am", "not", 60000), ("im", "going", "to", 62000),
    ("im", "not", "sure", 61000), ("im", "on", "my", 61000),
    ("im", "so", "sorry", 60000), ("sorry", "for", "the", 61000),
    ("for", "the", "late", 60000), ("the", "late", "reply", 61000),
    ("let", "me", "know", 64000), ("let", "me", "see", 59000),
    ("let", "me", "check", 59000), ("let", "me", "try", 58000),
    ("see", "you", "soon", 62000), ("see", "you", "later", 61000),
    ("see", "you", "tomorrow", 60000), ("have", "a", "good", 62000),
    ("have", "a", "great", 60000), ("have", "a", "nice", 60000),
    ("a", "good", "day", 61000), ("a", "nice", "day", 59000),
    ("on", "my", "way", 63000), ("by", "the", "way", 63000),
    ("at", "the", "moment", 59000), ("in", "the", "morning", 59000),
    ("for", "a", "while", 57000), ("in", "a", "few", 59000),
    ("a", "few", "minutes", 60000), ("in", "a", "bit", 58000),
    ("as", "soon", "as", 61000), ("soon", "as", "possible", 62000),
    ("can", "you", "help", 60000), ("can", "you", "please", 60000),
    ("can", "you", "send", 59000), ("can", "i", "ask", 59000),
    ("would", "you", "like", 60000), ("sounds", "good", "to", 59000),
    ("good", "to", "me", 59000), ("that", "makes", "sense", 61000),
    ("no", "problem", "at", 57000), ("problem", "at", "all", 58000),
    ("no", "worries", "at", 58000), ("worries", "at", "all", 59000),
    ("looking", "forward", "to", 60000), ("make", "me", "laugh", 58000),
    ("dont", "laugh", "at", 55000), ("it", "would", "be", 59000),
    ("that", "would", "be", 60000), ("there", "is", "no", 59000),
    ("this", "is", "a", 59000), ("one", "of", "the", 60000),
    ("a", "lot", "of", 60000), ("going", "to", "be", 60000),
    ("want", "to", "go", 59000), ("want", "to", "see", 59000),
    ("need", "to", "do", 59000), ("have", "to", "go", 59000),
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
    for w, freq in ID_AFFIX_BOOST.items():
        add(w, freq, LANG_ID)
    for w, freq in EN_DAILY_BOOST.items():
        add(w, freq, LANG_EN)

    words["i"] = [58000, LANG_EN]
    words["a"] = [58000, LANG_EN]
    return words


def load_bigrams(word_to_id):
    bigram_map = {}

    def put(p, n, freq, cap=65535):
        if p in NOISY_REVIEW_TOKENS or n in NOISY_REVIEW_TOKENS:
            return
        if p in word_to_id and n in word_to_id:
            key = (word_to_id[p], word_to_id[n])
            bigram_map[key] = max(bigram_map.get(key, 0), min(cap, int(freq)))

    for path, cap in [
        (os.path.join(EXTRA_DIR, "id_bigrams.txt"), 36000),
        (os.path.join(EXTRA_DIR, "en_bigrams.txt"), 44000),
    ]:
        if os.path.isfile(path):
            with open(path, "r", encoding="utf-8") as f:
                for line in f:
                    parts = line.strip().split()
                    if len(parts) == 3 and parts[2].isdigit():
                        put(parts[0].lower(), parts[1].lower(), int(parts[2]), cap=cap)

    for p, n, freq in CURATED_BIGRAMS:
        put(p.lower(), n.lower(), freq)

    return sorted(
        [(p, n, f) for (p, n), f in bigram_map.items()],
        key=lambda x: (x[0], -x[2], x[1]),
    )


def load_trigrams(word_to_id):
    tri_map = {}

    def put(w1, w2, w3, freq, cap=65535):
        if w1 in NOISY_REVIEW_TOKENS or w2 in NOISY_REVIEW_TOKENS or w3 in NOISY_REVIEW_TOKENS:
            return
        if w1 in word_to_id and w2 in word_to_id and w3 in word_to_id:
            key = (word_to_id[w1], word_to_id[w2], word_to_id[w3])
            tri_map[key] = max(tri_map.get(key, 0), min(cap, int(freq)))

    tri_path = os.path.join(EXTRA_DIR, "id_trigrams.txt")
    if os.path.isfile(tri_path):
        with open(tri_path, "r", encoding="utf-8") as f:
            for line in f:
                parts = line.strip().split()
                if len(parts) == 4 and parts[3].isdigit():
                    put(parts[0].lower(), parts[1].lower(), parts[2].lower(), int(parts[3]), cap=34000)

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
    for wid in by_freq[:30000]:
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
    for wid in by_freq[:25000]:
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
