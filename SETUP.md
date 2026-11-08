# Compras — setup and use

A native Android app (Kotlin + Jetpack Compose) for a shared shopping list. Each item knows which
supermarkets sell it, which one you prefer, and which brand you buy in each; prices for Continente,
Pingo Doce and Auchan update by themselves. See [docs/REPORT.html](docs/REPORT.html) for everything that
was set up, with screenshots.

## How it fits together

| Piece | What it does | Cost |
|---|---|---|
| **App** (Kotlin, Compose) | Runs on the phone. Searches the store sites and reads prices directly from the phone. | — |
| **Firebase** project `compras-76b56` | Firestore holds the shared list (region Madrid); anonymous sign-in. Keeps a copy on each phone, so it works offline. | Free *Spark* plan, no card — can't charge |
| **GitHub** private repo `felipefc10/compras` | Runs the tests and builds a signed APK on every push (**Releases**). Checks the stores every morning and emails you if one changes its site. | Free |

## Install on the phone

1. On the phone, open <https://github.com/felipefc10/compras/releases> (signed in to GitHub).
2. Download **Compras.apk** from the newest release and open it. Allow "install unknown apps" for your browser if Android asks.
3. Updates: download the newer APK and open it — it installs over the old one and keeps everything.

## Share the list

- The list was created on the test emulator and already holds your Keep items. Its code is in **Definições** (⚙).
- On each phone: **Já existe uma lista** → type the code. Anyone with the code can edit, so share it only with people you trust.
- To start a fresh list instead, use **Criar lista**.

## Using it

- **Onde estás?** — pick the market you're in: you see only what can be bought there. Items with no market show everywhere; items preferred elsewhere sit at the bottom.
- Tap an item for markets, the ★ preferred one, note and quantity. Per market:
  - **Marca certa** — search the store and tick the exact product(s) you buy, or
  - **O mais barato** — a search term plus words to require (or `-word` to exclude); it takes the cheapest per kg/L each day.
  - Mercadona, Intermarché, Wells and markets you add: type the price by hand.
- Tick items into **No carrinho**, then **Terminar compras**. Type a name again later and its brands and markets come back.

## Development (this PC)

Installed in `%LOCALAPPDATA%`: JDK 21 (`Programs\jdk-21.0.13+9`) and the Android SDK (`Android\Sdk`), plus an
emulator **Fold** (Pixel 9 Pro Fold profile: 1080×2424 cover, 2076×2152 inner screen).

```bash
./gradlew testDebugUnitTest
```
```bash
./gradlew installDebug
```
```bash
emulator -avd Fold
```

Fold/unfold the emulator with `adb emu fold` / `adb emu unfold`.

The APK signing key is backed up in `signing/` (git-ignored) and stored as GitHub secrets. Keep a copy
somewhere safe: without it, new versions can't install over the old one.
