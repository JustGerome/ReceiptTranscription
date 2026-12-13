// Reads the Receipt Transcription app's export (CSV or .xlsx, also when re-saved by Excel)
// into [{date: "MM/DD/YYYY", si, amount: Number, establishment, tin}]. Works in Chrome and Node 18+.

const HEADERS = {
  date: /^(purchase\s*)?date$/i,
  si: /^(si|s\.i\.?|o\.?r\.?|or number|receipt.*(no|number)|official receipt.*)$/i,
  amount: /^(receipt\s*)?amount$/i,
  establishment: /^establishment(\s*name)?$/i,
  tin: /^tin(\s*of\s*establishment)?$/i,
};

export async function importFile(name, bytes) {
  const rows = /\.xlsx$/i.test(name) ? await readXlsx(bytes) : readCsv(new TextDecoder().decode(bytes));
  return toReceipts(rows);
}

export function toReceipts(rows) {
  const head = rows.findIndex(r => r.some(c => HEADERS.date.test(String(c).trim())));
  if (head < 0) throw new Error('No "Date" column found. Export the period from the app as CSV or Excel.');
  const col = {};
  rows[head].forEach((c, i) => {
    for (const [k, re] of Object.entries(HEADERS)) if (col[k] === undefined && re.test(String(c).trim())) col[k] = i;
  });
  for (const k of ['date', 'si', 'amount']) if (col[k] === undefined) throw new Error(`Missing the "${k}" column.`);
  const out = [];
  for (const r of rows.slice(head + 1)) {
    const date = toDate(r[col.date]);
    const si = cleanSi(r[col.si]);
    const amount = toAmount(r[col.amount]);
    if (!date || !si || /total/i.test(si) || !(amount > 0)) continue; // skips the TOTAL row and blanks
    out.push({
      date, si, amount,
      establishment: col.establishment === undefined ? '' : String(r[col.establishment] ?? '').trim(),
      tin: col.tin === undefined ? '' : String(r[col.tin] ?? '').trim(),
    });
  }
  return out;
}

function cleanSi(v) {
  // ="0000955037" keeps leading zeros in Excel
  return String(v ?? '').trim().replace(/^="?|"$/g, '').trim();
}

function toAmount(v) {
  if (typeof v === 'number') return Math.round(v * 100) / 100;
  const n = parseFloat(String(v ?? '').replace(/[^\d.\-]/g, ''));
  return Number.isFinite(n) ? Math.round(n * 100) / 100 : NaN;
}

function pad(n) { return String(n).padStart(2, '0'); }

function toDate(v) {
  if (v === undefined || v === null || v === '') return null;
  if (typeof v === 'number' || /^\d{5}(\.\d+)?$/.test(String(v))) {
    // Excel serial: days since 1899-12-30
    const d = new Date(Date.UTC(1899, 11, 30) + Math.floor(Number(v)) * 86400000);
    return `${pad(d.getUTCMonth() + 1)}/${pad(d.getUTCDate())}/${d.getUTCFullYear()}`;
  }
  const s = String(v).trim();
  let m = s.match(/^(\d{1,2})\/(\d{1,2})\/(\d{4})$/);
  if (m) return `${pad(m[1])}/${pad(m[2])}/${m[3]}`;
  m = s.match(/^(\d{4})-(\d{2})-(\d{2})/);
  if (m) return `${m[2]}/${m[3]}/${m[1]}`;
  return null;
}

export function readCsv(text) {
  const rows = []; let row = [], cell = '', q = false;
  text = text.replace(/^﻿/, '');
  for (let i = 0; i < text.length; i++) {
    const c = text[i];
    if (q) {
      if (c === '"' && text[i + 1] === '"') { cell += '"'; i++; }
      else if (c === '"') q = false;
      else cell += c;
    } else if (c === '"') q = true;
    else if (c === ',') { row.push(cell); cell = ''; }
    else if (c === '\n' || c === '\r') {
      if (c === '\r' && text[i + 1] === '\n') i++;
      row.push(cell); rows.push(row); row = []; cell = '';
    } else cell += c;
  }
  if (cell || row.length) { row.push(cell); rows.push(row); }
  return rows;
}

// --- minimal .xlsx reader: unzip (stored/deflate) + first worksheet ---

async function unzip(bytes) {
  const u8 = bytes instanceof Uint8Array ? bytes : new Uint8Array(bytes);
  const dv = new DataView(u8.buffer, u8.byteOffset, u8.byteLength);
  let eocd = -1;
  for (let i = u8.length - 22; i >= Math.max(0, u8.length - 65557); i--) if (dv.getUint32(i, true) === 0x06054b50) { eocd = i; break; }
  if (eocd < 0) throw new Error('Not a valid Excel file.');
  const count = dv.getUint16(eocd + 10, true);
  let p = dv.getUint32(eocd + 16, true);
  const files = {};
  for (let n = 0; n < count; n++) {
    const method = dv.getUint16(p + 10, true);
    const csize = dv.getUint32(p + 20, true);
    const nameLen = dv.getUint16(p + 28, true), extraLen = dv.getUint16(p + 30, true), commentLen = dv.getUint16(p + 32, true);
    const local = dv.getUint32(p + 42, true);
    const name = new TextDecoder().decode(u8.subarray(p + 46, p + 46 + nameLen));
    const start = local + 30 + dv.getUint16(local + 26, true) + dv.getUint16(local + 28, true);
    files[name] = { method, data: u8.subarray(start, start + csize) };
    p += 46 + nameLen + extraLen + commentLen;
  }
  return async name => {
    const f = files[name];
    if (!f) return null;
    if (f.method === 0) return new TextDecoder().decode(f.data);
    const out = new Response(new Blob([f.data]).stream().pipeThrough(new DecompressionStream('deflate-raw')));
    return new TextDecoder().decode(await out.arrayBuffer());
  };
}

function xmlUnescape(s) {
  return s.replace(/&lt;/g, '<').replace(/&gt;/g, '>').replace(/&quot;/g, '"').replace(/&apos;/g, "'").replace(/&amp;/g, '&');
}

export async function readXlsx(bytes) {
  const read = await unzip(bytes);
  const wb = await read('xl/workbook.xml') || '';
  const rels = await read('xl/_rels/workbook.xml.rels') || '';
  const rid = (wb.match(/<sheet\b[^>]*r:id="([^"]+)"/) || [])[1];
  const target = rid && (rels.match(new RegExp(`<Relationship\\b[^>]*Id="${rid}"[^>]*Target="([^"]+)"`)) ||
    rels.match(new RegExp(`<Relationship\\b[^>]*Target="([^"]+)"[^>]*Id="${rid}"`)) || [])[1];
  const sheetPath = target ? 'xl/' + target.replace(/^\/?xl\//, '').replace(/^\//, '') : 'xl/worksheets/sheet1.xml';
  const sheet = await read(sheetPath);
  if (!sheet) throw new Error('The Excel file has no sheet.');
  const sstXml = await read('xl/sharedStrings.xml') || '';
  const sst = [...sstXml.matchAll(/<si>([\s\S]*?)<\/si>/g)].map(m => xmlUnescape([...m[1].matchAll(/<t[^>]*>([\s\S]*?)<\/t>/g)].map(t => t[1]).join('')));
  const rows = [];
  for (const rm of sheet.matchAll(/<row\b[^>]*>([\s\S]*?)<\/row>/g)) {
    const row = [];
    for (const cm of rm[1].matchAll(/<c\b([^>]*?)(?:\/>|>([\s\S]*?)<\/c>)/g)) {
      const attrs = cm[1], inner = cm[2] || '';
      const ref = (attrs.match(/r="([A-Z]+)\d+"/) || [])[1];
      const ci = ref ? [...ref].reduce((a, ch) => a * 26 + ch.charCodeAt(0) - 64, 0) - 1 : row.length;
      const t = (attrs.match(/t="([^"]+)"/) || [])[1];
      const v = (inner.match(/<v>([\s\S]*?)<\/v>/) || [])[1];
      let val;
      if (t === 's') val = sst[Number(v)] ?? '';
      else if (t === 'inlineStr') val = xmlUnescape([...inner.matchAll(/<t[^>]*>([\s\S]*?)<\/t>/g)].map(x => x[1]).join(''));
      else if (t === 'str' || t === 'b' || t === 'e') val = xmlUnescape(v ?? '');
      else val = v === undefined ? '' : Number(v);
      row[ci] = val;
    }
    rows.push(Array.from(row, x => x ?? ''));
  }
  return rows;
}
