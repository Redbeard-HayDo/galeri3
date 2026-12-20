# Galeri Düzenleyici – Telefona nasıl kurulur?

Bu klasör bir **proje**dir, kurulabilir uygulama (APK) değildir. Telefona kurmak için önce APK üretmek gerekir.
İki yol var. **A yolu bilgisayarda hiçbir program kurmanı gerektirmez.**

## A) GitHub ile (kurulum yok, ~10 dakika)
1. github.com'da ücretsiz hesap aç, sağ üstten **New repository** ile boş bir depo oluştur (Private olabilir).
2. Bu klasörün **içindekileri** depoya yükle: depo sayfasında **Add file → Upload files**, klasörün içindeki her şeyi sürükle, **Commit changes**.
   - `.github` klasörü (gizli klasör) yüklenmezse: **Add file → Create new file** de, ad kutusuna
     `.github/workflows/build-apk.yml` yaz ve `build-apk.yml` dosyasının içeriğini yapıştır.
3. Depoda **Actions** sekmesine gir. "APK olustur" çalışmaya başlar (yaklaşık 5–10 dk). Yeşil tik çıkınca işe tıkla.
4. Sayfanın en altında **Artifacts** bölümünde **Galeri-Duzenleyici-APK**'ya dokun, zip iner; içinden `app-debug.apk` çıkar.
5. APK'yı telefona aktar (Drive, e-posta, USB) ve telefonda dosyaya dokun.
   - Android "bu kaynaktan kuruluma izin ver" derse **Ayarlar'dan izin ver**, geri dönüp **Yükle**'ye dokun.
   - "Play Protect" uyarısı çıkarsa **Yine de yükle**: uygulama Play Store'dan değil, kendi derlemen olduğu için çıkar.
6. Kurulumdan sonra uygulama menünde **Galeri Düzenleyici** adıyla, mor/beyaz fotoğraf kartı ikonuyla görünür.

Derleme kırmızı çarpıyla biterse: aynı sayfadaki **derleme-hata-kaydi** dosyasını indirip bana gönder.

## B) Android Studio ile
1. Android Studio'yu aç → **Open** → bu klasörü seç, Gradle senkronizasyonunun bitmesini bekle.
2. **Build → Build APK(s)** de; bitince "locate" ile `app-debug.apk` açılır. Telefona aktarıp A yolunun 5. adımındaki gibi kur.
3. Ya da telefonu USB ile bağla (Geliştirici seçenekleri → USB hata ayıklama açık), üstteki **Run ▶** ile doğrudan kur.
