import { defineConfig } from 'vite';
import react from '@vitejs/plugin-react';
import { search, price } from './shared/stores.js';

// In the browser (dev only) the store sites block cross-origin requests, so the dev
// server answers /api/* itself. The Android app calls the stores directly.
function storeApi() {
  return {
    name: 'store-api',
    configureServer(server) {
      server.middlewares.use(async (req, res, next) => {
        if (!req.url.startsWith('/api/')) return next();
        const u = new URL(req.url, 'http://x');
        res.setHeader('Content-Type', 'application/json');
        try {
          let out;
          if (u.pathname === '/api/search') out = await search(u.searchParams.get('store'), u.searchParams.get('q') || '');
          else if (u.pathname === '/api/price') out = await price(u.searchParams.get('url'));
          else { res.statusCode = 404; return res.end('{}'); }
          res.end(JSON.stringify(out));
        } catch (e) {
          res.statusCode = 502;
          res.end(JSON.stringify({ error: e.message }));
        }
      });
    },
  };
}

export default defineConfig({
  plugins: [react(), storeApi()],
  base: './',
  server: { host: true, port: 5173 },
});
