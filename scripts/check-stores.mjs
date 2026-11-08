// Live check that each supported store still returns products with prices.
// Runs daily on GitHub; a failure means a store changed its site and the parser needs updating.
import { search, price } from '../shared/stores.js';

let failed = false;
for (const store of ['continente', 'pingodoce', 'auchan']) {
  try {
    const results = await search(store, 'leite meio gordo');
    if (results.length < 3) throw new Error(`only ${results.length} results`);
    const bad = results.filter((p) => !(p.price > 0) || !p.url);
    if (bad.length) throw new Error(`${bad.length} results without price/link`);
    const live = await price(results[0].url);
    if (!(live.price > 0)) throw new Error('product page has no price');
    console.log(`ok  ${store}: ${results.length} results, "${results[0].name}" ${live.price} €`);
  } catch (e) {
    failed = true;
    console.error(`FAIL ${store}: ${e.message}`);
  }
}
process.exit(failed ? 1 : 0);
