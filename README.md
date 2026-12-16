# CastPocket

Telefonun kendisinden Twitch, YouTube, Kick veya özel RTMP sunucusuna kamera ve ekran yayını yapan Android uygulaması.

- Dil: Kotlin, minSdk 29 (Android 10), targetSdk 37 (Android 17)
- Derleme: `./gradlew assembleDebug` (Android SDK ve JDK 17+ gerekir). GitHub Actions her push'ta APK üretir.

## Güncellemeler
Uygulama açılışta bu deponun en son sürümünü (etiket `build-<sürüm kodu>`) kontrol eder ve yeni sürüm varsa indirip kurar.
Her push'ta CI, `CP_KEYSTORE_B64` ve `CP_KEYSTORE_PASSWORD` secret'larıyla imzalı APK'yı yeni sürüm olarak yayınlar.

## Durum
- [x] 1. aşama: iskelet, izinler, kamera önizleme, mikrofon seviyesi
- [ ] 2. aşama: RTMP yayın
- [ ] 3. aşama: ekran yakalama
- [ ] 4. aşama: sahneler ve yazı/görsel katmanları
- [ ] 5. aşama: ses kontrolleri ve yerel kayıt
- [ ] 6. aşama: test, imzalama, APK
