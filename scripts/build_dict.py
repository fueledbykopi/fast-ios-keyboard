#!/usr/bin/env python3
"""
Builds the memory-mapped binary dictionary (FKB1 format) for FastIOS Keyboard.
Combines high-frequency Indonesian (formal + daily chat/slang) and English words
plus common ID & EN bigrams for instant prefix & next-word prediction.

Optional: drop any extra UTF-8 wordlists (format: `word` or `word freq`) into
`scripts/extra_words/*.txt` and re-run this script to expand the bank to 200k+ words.
"""
import glob
import os
import struct

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
OUT_PATH = os.path.join(ROOT, "app", "src", "main", "assets", "dict_id_en.bin")
EXTRA_DIR = os.path.join(ROOT, "scripts", "extra_words")

# Core Indonesian (formal + daily chat/slang) with base frequency tiers
ID_HIGH = """
yang yg dan di ke dari untuk buat dengan dgn ini itu tidak tak ga gak nggak gk
ada aku saya gue gw kamu km lo lu dia mereka kita kami kalian ini itu sini situ sana
sudah udah dah belum blm sedang lagi masih akan bakal mau ingin pengen pingin
bisa dapat dpt boleh harus wajib perlu butuh suka cinta sayang
jadi jd karena krn soalnya tapi tp tetapi namun atau ataukah jika kalau kalo bila
juga jg saja aja doang cuma cuman hanya lebih paling sangat banget bgt sekali terlalu
apa siapa mana kapan mengapa kenapa knp bagaimana gimana gmn berapa brp
ya iya iyalah oke ok sip siap baik bagus mantap keren mantul gokil parah banget
tidak bukan jangan jgn nggak usah gausah gakpapa gapapa gpp santai santuy
halo hai hei hallo pagi siang sore malam selamat makasih terima kasih terimakasih
maaf sori sorry permisi tolong tlg bantu bantuan mohon silakan silahkan
tanya nanya jawab kasih beri ambil kirim kirimin lihat liat nonton dengar denger
baca tulis ketik ngetik bikin buat kerja kerjain belajar main jalan pulang pergi
datang sampai nyampe tunggu tungguin tidur bangun makan minum mandi beli bayar
uang duit harga murah mahal diskon promo gratis ongkir kirim paket kurir
rumah kantor sekolah kampus kamar meja kursi pintu mobil motor grab gojek
hari ini besok lusa kemarin tadi nanti ntar sekarang skrg jam menit detik
senin selasa rabu kamis jumat sabtu minggu bulan tahun tanggal waktu
orang teman temen sahabat keluarga ayah bapak ibu mama papa kakak kak adik dek
abang bang mas mbak om tante bos pak bu dokter guru dosen mahasiswa anak
hp hape ponsel layar baterai charger cas kabel wifi kuota sinyal internet
aplikasi app game foto video gambar pesan chat wa whatsapp ig instagram tiktok
email gmail password sandi akun login daftar masuk keluar buka tutup hapus
simpan salin tempel copy paste edit ubah ganti pasang install download unduh
tema theme warna gelap terang hitam putih biru merah hijau kuning abu
cepat cepet kenceng ringan hemat kecil besar panjang pendek tinggi rendah
baru lama awal akhir depan belakang atas bawah kiri kanan tengah dalam luar
satu dua tiga empat lima enam tujuh delapan sembilan sepuluh seratus seribu
pertama kedua ketiga terakhir semua seluruh banyak sedikit beberapa sebagian
benar bener betul salah keliru pasti yakin mungkin kayaknya keknya kayanya
emang memang ternyata padahal sebenarnya sebenernya bahkan malah justru
langsung lgsg segera cepetan pelan sabar tenang aman lancar beres kelar
masalah error rusak gagal sukses berhasil cocok pas sesuai mantap
""".split()

ID_MEDIUM = """
abang acara aktif alamat alami alasan amanah ambil anak-anak analisa analisis
anggap anggota angka angkat antara antri apapun arah arti artikel asal asli
asik asyik aturan awal badan bagi bagian bagikan bahan bahas bahasa bahaya
baju bakar bakat bakso balik balikin banding bangun bangunan banjir bantu
bantuin banyakin barang bareng baru-baru barusan basah batas batu bawa bawain
bayang bayangan bayarin bebas bebek beda bedanya begini begitu bekas bekerja
belajar belanja belas beli beliin belum-belum benar-benar bencana benda bengkel
bentuk beranda berani berapa berat berada berangkat berarti berbeda berbicara
berdoa berdiri beresiko berganti berguna berhasil berhenti beri berikan berita
berjalan berjanji berjuang berkunjung berlaku bermain bermasalah bernafas
berpikir bersama bersatu bersedia bersih bersihkan bersyukur bertanya bertemu
berubah berusaha besar-besaran besok-besok betah betul-betul biasa biasanya
biaya bibir bicara bidang bijak bikin-bikin bikinin bila bilang bilangnya
bimbang bimbing bimbingan bingung bintang biografi biologi biru bisa-bisa
bisnis bisu bocah bocor bodoh bohong bola boleh-boleh bolak-balik bolos
bom bonus bosan botol buah buang buangin buat-buat buatan bubar bubur budaya
budi buka bukaan bukan-bukan bukit bukti buku bulan bulanan bulat bule bumbu
bumi bunda bunga bungkus bunuh bunyi buru buruan buruk burung bus buset
buta butuh butuhkan buyar cabang cabai cabe cabut cadangan cahaya cair cakar
cakep cakap cakupan calon camat campur campurin canda candaan canggih cangkir
cantik cantumkan capai capek cape caper cara cari cariin catatan catat catur
cegah cek cekatan celaka celana celah cemas cemerlang cemilan cemburu cendekia
cenderung cepat-cepat cerah ceramah cerdas ceria cerita ceritain cermat cermin
cetak cewek cicil cicilan cicip cinta cintai cipta ciptaan ciri cium coba
cobain cocokin coklat colok colokan contoh copot corak coret cowok cuaca
cuci cucu cukup cukur cuma-cuma cuman curang curhat curiga curi cuti dada
dadakan daerah daftar dagang daging dahulu dahsyat dalam-dalam dalang dalih
damai dampak damping dana danau dandan dangkal dapat dapet dapur darah darat
dari-dari darurat dasar dasarnya datang dateng data datar daun daya debar
debat debu dekat deket delapan demi demikian demo denda dendam dengan-dengan
dengar dengarin dengki dentum denyut depan depresi derajat deras deret derita
dermaga desa desah desain desak desas-desus deskripsi detail detak deteksi
detik dewasa dewan dewi diajak dialami diambil dianggap diantar diantara
diatur dibawah dibaca dibagi dibahas dibalas dibalik dibangun dibantu dibayar
dibedakan dibeli diberi diberikan dibiarkan dibicarakan dibikin dibuka dibuang
dibuat dibutuhkan dicabut dicapai dicari dicatat dicetak dicoba dicuci diduga
didukung diedarkan diejek diedit difoto digabung digali diganti digarap digeser
digunakan dihadapi dihasilkan dihentikan dihitung dihibur dihindari dihubungi
diikuti diimbangi diinap diingat diinginkan diizinkan dijaga dijajah dijalani
dijamin dijawab dijadikan dijemput dijual dikabarkan dikatakan dikalahkan
dikenal dikerjakan diketik diketahui dikira dikirim dikit dikumpulkan dikurangi
dikutip dilahirkan dilakukan dilalui dilamar dilanda dilanggar dilanjutkan
dilaporkan dilatih dilayani dilepas dilewati dilihat dilindungi dilupakan
dimainkan dimakan dimaklumi dimanfaatin dimanfaatkan dimarahi dimaksud dimulai
diminta diminum dimuat dinamis dinas dinding dingin dinilai dinikmati diolah
dioperasi dipahami dipakai dipaksa dipanggil dipantau diparkir dipasang dipastikan
dipakai dipelajari dipenuhi dipercaya diperbaiki diperbolehkan diperiksa
diperintah diperkirakan diperlukan diperoleh dipersilakan dipertahankan
dipertanyakan dipesan dipetik dipilih dipimpin dipindah dipinjam dipotong
diproses dipuji dipukul dipulangkan diputuskan diragukan diraih dirasakan
dirawat direkam direkomendasikan direncanakan direvisi dirikan diri dirinya
dirusak disadari disahkan disamakan disambut disampaikan disangka disarankan
disatukan disiapkan disebut disediakan diselesaikan disentuh disetujui
disimpan disimpulkan disinggung disuruh disusun ditahan ditakuti ditambah
ditampung ditangani ditangkap ditanya ditanyakan ditarik ditaruh ditawar
ditemani ditembak ditempatkan ditemukan ditentukan diterima diterbitkan
diteruskan ditimbang ditinggal ditinggalkan ditingkatkan ditinjau ditipu
ditolak ditolong ditonton dituduh ditulis ditunda ditunggu ditunjuk ditunjukkan
dituntut ditutup diucapkan diuji diukur diulang diumumkan diundang diunggah
diungkapkan diurus diusahakan diusir diusulkan diwakili diwajibkan diwarnai
doa doain doang dobel dokter dokumen domba domisili dompet donasi donat
dong dongeng donor dorong dorongan dosa dosen dosis dot drama drastis drop
dua duit duka dukung dukungan dulu duluan dunia dupa durasi duri dusun duta
edaran edisi edit editor edukasi efek efektif efisiensi ego egois ejaan ejek
ekonomi ekor eksis ekspedisi eksperimen eksplorasi ekspor ekspresi ekstra
ekstrem elegan elektrik elektronik elemen elite elok elus email emang emas
embun emosi empat empati empedu enak enakan encer energi enggan engkau
entah enteng episode era erat eror error es esai esensi esok estetika etika
etnis evaluasi event evolusi fakta faktor fakultas famili familiar fanatik
fantasi farmasi fase fasilitas fatal favorit februari federasi fenomena
festival fiksi fiktif film filsafat filter final finansial finis firma fisik
fisika fitnah fitur fluktuasi fokus folder fondasi formal format formula
forum foto fotografer frasa frekuensi frustrasi fungsi fungsional gabung
gabungan gabus gacoan gading gadis gaduh gagah gagal gagang gagasan gajah
gaji gajian galak galaksi galau galeri gali galon gambar gambaran gambarkan
gampang gamblang gamis ganas ganda gandeng gang ganggu gangguan ganjil ganti
gantian gantung gantungan garang garansi garap garasi garam garis garpu gas
gatal gaul gaun gawat gaya gayung gebetan gebrak gedung gegabah geger gejala
gelak gelang gelap gelar gelas gelembung geliat gelisah gelombang gelut gema
gemar gembira gembok gemerlap gemetar gempa gempar gempur gemuk gen genangan
genap gencar gendang gendong gendut generasi geng genggam gengsi genit
genteng genting geografi gerakan geram gerbang gereja gergaji gerhana gerigi
gerimis gerombolan gersang gertak gerutu gesek geser getah getar getaran
getir giat gibah gigi gigih gigit gila gilas gilir giliran gimana ginjal
giring gitar gizi global goblok goda godaan gojek gol goleki golongan gombal
goncang gondol gondrong gong goreng gorengan gores goresan gorila gosip
gosok gotong goyang goyangan grab gradasi grafis grafik gram granat gratis
gratisan grup gua gubernur gubuk gudang gudeg gugup gugur gugus gula gulai
gulat guling gulung gulungan gumam gumpal gumpalan guna gunakan guncang
gundah gundul gunung gurau gurih guru gurun gusar gusi gusur guyon guyur
habis habisin hadang hadap hadapan hadapi hadiah hadir hadirin hadirat hadis
hafal hafalan hak hakikat hakim hal halaman halang halangan halal halus
hama hamba hambar hambat hambatan hambur hamil hampa hampiri hampir hancur
handal handphone handuk hangat hangus hantam hantu hantar hantaran hanya
hapus harap harapan harga hargai hari harian harimau harmonis harta harum
harus harusnya hasil hasilkan hasrat hasut hati hati-hati haus hawa hebat
heboh hekter hela helai helm hemat hembus hembusan hempas hendak hening
henti hentikan heran herbal heroik hewan hias hiasan hibah hibur hiburan
hidang hidangan hidung hidup hijau hikmah hilang hilangkan hilir himbau
himpun himpunan hina hindar hindari hingga hirau hiruk hisap historis hitam
hitung hitungan hobi horor hormat hospital hotel hubung hubungan hudang
hujan hukum hukuman hulu humor huni hunian huruf hutan hutang ibadah ibarat
iblis ibu ibukota ide ideal identik identitas ideologi idola igau ijabah
ijasah ijazah ijo ijon ikat ikatan ikhlas iklan ikrar ikut ikutan ikuti
ilahi ilegal ilham ilmiah ilmu imajinasi iman imbalan imbang imbas imbuh
imigrasi imitasi impas impian implementasi impor imut inap incar indah
indeks indera indikasi individu indo indonesia induk industri infeksi info
informasi infus ingat ingatan inggris ingin inginkan ingkar ini inisiatif
injak injeksi inovasi inovatif input insan insentif insiden insinyur
inspirasi instal instalasi instansi insting institusi instruksi instrumen
insyaallah integrasi integritas intelektual intens intensif interaksi
interaksi internal internasional internet interogasi interupsi interval
inti intim intoleran intonasi intrik intuisi invasi investasi investor
ipk irama iri irigasi iring irit irisan ironi ironis isap iseng isi isian
islam isolasi istana istilah istimewa istirahat isu isyarat itik itu iya
izin izinkan jabat jabatan jadwal jaga jagad jagat jago jagoan jagung
jahanam jahat jahe jahil jahit jajah jajan jajanan jajar jajaran jaka jaket
jaksa jala jalan jalanan jalani jalankan jalur jam jamak jaman jambak
jamban jambu jamin jaminan jampi jamu jamur janda jangan janggal jangkar
jangkau jangkauan jangkrik janji jantung januari jarak jarang jari jaring
jaringan jarum jasa jasad jasmani jatah jatuh jauh jawab jawaban jawa jaya
jejak jejal jejer jelas jelaskan jelata jelek jelita jelma jelmaan jemari
jembatan jempol jemput jemur jemuran jenaka jenazah jendela jenderal jengah
jengkel jengkol jenguk jenis jenius jenjang jentik jenuh jepit jepret jera
jeram jerami jerapah jerat jerawat jerih jerit jeritan jernih jeruk jerumus
jeruji jesse jiah jijik jika jilat jilbab jilid jinak jin jingga jingkrak
jinjing jinjit jitu jiwa jodoh joget jogja join jok joki jomblo jongkok
jorok jual jualan juara juarai jubir judi judul juga jugalah jujur juli
juluk julukan jumat jumlah jumpa jumpai jumput juni junior junjung juragan
jurang juri jurig jurnal jurnalis juru jurus jurusan justru juta jutaan
juwita kabar kabari kabel kabin kabinet kabur kabut kaca kacang kacau
kacung kadal kadang kadar kado kader kadung kafan kafe kafein kafir kaget
kagum kah kail kain kaisar kait kaitan kajang kaji kajian kakak kakek kaki
kaku kalah kalang kalau kalbu kaldu kalem kalender kaleng kali kalian
kalimat kalis kalkulasi kalkulator kalong kalor kalori kalung kalut kamar
kambing kambuh kamera kami kamis kampanye kampiun kampret kampung kampus
kamu kamus kanan kancah kancing kancil kandang kandas kandung kandungan
kangen kanguru kaniaya kanibal kanker kantin kantong kantor kantuk kanvas
kaos kapak kapal kapan kapang kapas kapau kapel kapir kapital kapok kapten
kapuk kapur karak karakter karam karang karantina karat karbohidrat karcis
kardus karena karet kargo karib karier karikatur karisma karismatik karma
karnaval karpet kartu karuan karung karunia karya karyawan kas kasak-kusuk
kasar kaset kasih kasihan kasir kasta kasur kasus kata katak katakan katalog
kategori katering katrol katun kaum kaus kawah kawal kawan kawanan kawasan
kawat kawin kaya kayak kayaknya kayanya kayuh kayu kayumanis keadaaan keadaan
keadilan keajaiban keaktifan keakraban keamanan keanehan keanggotaan kearifan
keaslian kebagian kebahagiaan kebaikan kebal kebanggaan kebangsaan kebanyakan
kebebasan kebencian kebenaran keberadaan keberagaman keberanian keberatan
keberhasilan kebersamaan kebersihan kebutuhan kebun keburu kecakapan kecam
kecamatan kecanduan kecantikan kecap kecapi kece kecebur kecek kecewa
kecewain kecil kecilin kecoa kecubung kecuali kecurangan kedai kedalaman
kedamaian kedatangan kedelai kedekatan kedepan kediaman kedip kedok kedokteran
kedua kedudukan kedutaan keemasan keenakan keenam kegagalan kegelapan kegemaran
kegembiraan kegiatan kegilaan keguguran kegunaan kehadiran kehalusan kehamilan
kehancuran kehangatan keharuman keharusan kehausan kehebatan kehendak keheningan
keheranan kehidupan kehilangan kehinaan kehormatan kehutanan keikhlasan keilmuan
keindahan keinginan keistimewaan kejadikan kejadian kejahatan kejaksaan kejam
kejang kejanggalan kejar kejatuhan kejayaan kejelasan kejelian kejenuhan
kejujuran kejut kejutan kekacauan kekaguman kekal kekalahan kekanak-kanakan
kekayaan kekebalan kekecewaan kekejaman kekeluargaan kekeringan kekerabatan
kekerasan kekhawatiran kekinian kekompakan kekosongan kekuasaan kekuatan
kekurangan kelab kelabu kelakuan kelalaian kelam kelamin kelana kelancaran
kelangkaan kelangsungan kelap kelaparan kelas kelayakan kelaziman keledai
kelebihan kelelahan kelemahan kelembaban kelembutan kelengkapan kelenjar
kelenteng kelereng kelewat keliatan kelihatan keliling kelima kelinci kelip
kelipatan keliru kelola kelompok kelompencapir kelon kelontong kelopak kelor
keluar keluarga keluarkan keluasan keluh keluhan kelulusan kelupaan kelurahan
kemacetan kemah kemahal kemahalan kemahiran kemajuan kemakmuran kemalangan
kemalasan kemaluan kemampuan kemana kemandirian kemanusiaan kemarahan kemarau
kemarin kemas kemasan kemasyarakatan kematian kemauan kembali kembalikan
kembalian kembar kembang kembung kemeja kemenakan kemenangan kementerian
kemerdekaan kemeriahan kemerahan kemerosotan kemesraan kemewahan kemilau
kemiripan kemiskinan kemitraan kemoterapi kemudi kemudian kemuliaan kemunduran
kemungkinan kemurahan kemurnian kena kenal kenalan kenali kenangan kenang
kenapa kenari kencan kencang kenceng kencing kendala kendali kendaraan kendati
kendi kendor kendur kenduri kening kental kentang kentara kentut kenyal kenyang
kenyataan kepadatan kepahlawanan kepak kepala kepalang kepanasan kepanikan
kepastian kepatuhan kepercayaan kepedulian kepegawaian kepekaan kepelbagaian
kepemilikan kepemimpinan kepentingan kepenatan kependudukan keperawatan
kepercayaan kepergian keperjakaan keperempuanan kepiawaian kepikiran kepiluan
keping kepingan kepintaran kepiting keponakan kepopuleran kepribadian keprihatinan
keputusan kepuasan kepulauan kepunahan kepunyaan kerabat keracunan keragaman
keraguan kerah kerajinan kerak kerakyatan keramahtamahan keramaian keramat
keramik keran keranjang kerangka kerangkeng kerap kerapan kerapkali keras
kerasan keraton kerbau kerdil keredhaan kereen keremajaan keren kerena kereng
kerennya keresahan kereta keretakan keriangan keributan kerikil kerinduan
kering keringat keringanan keripik keriput keris keriting kerja kerjaan
kerjakan kerjasama kerlap kerling kerna kerok kerokan kerongkongan keropos
keroyok kertas keruan kerucut kerudung kerugian keruh keruk kerukunan kerumit
kerumitan kerumun kerumunan kerupuk kerusuhan kerut kerutan kesabaran
kesadaran kesalahan kesamaan kesampingkan kesana kesan kesandung kesanggupan
kesantunan kesatuan kesayangan kesediaan kesedihan kesegaran keseharian
kesehatan kesejahteraan keseimbangan kesekian keseksian kesel keseluruhan
keselamatan keselesaan kesemak kesematan kesembuhan kesemek kesempurnaan
kesempatan kesempitan kesemutan kesenangan kesendirian kesenian kesenjangan
kesepakatan kesepian keserakahan keseragaman keseriusan keseruan keset
kesetaraan kesetiaan kesewenangan kesiangan kesiapan kesibukan kesigapan
kesimpulan kesini kesopanan kesosialan kestabilan kesucian kesudahan kesukaan
kesukaran kesuksesan kesukuan kesulaman kesulitan kesultanan kesungguhan
kesunyian kesuraman kesurupan kesusahan kesusastraan kesusilaan kesyahduan
kesyukuran ketagihan ketahanan ketajaman ketakutan ketam ketamakan ketampanan
ketangguhan ketangkasan ketat ketawa ketebalan keteduhan ketegangan ketegasan
keteguhan ketekunan ketel keteladanan ketelitian ketenangan ketenaran ketentuan
ketentraman ketepatan keteraturan keterbatasan keterbelakangan keterbukaan
ketercakupan ketercapaian keterkaitan keterkejutan keterlaluan keterlambatan
keterlibatan ketermaknaan keterpaksaan keterampilan ketertarikan ketertiban
ketertinggalan ketiak ketika ketik ketikan ketimbang ketinggalan ketinggian
ketok ketoprak ketrampilan ketua ketuban ketuk ketukan ketulusan ketumbar
keturunan ketupat keuangan keuletan keunikan keutamaan keutuhan kewajiban
kewajaran kewenangan kewarganegaraan kewaspadaan kewibawaan kewirausahaan
keyakinan khabar khalayak khalifah kharisma khas khasiat khatam khatulistiwa
khawatir khayal khayalan khianat khidmat khilaf khitan khoir khotbah khusus
khusyuk kiai kiamat kian kiat kibar kibas kiblat kicau kicauan kidal kidul
kidung kijang kikir kikis kikuk kilah kilang kilap kilas kilat kilo kilogram
kilometer kilau kimia kincir kini kios kipas kira kira-kira kirain kiranya
kiri kirim kiriman kisah kisaran kisi kisruh kista kita kitab kitar kiting
kiwari klaim klakson klarifikasi klasik klausul klep klien klik klimaks
klinik klinis klip klise kloning klop klorofil kloter klub kobar koboi kocak
kocek kocok kode kodok koefisien kognitif kohesi koin kok kokoh kokpit
kolaborasi kolak kolam kolaps koleksi kolega kolektif kolera kolestrol koloni
kolonial kolong kolom kolor kolosal kolot kolusi koma komandan komando kombinasi
komedi komedian komentar komentator komersial komet komik komika komando komisi
komisaris komite komitmen komoditas komoditi kompak komparasi kompas kompatibel
kompensasi kompeten kompetensi kompetisi kompetitif kompetitor kompilasi
komplain komplek kompleks kompleksitas komplikasi komplotan komponen kompor
kompos komposisi komposter komprehensif kompres kompresi kompromi komputer
komputerisasi komunike komunikasi komunikatif komunis komunitas komuter konco
kondang konde kondektur kondisi kondom kondusif koneksi konferensi konfeksi
konferensi konfirmasi konflik konformitas kongkalikong kongkow konglomerat
kongres kongsi konjungsi konkret konkretnya konkurensi konon konotasi konser
konservasi konservatif konsesi konsideran konsisten konsistensi konsolidasi
konsonan konsorsium konspirasi konstan konstanta konstelasi konstitusi
konstitusional konstruksi konstruktif konsul konsulat konsulen konsultan
konsultasi konsumen konsumsi konsumtif kontak kontainer kontaminasi kontan
konteks kontekstual kontemplasi kontemporer konten kontes kontestan kontingen
kontinu kontinuitas kontol kontra kontrak kontraksi kontraktor kontras kontribusi
kontrol kontroversi kontroversial kontur konveksi konvensi konvensional
konvergensi konversi konvoi koordinasi koordinator koordinat kop koper koperasi
kopi kopiah kopling kopral koprol koran korban korek koreksi korelasi koreografi
korespoden koridor kornea kornet korona koroner korporasi korps korsel korslet
korteks korupsi koruptor kosa kosakata kosmetik kosmis kosmonot kosong kost
kostum kota kotak kotbah kotor kotoran koyak kram kran kreatif kreativitas
kreator kredit kredibilitas kreditor krem kremasi kremi kresek kreasi kribo
kriket kriminal kriminalitas krisis kristal kriteria kritik kritikan kritikus
kritis kriuk kroco kronik kronis kronologi kroto kru krusial kuah kuak kuala
kuali kualitas kualifikasi kuantitas kuantum kuap kuark kuarsa kuartal kuarter
kuas kuasa kuasai kuat kuatkan kuayah kubang kubangan kubik kubis kubu kubur
kuburan kubus kucai kucel kucing kucur kuda kudeta kudis kudung kudus kue
kuil kuinginkan kuis kuitansi kujang kukuh kuku kukus kukusan kulak kuldi
kuli kuliah kulik kuliner kulit kulkas kulon kulot kultivasi kultur kultus
kuman kumandang kumandang kumat kumbang kumis kumpul kumpulan kumuh kumur
kuna kunang-kunang kunci kuncir kuncup kundai kundang kungfu kuning kunjung
kunjungan kuno kunyah kunyit kuota kupas kupat kuping kupluk kupon kupu
kura-kura kurai kurang kurangi kuras kurator kurban kurcaci kuria kurikuler
kurikulum kurir kurma kurnia kurs kursi kursor kursus kurun kurung kurungan
kurus kurva kusam kusan kusen kusir kusta kusut kutang kutik kutip kutipan
kutu kutub kutuk kutukan kuwait kuya kyai
""".split()

EN_HIGH = """
the be to of and a in that have i it for not on with he as you do at this but
his by from they we say her she or an will my one all would there their what
so up out if about who get which go me when make can like time no just him
know take people into year your good some could them see other than then now
look only come its over think also back after use two how our work first well
way even new want because any these give day most us are was were been has had
is am did does done doing going got getting made making said saying went gone
hi hey hello thanks thank please sorry yes yeah yep nope ok okay sure great
nice cool awesome good morning afternoon evening night today tomorrow yesterday
tonight later soon now right left here there where why how what when who
app keyboard theme themes fast speed light dark mode emoji search clipboard
pin pinned text copy paste save edit delete remove add create build update
code file folder github release apk android ios iphone screen phone battery
ram cpu gpu memory cache storage data backup restore export import settings
help need want love like hate feel think know understand remember forget
try check test run start stop open close show hide change switch select
pick choose set reset clear undo redo back next done cancel confirm apply
""".split()

EN_MEDIUM = """
able about above accept according account across act action activity actually
address administration admit adult affect after again against age agency agent
ago agree agreement ahead air allow almost alone along already although always
american among amount analysis animal another answer anyone anything appear
apply approach area argue arm around arrive art article artist assume attack
attention attorney audience author authority available avoid away baby bad bag
ball bank bar base beat beautiful become bed before begin behavior behind
believe benefit best better between beyond big bill billion bit black blood
blue board body book born both box boy break bring brother budget building
business buy call camera campaign cancer candidate capital car card care
career carry case catch cause cell center central century certain certainly
chair challenge chance change character charge check child choice choose
church citizen city civil claim class clear clearly close coach cold
collection college color commercial common community company compare computer
concern condition conference congress consider consumer contain continue
control cost country couple course court cover create crime cultural culture
cup current customer cut dark data daughter day dead deal death debate decade
decide decision deep defense degree democrat democratic describe design
despite detail determine develop development die difference different difficult
dinner direction director discover discuss discussion disease doctor dog door
down draw dream drive drop drug during each early east easy eat economic
economy edge education effect effort eight either election else employee end
energy enjoy enough enter entire environment environmental especially establish
even evening event ever every everybody everyone everything evidence exactly
example executive exist expect experience expert explain eye face fact factor
fail fall family far fast father fear federal feel feeling few field fight
figure fill film final finally financial find fine finger finish fire firm
first fish five floor fly focus follow food foot force foreign forget form
former forward four free friend front full fund future game garden gas general
generation girl glass goal government great green ground group grow growth
guess gun guy hair half hand hang happen happy hard head health hear heart
heat heavy help her here herself high him himself history hit hold home hope
hospital hot hotel hour house however huge human hundred husband idea identify
image imagine impact important improve include including increase indeed
indicate individual industry information inside instead institution interest
interesting international interview into investment involve issue item itself
job join just keep key kid kill kind kitchen know knowledge land language
large last late later laugh law lawyer lay lead leader learn least leave leg
legal less let letter level lie life light likely line list listen little live
local long look lose loss lot love low machine magazine main maintain major
majority manage management manager many market marriage material matter may
maybe mean measure media medical meet meeting member memory mention message
method middle might military million mind minute miss mission model modern
moment money month more morning most mother mouth move movement movie much
music must myself name nation national natural nature near nearly necessary
need network never news newspaper next nice night none nor north note nothing
notice number occur off offer office officer official often oil old once onto
open operation opportunity option order organization other others ought outside
over own owner page pain painting paper parent part participant particular
particularly partner party pass past patient pattern pay peace people per
perform performance perhaps period person personal phone physical pick picture
piece place plan plant play player point police policy political politics poor
popular population position positive possible power practice prepare present
president pressure pretty prevent price private probably problem process
produce product production professional professor program project property
protect prove provide public pull purpose push put quality question quickly
quite race radio raise range rate rather reach read ready real reality realize
really reason receive recent recently recognize record red reduce reflect
region relate relationship religious remain remember remove report represent
republican require research resource respond response responsibility rest
result return reveal rich right rise risk road rock role room rule run safe
same save say scene school science scientist score sea season seat second
section security see seek seem sell send senior sense series serious serve
service set seven several shake share she shoot short shot should shoulder
show side sign significant similar simple simply since sing single sister sit
site situation six size skill skin small smile social society soldier some
somebody someone something sometimes son song soon sort sound source south
southern space speak special specific speech spend sport spring staff stage
stand standard star start state statement station stay step still stock stop
store story strategy street strong structure student study stuff style subject
success successful such suddenly suffer suggest summer support sure surface
system table take talk task tax teach teacher team technology television tell
ten tend term test than thank that their them themselves then theory there
these they thing think third this those though thought thousand threat three
through throughout throw thus time today together tonight too top total touch
toward town trade traditional training travel treat treatment tree trial trip
trouble true truth try turn two type under understand unit until upon usually
value various very victim view violence visit voice vote wait walk wall want
war watch water way weapon wear week weight well west western whatever when
where whether which while white whole whom whose why wide wife will win wind
window wish with within without woman wonder word work worker world worry
would write writer wrong yard yeah year yes yet young your yourself
""".split()

# High-value Indonesian + English bigrams for instant next-word prediction
BIGRAMS = [
    # Indonesian daily + formal
    ("terima", "kasih", 60000),
    ("selamat", "pagi", 55000),
    ("selamat", "siang", 48000),
    ("selamat", "sore", 45000),
    ("selamat", "malam", 52000),
    ("selamat", "datang", 42000),
    ("selamat", "ulang", 38000),
    ("ulang", "tahun", 45000),
    ("mau", "tanya", 50000),
    ("mau", "makan", 44000),
    ("mau", "bikin", 42000),
    ("mau", "coba", 40000),
    ("mau", "pergi", 38000),
    ("mau", "tidur", 36000),
    ("bisa", "ga", 50000),
    ("bisa", "gak", 48000),
    ("bisa", "banget", 45000),
    ("bisa", "tolong", 42000),
    ("bisa", "coba", 38000),
    ("hari", "ini", 60000),
    ("malam", "ini", 48000),
    ("pagi", "ini", 45000),
    ("minggu", "depan", 42000),
    ("bulan", "depan", 40000),
    ("tahun", "ini", 42000),
    ("tahun", "depan", 38000),
    ("tidak", "bisa", 52000),
    ("tidak", "ada", 50000),
    ("tidak", "tahu", 46000),
    ("tidak", "perlu", 42000),
    ("gak", "bisa", 52000),
    ("gak", "ada", 50000),
    ("gak", "usah", 48000),
    ("gak", "apa", 45000),
    ("ga", "bisa", 52000),
    ("ga", "ada", 50000),
    ("ga", "usah", 46000),
    ("ga", "tau", 44000),
    ("udah", "makan", 45000),
    ("udah", "sampai", 44000),
    ("udah", "selesai", 46000),
    ("udah", "bisa", 42000),
    ("sudah", "selesai", 48000),
    ("sudah", "ada", 46000),
    ("sudah", "bisa", 44000),
    ("lagi", "apa", 50000),
    ("lagi", "dimana", 46000),
    ("lagi", "kerja", 42000),
    ("lagi", "makan", 40000),
    ("kalau", "bisa", 50000),
    ("kalau", "ada", 46000),
    ("kalau", "mau", 44000),
    ("kalo", "bisa", 50000),
    ("kalo", "ada", 46000),
    ("kalo", "mau", 44000),
    ("tolong", "bantu", 46000),
    ("tolong", "kirim", 44000),
    ("tolong", "cek", 42000),
    ("mohon", "maaf", 55000),
    ("mohon", "bantuan", 44000),
    ("minta", "tolong", 50000),
    ("kasih", "tau", 48000),
    ("kasih", "tahu", 46000),
    ("kasih", "banyak", 44000),
    ("terimakasih", "banyak", 48000),
    ("makasih", "banyak", 52000),
    ("makasih", "ya", 50000),
    ("sama", "sama", 52000),
    ("yang", "terbaik", 46000),
    ("yang", "lain", 45000),
    ("yang", "baru", 44000),
    ("yg", "lain", 45000),
    ("yg", "baru", 44000),
    ("sangat", "bagus", 46000),
    ("sangat", "mirip", 42000),
    ("sangat", "cepat", 44000),
    ("bagus", "banget", 48000),
    ("keren", "banget", 48000),
    ("mantap", "banget", 46000),
    ("enak", "banget", 46000),
    ("apa", "kabar", 55000),
    ("gimana", "kabarnya", 46000),
    ("berapa", "lama", 44000),
    ("berapa", "harganya", 45000),
    ("di", "rumah", 48000),
    ("di", "kantor", 46000),
    ("di", "sini", 45000),
    ("di", "sana", 42000),
    ("ke", "rumah", 46000),
    ("ke", "kantor", 44000),
    ("sampai", "jumpa", 46000),
    ("hati", "hati", 50000),
    ("siap", "kak", 44000),
    ("siap", "pak", 42000),
    ("oke", "siap", 50000),
    ("ok", "siap", 48000),
    # English common bigrams
    ("thank", "you", 60000),
    ("good", "morning", 55000),
    ("good", "night", 50000),
    ("good", "afternoon", 44000),
    ("good", "idea", 42000),
    ("how", "are", 55000),
    ("are", "you", 55000),
    ("i", "am", 58000),
    ("i", "have", 52000),
    ("i", "think", 50000),
    ("i", "want", 48000),
    ("i", "need", 46000),
    ("i", "will", 45000),
    ("let", "me", 52000),
    ("me", "know", 52000),
    ("see", "you", 50000),
    ("on", "the", 48000),
    ("in", "the", 50000),
    ("of", "the", 50000),
    ("to", "the", 48000),
    ("for", "the", 48000),
    ("at", "the", 46000),
    ("it", "is", 50000),
    ("this", "is", 50000),
    ("that", "is", 48000),
    ("can", "you", 52000),
    ("could", "you", 48000),
    ("would", "you", 46000),
    ("do", "you", 52000),
    ("what", "is", 50000),
    ("where", "are", 46000),
    ("fast", "theme", 42000),
    ("dark", "mode", 46000),
    ("light", "mode", 44000),
    ("copy", "paste", 44000),
]


def load_words():
    words = {}

    def add(w, freq):
        w = w.strip().lower()
        if not w or len(w.encode("utf-8")) > 48:
            return
        if freq > words.get(w, 0):
            words[w] = min(65535, max(1, int(freq)))

    for idx, w in enumerate(ID_HIGH):
        add(w, max(12000, 50000 - idx * 80))
    for idx, w in enumerate(EN_HIGH):
        add(w, max(12000, 48000 - idx * 80))
    for idx, w in enumerate(ID_MEDIUM):
        add(w, max(1500, 11000 - idx * 3))
    for idx, w in enumerate(EN_MEDIUM):
        add(w, max(1500, 10500 - idx * 4))

    for p, n, _ in BIGRAMS:
        add(p, 20000)
        add(n, 20000)

    # Optional extra wordlists in scripts/extra_words/*.txt
    if os.path.isdir(EXTRA_DIR):
        for path in sorted(glob.glob(os.path.join(EXTRA_DIR, "*.txt"))):
            with open(path, "r", encoding="utf-8") as f:
                for line in f:
                    parts = line.strip().split()
                    if not parts:
                        continue
                    w = parts[0]
                    freq = int(parts[1]) if len(parts) > 1 and parts[1].isdigit() else 5000
                    add(w, freq)

    return words


def build():
    words = load_words()
    sorted_words = sorted(words.keys())
    word_to_id = {w: i for i, w in enumerate(sorted_words)}

    # Build deduplicated bigrams sorted by (prevId, -freq, nextId)
    bigram_map = {}
    for p, n, freq in BIGRAMS:
        p, n = p.lower(), n.lower()
        if p in word_to_id and n in word_to_id:
            key = (word_to_id[p], word_to_id[n])
            bigram_map[key] = max(bigram_map.get(key, 0), min(65535, freq))

    sorted_bigrams = sorted(
        [(p, n, f) for (p, n), f in bigram_map.items()],
        key=lambda x: (x[0], -x[2], x[1]),
    )

    word_count = len(sorted_words)
    bigram_count = len(sorted_bigrams)

    # Layout:
    # [0..16)   Header: magic(4)='FKB1', wordCount(u32), bigramCount(u32), stringPoolOffset(u32)
    # [16..)    wordOffsets: u32 * wordCount (offset relative to stringPoolOffset)
    #           wordFreqs:   u16 * wordCount
    #           bigrams:     (prevId u32, nextId u32, freq u16) * bigramCount  (10 bytes each)
    #           stringPool:  [len u8][utf8 bytes] * wordCount

    header_size = 16
    offsets_size = word_count * 4
    freqs_size = word_count * 2
    bigrams_size = bigram_count * 10
    string_pool_offset = header_size + offsets_size + freqs_size + bigrams_size

    pool = bytearray()
    offsets = []
    freqs = []
    for w in sorted_words:
        encoded = w.encode("utf-8")
        offsets.append(len(pool))
        freqs.append(words[w])
        pool.append(len(encoded))
        pool.extend(encoded)

    os.makedirs(os.path.dirname(OUT_PATH), exist_ok=True)
    with open(OUT_PATH, "wb") as f:
        f.write(b"FKB1")
        f.write(struct.pack("<III", word_count, bigram_count, string_pool_offset))
        for off in offsets:
            f.write(struct.pack("<I", off))
        for fr in freqs:
            f.write(struct.pack("<H", fr))
        for p, n, fr in sorted_bigrams:
            f.write(struct.pack("<IIH", p, n, fr))
        f.write(pool)

    size_kb = os.path.getsize(OUT_PATH) / 1024.0
    print(f"Built {OUT_PATH}: {word_count} words, {bigram_count} bigrams, {size_kb:.1f} KB")


if __name__ == "__main__":
    build()
