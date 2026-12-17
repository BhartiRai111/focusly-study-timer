# Focusly – Study Timer for Focus

A study timer / focus app inspired by "Regain". Built in phases.

## Status
- [x] `web/` – React + Vite + TypeScript: focus timer, Pomodoro, subject tags, stats, streak, history (localStorage).
  The web version counts tab switches during a session (browsers cannot block other apps).
- [x] `android/` – Kotlin + Jetpack Compose: foreground-service timer, Pomodoro, subjects, stats, and real app blocking via an Accessibility Service (**written but not yet compiled or run on a device**).
- [ ] Study rooms (Firebase or Supabase), Google sign-in, Pro subscription.

## Run the web app
```bash
cd web
npm install
npm run dev
```

## Run the Android app
Open the `android/` folder in Android Studio (Ladybug or newer, JDK 17), let Gradle sync, then run on a device.
Unit tests: `./gradlew test`.

On first use: Block tab -> pick apps -> "Open accessibility settings" -> enable Focusly. Then start a focus session;
opening a blocked app sends you to the home screen and shows a "blocked" screen.

Note for Play Store release: Accessibility Service use needs a Permissions Declaration and an in-app disclosure
(the Block tab has a first version of the disclosure text).
