# Photos keep their location

Android hides the place where a photo or a video was taken from apps without
the `ACCESS_MEDIA_LOCATION` permission: it sets those bytes to zero, so the
file that arrives on the server has a GPS block with nothing in it. The option
**Keep the location of photos** (Settings, on by default) avoids that. The code is in
`upload/MediaLocation.kt`.

- The first time you upload a photo or a video, the app explains why it needs
  the permission and asks for it, together with the access to photos and
  videos: from Android 14 the system refuses it on its own without showing a
  window. If you say no, the upload goes on, and a note says
  once that the location will be missing.
- Photos from the gallery or the system's file picker are read with
  `MediaStore.setRequireOriginal()`. If the original cannot be opened, the
  normal file is read: an upload never fails because of this.
- The app uses the file picker (`ACTION_OPEN_DOCUMENT`), not the photo picker,
  which removes the location.
- For content that comes from another app, the bytes are the ones that app
  gives.
- The camera backup always reads the original when the permission is there,
  whatever the option says.

The app never re-encodes or changes a file: no conversion of HEIC to JPEG, no
removal of EXIF, no transcoding of videos.
