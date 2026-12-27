# Contributing

Reports, ideas, translations and code are welcome.

- **A problem or an idea**: open an
  [issue](https://github.com/tidebox/tidebox-android/issues). Say which phone
  and Android version, which version of the app and of the server, and what
  you did. Remove addresses and names you do not want to be public.
- **A security problem**: do not open an issue. Report it privately from the
  *Security* tab of the repository.
- **Code**: for anything bigger than a small fix, open an issue first, so
  that nobody works for nothing.

## Rules of the code

- Every text in English **and** Italian: `res/values` and `res/values-it`.
- A feature that needs something from the server is shown only when the
  server says it has it (`Feature` in `core/`, `features` in
  `docs/mobile-api.md` of the server). An older server must never make the app
  fail.
- Files are uploaded as they are: nothing re-encodes them or removes their
  metadata ([docs/photo-location.md](docs/photo-location.md)).
- The app works without Google Play Services and without any server except the
  user's own. The map is the one exception.
- The updater stays in `app/src/direct`; the `store` build must not be able to
  install packages.
- A new library needs a free license and a line in `ui/settings/Licenses.kt`.
- Changes that people notice get a line in `CHANGELOG.md`, in both languages.
- `./gradlew assembleDebug lint` must pass.

Contributions are accepted under the license of the project,
`AGPL-3.0-or-later`.
