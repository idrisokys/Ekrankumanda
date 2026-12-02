# Ekran Kumandası

Android 10+ (arm64-v8a) için ekranda şeffaf yön / Enter / Geri / Ana ekran kumandası.

- Tuşlar: ADB bağlıysa **gerçek tuş olayı** (DPAD_UP/DOWN/LEFT/RIGHT, ENTER) gönderilir.
- ADB bağlı değilse erişilebilirlik tabanlı yedek mod çalışır (ekran konumuna göre seçim).
- Geri ve Ana ekran her zaman erişilebilirlik servisiyle çalışır.

## Kurulum
1. Erişilebilirlik ayarlarından "Ekran Kumandası" servisini aç.
2. Bir kez, bilgisayardan (USB hata ayıklama açık): `adb tcpip 5555`
3. Uygulamada "ADB bağlantısını sına" → "Her zaman izin ver".
Cihaz yeniden başlayınca 2. adım tekrarlanır.

## Derleme
GitHub'a yükle; Actions derler ve Releases'e `EkranKumandasi-arm64-v8a.apk` ekler.
