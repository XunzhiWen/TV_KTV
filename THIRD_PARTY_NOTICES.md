# Third-Party Notices

TVLyricStage incorporates or depends on the following open-source components and public APIs:

1. **scrcpy (`scrcpy-server.jar` v5.0.1)** — Copyright (C) Genymobile / Romain Vimont
   - Bundled in `app/src/main/assets/scrcpy-server.jar` for wireless-ADB audio forwarding.
   - License: Apache License 2.0 (https://github.com/Genymobile/scrcpy/blob/master/LICENSE)

2. **libadb-android** — Copyright (C) Muntashir Al-Islam
   - Android wireless ADB client library (`com.github.MuntashirAkon:libadb-android`).
   - Dual-licensed under GPL-3.0-or-later OR Apache License 2.0 (used under Apache-2.0; note upstream mentions an LGPL transitive dependency via `spake2-java`).
   - Repository: https://github.com/MuntashirAkon/libadb-android

3. **sun-security-android** — Copyright (C) Muntashir Al-Islam
   - Used for generating local self-signed X.509 certificates for ADB pairing.
   - Repository: https://github.com/MuntashirAkon/sun-security-android

4. **Conscrypt** — Copyright (C) The Android Open Source Project / Google
   - TLS 1.3 security provider (`org.conscrypt:conscrypt-android`).
   - License: Apache License 2.0 (https://github.com/google/conscrypt/blob/master/LICENSE)

5. **OkHttp** — Copyright (C) Square, Inc.
   - HTTP client (`com.squareup.okhttp3:okhttp`).
   - License: Apache License 2.0 (https://github.com/square/okhttp/blob/master/LICENSE.txt)

6. **Coil** — Copyright (C) Coil Contributors
   - Compose image loading (`io.coil-kt:coil-compose`).
   - License: Apache License 2.0 (https://github.com/coil-kt/coil/blob/main/LICENSE.txt)

7. **AndroidX & Jetpack Compose** — Copyright (C) The Android Open Source Project
   - License: Apache License 2.0

8. **LRCLIB** — Public community synced-lyrics lookup fallback (`https://lrclib.net`).
