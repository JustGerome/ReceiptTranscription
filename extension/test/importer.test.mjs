// node extension/test/importer.test.mjs <file>...  — prints what the extension would load
import { readFile } from 'node:fs/promises';
import { importFile } from '../lib/importer.js';
let failed = 0;
for (const f of process.argv.slice(2)) {
  try {
    const r = await importFile(f, new Uint8Array(await readFile(f)));
    const total = r.reduce((a, x) => a + x.amount, 0);
    console.log(`${f.split(/[\\/]/).pop()}: ${r.length} receipts, total ${total.toFixed(2)}`);
    console.log('  first:', JSON.stringify(r[0]), '\n  last: ', JSON.stringify(r[r.length - 1]));
  } catch (e) { failed++; console.log(f, 'ERROR', e.message); }
}
process.exit(failed ? 1 : 0);
