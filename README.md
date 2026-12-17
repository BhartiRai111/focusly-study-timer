# Focusly – Study Timer for Focus

A study timer / focus app inspired by "Regain". Built in phases.

## Status
- [x] `web/` – React + Vite + TypeScript: focus timer, Pomodoro, subject tags, stats, streak, history (localStorage).
  The web version counts tab switches during a session (browsers cannot block other apps).
- [ ] `android/` – Kotlin + Compose: real app blocking (Accessibility Service + overlay), foreground service.
- [ ] Study rooms (Firebase or Supabase), Google sign-in, Pro subscription.

## Run the web app
```bash
cd web
npm install
npm run dev
```
