# How the app updates itself

This is about the `direct` build. The `store` build has no updater: it
declares no permission to install packages and contains no code for it.

## Checking

The app asks the paired server for the newest version with
`GET /api/v1/app/android/latest?package=dev.tidebox.app`, only if the server
announces `app_updates`:

- when it starts or comes back to the foreground, at most every 6 hours;
- once a day in the background;
- with **Check now** in the settings.

A version is offered when it has this app's id and a higher `versionCode`.
There is one notification per version and a banner in the app. With
**Download updates automatically on Wi-Fi** (on by default) the APK comes in
the background and is installed when the app is not in use and nothing is being
uploaded.

## Checks before installing

The APK goes to the app's private storage, and an interrupted download
resumes. Before installing it the app checks:

- size and SHA-256, against what the server announced;
- the id and the version of the package;
- that its signing certificate is the one of the installed app.

If anything does not match, the file is deleted and the error shown. A
compromised server cannot make the app install an APK signed by somebody else.

## Installing

The app uses a `PackageInstaller` session. The first time Android asks to
allow Tidebox to install apps; the app opens the right page and goes on by
itself afterwards. Android closes the app while installing and does not open
it again; uploads, offline files and backup start again by themselves.

On Android 10 and 11 every update asks for a confirmation. From Android 12 the
session asks to go without one (`USER_ACTION_NOT_REQUIRED`), which Android
grants when **all** of these are true:

1. the user has allowed Tidebox to install apps;
2. the app declares `UPDATE_PACKAGES_WITHOUT_USER_ACTION`;
3. the installed app has a recent enough `targetSdk`: at least 29 on Android
   12, 30 on 13, 31 on 14, 33 on 15, 34 on 16, 35 on 17. This limit rises, so
   `targetSdk` must be kept current;
4. the app is updating itself, or it is the installer or the update owner on
   record.

The app always handles the other case too: if Android wants a confirmation,
its window opens at once when the app is in the foreground, otherwise a
notification asks for it.
