#!/usr/bin/env python3
"""
Prepares clean bilingual ID+EN+Bilingual vocabulary (V=8192) and training sequences
for the FNLM1 INT8 Quantized Neural Language Model.
"""
import os
import sys

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
sys.path.insert(0, os.path.join(ROOT, "scripts"))
import build_dict

EXTRA_DIR = os.path.join(ROOT, "scripts", "extra_words")
OUT_VOCAB = "/tmp/fnlm_vocab.txt"
OUT_SEQS = "/tmp/fnlm_seqs.txt"

# Rich everyday conversational ID, EN, and Bilingual 4-10 word sentences
# (repeated with high weight so the neural LM learns natural long-range chat context)
CONVERSATIONAL_SENTENCES = [
    # Indonesian daily chat
    "aku mau makan siang dulu nanti aku kabarin ya",
    "aku lagi di jalan bentar lagi sampai rumah",
    "kamu lagi apa sekarang udah makan belum",
    "kamu lagi dimana aku udah sampai di depan",
    "saya mau tanya dulu apakah masih ada stok",
    "saya tidak bisa ikut hari ini karena lagi kerja",
    "aku gak bisa datang besok soalnya ada acara keluarga",
    "terima kasih banyak ya kak sudah mau bantu",
    "makasih banyak ya udah mau bantuin aku hari ini",
    "sama sama kak kalau ada apa apa kabarin aja",
    "mohon maaf ya baru sempat balas chatnya",
    "maaf banget baru balas tadi hpnya lagi di cas",
    "selamat pagi semua semoga hari ini lancar ya",
    "selamat malam jangan lupa istirahat yang cukup ya",
    "selamat ulang tahun semoga panjang umur dan sehat selalu",
    "apa kabar hari ini semoga sehat selalu ya",
    "gimana kabarnya udah lama banget gak ketemu",
    "jangan lupa makan siang ya nanti malah sakit",
    "jangan lupa bawa payung kayaknya sore ini mau hujan",
    "jangan lupa kirim filenya ke grup kantor ya",
    "kalau bisa hari ini tolong kirim nomor rekeningnya ya",
    "kalo udah selesai nanti langsung kabarin aku ya",
    "nanti malam kita mau makan dimana enaknya",
    "besok pagi aku mau ke kantor lebih awal",
    "tadi aku udah coba tapi masih belum bisa masuk",
    "kayaknya hari ini aku pulang agak malam soalnya lembur",
    "sebenarnya aku mau ikut tapi lagi capek banget",
    "menurutku lebih baik kita tunggu sampai besok aja",
    "yaudah gak papa nanti kita atur ulang waktunya",
    "oke siap nanti aku langsung kerjain sekarang juga",
    "bentar ya aku lagi meeting nanti aku telepon balik",
    "bisa tolong cek paketnya udah sampai mana sekarang",
    "tolong bantu kirim alamat lengkapnya biar gak salah",
    "aku baru bangun tidur masih ngantuk banget nih",
    "aku lagi lapar banget pengen makan nasi goreng",
    "kamu mau ikut pergi ke mall sore ini gak",
    "kita ketemu di depan pintu masuk jam lima sore",
    "hati hati di jalan ya kalau udah sampai kabarin",
    "sampai ketemu besok pagi di kantor ya",
    "padahal kemarin udah aku kasih tau tapi masih lupa",
    "ternyata hasilnya jauh lebih bagus dari yang aku kira",
    "akhirnya selesai juga kerjaannya sekarang bisa santai",
    "biasanya jam segini jalanan sudah mulai macet banget",
    "maksudnya gimana aku kurang paham coba jelasin lagi",
    "caranya gampang banget tinggal klik tombol di bawah",
    "masalahnya sinyal internet di sini lagi kurang bagus",
    "waktunya tinggal sebentar lagi ayo kita cepat selesaikan",
    "harganya lumayan mahal tapi kualitasnya memang bagus banget",
    "orangnya ramah banget dan cepat tanggap kalau ditanya",
    "rumahnya gak terlalu jauh dari sini paling sepuluh menit",
    "temenku juga mau ikut nanti kita berangkat bareng aja",
    "aku kangen banget pengen cepet pulang ke rumah",
    "jangan ketawa terus dong aku kan lagi serius nih",
    "wkwk gokil banget sih bisa kepikiran kayak gitu",
    "alhamdulillah semuanya berjalan lancar tanpa ada kendala",
    "insyaallah besok aku bisa hadir tepat waktu ya",
    "assalamualaikum pak mohon izin mau bertanya terkait jadwal",
    "waalaikumsalam iya silakan ada yang bisa saya bantu",
    # Bilingual ID-EN daily tech & office chat
    "sorry ya baru balas tadi lagi meeting sama tim",
    "thanks ya udah bantu cek filenya tadi pagi",
    "udah di update belum aplikasinya di hp kamu",
    "bisa di download langsung dari link yang aku kirim",
    "keyboardnya sekarang jadi jauh lebih cepat dan enak dipakai",
    "tolong check lagi hasilnya sebelum kita kirim ke klien",
    "nanti aku kirim linknya lewat whatsapp ya",
    "kalau ada error langsung screenshot aja terus kirim sini",
    "aku lagi coba install update terbaru di android",
    "performanya makin kencang dan baterainya jadi lebih awet",
    "oke siap thanks banget ya bro mantap",
    "sorry telat join meeting tadi internetnya sempat putus",
    "besok kita review bareng aja biar lebih jelas",
    "bisa bantu test fitur barunya sekarang gak",
    # English daily chat
    "how are you doing today hope everything is going well",
    "thank you so much for your help i really appreciate it",
    "thanks a lot for getting back to me so quickly",
    "sorry for the late reply i was in a meeting",
    "no worries at all take your time and let me know",
    "no problem at all happy to help anytime you need",
    "i dont know what to do about this right now",
    "i dont think i can make it tonight sorry",
    "i want to go home and get some sleep",
    "i need to finish this work before tomorrow morning",
    "i have to leave early today for an appointment",
    "i would like to ask a quick question about this",
    "i will let you know as soon as possible",
    "im on my way right now be there in five minutes",
    "im not sure if that will work let me check",
    "im going to grab some coffee do you want anything",
    "im so sorry about that it wont happen again",
    "let me know when you are free to talk",
    "let me check my schedule and get back to you",
    "see you soon have a safe trip back home",
    "see you tomorrow morning at the office",
    "have a great day and take care of yourself",
    "have a nice weekend see you on monday",
    "what are you doing this weekend any plans",
    "where are you right now i am waiting outside",
    "what do you think about the new design",
    "do you want to grab lunch together later",
    "do you know where i can download the latest version",
    "do you have time for a quick call today",
    "can you please send me the file when you get a chance",
    "can you help me fix this issue on my phone",
    "can i ask you something really quick",
    "would you like me to send the updated version now",
    "sounds good to me lets do it tomorrow afternoon",
    "that makes sense thanks for explaining it clearly",
    "by the way did you see the message i sent earlier",
    "at the moment everything looks good and works fast",
    "in a few minutes i will send you the link",
    "looking forward to seeing you again very soon",
    "please make sure everything is ready before we start",
    "dont worry about it we can figure it out together",
    "dont forget to bring your charger and keys",
    "it would be great if we could finish this today",
    "that would be awesome thank you very much",
    "there is no need to rush take your time",
    "this is a really good idea lets try it",
    "one of the best things about this app is the speed",
    "i really like how clean and fast this keyboard feels",
    "make me laugh i had a really long day at work",
]


def main():
    words = build_dict.load_words()
    # Sort by frequency descending so IDs 0..1499 are the most frequent everyday ID+EN words!
    sorted_by_freq = sorted(words.items(), key=lambda kv: (-kv[1][0], kv[0]))
    vocab = [w for w, _ in sorted_by_freq[:8192]]
    word_to_id = {w: i for i, w in enumerate(vocab)}

    with open(OUT_VOCAB, "w", encoding="utf-8") as f:
        for w in vocab:
            f.write(w + "\n")

    seqs = []

    # 1. High-weight conversational sentences (repeat 18x so neural LM deeply learns natural multi-word flow)
    for sent in CONVERSATIONAL_SENTENCES:
        ids = [word_to_id[t] for t in sent.lower().split() if t in word_to_id]
        if len(ids) >= 3:
            line = " ".join(map(str, ids))
            for _ in range(18):
                seqs.append(line)

    # 2. Curated trigrams (repeat 10x)
    for w1, w2, w3, _ in build_dict.CURATED_TRIGRAMS:
        if w1 in word_to_id and w2 in word_to_id and w3 in word_to_id:
            line = f"{word_to_id[w1]} {word_to_id[w2]} {word_to_id[w3]}"
            for _ in range(10):
                seqs.append(line)

    # 3. Curated bigrams (repeat 6x)
    for p, n, _ in build_dict.CURATED_BIGRAMS:
        if p in word_to_id and n in word_to_id:
            line = f"{word_to_id[p]} {word_to_id[n]}"
            for _ in range(6):
                seqs.append(line)

    # 4. Clean corpus trigrams (id_trigrams.txt)
    tri_path = os.path.join(EXTRA_DIR, "id_trigrams.txt")
    if os.path.isfile(tri_path):
        with open(tri_path, "r", encoding="utf-8") as f:
            for line in f:
                parts = line.strip().split()
                if len(parts) == 4 and parts[3].isdigit():
                    w1, w2, w3 = parts[0].lower(), parts[1].lower(), parts[2].lower()
                    if (w1 in build_dict.NOISY_REVIEW_TOKENS or
                        w2 in build_dict.NOISY_REVIEW_TOKENS or
                        w3 in build_dict.NOISY_REVIEW_TOKENS):
                        continue
                    if w1 in word_to_id and w2 in word_to_id and w3 in word_to_id:
                        seqs.append(f"{word_to_id[w1]} {word_to_id[w2]} {word_to_id[w3]}")

    # 5. Clean corpus bigrams (id_bigrams.txt + en_bigrams.txt)
    for fname in ("id_bigrams.txt", "en_bigrams.txt"):
        p_path = os.path.join(EXTRA_DIR, fname)
        if os.path.isfile(p_path):
            with open(p_path, "r", encoding="utf-8") as f:
                for line in f:
                    parts = line.strip().split()
                    if len(parts) == 3 and parts[2].isdigit():
                        w1, w2 = parts[0].lower(), parts[1].lower()
                        if w1 in build_dict.NOISY_REVIEW_TOKENS or w2 in build_dict.NOISY_REVIEW_TOKENS:
                            continue
                        if w1 in word_to_id and w2 in word_to_id:
                            seqs.append(f"{word_to_id[w1]} {word_to_id[w2]}")

    with open(OUT_SEQS, "w", encoding="utf-8") as f:
        for s in seqs:
            f.write(s + "\n")

    print(f"Prepared FNLM1 corpus: {len(vocab)} vocab words, {len(seqs)} training sequences")


if __name__ == "__main__":
    main()
