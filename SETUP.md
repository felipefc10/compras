# Compras — setup

A shared shopping list for Android. Items know which supermarkets sell them, which one you prefer,
and which brand you buy in each; prices for Continente, Pingo Doce and Auchan update by themselves.

## How it fits together

| Piece | What it does | Cost |
|---|---|---|
| **App** (React + Capacitor) | The Android app. Talks to the supermarket sites directly from the phone. | — |
| **Firebase** (Firestore + anonymous sign-in) | Holds the shared list; keeps a copy on each phone so it works offline. | Free *Spark* plan, no card |
| **GitHub** (private repo `felipefc10/compras`) | Builds a signed APK on every push and publishes it under **Releases**. Checks the stores every morning. | Free |

## 1. Firebase (one time, ~5 min)

1. Go to <https://console.firebase.google.com> → **Create a project** → name it `compras` → turn **off** Google Analytics.
2. On the project page click the **Web** icon (`</>`) → nickname `compras` → **Register app**. Copy the `firebaseConfig` values (`apiKey`, `authDomain`, `projectId`, `appId`).
3. **Build → Authentication → Get started → Sign-in method → Anonymous → Enable.**
4. **Build → Firestore Database → Create database** → location `eur3 (europe-west)` → **Start in production mode**.
5. In Firestore → **Rules**, paste the contents of [`firestore.rules`](firestore.rules) and **Publish**.

Stay on the Spark plan: it can never charge you — it stops at the free quota, which a family list won't reach.

Then save the four values as repo secrets (or give them to Claude):

```bash
gh secret set VITE_FIREBASE_API_KEY
```
```bash
gh secret set VITE_FIREBASE_AUTH_DOMAIN
```
```bash
gh secret set VITE_FIREBASE_PROJECT_ID
```
```bash
gh secret set VITE_FIREBASE_APP_ID
```

For local development put the same values in `.env.local` (git-ignored):

```
VITE_FIREBASE_API_KEY=...
VITE_FIREBASE_AUTH_DOMAIN=...
VITE_FIREBASE_PROJECT_ID=...
VITE_FIREBASE_APP_ID=...
```

Without these the app still works, but keeps the list only on that device.

## 2. Install on the phone

1. On the phone, open <https://github.com/felipefc10/compras/releases> (signed in to GitHub).
2. Download **Compras.apk** from the newest release and open it. Allow "install unknown apps" for your browser when Android asks.
3. Updates: download the newer APK and open it — it installs over the old one and keeps your data.

## 3. Share the list

- First phone: **Criar lista**. It comes pre-filled with the items from the Keep note.
- **Definições** shows the list code (`XXXX-XXXX-XXXX`).
- Other phone: **Entrar com código** and type it. Anyone with the code can edit the list, so share it only with people you trust.

## Using it

- **Onde estás?** — pick the market you're in: you see only what can be bought there. Items with no market show everywhere; items you prefer to buy elsewhere sit at the bottom.
- Tap an item to set its markets, the ★ preferred one, a note, quantity, and per market:
  - **Marca certa** — search the store and tick the exact product(s) you buy, or
  - **O mais barato** — a search term (plus words to require, or `-word` to exclude); every day it takes the cheapest per kg/L.
  - For Mercadona, Intermarché, Wells and markets you add, type the price by hand.
- Tick items into **No carrinho**, then **Terminar compras**. Items leave the list but keep everything; type the name again later and your brands and markets come back.

## Development

```bash
npm install
```
```bash
npm run dev
```
```bash
npm test
```
```bash
npm run check-stores
```

`npm run dev` serves the app at <http://localhost:5173>; in the browser, store searches go through the dev server.
Pushing to `main` runs the tests and builds a new APK release.

The APK signing key is backed up in `signing/` (git-ignored). Keep a copy somewhere safe: without it,
new versions can't install over the old one.
