// Runs inside the Beneficios page (world: MAIN). Must be self-contained: it is serialized by
// chrome.scripting.executeScript. Fills one table row per receipt, adding rows with "+".
// The table shows 10 rows per page (Angular Material paginator), so new rows are found on
// the last page. Receipts already in the table are skipped, so a second run resumes.
// It never clicks SUBMIT.
export async function fillReceiptsInPage(receipts) {
  const sleep = ms => new Promise(r => setTimeout(r, ms));
  const setter = Object.getOwnPropertyDescriptor(HTMLInputElement.prototype, 'value').set;
  const PH = { amount: 'Amount', si: 'Official receipt no.', date: 'MM/DD/YYYY', establishment: 'Establishment name', tin: 'Establishment TIN' };

  const rows = () => [...document.querySelectorAll('tbody tr')].filter(r => r.querySelector(`input[placeholder="${PH.amount}"]`));
  const inputOf = (row, key) => row.querySelector(`input[placeholder="${PH[key]}"]`);
  const isEmpty = row => [...row.querySelectorAll('input')].every(i => !i.value.trim());
  const plus = () => [...document.querySelectorAll('button')].find(b => b.querySelector('nb-icon[icon="plus-outline"]') && !b.disabled);
  const removeBtn = row => [...row.querySelectorAll('button')].find(b => b.querySelector('nb-icon[icon="close-outline"]'));
  const pageTotal = () => (document.body.innerText.match(/TOTAL RECEIPT AMOUNT:\s*([\d,.]+)/i) || [])[1] || null;
  const pagerBtn = label => document.querySelector(`button[aria-label="${label}"]`);
  // "11 – 20 of 28"
  const range = () => {
    const m = (document.querySelector('.paginator-container, mat-paginator')?.innerText || '').match(/(\d+)\s*[–-]\s*(\d+)\s*of\s*(\d+)/);
    return m ? { from: +m[1], to: +m[2], of: +m[3], key: m[0] } : { from: 1, to: rows().length, of: rows().length, key: 'n' + rows().length };
  };
  async function waitFor(cond, ms = 3000) {
    for (let t = 0; t < ms; t += 50) { if (cond()) return true; await sleep(50); }
    return cond();
  }
  async function go(label) {
    const b = pagerBtn(label);
    if (!b || b.disabled) return false;
    const before = range().key;
    b.click();
    await waitFor(() => range().key !== before);
    await sleep(30);
    return true;
  }

  if (!/FILE RECEIPTS/i.test(document.body.innerText) || !plus()) {
    return { ok: false, error: 'This is not the File Receipts page. Open Enrolled Benefits → your benefit → File Receipts, then try again.' };
  }

  // Waits until the table has stopped redrawing (no DOM changes for `quiet` ms).
  async function settle(quiet = 200, max = 2500) {
    const body = document.querySelector('tbody') || document.body;
    let last = performance.now();
    const mo = new MutationObserver(() => { last = performance.now(); });
    mo.observe(body, { childList: true, subtree: true });
    const start = performance.now();
    while (performance.now() - last < quiet && performance.now() - start < max) await sleep(40);
    mo.disconnect();
  }

  // Does the field already hold this value? (the page reformats amounts and TINs)
  const same = (key, have, want) => {
    if (key === 'amount') return Math.abs(parseFloat(have.replace(/,/g, '')) - parseFloat(want)) < 0.005;
    if (key === 'tin') return have.replace(/\D/g, '') === want.replace(/\D/g, '');
    return have.trim() === want.trim();
  };

  async function type(el, text) {
    el.focus();
    // clear first: the table reuses rows between pages, so old text may already be showing
    setter.call(el, '');
    el.dispatchEvent(new InputEvent('input', { bubbles: true, inputType: 'deleteContentBackward' }));
    setter.call(el, text);
    el.dispatchEvent(new InputEvent('input', { bubbles: true, data: text, inputType: 'insertText' }));
    el.dispatchEvent(new Event('change', { bubbles: true }));
    el.blur();
    el.dispatchEvent(new FocusEvent('focusout', { bubbles: true }));
    await sleep(40);
  }

  // Visits every page from the first; calls fn on each page's rows.
  async function eachPage(fn) {
    while (await go('First page')) { /* back to page 1 */ }
    for (let guard = 0; guard < 200; guard++) {
      if (await fn(rows()) === 'stop') return;
      if (!(await go('Next page'))) return;
    }
  }

  // An empty row on the last page, adding one with "+" if needed.
  async function emptyRow() {
    while (await go('Last page')) { /* to the end */ }
    let free = rows().find(isEmpty);
    if (free) return free;
    const before = range().of;
    plus()?.click();
    await waitFor(() => range().of > before || rows().some(isEmpty));
    while (await go('Last page')) { /* the new row is at the end */ }
    await waitFor(() => rows().some(isEmpty), 1500);
    return rows().find(isEmpty) || null;
  }

  // Removes rows that are completely blank (left over from an earlier run; they would block SUBMIT)
  async function removeBlankRows() {
    let removed = 0;
    for (let pass = 0; pass < 300; pass++) {
      let found = false;
      await eachPage(async rs => {
        const blank = rs.find(isEmpty);
        if (!blank) return;
        const before = range().of;
        removeBtn(blank)?.click();
        await waitFor(() => range().of < before);
        removed++; found = true;
        return 'stop';
      });
      if (!found) break;
    }
    return removed;
  }

  // 1. Clear blank rows, and note what is already in the table (a second run resumes)
  let removed = await removeBlankRows();
  const already = new Set();
  await eachPage(rs => { rs.forEach(r => { const v = inputOf(r, 'si')?.value.trim(); if (v) already.add(v); }); });

  // 2. Fill
  const results = [];
  let stopped = null;
  for (const r of receipts) {
    if (stopped) { results.push({ si: r.si, ok: false, problem: 'not filled: ' + stopped }); continue; }
    if (already.has(r.si)) { results.push({ si: r.si, ok: true, skipped: true }); continue; }
    let row = await emptyRow();
    if (!row) { stopped = 'the page did not add a new row'; results.push({ si: r.si, ok: false, problem: stopped }); continue; }
    // the table redraws a moment after a row is added: wait, then find the row again before each field
    await settle();
    while (await go('Last page')) { /* a redraw may have gone back to page 1 */ }
    const idx = rows().findIndex(isEmpty);
    if (idx < 0) { stopped = 'the new row disappeared'; results.push({ si: r.si, ok: false, problem: stopped }); continue; }
    const want = {
      amount: r.amount.toFixed(2), si: r.si.slice(0, 50), date: r.date,
      establishment: (r.establishment || '').slice(0, 50), tin: (r.tin || '').replace(/\D/g, ''),
    };
    let bad = [];
    for (let attempt = 0; attempt < 3; attempt++) {
      for (const k of Object.keys(PH)) {
        const el = rows()[idx] && inputOf(rows()[idx], k);
        if (el && (!same(k, el.value, want[k]) || (want[k] && el.classList.contains('ng-invalid')))) await type(el, want[k]);
      }
      await settle(150, 1500);
      row = rows()[idx];
      bad = Object.keys(PH).filter(k => {
        const el = row && inputOf(row, k);
        return !el || !same(k, el.value, want[k]) || (want[k] && el.classList.contains('ng-invalid'));
      });
      if (!bad.length) break;
    }
    already.add(r.si);
    const names = { amount: 'amount', si: 'O.R. number', date: 'date (Beneficios only accepts today or earlier)', establishment: 'establishment', tin: 'TIN' };
    results.push({ si: r.si, ok: bad.length === 0, problem: bad.length ? 'Beneficios did not accept the ' + bad.map(k => names[k]).join(', ') : '' });
    if (typeof window !== 'undefined') window.__receiptFillerProgress = { done: results.length, of: receipts.length };
  }

  // 3. Any blank row left at the end
  removed += await removeBlankRows();
  while (await go('Last page')) { /* show the end of the list */ }
  await sleep(150);
  return { ok: true, results, removedBlank: removed, rowsInTable: range().of, pageTotal: pageTotal() };
}

// Reads the benefit's balance from the page header ("Balance: 37,582.23").
export function readPageInfo() {
  const text = document.body.innerText;
  const num = re => { const m = text.match(re); return m ? parseFloat(m[1].replace(/,/g, '')) : null; };
  const m = (document.querySelector('.paginator-container, mat-paginator')?.innerText || '').match(/of\s*(\d+)/);
  return {
    onReceipts: /FILE RECEIPTS/i.test(text),
    balance: num(/Balance:\s*([\d,]+\.\d{2})/i),
    benefit: (document.querySelector('h1, h2')?.innerText || '').trim().slice(0, 80),
    filledRows: m ? +m[1] : [...document.querySelectorAll('tbody tr input[placeholder="Amount"]')].filter(i => i.value.trim()).length,
  };
}
