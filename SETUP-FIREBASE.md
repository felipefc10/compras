# Setting up Compras with your own Firebase

**For the person:** ask your AI assistant (for example Claude) to "follow SETUP-FIREBASE.md in
github.com/felipefc10/compras and set up the Compras app for me". It will need you to sign in to Google in your
browser and to tap a few things on your phone. It takes about 15 minutes and costs nothing.

**For the assistant:** this page is written for you. Follow it in order and check each step before going on.
The person owns everything you create: their Google account, their Firebase project, their data. Let them sign
in themselves (never type their password), and let them accept Google's terms when Google asks. Explain what
you are doing in plain words as you go; they may not be technical.

## What this sets up

Compras is an Android shopping list shared between phones. The app has no server of its own: each household
keeps its lists in a **Firebase project of its own**, on Google's free *Spark* plan (no card, it can't charge).
The phone gets that project's settings once, from an **invite**: one line of text that starts with `COMPRAS:`.
Everything else (stores, prices, receipts) runs on the phone.

You will:

1. Install the app on the phone.
2. Create a Firebase project with Anonymous sign-in, a Firestore database and the app registered in it.
3. Publish the database rules.
4. Make the invite and give it to the phone.
5. Create the list in the app, and invite the rest of the household.

You need: a Google account, the Android phone, and a computer with a browser. A shell (PowerShell, Terminal) is
useful for step 4; the Firebase CLI is optional.

## 1. Install the app

On the phone, open **https://github.com/felipefc10/compras/releases/latest/download/Compras.apk** in the
browser, download it and open it. Android asks to allow installing apps from the browser: allow it, then
install. If Play Protect warns about an unknown developer, choose to install anyway (the app is not in the Play
Store). Open Compras: it shows **Recebi um convite** and **Ainda não tenho base de dados**. Leave it there.

Updates come later from inside the app (Definições → Procurar atualização), from the same GitHub releases.

## 2. Create the Firebase project

Use the Firebase console at **https://console.firebase.google.com**, signed in with the person's Google account.

1. **Create a project.** Any name (for example "Compras"). Google Analytics and Gemini are not needed: turn them
   off. The person accepts the Firebase terms if asked. Stay on the free Spark plan; never upgrade.
2. **Authentication** (left menu, under Build or Security) → **Get started** → tab **Sign-in method** →
   **Anonymous** → switch **Enable** on → **Save**.
   - **Do not enable Google sign-in.** Google allows a given app and signing key in only one Google Cloud
     project, and the app's key is already registered in its developer's project: adding it to another
     fails with *"Oauth client already exists in a different project"*. The app works fully without it: each
     list is protected by its 12-character code.
3. **Firestore Database** → **Create database** → **Standard edition** → Next → **Location**: the region closest
   to the person (for Portugal and Spain: `europe-southwest1 (Madrid)`; it can't be changed later) → Next →
   **Start in production mode** → Next → **Create**. Skip scheduled backups (they need a paid plan).
4. **Register the Android app:** Project Overview (home) → **Add app** → Android icon → package name
   **`pt.felipe.compras`** (exactly) → nickname "Compras" → leave the SHA-1 empty → **Register app**. On the next
   screen **download `google-services.json`**, then skip the remaining steps (SDK, gradle): the app needs
   none of them. You can download the file again later from ⚙ Project settings → General → Your apps.

With the Firebase CLI instead (`npx -y firebase-tools@13`, after `firebase login`), steps 1 and 4 are
`projects:create <id>` and `apps:create ANDROID Compras --package-name pt.felipe.compras --project <id>`, and
`apps:sdkconfig ANDROID <appId> --project <id> > google-services.json` prints the file. Authentication and the
database's first creation still need the console: a new project's Firestore API is only switched on there.

## 3. Publish the database rules

The rules decide who may read and write. Take **https://github.com/felipefc10/compras/blob/main/firestore.rules**
and replace both `OWNER_EMAIL` with **`anyone`** (no other change). That lets any phone holding this project's
settings create lists; the settings exist only on the person's phones and the phones they invite, and nobody
can list or open a list without its code.

- **Console:** Firestore Database → **Rules** tab → replace everything with the edited file → **Publish**.
- **CLI:** in a folder with the edited `firestore.rules` and a `firebase.json` containing
  `{ "firestore": { "rules": "firestore.rules" } }`, run `firebase deploy --only firestore:rules --project <id>`.

Check: the Rules tab shows the new rules, with `'anyone' == 'anyone'` near the top of `owner()`.

## 4. Make the invite

The invite is `COMPRAS:` followed by this JSON in **base64url** (the URL-safe alphabet `-` `_`, `=` padding
optional), all on one line:

```json
{"firebase":{"projectId":"<project_id>","appId":"<mobilesdk_app_id>","apiKey":"<current_key>"}}
```

The three values come from `google-services.json`: `project_info.project_id`,
`client[0].client_info.mobilesdk_app_id` (starts with `1:`) and `client[0].api_key[0].current_key` (starts with
`AIza`). They are not secret (Google: Firebase API keys are "public by design"), but they are this household's,
so don't post them publicly. Leave out `webClientId`: Google sign-in is off (step 2).

Python (any OS), run in the folder with `google-services.json`:

```bash
python -c "import json,base64;g=json.load(open('google-services.json'));c=g['client'][0];d={'firebase':{'projectId':g['project_info']['project_id'],'appId':c['client_info']['mobilesdk_app_id'],'apiKey':c['api_key'][0]['current_key']}};print('COMPRAS:'+base64.urlsafe_b64encode(json.dumps(d).encode()).decode().rstrip('='))"
```

PowerShell (Windows, no install needed):

```powershell
$g = Get-Content google-services.json -Raw | ConvertFrom-Json; $c = $g.client[0]
$j = @{ firebase = @{ projectId = $g.project_info.project_id; appId = $c.client_info.mobilesdk_app_id; apiKey = $c.api_key[0].current_key } } | ConvertTo-Json -Compress
'COMPRAS:' + ([Convert]::ToBase64String([Text.Encoding]::UTF8.GetBytes($j)).TrimEnd('=').Replace('+','-').Replace('/','_'))
```

Check before using it: decode the part after `COMPRAS:` and confirm the three values match the file.

**Get it onto the phone**, whichever is easiest for the person:

- **Paste:** send the line to themselves (e-mail, a note, a chat with themselves), copy it on the phone, and in
  Compras paste it in the field under **Recebi um convite** → **Ligar**. A whole message containing the line
  is fine; the app finds it.
- **QR code:** show the line as a QR code on the computer screen and tap **Ler código QR** in the app. Make the
  code locally, for example `pip install qrcode` then
  `python -c "import qrcode; qrcode.make('COMPRAS:…').save('invite.png')"` and open `invite.png` full screen.
  Don't paste the invite into a QR website.

## 5. Create the list and invite the household

1. After **Ligar**, the app shows **Primeiro telemóvel → Criar lista**. Tap it: the list opens with common items
   to start with. (If it says *PERMISSION_DENIED*, the rules from step 3 are not published, or still contain
   `OWNER_EMAIL`.)
2. **Other phones:** install the app (step 1). On the first phone, open **Definições (⚙) → Convidar outro
   telemóvel**: the other phone scans that QR code with **Ler código QR**, or receives the invite with
   **Enviar convite** and pastes it. That invite also carries the list, so the other phone opens it directly.
   Anyone with the invite can open the list: send it only to people the person trusts.
3. **Check:** add an item on one phone; it appears on the other within seconds. Definições shows
   *Sincronizado.* and *Projeto Firebase: <project_id>*.

## Good to know

- **Free limits.** The Spark plan allows 50,000 document reads and 20,000 writes a day and 1 GiB stored. A
  household's list stays far below that. If a limit is ever reached, the app keeps working on the phone and
  syncs the next day; it never charges.
- **Privacy.** The lists live only in the person's project. The app's developer has no access to it. Receipt
  photos stay on the phone.
- **Changing project.** Definições → **Ligar a outra base de dados** restarts the app at the setup screen; the
  lists stay in the old project.
- **Troubleshooting.**
  - *"Isto não é um convite da Compras"*: the invite is cut or changed. Copy the whole line again.
  - The list never loads, or *PERMISSION_DENIED* on start: check step 2.2 (Anonymous enabled) and step 3 (rules
    published).
  - *Cloud Firestore API has not been used in project* (CLI): create the database in the console first (step 2.3).
- **Building your own copy** instead of using the published app: put your `google-services.json` in `app/` and
  the build starts with that project (see `app/build.gradle.kts`). With your own signing key, Google sign-in
  works in your project too; then deploy the rules with your Google address in place of `OWNER_EMAIL`.
