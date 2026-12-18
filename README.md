# Focusly – Study Timer for Focus

A study timer / focus app inspired by "Regain". Built in phases.

## Status
- [x] `web/` – React + Vite + TypeScript: focus timer, Pomodoro, subject tags, stats, streak, history (localStorage).
  The web version counts tab switches during a session (browsers cannot block other apps).
- [x] `android/` – Kotlin + Jetpack Compose: foreground-service timer, Pomodoro, subjects, stats, and real app blocking via an Accessibility Service (**written but not yet compiled or run on a device**).
- [x] `server/` – Node + `ws` study-rooms server (in-memory, max 20 per room) and a Rooms tab in the web app.
- [x] Rooms tab in the Android app (OkHttp WebSocket; **uncompiled**).
- [x] Auto-reconnect with backoff (web + Android) after a dropped connection.
- [x] Optional room password (first member sets it; stored only as a salted scrypt hash in memory).
- [x] Focus sound (generated soft noise), vibrate/ring or beep when a phase ends, adaptive app icon.
- [x] Android: "block everything except allowed apps" mode, opt-in YouTube Shorts blocking (best effort).
- [ ] Google sign-in, Pro subscription, deployment.

## Run the web app
```bash
cd web
npm install
npm run dev
```

## Run the Android app
Open the `android/` folder in Android Studio (Ladybug or newer, JDK 17), let Gradle sync, then run on a device.
Unit tests: `./gradlew test`. Debug APK: `./gradlew assembleDebug` -> `android/app/build/outputs/apk/debug/app-debug.apk`.
GitHub Actions (`.github/workflows/ci.yml`) also builds the APK on every push: Actions tab -> latest run -> Artifacts -> `focusly-debug-apk`.

On first use: Block tab -> pick apps -> "Open accessibility settings" -> enable Focusly. Then start a focus session;
opening a blocked app sends you to the home screen and shows a "blocked" screen.

Note for Play Store release: Accessibility Service use needs a Permissions Declaration and an in-app disclosure
(the Block tab has a first version of the disclosure text).

## Study rooms
```bash
cd server && npm install && npm start      # ws://localhost:8080  (npm test runs the server tests)
cd web && npm run dev                       # set VITE_ROOMS_URL=wss://your-host to point at a deployed server
```
Open the Rooms tab in two browsers, join the same code, and start a focus session in one: the other sees it live.
The server keeps rooms in memory only and has no accounts. The first person to open a room can set a password; later joiners must enter it.
Passwords travel as-is over the socket, so use `wss://` in production. When a room empties (or the server restarts) its password is forgotten.

Android rooms: the Rooms tab has a "Rooms server" field, pre-filled with the hosted server `wss://focusly-rooms.onrender.com`. For a local server use `ws://10.0.2.2:8080` from the emulator. On a real phone use your computer's LAN IP (debug builds allow `ws://`); release builds need `wss://`.

## Deploy the rooms server
The server is one small container (`server/Dockerfile`) that listens on `$PORT` and answers `/health`.

**Render (easiest):** Render dashboard -> New -> Blueprint -> select this repo (uses `render.yaml`).
You get `https://focusly-rooms.onrender.com`; clients use `wss://focusly-rooms.onrender.com`.
The free plan sleeps when idle, so the first join after a pause can take ~30 s, and rooms are lost on restart.

**Any Docker host:**
```bash
docker build -t focusly-rooms server
docker run -p 8080:8080 focusly-rooms
```
Put TLS in front (Caddy, nginx or the platform) so clients can use `wss://`.

**Point the clients at it**
- Web: build with `VITE_ROOMS_URL=wss://your-host npm run build` and host `web/dist` on any static host (Netlify, Vercel, GitHub Pages).
- Android: type the `wss://` address in the Rooms tab's "Rooms server" field, or change the default in `Prefs.roomsUrl`.

## Signed release APK (optional)
Create a keystore once (`keytool -genkeypair -v -keystore focusly.jks -alias focusly -keyalg RSA -keysize 2048 -validity 10000`), then:
```bash
FOCUSLY_KEYSTORE=/path/focusly.jks FOCUSLY_KEYSTORE_PASSWORD=... FOCUSLY_KEY_ALIAS=focusly FOCUSLY_KEY_PASSWORD=... ./gradlew assembleRelease
```
Keep the keystore and passwords private and backed up; never commit them.
