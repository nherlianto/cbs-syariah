const pptxgen = require("pptxgenjs");
const React = require("react");
const ReactDOMServer = require("react-dom/server");
const sharp = require("sharp");
const fa = require("react-icons/fa");
const { applyTheme } = require("/root/.claude/skills/synced/61fd7b3d-40d6-4d30-8b95-7de85d66d04c_990d29d6-dd53-4a27-a1c8-5443c0b1d11f/pptx/scripts/apply_theme.js");

const OUT = process.argv[2] || "deck.pptx";

const THEME = {
  name: "CBS Syariah",
  headFontFace: "Cambria",
  bodyFontFace: "Calibri",
  colors: {
    dk1: "1B2A24", lt1: "FFFFFF", dk2: "0B4F3C", lt2: "EAF3EE",
    accent1: "0B4F3C", accent2: "C9A227", accent3: "2E7D5B", accent4: "7FB89A",
    accent5: "5A6B63", accent6: "B5502F", hlink: "2E7D5B", folHlink: "5A6B63",
  },
};
const HEX = THEME.colors;

const pres = new pptxgen();
pres.layout = "LAYOUT_WIDE"; // 13.33 x 7.5
pres.title = "CBS Syariah - Solution Deck";
pres.author = "CBS Syariah";
pres.theme = { headFontFace: THEME.headFontFace, bodyFontFace: THEME.bodyFontFace };
const C = pres.SchemeColor;
const W = 13.333, H = 7.5, M = 0.6;

async function icon(Icon, hex) {
  const svg = ReactDOMServer.renderToStaticMarkup(React.createElement(Icon, { color: "#" + hex, size: 256 }));
  const buf = await sharp(Buffer.from(svg)).resize(256, 256).png().toBuffer();
  return "image/png;base64," + buf.toString("base64");
}

// ---------- Layouts ----------
pres.defineSlideMaster({
  title: "COVER_DARK",
  background: { color: C.text2 },
  objects: [
    { placeholder: { options: { name: "title", type: "title", x: M, y: 2.35, w: 6.6, h: 1.1, fontSize: 54, bold: true, color: C.background1, valign: "middle", align: "left", margin: 0 }, text: "" } },
    { placeholder: { options: { name: "body", type: "body", x: M, y: 3.5, w: 6.4, h: 0.9, fontSize: 22, color: C.accent4, valign: "top", margin: 0 }, text: "" } },
  ],
});
pres.defineSlideMaster({
  title: "CONTENT",
  background: { color: C.background1 },
  margin: [0.5, 0.6, 0.6, 0.6],
  objects: [
    { placeholder: { options: { name: "title", type: "title", x: M, y: 0.4, w: W - 2 * M, h: 0.8, fontSize: 36, bold: true, color: C.text2, valign: "middle", align: "left", margin: 0 }, text: "" } },
    { text: { text: "CBS Syariah  ·  Solution Deck", options: { x: M, y: 7.0, w: 5, h: 0.3, fontSize: 10, color: C.accent5, margin: 0 } } },
  ],
  slideNumber: { x: W - M - 0.6, y: 7.0, w: 0.6, h: 0.3, fontSize: 10, color: C.accent5, align: "right" },
});
pres.defineSlideMaster({
  title: "CLOSING_DARK",
  background: { color: C.text2 },
  objects: [
    { placeholder: { options: { name: "title", type: "title", x: M, y: 0.7, w: W - 2 * M, h: 1.5, fontSize: 40, bold: true, color: C.background1, valign: "top", align: "left", margin: 0 }, text: "" } },
  ],
});

function caption(slide, text, y = 6.55) {
  slide.addText(text, { x: M, y, w: W - 2 * M, h: 0.35, fontSize: 11, italic: true, color: C.accent5, margin: 0, isTextBox: true, objectName: "caption" });
}
function circleIcon(slide, img, x, y, d, fill, name) {
  slide.addShape(pres.shapes.OVAL, { x, y, w: d, h: d, fill: { color: fill }, line: { type: "none" }, objectName: name + "-circle" });
  const p = d * 0.28;
  slide.addImage({ data: img, x: x + p, y: y + p, w: d - 2 * p, h: d - 2 * p, objectName: name + "-icon", altText: name });
}
const softShadow = () => ({ type: "outer", color: "000000", blur: 6, offset: 2, angle: 90, opacity: 0.12 });

(async () => {
  const I = {};
  const need = {
    wallet: fa.FaWallet, hands: fa.FaHandHoldingUsd, piggy: fa.FaPiggyBank, cart: fa.FaShoppingCart,
    exchange: fa.FaExchangeAlt, calc: fa.FaCalculator, scale: fa.FaBalanceScale, book: fa.FaBook,
    shield: fa.FaShieldAlt, check: fa.FaUserCheck, cal: fa.FaCalendarCheck, chart: fa.FaChartLine,
    map: fa.FaMapMarkerAlt, file: fa.FaFileAlt, clip: fa.FaClipboardCheck, cogs: fa.FaCogs,
    users: fa.FaUsers, uni: fa.FaUniversity, lock: fa.FaLock, search: fa.FaSearch, flag: fa.FaFlagCheckered,
    seed: fa.FaSeedling, sync: fa.FaSyncAlt, hand: fa.FaHandshake,
  };
  for (const [k, v] of Object.entries(need)) {
    I[k] = await icon(v, HEX.lt1);
    I[k + "G"] = await icon(v, HEX.dk2);
  }

  // ---------- 1. Cover ----------
  pres.addSection({ title: "Pembuka" });
  let s = pres.addSlide({ masterName: "COVER_DARK", sectionTitle: "Pembuka" });
  s.addText("SOLUTION DECK", { x: M, y: 1.85, w: 5, h: 0.4, fontSize: 14, bold: true, charSpacing: 4, color: C.accent2, margin: 0, isTextBox: true });
  s.addText("CBS Syariah", { placeholder: "title" });
  s.addText("Core banking untuk Bank Pembiayaan Rakyat Syariah (BPRS)", { placeholder: "body" });
  s.addText("Dirancang sejak awal untuk akad syariah, bukan sistem berbasis bunga yang diadaptasi.", {
    x: M, y: 4.55, w: 6.2, h: 0.8, fontSize: 16, italic: true, color: C.background1, margin: 0, isTextBox: true,
  });
  // hub visual
  const hx = 9.65, hy = 3.75;
  const sats = [
    { label: "Tabungan\nWadiah", img: I.walletG, dx: -2.1, dy: -1.75 },
    { label: "Tabungan\nMudharabah", img: I.piggyG, dx: 1.0, dy: -1.75 },
    { label: "Deposito\nMudharabah", img: I.handsG, dx: -2.1, dy: 0.95 },
    { label: "Pembiayaan\nMurabahah", img: I.cartG, dx: 1.0, dy: 0.95 },
  ];
  for (const st of sats) {
    s.addShape(pres.shapes.LINE, { x: Math.min(hx, hx + st.dx + 0.55), y: Math.min(hy, hy + st.dy + 0.55), w: Math.abs(st.dx + 0.55), h: Math.abs(st.dy + 0.55), flipH: (st.dx + 0.55) < 0 !== (st.dy + 0.55) < 0, line: { color: C.accent4, width: 1.5 } });
  }
  s.addShape(pres.shapes.OVAL, { x: hx - 1.0, y: hy - 1.0, w: 2.0, h: 2.0, fill: { color: C.accent2 }, line: { type: "none" }, objectName: "hub" });
  s.addText("Buku Besar\nReal-time", { x: hx - 1.0, y: hy - 1.0, w: 2.0, h: 2.0, fontSize: 15, bold: true, color: C.text2, align: "center", valign: "middle", margin: 0, isTextBox: true });
  for (const st of sats) {
    const x = hx + st.dx, y = hy + st.dy;
    s.addShape(pres.shapes.OVAL, { x, y, w: 1.1, h: 1.1, fill: { color: C.background1 }, line: { type: "none" } });
    s.addImage({ data: st.img, x: x + 0.3, y: y + 0.3, w: 0.5, h: 0.5, altText: st.label.replace("\n", " ") });
    s.addText(st.label, { x: x - 0.4, y: y + 1.15, w: 1.9, h: 0.6, fontSize: 12, color: C.background1, align: "center", margin: 0, isTextBox: true });
  }
  s.addNotes("Pembuka. CBS Syariah adalah core banking untuk satu BPRS, dibangun sebagai pilot dengan fondasi kelas produksi. Produk MVP: tabungan wadiah, tabungan mudharabah, deposito mudharabah, dan pembiayaan murabahah, semuanya memposting ke buku besar yang sama secara real-time. Pesan utama: sistem ini dibangun asli untuk akad syariah, bukan mesin bunga yang diberi label syariah.");

  // ---------- 2. Challenges ----------
  pres.addSection({ title: "Masalah & Solusi" });
  s = pres.addSlide({ masterName: "CONTENT", sectionTitle: "Masalah & Solusi" });
  s.addText("Tantangan Bisnis BPRS", { placeholder: "title" });
  const ch = [
    { img: I.exchange, t: "Core banking berbasis bunga yang diadaptasi", d: "Margin, nisbah, dan bonus dipaksakan ke model bunga, sehingga butuh workaround dan penyesuaian manual." },
    { img: I.calc, t: "Bagi hasil & bonus dihitung di luar sistem", d: "Perhitungan di spreadsheet berisiko salah hitung dan sulit ditelusuri saat audit." },
    { img: I.scale, t: "Kepatuhan berlapis", d: "OJK, fatwa DSN-MUI, PSAK 101–112/PAPSI, dan persetujuan DPS harus dibuktikan untuk tiap produk dan parameter." },
    { img: I.book, t: "Selisih subledger dan buku besar", d: "Posting GL secara batch di akhir hari menimbulkan beban rekonsiliasi dan risiko selisih." },
  ];
  const cw = (W - 2 * M - 0.4) / 2, chh = 2.25;
  ch.forEach((c, i) => {
    const x = M + (i % 2) * (cw + 0.4), y = 1.5 + Math.floor(i / 2) * (chh + 0.3);
    s.addShape(pres.shapes.ROUNDED_RECTANGLE, { x, y, w: cw, h: chh, rectRadius: 0.12, fill: { color: C.background2 }, line: { type: "none" }, objectName: "challenge-" + (i + 1) });
    circleIcon(s, c.img, x + 0.35, y + 0.35, 0.8, C.text2, "challenge-" + (i + 1));
    s.addText(c.t, { x: x + 1.4, y: y + 0.3, w: cw - 1.7, h: 0.75, fontSize: 18, bold: true, color: C.text2, valign: "middle", margin: 0, isTextBox: true });
    s.addText(c.d, { x: x + 1.4, y: y + 1.1, w: cw - 1.7, h: 0.95, fontSize: 14, color: C.text1, valign: "top", margin: 0, isTextBox: true });
  });
  caption(s, "Hipotesis tantangan berdasarkan karakteristik BPRS; perlu divalidasi melalui discovery dengan calon pengguna.");
  s.addNotes("Empat tantangan ini adalah hipotesis yang membentuk desain produk, bukan hasil survei. Validasi dengan BPRS mitra pilot sebelum dipakai di luar internal. Untuk Direksi: tekankan risiko kepatuhan. Untuk Operasional: tekankan kerja manual bagi hasil dan rekonsiliasi. Untuk IT: tekankan bahwa mesin bunga konvensional sulit dikonfigurasi untuk murabahah (alasan ADR 0001 tidak memakai Apache Fineract).");

  // ---------- 3. Solution overview ----------
  s = pres.addSlide({ masterName: "CONTENT", sectionTitle: "Masalah & Solusi" });
  s.addText("Gambaran Solusi", { placeholder: "title" });
  s.addText("Satu aplikasi core banking yang menjalankan produk pendanaan dan pembiayaan syariah BPRS, dengan setiap transaksi diposting ke buku besar saat itu juga.", {
    x: M, y: 1.35, w: W - 2 * M, h: 0.7, fontSize: 16, color: C.text1, margin: 0, isTextBox: true,
  });
  // three columns
  const colY = 2.35, colH = 4.0;
  const leftItems = ["Teller", "Supervisor", "Back office", "Akuntansi", "DPS", "Kantor pusat"];
  s.addText("Pengguna", { x: M, y: colY, w: 2.8, h: 0.4, fontSize: 16, bold: true, color: C.text2, margin: 0, isTextBox: true });
  leftItems.forEach((t, i) => {
    s.addShape(pres.shapes.ROUNDED_RECTANGLE, { x: M, y: colY + 0.5 + i * 0.57, w: 2.8, h: 0.47, rectRadius: 0.08, fill: { color: C.background2 }, line: { type: "none" } });
    s.addText(t, { x: M + 0.2, y: colY + 0.5 + i * 0.57, w: 2.5, h: 0.47, fontSize: 14, color: C.text1, valign: "middle", margin: 0, isTextBox: true });
  });
  const cx = M + 3.5, cwid = 5.4;
  s.addShape(pres.shapes.ROUNDED_RECTANGLE, { x: cx, y: colY, w: cwid, h: colH, rectRadius: 0.15, fill: { color: C.text2 }, line: { type: "none" }, shadow: softShadow(), objectName: "cbs-core" });
  s.addText("CBS Syariah", { x: cx + 0.3, y: colY + 0.2, w: cwid - 0.6, h: 0.5, fontSize: 20, bold: true, color: C.background1, margin: 0, isTextBox: true });
  const mods = [
    ["Pendanaan", "Tabungan wadiah & mudharabah, deposito"],
    ["Pembiayaan", "Murabahah: jadwal, margin, kolektibilitas"],
    ["Bagi hasil & bonus", "Revenue sharing, bonus wadiah"],
    ["Buku besar", "Posting real-time via template jurnal"],
    ["Tata kelola syariah", "Persetujuan DPS, maker-checker, audit"],
  ];
  mods.forEach(([a, b], i) => {
    s.addText([
      { text: a + "  ", options: { bold: true, color: C.accent2 } },
      { text: b, options: { color: C.background1 } },
    ], { x: cx + 0.3, y: colY + 0.8 + i * 0.62, w: cwid - 0.6, h: 0.55, fontSize: 14, valign: "middle", margin: 0, isTextBox: true });
  });
  const rx = cx + cwid + 0.7, rw = W - M - rx;
  s.addText("Keluaran", { x: rx, y: colY, w: rw, h: 0.4, fontSize: 16, bold: true, color: C.text2, margin: 0, isTextBox: true });
  ["Neraca & laba rugi harian", "Laporan distribusi bagi hasil", "Jejak audit lengkap", "Laporan regulator [TBD]"].forEach((t, i) => {
    s.addShape(pres.shapes.ROUNDED_RECTANGLE, { x: rx, y: colY + 0.5 + i * 0.85, w: rw, h: 0.7, rectRadius: 0.08, fill: { color: C.background2 }, line: { type: "none" } });
    s.addText(t, { x: rx + 0.2, y: colY + 0.5 + i * 0.85, w: rw - 0.3, h: 0.7, fontSize: 14, color: C.text1, valign: "middle", margin: 0, isTextBox: true });
  });
  s.addShape(pres.shapes.RIGHT_ARROW, { x: M + 2.9, y: colY + 1.8, w: 0.5, h: 0.4, fill: { color: C.accent2 }, line: { type: "none" } });
  s.addShape(pres.shapes.RIGHT_ARROW, { x: cx + cwid + 0.1, y: colY + 1.8, w: 0.5, h: 0.4, fill: { color: C.accent2 }, line: { type: "none" } });
  s.addNotes("Peran CBS Syariah: sistem inti tunggal bagi staf cabang dan kantor pusat (bukan aplikasi nasabah). Staf bekerja melalui back office web; semua perubahan saldo memposting jurnal seimbang ke buku besar pada transaksi database yang sama. Format laporan regulator (OJK) belum ditetapkan, ditandai TBD.");

  // ---------- 4. How it works ----------
  s = pres.addSlide({ masterName: "CONTENT", sectionTitle: "Masalah & Solusi" });
  s.addText("Cara Kerja Solusi", { placeholder: "title" });
  const steps = [
    ["Persetujuan produk", "DPS menyetujui produk & parameter dengan rujukan fatwa"],
    ["Pembukaan rekening", "Data nasabah & akad, disetujui maker-checker"],
    ["Transaksi harian", "Setor, tarik, pencairan, angsuran; jurnal real-time"],
    ["Proses akhir hari", "Akrual margin, kolektibilitas & PPAP, jatuh tempo deposito"],
    ["Distribusi bulanan", "Bagi hasil per nisbah; bonus wadiah setelah periode"],
    ["Laporan & audit", "Laporan keuangan, distribusi, dan jejak audit"],
  ];
  const sw = (W - 2 * M) / steps.length;
  s.addShape(pres.shapes.LINE, { x: M + sw / 2, y: 2.05, w: sw * (steps.length - 1), h: 0, line: { color: C.accent4, width: 2 } });
  steps.forEach(([t, d], i) => {
    const x = M + i * sw;
    s.addShape(pres.shapes.OVAL, { x: x + sw / 2 - 0.4, y: 1.65, w: 0.8, h: 0.8, fill: { color: C.text2 }, line: { color: C.background1, width: 3 } });
    s.addText(String(i + 1), { x: x + sw / 2 - 0.4, y: 1.65, w: 0.8, h: 0.8, fontSize: 22, bold: true, color: C.background1, align: "center", valign: "middle", margin: 0, isTextBox: true });
    s.addText(t, { x: x + 0.08, y: 2.6, w: sw - 0.16, h: 0.6, fontSize: 15, bold: true, color: C.text2, align: "center", valign: "top", margin: 0, isTextBox: true });
    s.addText(d, { x: x + 0.12, y: 3.2, w: sw - 0.24, h: 1.3, fontSize: 13, color: C.text1, align: "center", valign: "top", margin: 0, isTextBox: true });
  });
  // controls
  s.addShape(pres.shapes.ROUNDED_RECTANGLE, { x: M, y: 4.85, w: W - 2 * M, h: 1.5, rectRadius: 0.12, fill: { color: C.background2 }, line: { type: "none" } });
  circleIcon(s, I.shield, M + 0.3, 5.18, 0.85, C.accent2, "controls");
  s.addText("Titik kontrol di setiap tahap", { x: M + 1.4, y: 5.0, w: 5, h: 0.45, fontSize: 16, bold: true, color: C.text2, margin: 0, isTextBox: true });
  s.addText([
    { text: "Produk aktif hanya setelah persetujuan DPS", options: { bullet: true, breakLine: true } },
    { text: "Tindakan sensitif melalui maker-checker", options: { bullet: true } },
  ], { x: M + 1.4, y: 5.45, w: 5.3, h: 0.8, fontSize: 14, color: C.text1, margin: 0, paraSpaceAfter: 4, isTextBox: true });
  s.addText([
    { text: "Setiap jurnal seimbang dan tidak dapat diubah", options: { bullet: true, breakLine: true } },
    { text: "Proses akhir hari dapat diulang tanpa dobel proses", options: { bullet: true } },
  ], { x: M + 6.9, y: 5.45, w: 5.1, h: 0.8, fontSize: 14, color: C.text1, margin: 0, paraSpaceAfter: 4, isTextBox: true });
  s.addNotes("Alur end-to-end. Tanggal bisnis hanya maju saat proses akhir hari (EOD) selesai; transaksi nasabah ditahan selama EOD berjalan. Margin murabahah diakui sesuai jadwal saat lancar (kolektibilitas 1-2) dan hanya saat kas diterima pada kolektibilitas 3-5. Bonus wadiah ditetapkan setelah periode, melalui maker-checker; nilai 0 sah dan tidak pernah dijanjikan di muka.");

  // ---------- 5. Capabilities ----------
  pres.addSection({ title: "Kapabilitas & Nilai" });
  s = pres.addSlide({ masterName: "CONTENT", sectionTitle: "Kapabilitas & Nilai" });
  s.addText("Kapabilitas Utama Solusi", { placeholder: "title" });
  const caps = [
    [I.book, "Buku besar real-time", "Subledger dan jurnal diposting dalam satu transaksi; koreksi melalui jurnal balik", "Selisih & rekonsiliasi GL"],
    [I.wallet, "Pendanaan syariah", "Tabungan wadiah, tabungan mudharabah, deposito mudharabah 1/3/6/12 bulan dengan rollover", "Produk terpisah dari model bunga"],
    [I.cart, "Pembiayaan murabahah", "Jadwal angsuran, margin per PSAK 102, wakalah, urbun, muqasah, ta'zir ke dana kebajikan", "Perlakuan margin yang tidak sesuai syariah"],
    [I.calc, "Bagi hasil & bonus wadiah", "Revenue sharing berdasarkan saldo rata-rata harian dan nisbah yang berlaku saat penempatan", "Perhitungan manual di spreadsheet"],
    [I.clip, "Tata kelola & audit", "Persetujuan DPS dengan rujukan fatwa, maker-checker, log audit setiap tindakan", "Bukti kepatuhan yang tersebar"],
  ];
  // header
  const c1 = M + 0.9, c2 = c1 + 3.0, c3 = c2 + 5.3;
  s.addText("Kapabilitas", { x: c1, y: 1.4, w: 2.9, h: 0.35, fontSize: 13, bold: true, color: C.accent5, margin: 0, isTextBox: true });
  s.addText("Fungsi utama", { x: c2, y: 1.4, w: 5.1, h: 0.35, fontSize: 13, bold: true, color: C.accent5, margin: 0, isTextBox: true });
  s.addText("Masalah yang diatasi", { x: c3, y: 1.4, w: W - M - c3, h: 0.35, fontSize: 13, bold: true, color: C.accent5, margin: 0, isTextBox: true });
  caps.forEach(([img, n, f, p], i) => {
    const y = 1.85 + i * 0.97;
    s.addShape(pres.shapes.ROUNDED_RECTANGLE, { x: M, y, w: W - 2 * M, h: 0.85, rectRadius: 0.08, fill: { color: i % 2 ? C.background1 : C.background2 }, line: { type: "none" } });
    circleIcon(s, img, M + 0.15, y + 0.12, 0.6, C.text2, "cap-" + (i + 1));
    s.addText(n, { x: c1, y, w: 2.9, h: 0.85, fontSize: 15, bold: true, color: C.text2, valign: "middle", margin: 0, isTextBox: true });
    s.addText(f, { x: c2, y, w: 5.1, h: 0.85, fontSize: 13, color: C.text1, valign: "middle", margin: 0, isTextBox: true });
    s.addText(p, { x: c3, y, w: W - M - c3 - 0.1, h: 0.85, fontSize: 13, color: C.text1, valign: "middle", margin: 0, isTextBox: true });
  });
  s.addNotes("Lima kapabilitas inti cakupan MVP. Ini adalah kapabilitas yang dirancang dan sedang dibangun; lihat slide Validasi & Kesiapan untuk status masing-masing. Detail teknis (skema, API) masuk ke Product Fact Sheet, bukan deck ini.");

  // ---------- 6. Distinctive ----------
  s = pres.addSlide({ masterName: "CONTENT", sectionTitle: "Kapabilitas & Nilai" });
  s.addText("Keunggulan Rancangan Solusi", { placeholder: "title" });
  const diffs = [
    [I.seed, "Asli untuk akad syariah", "Mesin produk dan buku besar dibangun untuk margin, nisbah, dan bonus, bukan diadaptasi dari mesin bunga.", "ADR 0001"],
    [I.flag, "Kepatuhan tertanam di sistem", "Produk atau parameter syariah tidak bisa aktif tanpa persetujuan DPS yang mencantumkan fatwa.", "Aturan produk"],
    [I.lock, "Integritas akuntansi sejak desain", "Jurnal selalu seimbang, append-only, dan diposting bersama subledger; akun GL dari template.", "ADR 0003"],
    [I.map, "Data tetap di Indonesia", "Sistem produksi dan seluruh layanan pihak ketiga yang menyentuh data nasabah berada di Indonesia.", "POJK 11/2022, ADR 0007"],
  ];
  const dw = (W - 2 * M - 3 * 0.3) / 4;
  diffs.forEach(([img, t, d, b], i) => {
    const x = M + i * (dw + 0.3), y = 1.5;
    s.addShape(pres.shapes.ROUNDED_RECTANGLE, { x, y, w: dw, h: 4.8, rectRadius: 0.12, fill: { color: C.background1 }, line: { color: C.accent4, width: 1 }, shadow: softShadow(), objectName: "diff-" + (i + 1) });
    circleIcon(s, img, x + 0.3, y + 0.35, 0.9, C.text2, "diff-" + (i + 1));
    s.addText(t, { x: x + 0.3, y: y + 1.4, w: dw - 0.6, h: 0.9, fontSize: 18, bold: true, color: C.text2, valign: "top", margin: 0, isTextBox: true });
    s.addText(d, { x: x + 0.3, y: y + 2.35, w: dw - 0.6, h: 1.7, fontSize: 14, color: C.text1, valign: "top", margin: 0, isTextBox: true });
    s.addText([{ text: "Dasar: ", options: { bold: true } }, { text: b }], { x: x + 0.3, y: y + 4.2, w: dw - 0.6, h: 0.4, fontSize: 11, color: C.accent3, margin: 0, isTextBox: true });
  });
  caption(s, "Karakteristik rancangan; belum divalidasi sebagai keunggulan kompetitif terhadap solusi lain di pasar.");
  s.addNotes("Judul sengaja 'Keunggulan Rancangan', bukan 'Pembeda Kompetitif', karena belum ada perbandingan tervalidasi terhadap vendor core banking syariah lain. Setiap poin dapat dibuktikan dari dokumen keputusan arsitektur (ADR) dan aturan produk di repositori.");

  // ---------- 7. Benefits ----------
  s = pres.addSlide({ masterName: "CONTENT", sectionTitle: "Kapabilitas & Nilai" });
  s.addText("Manfaat Bisnis & Proposisi Nilai", { placeholder: "title" });
  const hdr = (t) => ({ text: t, options: { bold: true, color: C.background1, fill: { color: C.text2 }, fontSize: 14 } });
  const cell = (t, bold) => ({ text: t, options: { bold: !!bold, color: bold ? C.text2 : C.text1, fontSize: 14 } });
  const rows = [
    [hdr("Area"), hdr("Manfaat yang ditawarkan"), hdr("Contoh indikator pengukuran")],
    [cell("Kepatuhan syariah", 1), cell("Setiap produk dan parameter terlacak ke persetujuan DPS dan fatwa"), cell("Temuan audit DPS; produk aktif tanpa persetujuan (target 0)")],
    [cell("Akurasi & auditabilitas", 1), cell("Buku besar selalu seimbang; koreksi tercatat sebagai jurnal balik"), cell("Selisih subledger–GL; waktu penyiapan data audit")],
    [cell("Efisiensi operasional", 1), cell("Bagi hasil, bonus, akrual, dan PPAP dihitung sistem, bukan spreadsheet"), cell("Waktu tutup bulan; jam kerja manual perhitungan")],
    [cell("Pengendalian risiko", 1), cell("Maker-checker untuk tindakan sensitif; kolektibilitas & PPAP harian"), cell("Transaksi sensitif tanpa persetujuan kedua; ketepatan PPAP")],
    [cell("Visibilitas", 1), cell("Posisi keuangan tersedia setiap hari, bukan menunggu batch"), cell("Ketepatan waktu laporan; kelengkapan data")],
  ];
  s.addTable(rows, { x: M, y: 1.45, w: W - 2 * M, colW: [2.6, 4.9, 4.63], rowH: 0.78, valign: "middle", border: { type: "solid", pt: 0.75, color: HEX.accent4 }, fill: { color: HEX.lt1 }, margin: [0.05, 0.12, 0.05, 0.12] });
  caption(s, "Indikator adalah contoh ukuran keberhasilan untuk pilot, bukan hasil yang sudah dicapai.");
  s.addNotes("Manfaat dirumuskan dari kapabilitas, bukan dari hasil terukur. Belum ada data implementasi, jadi tidak ada angka penghematan atau persentase. Usulkan indikator ini sebagai baseline yang diukur sebelum dan sesudah pilot. Untuk Direksi: kepatuhan dan pengendalian risiko. Untuk Operasional: efisiensi tutup bulan.");

  // ---------- 8. Architecture ----------
  pres.addSection({ title: "Teknologi & Pasar" });
  s = pres.addSlide({ masterName: "CONTENT", sectionTitle: "Teknologi & Pasar" });
  s.addText("Arsitektur Solusi & Integrasi", { placeholder: "title" });
  // boundary
  s.addShape(pres.shapes.ROUNDED_RECTANGLE, { x: M, y: 1.4, w: 9.2, h: 5.0, rectRadius: 0.12, fill: { color: C.background2 }, line: { color: C.accent3, width: 1.25, dashType: "dash" }, objectName: "boundary" });
  s.addText("Region cloud Indonesia atau on-premise bank", { x: M + 0.25, y: 1.5, w: 6, h: 0.4, fontSize: 13, bold: true, color: C.accent3, margin: 0, isTextBox: true });
  const box = (x, y, w, h, t, sub, dark) => {
    s.addShape(pres.shapes.ROUNDED_RECTANGLE, { x, y, w, h, rectRadius: 0.1, fill: { color: dark ? C.text2 : C.background1 }, line: { color: C.accent4, width: 1 } });
    s.addText([{ text: t, options: { bold: true, fontSize: 15, breakLine: !!sub } }, ...(sub ? [{ text: sub, options: { fontSize: 12 } }] : [])], { x: x + 0.15, y, w: w - 0.3, h, color: dark ? C.background1 : C.text2, valign: "middle", align: "center", margin: 0, isTextBox: true });
  };
  box(M + 0.3, 2.05, 2.5, 1.0, "Back office web", "Staf cabang & pusat");
  box(M + 0.3, 3.35, 2.5, 1.0, "Single sign-on", "Peran & cabang staf");
  box(M + 0.3, 4.65, 2.5, 1.0, "Basis data", "Satu PostgreSQL");
  // core app
  const ax = M + 3.3, aw = 5.6;
  s.addShape(pres.shapes.ROUNDED_RECTANGLE, { x: ax, y: 2.05, w: aw, h: 4.1, rectRadius: 0.12, fill: { color: C.text2 }, line: { type: "none" } });
  s.addText("Aplikasi CBS Syariah (modular)", { x: ax + 0.25, y: 2.15, w: aw - 0.5, h: 0.45, fontSize: 16, bold: true, color: C.background1, margin: 0, isTextBox: true });
  const chips = ["Buku besar", "Nasabah", "Pendanaan", "Pembiayaan", "Bagi hasil", "Teller", "Biaya", "Tata kelola syariah", "Akhir hari", "Pelaporan", "Migrasi data", "Audit"];
  const chw = (aw - 0.5 - 0.3) / 3;
  chips.forEach((t, i) => {
    const x = ax + 0.25 + (i % 3) * (chw + 0.15), y = 2.75 + Math.floor(i / 3) * 0.8;
    s.addShape(pres.shapes.ROUNDED_RECTANGLE, { x, y, w: chw, h: 0.62, rectRadius: 0.08, fill: { color: C.accent3 }, line: { type: "none" } });
    s.addText(t, { x, y, w: chw, h: 0.62, fontSize: 13, color: C.background1, align: "center", valign: "middle", margin: 0, isTextBox: true });
  });
  // external
  const ex = M + 9.6, ew = W - M - ex;
  s.addShape(pres.shapes.ROUNDED_RECTANGLE, { x: ex, y: 1.4, w: ew, h: 5.0, rectRadius: 0.12, fill: { color: C.background1 }, line: { color: C.accent5, width: 1, dashType: "dash" } });
  s.addText("Integrasi eksternal", { x: ex + 0.2, y: 1.55, w: ew - 0.4, h: 0.4, fontSize: 15, bold: true, color: C.text2, margin: 0, isTextBox: true });
  s.addText([
    { text: "Pelaporan OJK", options: { bullet: true, breakLine: true } },
    { text: "SLIK", options: { bullet: true, breakLine: true } },
    { text: "Jaringan pembayaran", options: { bullet: true, breakLine: true } },
    { text: "Migrasi dari sistem lama", options: { bullet: true } },
  ], { x: ex + 0.2, y: 2.05, w: ew - 0.4, h: 2.4, fontSize: 14, color: C.text1, margin: 0, paraSpaceAfter: 8, isTextBox: true });
  s.addText("[TBD] Cakupan dan mekanisme integrasi belum ditetapkan.", { x: ex + 0.2, y: 4.8, w: ew - 0.4, h: 1.2, fontSize: 12, italic: true, color: C.accent6, margin: 0, isTextBox: true });
  caption(s, "Diagram konseptual dari dokumen arsitektur; perlu validasi tim teknis sebelum digunakan secara eksternal.", 6.55);
  s.addNotes("Untuk IT: satu aplikasi modular (modular monolith) dengan satu basis data, dipilih agar setiap posting jurnal atomik tanpa transaksi terdistribusi (ADR 0002). Batas antar modul diuji otomatis, sehingga modul dapat dipisah di kemudian hari jika skala menuntut. Akses staf (peran dan cabang) dikelola di layanan identitas terpusat, perubahan aksesnya melalui maker-checker (ADR 0012). Dikemas sebagai container sehingga dapat berjalan di region cloud Indonesia maupun server milik bank. Rincian versi dan protokol ada di Technical Solution Brief.");

  // ---------- 9. Use cases ----------
  s = pres.addSlide({ masterName: "CONTENT", sectionTitle: "Teknologi & Pasar" });
  s.addText("Use Case & Target Pelanggan", { placeholder: "title" });
  s.addText("Target pelanggan", { x: M, y: 1.4, w: 5.4, h: 0.4, fontSize: 18, bold: true, color: C.text2, margin: 0, isTextBox: true });
  const segs = [
    ["BPRS dengan core banking hasil adaptasi", "Ingin produk syariah berjalan tanpa workaround"],
    ["BPRS baru", "Membutuhkan core banking sejak awal operasi"],
    ["BPR yang beralih ke BPRS", "[TBD - validasi kebutuhan pasar]"],
  ];
  segs.forEach(([t, d], i) => {
    const y = 1.95 + i * 1.45;
    s.addShape(pres.shapes.ROUNDED_RECTANGLE, { x: M, y, w: 5.4, h: 1.25, rectRadius: 0.1, fill: { color: C.text2 }, line: { type: "none" } });
    s.addText(t, { x: M + 0.3, y: y + 0.12, w: 4.8, h: 0.55, fontSize: 16, bold: true, color: C.background1, valign: "middle", margin: 0, isTextBox: true });
    s.addText(d, { x: M + 0.3, y: y + 0.65, w: 4.8, h: 0.5, fontSize: 14, color: C.accent4, valign: "top", margin: 0, isTextBox: true });
  });
  const ux = M + 6.0;
  s.addText("Use case utama", { x: ux, y: 1.4, w: 6, h: 0.4, fontSize: 18, bold: true, color: C.text2, margin: 0, isTextBox: true });
  const ucs = [
    [I.users, "Operasional teller harian", "Setoran, penarikan, dan kas teller dengan batas dan persetujuan"],
    [I.cart, "Pembiayaan murabahah end-to-end", "Dari akad, pencairan, angsuran, hingga pelunasan dipercepat"],
    [I.sync, "Distribusi bulanan", "Bagi hasil mudharabah dan bonus wadiah dihitung dan diposting sistem"],
    [I.clip, "Tata kelola & pemeriksaan", "Persetujuan DPS, maker-checker, dan jejak audit siap diperiksa"],
  ];
  ucs.forEach(([img, t, d], i) => {
    const y = 1.95 + i * 1.1;
    circleIcon(s, img, ux, y + 0.05, 0.7, C.accent2, "uc-" + (i + 1));
    s.addText(t, { x: ux + 0.95, y, w: W - M - ux - 0.95, h: 0.4, fontSize: 16, bold: true, color: C.text2, margin: 0, isTextBox: true });
    s.addText(d, { x: ux + 0.95, y: y + 0.4, w: W - M - ux - 0.95, h: 0.55, fontSize: 14, color: C.text1, margin: 0, isTextBox: true });
  });
  s.addNotes("Segmen utama adalah BPRS. Pilot dibangun untuk satu BPRS. Segmen BPR yang beralih ke BPRS adalah hipotesis yang perlu divalidasi. Cakupan MVP tidak termasuk giro dan valuta asing, sesuai batasan izin BPRS.");

  // ---------- 10. Readiness ----------
  pres.addSection({ title: "Bukti & Langkah" });
  s = pres.addSlide({ masterName: "CONTENT", sectionTitle: "Bukti & Langkah" });
  s.addText("Validasi Solusi & Kesiapan", { placeholder: "title" });
  const cols = [
    ["Sudah tersedia", C.accent3, I.check, [
      "9 dokumen keputusan arsitektur (ADR) dan glosarium domain syariah",
      "Fondasi aplikasi modular dengan uji batas modul otomatis",
      "Tipe uang (Rupiah) dengan uji properti pembulatan",
      "Back office web dan single sign-on staf (lingkungan pengembangan)",
    ]],
    ["Berikutnya", C.accent2, I.cogs, [
      "Buku besar & API posting",
      "Data nasabah dan tabungan",
      "Modul maker-checker",
      "[TBD - urutan roadmap]",
    ]],
    ["Direncanakan", C.accent5, I.cal, [
      "Deposito & pembiayaan murabahah",
      "Bagi hasil dan bonus wadiah",
      "Proses akhir hari, pelaporan, migrasi data",
    ]],
  ];
  const kw = (W - 2 * M - 2 * 0.3) / 3;
  cols.forEach(([t, col, img, items], i) => {
    const x = M + i * (kw + 0.3);
    s.addShape(pres.shapes.ROUNDED_RECTANGLE, { x, y: 1.45, w: kw, h: 3.55, rectRadius: 0.12, fill: { color: C.background2 }, line: { type: "none" } });
    circleIcon(s, img, x + 0.25, 1.65, 0.65, col, "status-" + (i + 1));
    s.addText(t, { x: x + 1.05, y: 1.65, w: kw - 1.2, h: 0.65, fontSize: 18, bold: true, color: C.text2, valign: "middle", margin: 0, isTextBox: true });
    s.addText(items.map((it, j) => ({ text: it, options: { bullet: true, breakLine: j < items.length - 1 } })), { x: x + 0.25, y: 2.5, w: kw - 0.5, h: 2.4, fontSize: 14, color: C.text1, valign: "top", margin: 0, paraSpaceAfter: 6, isTextBox: true });
  });
  s.addShape(pres.shapes.ROUNDED_RECTANGLE, { x: M, y: 5.25, w: W - 2 * M, h: 1.2, rectRadius: 0.12, fill: { color: C.text2 }, line: { type: "none" } });
  circleIcon(s, I.search, M + 0.3, 5.45, 0.8, C.accent2, "proof");
  s.addText([
    { text: "Cara pembuktian: ", options: { bold: true, color: C.accent2 } },
    { text: "setiap perhitungan diuji dengan kasus emas yang angkanya ditandatangani ahli syariah/akuntansi, invarian buku besar diuji otomatis, dan pilot di satu BPRS diukur dengan indikator pada slide manfaat.", options: { color: C.background1 } },
  ], { x: M + 1.35, y: 5.3, w: W - 2 * M - 1.6, h: 1.1, fontSize: 14, valign: "middle", margin: 0, isTextBox: true });
  s.addNotes("Belum ada implementasi produksi atau studi kasus, jadi slide ini menggantikan 'Proof Points'. Jujur soal status: fondasi sudah jadi dan teruji, modul bisnis belum dibangun. Kekuatan yang bisa ditunjukkan ke investor adalah disiplin rekayasa: keputusan terdokumentasi, invarian akuntansi yang diuji, dan proses sign-off angka oleh ahli syariah/akuntansi. Mitra pilot: [TBD].");

  // ---------- 11. Implementation ----------
  s = pres.addSlide({ masterName: "CONTENT", sectionTitle: "Bukti & Langkah" });
  s.addText("Pendekatan Implementasi Pilot", { placeholder: "title" });
  const phases = [
    ["Discovery", "Pemetaan produk, proses, dan data BPRS mitra", "Bank & tim CBS"],
    ["Persetujuan & konfigurasi", "Persetujuan DPS, template jurnal, parameter produk", "DPS, akuntansi bank"],
    ["Migrasi data", "Saldo dan data nasabah dari sistem lama, rekonsiliasi", "IT bank & tim CBS"],
    ["Uji & paralel", "UAT, uji skenario akhir hari, paralel dengan sistem lama", "Operasional bank"],
    ["Go-live & dukungan", "Pelatihan staf, peralihan, pendampingan pasca go-live", "Bank & tim CBS"],
  ];
  const pw = (W - 2 * M) / phases.length;
  phases.forEach(([t, d, r], i) => {
    const x = M + i * pw;
    s.addShape(i === 0 ? pres.shapes.PENTAGON : pres.shapes.CHEVRON, { x, y: 1.55, w: pw + 0.12, h: 0.95, fill: { color: i % 2 ? C.accent3 : C.text2 }, line: { type: "none" } });
    s.addText(`${i + 1}. ${t}`, { x: x + (i ? 0.55 : 0.2), y: 1.55, w: pw - (i ? 0.95 : 0.6), h: 0.95, fontSize: 14, bold: true, color: C.background1, valign: "middle", margin: 0, isTextBox: true });
    s.addShape(pres.shapes.ROUNDED_RECTANGLE, { x: x + 0.08, y: 2.75, w: pw - 0.16, h: 2.6, rectRadius: 0.1, fill: { color: C.background2 }, line: { type: "none" } });
    s.addText(d, { x: x + 0.25, y: 2.9, w: pw - 0.5, h: 1.6, fontSize: 14, color: C.text1, valign: "top", margin: 0, isTextBox: true });
    s.addText([{ text: "Peran: ", options: { bold: true } }, { text: r }], { x: x + 0.25, y: 4.55, w: pw - 0.5, h: 0.7, fontSize: 12, color: C.accent3, valign: "top", margin: 0, isTextBox: true });
  });
  s.addShape(pres.shapes.ROUNDED_RECTANGLE, { x: M, y: 5.6, w: W - 2 * M, h: 0.8, rectRadius: 0.1, fill: { color: C.background1 }, line: { color: C.accent6, width: 1, dashType: "dash" } });
  s.addText("Durasi, biaya, dan komitmen tiap fase: [TBD - divalidasi tim delivery]. Prasyarat: persetujuan DPS atas produk dan infrastruktur di Indonesia.", { x: M + 0.25, y: 5.6, w: W - 2 * M - 0.5, h: 0.8, fontSize: 14, color: C.text1, valign: "middle", margin: 0, isTextBox: true });
  s.addNotes("Fase adalah kerangka umum untuk pilot satu BPRS, bukan komitmen jadwal. Jangan menyebut durasi sebelum disepakati tim delivery. Ketergantungan kunci: persetujuan DPS (produk tidak boleh aktif tanpanya), ketersediaan data sistem lama untuk migrasi, dan infrastruktur yang berlokasi di Indonesia.");

  // ---------- 12. Closing ----------
  s = pres.addSlide({ masterName: "CLOSING_DARK", sectionTitle: "Bukti & Langkah" });
  s.addText("Membangun core banking syariah yang patuh sejak desain", { placeholder: "title" });
  s.addText("CBS Syariah menyatukan produk pendanaan dan pembiayaan BPRS di atas buku besar real-time, dengan persetujuan DPS dan maker-checker tertanam di sistem.", {
    x: M, y: 2.25, w: 10.5, h: 0.9, fontSize: 18, color: C.accent4, margin: 0, isTextBox: true,
  });
  const asks = [
    [I.hand, "Mitra pilot", "Satu BPRS untuk pilot [TBD]"],
    [I.uni, "Dukungan pengembangan", "Kebutuhan sumber daya dan pendanaan [TBD]"],
    [I.scale, "Penasihat syariah & akuntansi", "Sign-off angka kasus emas"],
  ];
  const aw2 = (W - 2 * M - 2 * 0.3) / 3;
  asks.forEach(([img, t, d], i) => {
    const x = M + i * (aw2 + 0.3), y = 3.55;
    s.addShape(pres.shapes.ROUNDED_RECTANGLE, { x, y, w: aw2, h: 1.7, rectRadius: 0.12, fill: { color: C.accent3 }, line: { type: "none" } });
    circleIcon(s, img, x + 0.3, y + 0.45, 0.8, C.accent2, "ask-" + (i + 1));
    s.addText(t, { x: x + 1.3, y: y + 0.3, w: aw2 - 1.5, h: 0.55, fontSize: 17, bold: true, color: C.background1, valign: "middle", margin: 0, isTextBox: true });
    s.addText(d, { x: x + 1.3, y: y + 0.85, w: aw2 - 1.5, h: 0.7, fontSize: 14, color: C.background1, valign: "top", margin: 0, isTextBox: true });
  });
  s.addText([
    { text: "Langkah berikutnya: ", options: { bold: true, color: C.accent2 } },
    { text: "sesi diskusi roadmap dan pemilihan mitra pilot", options: { color: C.background1 } },
  ], { x: M, y: 5.65, w: W - 2 * M, h: 0.5, fontSize: 18, margin: 0, isTextBox: true });
  s.addText("Kontak: [TBD - nama, jabatan, email]", { x: M, y: 6.3, w: W - 2 * M, h: 0.4, fontSize: 14, color: C.accent4, margin: 0, isTextBox: true });
  s.addNotes("Penutup untuk audiens internal/investor. Tiga permintaan konkret: mitra pilot BPRS, dukungan sumber daya/pendanaan, dan penasihat syariah serta akuntansi untuk menandatangani angka uji. Isi kontak dan nilai pendanaan sebelum presentasi.");

  await pres.writeFile({ fileName: OUT });
  await applyTheme(OUT, THEME);
  console.log("wrote", OUT);
})();
