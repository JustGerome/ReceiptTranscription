import { importFile } from './lib/importer.js';
import { fillReceiptsInPage, readPageInfo } from './lib/fill.js';

const $ = id => document.getElementById(id);
const peso = n => '₱' + n.toLocaleString('en-US', { minimumFractionDigits: 2, maximumFractionDigits: 2 });
const SITE = 'https://beneficios.indracompany.com.ph/';

let receipts = [];      // from the file
let selected = new Set();
let filled = {};        // si -> { date, amount, filledAt } from earlier fills
let page = null;        // { tabId, balance, onReceipts }

async function load() {
  const s = await chrome.storage.local.get(['filled', 'defStore', 'defTin']);
  filled = s.filled || {};
  $('defStore').value = s.defStore || '';
  $('defTin').value = s.defTin || '';
  await checkPage();
}

async function activeTab() {
  const [tab] = await chrome.tabs.query({ active: true, currentWindow: true });
  return tab;
}

async function checkPage() {
  const tab = await activeTab();
  const box = $('page');
  if (!tab?.url?.startsWith(SITE)) {
    page = null;
    box.className = 'card warn';
    box.textContent = 'Open Beneficios in this tab: Enrolled Benefits → your benefit → File Receipts.';
  } else {
    try {
      const [{ result }] = await chrome.scripting.executeScript({ target: { tabId: tab.id }, world: 'MAIN', func: readPageInfo });
      page = { tabId: tab.id, ...result };
      box.className = 'card ' + (result.onReceipts ? '' : 'warn');
      box.innerHTML = result.onReceipts
        ? `<b>${escapeHtml(result.benefit || 'File Receipts')}</b><br><span class="muted">Balance: ${result.balance != null ? peso(result.balance) : 'not shown'}` +
          (result.filledRows ? ` · ${result.filledRows} row(s) already filled on the page` : '') + '</span>'
        : 'This Beneficios page has no File Receipts table. Open your benefit → File Receipts.';
    } catch (e) {
      page = null;
      box.className = 'card error';
      box.textContent = 'Could not read the page: ' + e.message;
    }
  }
  render();
}

function escapeHtml(s) { return String(s).replace(/[&<>"]/g, c => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;' }[c])); }

async function openFile(file) {
  $('error').hidden = true;
  try {
    receipts = await importFile(file.name, new Uint8Array(await file.arrayBuffer()));
    const seen = new Set();
    selected = new Set();
    receipts.forEach((r, i) => {
      r.i = i;
      r.dupInFile = seen.has(r.si); seen.add(r.si);
      if (!r.dupInFile && !filled[r.si]) selected.add(i);
    });
    const today = new Date(); today.setHours(0, 0, 0, 0);
    receipts.forEach(r => {
      const [m, d, y] = r.date.split('/').map(Number);
      r.future = new Date(y, m - 1, d) > today;
      if (r.future) selected.delete(r.i);
    });
    const missing = receipts.filter(r => !r.establishment || !r.tin).length;
    $('defaults').hidden = missing === 0;
    $('fileinfo').textContent = `${file.name}: ${receipts.length} receipts` + (missing ? `, ${missing} without establishment/TIN` : '');
    if (!receipts.length) throw new Error('No receipts found in this file.');
  } catch (e) {
    receipts = []; selected = new Set();
    $('error').textContent = e.message; $('error').hidden = false;
  }
  render();
}

function render() {
  $('list').hidden = receipts.length === 0;
  const tbody = $('rows');
  tbody.innerHTML = '';
  for (const r of receipts) {
    const tr = document.createElement('tr');
    const before = filled[r.si];
    if (r.dupInFile || r.future) tr.className = 'dup'; else if (before) tr.className = 'filled';
    const note = r.future ? '<span class="tag error">dated after today: Beneficios will not accept it</span>'
      : r.dupInFile ? '<span class="tag error">same SI twice in this file</span>'
      : before ? `<span class="tag">filled before on ${escapeHtml(before.filledAt)}</span>` : '';
    tr.innerHTML = `<td><input type="checkbox" ${selected.has(r.i) ? 'checked' : ''}></td>
      <td>${escapeHtml(r.date)}</td><td>${escapeHtml(r.si)}${note}</td><td class="r">${peso(r.amount)}</td>`;
    tr.querySelector('input').addEventListener('change', e => { e.target.checked ? selected.add(r.i) : selected.delete(r.i); render(); });
    tbody.appendChild(tr);
  }
  const chosen = receipts.filter(r => selected.has(r.i));
  const total = Math.round(chosen.reduce((a, r) => a + r.amount, 0) * 100) / 100;
  $('selCount').textContent = chosen.length;
  $('selTotal').textContent = peso(total);
  const over = page?.balance != null && total > page.balance;
  $('balanceWarn').hidden = !over;
  if (over) $('balanceWarn').textContent = `This is ${peso(total - page.balance)} more than your balance of ${peso(page.balance)}.`;
  $('fill').disabled = !(page?.onReceipts && chosen.length);
  $('fill').textContent = chosen.length ? `Fill ${chosen.length} receipt${chosen.length > 1 ? 's' : ''} into the table` : 'Fill the table';
}

async function fill() {
  const chosen = receipts.filter(r => selected.has(r.i)).map(r => ({
    date: r.date, si: r.si, amount: r.amount,
    establishment: r.establishment || $('defStore').value.trim(),
    tin: r.tin || $('defTin').value.trim(),
  }));
  $('fill').disabled = true;
  $('result').className = 'small muted';
  $('result').textContent = `Filling 0 of ${chosen.length}… keep this tab open.`;
  // show progress while the page fills (10 rows per page, about a second per receipt)
  const timer = setInterval(async () => {
    try {
      const [{ result: p }] = await chrome.scripting.executeScript({ target: { tabId: page.tabId }, world: 'MAIN', func: () => window.__receiptFillerProgress || null });
      if (p) $('result').textContent = `Filling ${p.done} of ${p.of}… keep this tab open.`;
    } catch { /* page busy */ }
  }, 1000);
  try {
    const [{ result }] = await chrome.scripting.executeScript({ target: { tabId: page.tabId }, world: 'MAIN', func: fillReceiptsInPage, args: [chosen] })
      .finally(() => clearInterval(timer));
    if (!result.ok) throw new Error(result.error);
    const good = result.results.filter(x => x.ok && !x.skipped);
    const skipped = result.results.filter(x => x.skipped);
    const bad = result.results.filter(x => !x.ok);
    const today = new Date().toLocaleDateString('en-US');
    for (const x of good) { const r = chosen.find(c => c.si === x.si); filled[x.si] = { date: r.date, amount: r.amount, filledAt: today }; }
    await chrome.storage.local.set({ filled });
    $('result').className = 'small ' + (bad.length ? 'warn' : 'ok');
    $('result').innerHTML = `Filled ${good.length} row(s)` + (skipped.length ? `, ${skipped.length} already in the table` : '') +
      `. ${result.rowsInTable} rows, page total: <b>${result.pageTotal ?? '?'}</b>.` +
      (result.removedBlank ? `<br>Removed ${result.removedBlank} blank row(s).` : '') +
      (bad.length ? `<br>Please check: ${bad.map(b => escapeHtml(b.si + ': ' + b.problem)).join('; ')}` : '') +
      '<br>Review the table, then press SUBMIT on the page.';
    selected = new Set();
  } catch (e) {
    $('result').className = 'small error';
    $('result').textContent = e.message;
  }
  await checkPage();
}

$('file').addEventListener('change', e => e.target.files[0] && openFile(e.target.files[0]));
const drop = $('drop');
drop.addEventListener('dragover', e => { e.preventDefault(); drop.classList.add('over'); });
drop.addEventListener('dragleave', () => drop.classList.remove('over'));
drop.addEventListener('drop', e => { e.preventDefault(); drop.classList.remove('over'); e.dataTransfer.files[0] && openFile(e.dataTransfer.files[0]); });
$('all').addEventListener('click', e => { e.preventDefault(); receipts.forEach(r => selected.add(r.i)); render(); });
$('none').addEventListener('click', e => { e.preventDefault(); selected.clear(); render(); });
$('fill').addEventListener('click', fill);
$('forget').addEventListener('click', async e => {
  e.preventDefault();
  if (!confirm('Forget which receipts were filled before? Duplicates will no longer be flagged.')) return;
  filled = {}; await chrome.storage.local.set({ filled }); render();
});
for (const id of ['defStore', 'defTin']) $(id).addEventListener('change', () => chrome.storage.local.set({ [id]: $(id).value.trim() }));
chrome.tabs.onActivated.addListener(checkPage);
chrome.tabs.onUpdated.addListener((_, info) => info.status === 'complete' && checkPage());
load();
