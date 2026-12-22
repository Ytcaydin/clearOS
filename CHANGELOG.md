# Sürüm Geçmişi

## 6.1.5 (Android Lint taraması)
- Derlemeye Android Lint statik analizi eklendi; rapor her derlemede "ClearOS-lint" olarak indirilebilir.
- Gizlilik: Android 12+ "yeni telefona aktarma" sırasında ClearOS verileri (ayarlar, kayıtlar, kasa dosyaları) artık kopyalanmıyor; önceden yalnızca bulut yedeği kapalıydı. Kasayı taşımak için kasanın kendi parolalı yedeğini kullan.
- Video sıkıştırmanın kullandığı Media3 kitaplığının deneysel parçaları doğru işaretlendi (Lint'in 27 hatası).

## 6.1.4 (dördüncü inceleme düzeltmeleri)
- Pil ve veri kullanımı / İzin kullanım geçmişi: bir uygulamaya girip geri dönünce liste baştan okunmuyor; kaydırma yeri korunuyor, veriler 2 dakikadan eskiyse yenileniyor. Yeni yüklemede ekran en üstten başlıyor (önceden ortadan açılıp üstteki özet görünmeyebiliyordu). Ultra Mod açıkken her dönüşte birkaç MB'lık pil dökümünün yeniden okunması da kalktı.
- APK dosyaları: silinemeyen dosya olursa kaç tane olduğu söyleniyor.

## 6.1.3 (üçüncü inceleme düzeltmeleri)
- İnternet engelleme: engelleme açık ama VPN çalışmıyorsa (başka VPN açıldı, ClearOS güncellendi) "Yeniden başlat" düğmesi çıkıyor; önceden yalnızca "Engellemeyi kapat" görünüyordu.
- İnternet engelleme: bir uygulamayı işaretlemek arama kutusunu ve klavyeyi kapatmıyor; liste yerinde güncelleniyor.
- İnternet engelleme: sistem uygulaması uyarısı geri tuşuyla kapatılınca kutu yanlışlıkla işaretli kalmıyor.
- İzleyici taraması: uygulama dosyaları tek kopyayla okunuyor ve çok büyük ya da bellek yetmeyen uygulamalar atlanıyor; önceden büyük bir oyunda ClearOS kapanabilirdi (arka plandaki yeni kurulum taraması dahil).
- APK dosyaları: dosya erişimi kapalıysa "İzni ver" düğmesi çıkıyor ve izin verilince tarama kendiliğinden başlıyor.

## 6.1.2 (ikinci inceleme düzeltmeleri)
- Fotoğraf kasası: tek bir bozuk bilgi dosyası artık bütün kasayı kilitlemiyor; diğer fotoğraflar açılır, bilgisi okunamayan fotoğraf "kurtarilan_…" adıyla listelenir ve geri yüklenebilir. Ekleme sırasında yarıda kalan fotoğraflar da görünür hale geldi.
- Fotoğraf kasası: geri yüklemede galeri kaydı tamamlanmazsa kasadaki kopya silinmiyor (önceden fotoğraf gizli kalıp 7 gün sonra Android tarafından silinebilirdi). Dosya türü belirsizse gerçek resim türü okunarak kaydediliyor.
- Fotoğraf kasası: küçük resimler sayfalara (Önceki / Sonraki) bölündü ve yarı bellekle çiziliyor; ne kadar sayfa gezilirse gezilsin bellek kullanımı sabit kalıyor.
- Fotoğraf kasası: yüklenirken kilitlenirse ekran "Kasa açılıyor…" yazısında takılı kalmıyor; kilitli ekrandaki uyarı yedek almayı da öneriyor.
- Yeni kurulum ve güncelleme bildirimleri güvendiğin uygulamalar için gönderilmiyor.
- İnternet engelleme: VPN tüneli yeniden kurulurken eski okuyucunun dosya tanıtıcısına dokunması önlendi.
- Konumu silip paylaş ekranı telefon döndürülünce takılı kalmıyor.

## 6.1.1 (hata düzeltmeleri)
- Fotoğraf kasası: "Orijinalleri sil" artık yalnızca galerideki fotoğrafları siler. Önceden bulut sürücüden (ör. Google Drive) seçilen bir dosya da silinebiliyordu.
- Fotoğraf kasası: küçük resimler sayfa sayfa (60'ar) yükleniyor; yüzlerce fotoğraflık kasada bellek yetmeyip uygulamanın kapanması önlendi.
- Kullanılmazsa izinleri kaldır (toplu): bildirim okuyan uygulamalar (saat, bileklik eşlikçileri) hariç tutuluyor; uyku moduna alınıp bağlantının kopması önlendi.
- Uygulama güvenliği: "Kullanılmazsa izinleri kaldır" Ultra Mod ile doğrudan açılıp kapanıyor. Önceki kısayol Android'in yalnızca uygulamanın kendisine izin verdiği bir ekranı açıyordu.
- Güncellemede yeni izin uyarısı artık sonradan eklenen erişilebilirlik hizmetini, bildirim okumayı ve cihaz yöneticisini de yakalıyor.
- İnternet engelleme: ClearOS güncellendikten veya telefon "Her zaman açık VPN" olmadan yeniden başladıktan sonra, ClearOS açıldığında engelleme kendiliğinden geri geliyor.
- İnternet engelleme: VPN izni penceresi geri tuşuyla kapatılınca uygulama yanlışlıkla engel listesinde kalmıyor.
- İzin kullanım geçmişi: bazı Android sürümlerindeki "Op: KAMERA" biçimli geçmiş kayıtları da okunuyor.

## 6.1.0
- Kasa yedeği: fotoğraf kasası senin belirlediğin parolayla şifrelenmiş tek bir dosyaya yedeklenir (PBKDF2 + AES-256-GCM). ClearOS silinse ya da telefon değişse de "Yedekten yükle" ile geri gelir; aynı fotoğraflar iki kez eklenmez.
- İzin kullanım geçmişi (Ultra Mod): son 24 saatte veya 7 günde mikrofonu, kamerayı, konumu, panoyu, kişileri, SMS ve arama kayıtlarını hangi uygulamanın ne zaman kullandığı; gece 00:00–06:00 erişimleri kırmızı.
- Güncellemede yeni izin uyarısı: bir uygulama güncellendikten sonra yeni hassas izin (SMS, konum, mikrofon, uygulama yükleme…) istemeye başlarsa bildirim gelir.
- Konumu silip paylaş: galeriden paylaşırken "Konumu silip paylaş"ı seç; fotoğrafın GPS, cihaz ve seri numarası bilgileri silinmiş kopyası paylaşılır. Orijinal değişmez.
- APK dosyaları: telefondaki APK'lar listelenir; kurmadan önce istediği izinler, izleyiciler ve VirusTotal sonucu görülür. Zaten kurulu olanların kopyaları tek dokunuşla silinir.
- Kullanılmazsa izinleri kaldır (Ultra Mod): Android'in bu ayarı tüm uygulamalarda tek seferde açılır; klavye, ana ekran, varsayılan uygulamalar ve güvendiğin uygulamalar hariç.
- Fotoğraf dedektifi artık neredeyse tamamen karanlık fotoğrafları (cepte çekilenler, kapalı mercek) ayrı gösterir.

## 6.0.1
- Güvendiğim uygulamalar: Güvenlik kontrolünde bir uygulamaya uzun basarak (veya uygulama ekranından) güvenilir olarak işaretle. Riskli sayısına ve "Mağaza dışı" filtresine girmez, listenin sonunda sönük görünür; "Güvenilir" filtresiyle listelenir.

## 6.0.0
- Yeni "Güvenlik ve gizlilik" bölümü (Araçlar sekmesi). Hepsi telefonda çalışır; ClearOS hâlâ internet izni istemez.
- Güvenlik kontrolü: her uygulamanın verilmiş hassas izinleri (SMS, arama kayıtları, konum, mikrofon, kamera, kişiler…), erişilebilirlik / bildirim okuma / cihaz yöneticisi yetkileri, kurulum kaynağı ve aylardır açılmadığı halde tuttuğu izinler; risk puanına göre sıralı, filtrelenebilir.
- Uygulama güvenliği ekranı: Ultra Mod ile izinleri tek dokunuşla geri alma; arka planda çalışma, panoyu okuma, üstte gösterme, uygulama yükleme, tüm dosyalara erişim gibi özel yetkileri açıp kapama. Ultra Mod yoksa ilgili sistem ayarı açılır.
- İzleyici taraması: uygulama dosyalarının içindeki 50 bilinen reklam, analitik, çökme raporu ve pazarlama kütüphanesini (AdMob, Firebase Analytics, Facebook, AppsFlyer, Unity Ads, Insider, Netmera…) bulur. Sonuçlar sürüme göre önbelleğe alınır.
- Virüs kontrolü: uygulama dosyasının SHA-256 parmak izi telefonda hesaplanır ve VirusTotal sonucu tarayıcıda açılır; dosyanın kendisi gönderilmez.
- Yeni kurulum takibi: saatte bir yeni kurulan uygulamalar incelenir; mağaza dışı kurulum, erişilebilirlik hizmeti, izleyici ve hassas izinler bildirimle özetlenir. Ayarlanabilir.
- İnternet engelleme: seçilen uygulamaların interneti telefon içinde çalışan yerel bir VPN ile kesilir; diğer uygulamalar etkilenmez. Telefon yeniden başlayınca geri açılır ("Her zaman açık VPN" önerilir).
- Pil ve veri kullanımı: 24 saat / 7 gün / 30 gün için uygulama başına mobil veri, Wi-Fi, arka plan payı ve ekran süresi; Ultra Mod ile son tam şarjdan beri pil tüketimi (mAh).
- Fotoğraf kasası: seçilen fotoğraflar AES-256 ile şifrelenip ClearOS'un özel klasörüne taşınır; parmak izi veya ekran kilidiyle açılır, ekran görüntüsü alınamaz. İstenirse galerideki orijinaller silinir; tek tek veya toplu geri yüklenebilir.

## 5.9.0
- Kayıp uygulamalar: sistem bileşenleri (ör. Özel Alan, Google/Nothing servisleri) artık yanlışlıkla "kayıp" görünmez; yalnızca senin kurduğun uygulamalar listelenir. Sistem kayıtları aramayla bulunabilir.
- "ClearOS ile açılan alan": işlem günlüğünün başında ve ana ekranda toplam. Mevcut geçmişten hesaplanır; geçmişi temizlemek toplamı sıfırlamaz.
- Uygulama kaldırma kayıtlarında kaldırılan uygulamaların adları yazar.
- "Kullanılmayan uygulamalar" için ayrı kum saati simgesi.

## 5.8.0
- İz bırakmadan kaldırma: ClearOS ile kaldırılan her uygulamanın geride kalanları kaldırmadan hemen önce tespit edilir ve kaldırma sonrası tek ekranda sunulur:
  - uygulama klasörleri (Android/media/<paket>, depolama kökü ve Documents/Download/Pictures/Movies/Music/DCIM altında uygulama adıyla açılmış klasörler) – varsayılan seçili;
  - uygulamanın ortak klasörlere kaydettiği dosyalar (MediaStore sahibi) – kişisel olabileceği için varsayılan seçili değil;
  - Ultra Mod ile Google yedeğindeki verileri (bmgr wipe).
- Silinen yollar medya dizininden de düşürülür (galeri ve dosya seçicilerde hayalet kayıt kalmaz).
- "Uygulama kalıntıları" ekranında artık kurulu olmayan paketlerin klasörleri kalıcı silinebilir.

## 5.7.0
- Yeni "Kayıp uygulamalar" ekranı: telefonda kaydı olup listede görünmeyen uygulamaları bulur (bu kullanıcı için kaldırılmış ama kaydı duran, devre dışı, askıya alınmış, arşivlenmiş, simgesi olmayan).
- Arama kutusu sistem uygulamaları dahil tüm kayıtlarda arar.
- Ultra Mod ile: diğer profillerdeki (Gizli Alan, iş profili, klon) kurulumlar gösterilir; "Geri getir" uygulamayı yeniden etkinleştirir; "Tamamen kaldır" kalan kaydı silerek yeni APK'nın kurulabilmesini sağlar.

## 5.6.0
- Mesajlaşma medyası ekranı yenilendi: Video, Fotoğraf, Belge, Sesli mesaj, Ses, Görülen durumlar ve Çıkartma kartları dokunulabilir; dokununca o türün dosyaları büyükten küçüğe listelenir.
- Tarih (1 ay+, 6 ay+, 1 yıl+) ve uygulama (WhatsApp, WhatsApp Business, Telegram) filtreleri.
- Küçük resimler arka planda yükleniyor; animasyonlu WebP çıkartmalar ve videolar da önizleniyor. Küçük resme dokununca dosya açılır.
- Tümünü seç, Karantina ve Kalıcı sil; gönderilen dosyaların kopyaları ayrıca belirtilir. Mesajların kendisine dokunulmaz.

## 5.5.0
- Yeni "Kullanılmayan uygulamalar" ekranı: 1, 3 veya 6 aydır açılmayan uygulamalar boyutlarıyla listelenir.
- Ultra Mod bağlıyken seçilenler tek seferde kaldırılır; Android 15+ cihazlarda "Arşivle" verileri ve simgeyi koruyarak uygulamayı siler (Play Store'dan geri iner). Shizuku yoksa Android her uygulama için onay ister.
- Sistem uygulamaları, klavye, ana ekran, varsayılan tarayıcı/SMS/telefon, erişilebilirlik hizmetleri, cihaz yöneticileri ve Shizuku hiç listelenmez.
- Banka, kimlik doğrulayıcı, şifre, e-Devlet ve VPN uygulamaları işaretlenir ve "Tümünü seç" bunları seçmez.
- Müzik/navigasyon gibi arka planda çalışan uygulamaların kullanımı da sayılır; yeni kurulan uygulama "kullanılmamış" sayılmaz.
- Haftalık kontrol, kullanılmayan uygulama varsa bildirim gönderir; hiçbir uygulama kendiliğinden silinmez.

## 5.4.0
- Fotoğraf dedektifi: "Tümünü seç" ve "Kalıcı sil" eklendi; silme sonunda açılan yer raporlanır.
- Her benzer grubun başında korunacak fotoğraf küçük resmiyle gösterilir; korunan fotoğraf hiçbir zaman seçilemez.
- Küçük resme dokununca fotoğraf telefonun görüntüleyicisinde açılır; satıra dokunmak seçimi değiştirir.
- Boş klasörler tek satırda toplandı: "Boş klasörleri sil" her klasörü silmeden hemen önce yeniden kontrol eder (hâlâ boş, sembolik bağ değil, depolama kökünün içinde); içi dolmuşsa atlanır.

## 5.3.0 — Karar vermeyi kolaylaştıran eklemeler (2026-12-04)
- **Dosyayı aç:** Temizlik listesinde her dosyanın yanında göz ikonu; video, fotoğraf veya belgeyi telefonun kendi uygulamasında açar (silmeden önce bakmak için). Medya tarayıcısının verdiği bağlantı kullanılır, dosya kopyalanmaz.
- **Ana sayfa:** Büyük rakamın altında "+ X GB incelemeni bekliyor" satırı; dokununca Temizlik açılır.
- **Önbelleği temizle kısa yolu:** Hızlı işlemlerde; Ultra Mod'u açıp ADB temizliğini doğrudan başlatır. Son temizliğin tarihi ve açılan alan kartta yazar.
- **Karantina hatırlatıcısı:** Karantinadaki en eski dosya 7 günü geçince ana sayfada kart; boyutu ve bekleme süresini gösterir.

## 5.2.1 — Sistem önbellek kartı (2026-12-04)
- Bu telefonda desteklenmediği bilinen Android önbellek ekranı artık tekrar açılmaya çalışılmıyor; kart "ADB temizliğini çalıştır" önerir ("Yine de dene" seçeneği durur).

## 5.2.0 — Tümünü seç ve kalıcı sil (2026-12-04)
- **Tümünü seç:** Temizlik ekranında açık filtredeki tüm dosyaları (sayfalananlar dahil) tek dokunuşla seçer; kopya gruplarında korunacak asıl dosya hiçbir zaman seçilmez.
- **Kalıcı sil:** Seçim kartında karantinanın yanında. Dosyalar önce doğrulanıp karantinaya alınır, ardından tek seferde silinir; ilerleme gösterilir, sonunda açılan alan yazılır. Silinemeyen dosya yerinde ya da karantinada kalır.
- **Onay:** Seçimde kamera, mesajlaşma veya ekran görüntüsü gibi önemli olabilecek dosya varsa sayısı ayrıca belirtilir ve buton "Yine de sil" olur.
- "Güvenli önerileri seç" ayrı satırda: "Yalnızca güvenli önerileri seç".

## 5.1.4 — Sistem önbellek ekranı algılama (2026-11-06)
- Android'in önbellek ekranı 1,5 sn içinde kendiliğinden kapanırsa (ör. Nothing OS) bu hatırlanır; kart "Bu telefonda desteklenmiyor · ADB temizliğini kullan" der ve soluk görünür. Başarılı bir kullanımda işaret kalkar.

## 5.1.3 — Rötuş (2026-11-06)
- ADB önbellek süresi 1 saniyenin altındaysa "1 saniyeden kısa" yazılıyor ("0 sn" yerine).
- İşlem günlüğünde kabuk testi yalnızca `uid=2000(shell)` olarak kaydediliyor.
- CI artifact adı sürümden bağımsız: `ClearOS-debug-apk`.

## 5.1.2 — ADB önbellek tanılama (2026-11-06)
- Önce zararsız `id` testi: Shizuku kabuğunun uçtan uca çalıştığı doğrulanır.
- Bitiş artık sürecin sonlanmasıyla (waitFor) algılanıyor; stdout/stderr ayrı iş parçacıklarında okunuyor, stdin hemen kapatılıyor.
- Canlı süre sayacı; zaman sınırı 5 dakika; zaman aşımında da öncesi/sonrası boş alan gösteriliyor.
- Her adım süre ve çıkış koduyla işlem günlüğüne yazılıyor.

## 5.1.1 — ADB önbellek temizliği düzeltmesi (2026-11-06)
- **Düzeltme:** `pm trim-caches` artık doğrudan Shizuku'nun kabuk sürecinde çalışıyor (`Shizuku.newProcess`). Ayrı UserService süreci bazı telefonlarda (ör. Nothing Phone 2a, Shizuku 13.5) hiç başlamıyor ve 20 sn zaman aşımı veriyordu; o yol artık yalnızca yedek.
- Hata durumunda "alan açılmadı" ifadesi gösterilmiyor; yalnızca hatanın kendisi.

## 5.1.0 — Nothing tarzı arayüz (2026-11-06)
- **Görünüm:** Saf siyah zemin, beyaz metin, tek kırmızı vurgu (#D71921). Ekran başlıkları nokta-matris (Doto), etiketler büyük harf tek aralıklı (Space Mono), gövde Space Grotesk. Yazı tipleri CI'da indirilir (SIL OFL, lisanslar uygulama içinde); yoksa sistem yazı tipi.
- **Ana sayfa:** Büyük "temizlenebilir" rakamı, noktalardan depolama çubuğu, Karantina / Boş alan kutuları, beyaz hap tarama butonu, çizgili hızlı işlemler listesi.
- **Bileşenler:** Metin sembolleri yerine çizgi ikonlar; satır listeleri ayırıcı çizgili; birincil buton beyaz dolgu, ikincil çerçeveli; nokta halka grafik; kırmızı noktalı alt gezinme; geri butonlu başlık çubuğu.
- **Ultra Mod:** Durum kartı (servis / izin / kurulum), önbellek işlemleri üstte, bağlantı kurulunca kurulum adımları gizli.
- **Tema ve ikon:** Siyah pencere ve iletişim kutuları, beyaz onay kutuları; yeni nokta halkalı uygulama ikonu.

## 5.0.0-rc2.3 — Taramalar en yüksek hıza (2026-11-06)
- **Ana tarama:** Dosya başına tek `lstat` (önceden symlink/klasör/dosya/boyut/tarih için 5 ayrı FUSE çağrısı); alt klasör yolları birleştirmeyle (klasör başına 3 `getCanonicalPath` kalktı); klasör listeleme ve kopya dosya özetleri (örnek + SHA-256) 2–6 iş parçacığında paralel. Eski tarayıcıyla 37.886 dosyalık ağaçta sonuçlar birebir aynı.
- **Fotoğraf dedektifi:** Fotoğraf listesi depolamayı gezmek yerine Android medya dizininden (MediaStore) tek sorguyla, en yeniden eskiye; boyutlar dizinden geldiği için başlık okuma atlanıyor; 6 iş parçacığına kadar paralel çözümleme, bir grup çözülürken sonraki hazırlanıyor. Medya dizini yoksa eski klasör taraması devreye girer.
- Not: `.nomedia` içeren klasörlerdeki fotoğraflar (ör. WhatsApp "Sent") medya dizininde olmadığı için fotoğraf dedektifinde yer almaz; ana tarama bu klasörleri yine kapsar.

## 5.0.0-rc2.2 — Fotoğraf dedektifi hızlandırma (2026-11-06)
- **Hız:** Fotoğraflar 60'lık gruplar halinde paralel (çekirdek sayısı − 1, en fazla 4 iş parçacığı) çözülüyor; sonuçlar tarama sırasıyla birleştiriliyor, çıktı değişmiyor.
- **Hız:** Bulanıklık ve benzerlik ölçümü `getPixel` yerine tek `getPixels` okumasıyla (fotoğraf başına ~130 bin JNI çağrısı → 2).
- **Arayüz:** Butonlara 44 dp en küçük yükseklik; "Taramayı durdur" ve fotoğraf sayfası butonları artık ince görünmüyor.

## 5.0.0-rc2.1 — Önbellek işlemleri geri bildirimi (2026-11-06)
- **ADB önbelleğini daralt:** "Çalıştır"dan sonra anında ilerleme penceresi (servis başlatılıyor → önbellekler daraltılıyor); 20 sn bağlantı ve 2 dk toplam zaman aşımı; servis kapanırsa hata mesajı. Önceden servis bağlanamazsa ekran sessiz kalıyordu.
- **Sonuç:** Öncesi/sonrası boş alan farkı gösteriliyor ("Açılan alan: yaklaşık X"); `pm` mutlak yolla çalıştırılıyor.
- **Android sistem ekranı:** Dönüş sonucu artık işleniyor; ekran iptal edilir ya da telefon göstermezse kullanıcıya açıklama çıkıyor.
- Her iki işlem de işlem günlüğüne yazılıyor.

## Sabit imza — doğrudan güncelleme (2026-11-06)
- CI artık her derlemede rastgele değil, `CLEAROS_DEBUG_KEYSTORE` GitHub secret'ındaki sabit anahtarla imzalıyor; yeni APK eskisinin üzerine **güncelleme** olarak kurulur, ayarlar korunur.
- Secret yoksa derleme yine çalışır ama uyarı verir (rastgele anahtar).
- İş akışı APK sertifikasının SHA-256 özetini yazdırır.

## V5.0.0 RC2 — birleştirme notu (2026-11-06)
- RC2, düzeltilmiş `v5.0.0-rc1` dalı üzerine birleştirildi; AIDL işlem kodları, `setAllCaps`, lambda adı, dikey video ölçekleme, Gradle wrapper ve toplu geri yükleme (`restoreBatch`) korunuyor.
- Ana sayfa karantina boyutu: RC2'nin `io` executor'ındaki eşdeğer kodu yerine ayrı arka plan iş parçacığı korundu (tarama sürerken de güncellenir, ilk açılışta "-1 B" yerine "…" gösterir).

## V5.0.0 RC2 — 6 Kasım 2026

- Fotoğraf dedektifine kullanıcı kontrollü 6.000 / 20.000 resim tarama profilleri ve canlı tarama sayacı eklendi.
- 20.000 sonuçla sayfa sayısı sınırlı tutulması için fotoğraflar 50'şer parça gösteriliyor.
- Uygulama envanterindeki 150 öğelik sınır kaldırıldı; 50'şer sayfalı tarayıcı eklendi.
- Salt okunur cihaz tanılama ekranı (dosya izni, kullanım izni, Shizuku, karantina envanteri) eklendi.
- Depolama geçmişi yerel takvim günüyle tutulacak şekilde düzeltildi.
- Pil tasarruf modunda haftalık taramayı başlatmama ve durdurulan JobService için çift bitiş bildirimi yapmama koruması eklendi.
- Ana ekranda karantina listesi artık UI thread üzerinde okunmuyor. Taşıma sonrası özet arka planda yenileniyor.
- Boş klasörleri karantinaya taşıma desteklenmediği için bu adayların seçimi engellendi; açıklama eklendi.
- Gezinti ve işlem kartları için erişilebilirlik açıklamaları eklendi.
- 100.000 dosyalık (sıfır bayt test nesnesi) stres testi eklendi ve yerel ortamda çalıştırıldı.
- GitHub Actions ve CircleCI iş akışlarına XML/gizlilik denetimi ve 10.000 dosyalık duman testi eklendi.
- Sürüm kodu 51'e yükseltildi, sürüm adı `5.0.0-rc2` yapıldı.

## RC1 ve V4'ten taşınan özellikler

- Silmede dosya bazında ilerleme ve sonuç raporu; karantina geri yükleme çakışma koruması.
- Sekmeli tasarım, depolama halkası, kategori seçimi, büyük dosyalar, 7/30 günlük depolama grafikleri.
- Fotoğraf/video sıkıştırma, WhatsApp/Telegram analizi, haftalık şarjda tarama, Shizuku rehberi.

**Doğrulanmayan işler:** Android SDK ile derleme, gerçek telefonda v5 RC2 kurulumu, Material 3 kütüphane geçişi, 11–16 arasındaki bütün cihaz davranışları, 20.000 fotoğrafın donanım/pil etkileri, Shizuku ve video kodlayıcı testleri.
