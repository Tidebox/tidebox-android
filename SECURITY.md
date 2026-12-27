# Security

## Report a problem

Please do not open an issue. Use
[Report a vulnerability](https://github.com/tidebox/tidebox-android/security/advisories/new)
in the *Security* tab: only the maintainers can read it. Say which version of
the app you have, what someone could do and how to see it happen. English or
Italian.

If the problem is in the server, report it
[there](https://github.com/tidebox/tidebox/security/advisories/new).

Fixes go into the next release. There is no separate branch for older versions,
so the version to use is always the latest one.

## Check that an APK is ours

Every release is signed with the same key. Its certificate has this SHA-256:

```
da9e61bed50c1670b7293fe5227fe686dcd33407ccf21a3c5a0a561692e0d837
```

```sh
apksigner verify --print-certs tidebox-<version>.apk
```

Android checks it as well: it refuses an update signed with another key. To go
further, build the release again and compare it with ours
([how](README.md#checking-a-release)).
