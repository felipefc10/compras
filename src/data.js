// Data layer. Firebase (shared, offline-capable) when configured; otherwise localStorage on this device.
import { initializeApp } from 'firebase/app';
import { initializeAuth, indexedDBLocalPersistence, signInAnonymously, onAuthStateChanged } from 'firebase/auth';
import {
  initializeFirestore, persistentLocalCache, persistentMultipleTabManager,
  doc, collection, getDoc, setDoc, deleteDoc, onSnapshot, writeBatch,
} from 'firebase/firestore';
import { MARKETS, seedItems } from './seed.js';

const cfg = {
  apiKey: import.meta.env.VITE_FIREBASE_API_KEY,
  authDomain: import.meta.env.VITE_FIREBASE_AUTH_DOMAIN,
  projectId: import.meta.env.VITE_FIREBASE_PROJECT_ID,
  appId: import.meta.env.VITE_FIREBASE_APP_ID,
};
export const cloud = Boolean(cfg.apiKey && cfg.projectId);

const LIST_KEY = 'compras:listId';
const LOCAL_KEY = 'compras:local:v1';

const ALPHABET = 'ABCDEFGHJKLMNPQRSTUVWXYZ23456789';
function newCode() {
  const b = crypto.getRandomValues(new Uint8Array(12));
  return [...b].map((x) => ALPHABET[x % ALPHABET.length]).join('');
}
export const formatCode = (c) => (c || '').replace(/(.{4})(?=.)/g, '$1-');
export const parseCode = (s) => (s || '').toUpperCase().replace(/[^A-Z0-9]/g, '');

const defaultMeta = () => ({ name: 'Lista de compras', markets: MARKETS, createdAt: Date.now() });

/* ---------- Local (single device) ---------- */
function localRepo() {
  let state = JSON.parse(localStorage.getItem(LOCAL_KEY) || 'null');
  if (!state) state = { meta: defaultMeta(), items: Object.fromEntries(seedItems().map((i) => [i.id, i])) };
  const subs = new Set();
  const emit = () => {
    localStorage.setItem(LOCAL_KEY, JSON.stringify(state));
    const snap = { meta: state.meta, items: Object.values(state.items) };
    subs.forEach((f) => f(snap));
  };
  return {
    mode: 'local',
    listId: null,
    async ready() { return true; },
    subscribe(f) { subs.add(f); f({ meta: state.meta, items: Object.values(state.items) }); return () => subs.delete(f); },
    async saveItem(item) { state.items[item.id] = { ...item, updatedAt: Date.now() }; emit(); },
    async patchItem(id, patch) { state.items[id] = { ...state.items[id], ...patch, updatedAt: Date.now() }; emit(); },
    async patchMany(patches) { for (const [id, p] of patches) state.items[id] = { ...state.items[id], ...p, updatedAt: Date.now() }; emit(); },
    async deleteItem(id) { delete state.items[id]; emit(); },
    async saveMeta(patch) { state.meta = { ...state.meta, ...patch }; emit(); },
  };
}

/* ---------- Firebase (shared) ---------- */
let fb;
function firebase() {
  if (!fb) {
    const app = initializeApp(cfg);
    const auth = initializeAuth(app, { persistence: indexedDBLocalPersistence });
    const db = initializeFirestore(app, {
      localCache: persistentLocalCache({ tabManager: persistentMultipleTabManager() }),
    });
    const signedIn = new Promise((resolve, reject) => {
      const off = onAuthStateChanged(auth, (u) => {
        if (u) { off(); resolve(u); }
      });
      signInAnonymously(auth).catch(reject);
    });
    fb = { db, signedIn };
  }
  return fb;
}

export const savedListId = () => (cloud ? localStorage.getItem(LIST_KEY) : 'local');

export async function createList() {
  const { db, signedIn } = firebase();
  await signedIn;
  const id = newCode();
  await setDoc(doc(db, 'lists', id), defaultMeta());
  const items = seedItems();
  for (let i = 0; i < items.length; i += 400) {
    const batch = writeBatch(db);
    items.slice(i, i + 400).forEach((it) => batch.set(doc(db, 'lists', id, 'items', it.id), it));
    await batch.commit();
  }
  localStorage.setItem(LIST_KEY, id);
  return id;
}

export async function joinList(code) {
  const { db, signedIn } = firebase();
  await signedIn;
  const id = parseCode(code);
  const snap = await getDoc(doc(db, 'lists', id));
  if (!snap.exists()) throw new Error('Não existe nenhuma lista com este código.');
  localStorage.setItem(LIST_KEY, id);
  return id;
}

export function leaveList() {
  localStorage.removeItem(LIST_KEY);
}

function cloudRepo(listId) {
  const { db, signedIn } = firebase();
  const itemRef = (id) => doc(db, 'lists', listId, 'items', id);
  const strip = (o) => JSON.parse(JSON.stringify(o)); // drop undefined
  return {
    mode: 'cloud',
    listId,
    ready: () => signedIn,
    subscribe(f) {
      let meta = null, items = null, offs = [];
      const push = () => meta && items && f({ meta, items });
      signedIn.then(() => {
        offs.push(onSnapshot(doc(db, 'lists', listId), (s) => { meta = { ...defaultMeta(), ...s.data() }; push(); }));
        offs.push(onSnapshot(collection(db, 'lists', listId, 'items'), { includeMetadataChanges: true }, (s) => {
          items = s.docs.map((d) => ({ ...d.data(), id: d.id }));
          f.pending?.(s.metadata.hasPendingWrites, s.metadata.fromCache);
          push();
        }));
      });
      return () => offs.forEach((o) => o());
    },
    saveItem: (item) => setDoc(itemRef(item.id), strip({ ...item, updatedAt: Date.now() })),
    patchItem: (id, patch) => setDoc(itemRef(id), strip({ ...patch, updatedAt: Date.now() }), { merge: true }),
    async patchMany(patches) {
      const batch = writeBatch(db);
      for (const [id, p] of patches) batch.set(itemRef(id), strip({ ...p, updatedAt: Date.now() }), { merge: true });
      await batch.commit();
    },
    deleteItem: (id) => deleteDoc(itemRef(id)),
    saveMeta: (patch) => setDoc(doc(db, 'lists', listId), strip(patch), { merge: true }),
  };
}

export function openRepo(listId) {
  return cloud ? cloudRepo(listId) : localRepo();
}
