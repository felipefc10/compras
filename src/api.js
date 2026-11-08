// Store access: direct from the phone in the Android app (CapacitorHttp bypasses CORS),
// through the dev server's /api/* in a desktop browser.
import { Capacitor } from '@capacitor/core';
import * as stores from '../shared/stores.js';

const native = Capacitor.isNativePlatform();

async function viaDev(path, params) {
  const res = await fetch(`/api/${path}?${new URLSearchParams(params)}`);
  const data = await res.json();
  if (!res.ok) throw new Error(data.error || `Erro ${res.status}`);
  return data;
}

export function searchStore(store, q) {
  return native ? stores.search(store, q) : viaDev('search', { store, q });
}

export function productPrice(url) {
  return native ? stores.price(url) : viaDev('price', { url });
}

export const ONLINE_STORES = Object.keys(stores.STORES);
