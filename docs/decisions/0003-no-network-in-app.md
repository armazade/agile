# No network in the app

- MapLibre declares INTERNET, ACCESS_NETWORK_STATE and ACCESS_WIFI_STATE; the app
  manifest removes all three. `scripts/check-apk.sh` checks the built APK.
- Without ACCESS_NETWORK_STATE, MapLibre's connectivity query would throw, so the
  app calls `MapLibre.setConnected(false)` right after `getInstance`.
- OkHttp stays in the APK because MapLibre links against it. It cannot open a
  connection without the permission.
- OpenGL build of MapLibre, not the default one, which requires Vulkan.
- gson and listenablefuture are written by Google but are plain libraries from
  Maven Central, pulled in by MapLibre and AndroidX. No Google services code.
