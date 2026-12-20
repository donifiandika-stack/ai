# BspTools Android project

The app's Firebase API key and Xiaomi unlock HMAC key are read from
`private.properties` at build time and are not included in Git.

For a fresh checkout, copy `private.properties.example` to
`private.properties` and set both values from your trusted local configuration
before building. Keep `private.properties` private; it is ignored by Git.
