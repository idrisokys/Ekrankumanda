# Ekran Kumandası

Android 10+ (arm64-v8a) için ekranda şeffaf yön / Enter / Geri / Ana ekran kumandası.

- Tuşlar: ADB bağlıysa cihaz içinde shell yetkisiyle küçük bir tuş sunucusu (hızlı mod) başlatılır; tuşlar gerçek DPAD/ENTER olayı olarak anında gider, basılı tutunca tekrar eder.
- Yalnızca ADB ile çalışır; ADB yoksa tuşlar çalışmaz ve ekranda uyarı çıkar.
- Geri ve Ana ekran düğmeleri erişilebilirlik servisiyle çalışır (overlay için de servis gerekir).

## Kurulum
1. Erişilebilirlik ayarlarından "Ekran Kumandası" servisini aç.
2. Bir kez, bilgisayardan (USB hata ayıklama açık): `adb tcpip 5555`
3. Uygulamada "ADB bağlantısını sına" → "Her zaman izin ver".
Cihaz yeniden başlayınca 2. adım tekrarlanır.

## Derleme
GitHub'a yükle; Actions derler ve Releases'e `EkranKumandasi-arm64-v8a.apk` ekler.
