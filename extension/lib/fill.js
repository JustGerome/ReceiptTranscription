// Runs inside the Beneficios page (world: MAIN). Must be self-contained: it is serialized by
// chrome.scripting.executeScript. Fills one table row per receipt, adding rows with "+".
// It never clicks SUBMIT.
export async function fillReceiptsInPage(receipts) {
  const sleep = ms => new Promise(r => setTimeout(r, ms));
  const setter = Object.getOwnPropertyDescriptor(HTMLInputElement.prototype, 'value').set;
  const PH = { amount: 'Amount', si: 'Official receipt no.', date: 'MM/DD/YYYY', establishment: 'Establishment name', tin: 'Establishment TIN' };

  const rows = () => [...document.querySelectorAll('tbody tr')].filter(r => r.querySelector(`input[placeholder="${PH.amount}"]`));
  const inputOf = (row, key) => row.querySelector(`input[placeholder="${PH[key]}"]`);
  const isEmpty = row => [...row.querySelectorAll('input')].every(i => !i.value.trim());
  const plus = () => [...document.querySelectorAll('button')].find(b => b.querySelector('nb-icon[icon="plus-outline"]') && !b.disabled);
  const pageTotal = () => (document.body.innerText.match(/TOTAL RECEIPT AMOUNT:\s*([\d,.]+)/i) || [])[1] || null;

  if (!/FILE RECEIPTS/i.test(document.body.innerText) || !plus()) {
    return { ok: false, error: 'This is not the File Receipts page. Open Enrolled Benefits → your benefit → File Receipts, then try again.' };
  }

  async function type(el, text) {
    el.focus();
    setter.call(el, text);
    el.dispatchEvent(new InputEvent('input', { bubbles: true, data: text, inputType: 'insertText' }));
    el.dispatchEvent(new Event('change', { bubbles: true }));
    el.blur();
    el.dispatchEvent(new FocusEvent('focusout', { bubbles: true }));
    await sleep(80);
  }

  async function emptyRow() {
    const free = rows().find(isEmpty);
    if (free) return free;
    const before = rows().length;
    const b = plus();
    if (!b) return null;
    b.click();
    for (let t = 0; t < 40 && rows().length <= before; t++) await sleep(75);
    return rows().find(isEmpty) || null;
  }

  const results = [];
  for (const r of receipts) {
    const row = await emptyRow();
    if (!row) { results.push({ si: r.si, ok: false, problem: 'could not add a row' }); continue; }
    await type(inputOf(row, 'amount'), r.amount.toFixed(2));
    await type(inputOf(row, 'si'), r.si.slice(0, 50));
    await type(inputOf(row, 'date'), r.date);
    await type(inputOf(row, 'establishment'), (r.establishment || '').slice(0, 50));
    await type(inputOf(row, 'tin'), (r.tin || '').replace(/\D/g, ''));
    await sleep(60);
    const bad = Object.keys(PH).filter(k => {
      const el = inputOf(row, k);
      return !el.value.trim() || el.classList.contains('ng-invalid');
    });
    results.push({ si: r.si, ok: bad.length === 0, problem: bad.length ? 'check ' + bad.join(', ') : '' });
  }
  await sleep(200);
  return { ok: true, results, pageTotal: pageTotal() };
}

// Reads the benefit's balance from the page header ("Balance: 37,582.23").
export function readPageInfo() {
  const text = document.body.innerText;
  const num = re => { const m = text.match(re); return m ? parseFloat(m[1].replace(/,/g, '')) : null; };
  return {
    onReceipts: /FILE RECEIPTS/i.test(text),
    balance: num(/Balance:\s*([\d,]+\.\d{2})/i),
    benefit: (document.querySelector('h1, h2')?.innerText || '').trim().slice(0, 80),
    filledRows: [...document.querySelectorAll('tbody tr input[placeholder="Amount"]')].filter(i => i.value.trim()).length,
  };
}
