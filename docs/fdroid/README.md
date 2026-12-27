# F-Droid recipe

`dev.tidebox.app.yml` tells F-Droid how to build Tidebox. The file that counts
is the one in [fdroiddata](https://gitlab.com/fdroid/fdroiddata), as
`metadata/dev.tidebox.app.yml`; this is our copy, to prepare and review it.
The texts and images of the store page are not here: F-Droid reads them from
`fastlane/metadata/android/` in the tagged commit
([about the images](../store-images.md)).

F-Droid builds the `store` APK from the tag, compares it with the
`tidebox-<version>-store.apk` of our GitHub release and, if they are the same
apart from the signature, publishes ours. `AllowedAPKSigningKeys` is the
SHA-256 of our certificate:

```sh
apksigner verify --print-certs tidebox-1.7.0-store.apk | grep SHA-256
```

## What to fill in

The first time:

- `commit`: the full hash of the tagged commit,
  `git rev-parse 'v1.7.0^{commit}'`. F-Droid does not want a tag here.
- An `AuthorEmail` or another contact, if we want to publish one: reviewers ask
  for a way to reach the author.
- Remove the comments, then run `fdroid rewritemeta dev.tidebox.app`.

At each release:

1. Before the tag, write `fastlane/metadata/android/<language>/changelogs/<versionCode>.txt`
   in both languages, at most 500 characters.
2. The tag `v<version>` goes on the commit whose `version.properties` has that
   version, and the GitHub release has `tidebox-<version>-store.apk`.
3. As long as the app is not on F-Droid, update `versionName`, `versionCode`,
   `commit`, `CurrentVersion` and `CurrentVersionCode` here. They want only the
   latest version in a new recipe.

Once the app is accepted, F-Droid finds new tags by itself, reads the version
from `version.properties` and adds the build. The recipe changes, there and
here, only when the way to build the app changes.

## How to try it

The repository must be public and the tag must exist. To try the build before
there is a release to compare with, take `Binaries` out.

On GitLab: fork fdroiddata, add the file in a new branch and look at the
pipeline. It checks the format and builds the app like the real build machine.

On a Linux computer with Docker, with fdroiddata and fdroidserver cloned in the
home folder and the file in `~/fdroiddata/metadata/`:

```sh
sudo docker run --pull=always --rm -itu vagrant --entrypoint /bin/bash \
  -v ~/fdroiddata:/build:z \
  -v ~/fdroidserver:/home/vagrant/fdroidserver:Z \
  registry.gitlab.com/fdroid/fdroidserver:buildserver-trixie
```

and in the container:

```sh
. /etc/profile
export PATH="$fdroidserver:$PATH" PYTHONPATH="$fdroidserver"
export serverwebroot=/build
cd /build
fdroid readmeta
fdroid rewritemeta dev.tidebox.app
fdroid lint dev.tidebox.app
fdroid build dev.tidebox.app
```

The full guide is
[Submitting to F-Droid](https://f-droid.org/docs/Inclusion_How-To/).

## Why it is written this way

- **No `sudo` for the JDK**: the build machine uses JDK 21 (Debian 13). The
  release must be built with 21 too, because another JDK can give a different
  APK. If F-Droid moves to a newer one, add the lines that install 21 or move
  with them.
- **No NDK**: the app has no native code of its own, but some libraries bring
  theirs. With an NDK in the Android SDK the Android plugin strips them, without
  one it leaves them as they are, and F-Droid has none. The machine that makes
  the release must not have one either.
- **`UpdateCheckData`**: the version is in `version.properties`, where F-Droid
  would not look.
- **`TetheredNet`**: F-Droid marks this way the apps that load maps from
  OpenStreetMap's servers with no setting to change them. The Tidebox server is
  not a reason for it, because each person types the address of their own.
