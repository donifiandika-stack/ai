# Mi Unlock & Flash OTG

This repository root is the Android project. Open this folder in AIDE, or use
the updated `BspTools.zip` archive.

The Android source is under `app/src/main/`, including the manifest, Java
activities, and layouts. Keep the project files together so AIDE compiles all
activities referenced by the manifest.

For Gradle builds, copy `private.properties.example` to `private.properties`
and provide the Firebase API key and Xiaomi HMAC key from your trusted local
configuration. `private.properties` is ignored by Git and is not included in
the ZIP.
