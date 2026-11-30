# Smart Gate AK 52 Android 1.0.0

Wymaga integracji HA 1.0.0 (status API 4). Raporty aplikacji mogą uruchamiać fizyczne otwieranie po zatwierdzeniu automatyki przez administratora. Nie ma bezpośredniego przycisku otwarcia ani trybu symulacji. Aktualizuj podpisany APK bez odinstalowania i bez ponownego parowania. Po aktualizacji HA włącz automatykę dopiero po sprawdzeniu czujników, fotokomórek, napędu, stref i wyłączeniu starej automatyzacji. Pierwsze przejazdy nadzoruj. W razie problemu zatrzymaj automatykę w HA. Android może opóźniać lub zatrzymać pracę w tle; nie gwarantujemy częstotliwości GPS i nie wykonano fizycznych testów napędu.

## Historia wersji 0.x (archiwum)
# Smart Gate AK 52 Android 0.2.0 — wersja testowa

Aplikacja Android (8.0+, Java, SDK 35), niezależna od HA Companion. Współpracuje z protokołem 2 integracji Smart Gate 0.5.6; nie ma dostępu do konta HA i nie wysyła poleceń otwarcia.

## Budowanie

JDK 17, Android SDK 35, Gradle 8.10.2 i AGP 8.8.2. Otwórz katalog android w Android Studio lub uruchom gradle :app:testDebugUnitTest :app:assembleDebug. Workflow GitHub Actions buduje testowy APK i publikuje artefakt. Podpis debug jest przeznaczony wyłącznie do testów; kolejne kompilacje CI mogą mieć inne klucze i wymagać odinstalowania poprzedniego APK oraz nowego kodu parowania. Przed dystrybucją produkcyjną potrzebny stały prywatny klucz podpisu i testy bezpieczeństwa.

## Pierwszy test

1. W HA pozostaw testowy tryb Smart Gate i włącz globalną automatykę tylko na potrzeby symulacji; nie wysyła impulsów. Wyłącz stare automatyzacje, jeżeli nie chcesz fizycznego ruchu podczas testów.
2. W panelu Telefony wygeneruj jednorazowy kod QR lub kod ręczny.
3. Zainstaluj testowy APK z zaufanego źródła, zeskanuj kod lub wpisz adres HTTPS i kod. Sprawdź adres przed potwierdzeniem.
4. Nadaj dokładną lokalizację, Bluetooth (Android 12+) i powiadomienia (Android 13+). Wybierz wcześniej sparowany samochód. W razie problemów z działaniem w tle sprawdź optymalizację baterii.
5. Wyraź zgodę na udostępnianie danych i uruchom usługę. Stałe powiadomienie umożliwia zatrzymanie. Po restarcie telefonu uruchom usługę ręcznie.
6. Zweryfikuj raporty w panelu Smart Gate, także przy zgaszonym ekranie, po rozłączeniu Bluetooth, zmianie konfiguracji i wyłączeniu dostępu. Brak lokalizacji lub nieznany Bluetooth wstrzymuje wysyłkę zamiast wymyślania danych.

GPS i strefy liczone lokalnie. Serwer otrzymuje wyłącznie przynależność do stref, prędkość, dokładność, wiek GPS i stan Bluetooth. Brak przesyłania dokładnych współrzędnych i historii tras. Token szyfrowany AES-GCM z kluczem Android Keystore. HTTPS z domyślną walidacją certyfikatu; brak przekierowań, brak logowania sekretów. Usunięcie parowania lokalnie nie unieważnia tokenu w HA — administrator powinien usunąć telefon w panelu.

## Ograniczenia pierwszej wersji

- Tryb aplikacji wyłącznie testowy: serwer pozostawia rzeczywiste sterowanie z aplikacji zablokowane.
- Bluetooth wykrywa sparowany samochód z profili A2DP/HEADSET i zdarzeń ACL. Nie każdy samochód udostępnia te profile; brak potwierdzonego stanu jest traktowany jako nieznany. Niezbędne testy z CUPRA i Toyotą.
- Lokalizacja działa w usłudze pierwszoplanowej uruchomionej ręcznie. Brak automatycznego startu po restarcie, wymuszania ustawień baterii, gwarancji częstotliwości GPS lub niezawodności przy agresywnym oszczędzaniu energii. Nie żąda lokalizacji poza uruchomioną usługą.
- Współrzędne użytkowników tej aplikacji na mapie administratora wymagają osobnego rozszerzenia protokołu z wyraźną zgodą na przesyłanie dokładnej lokalizacji. Powiadomienia o zdarzeniach bramy, autostart i bezpieczne rzeczywiste otwieranie to dalsze etapy.
- Nie ma testów na urządzeniu fizycznym ani gwarancji bezpieczeństwa napędu. Nie włączaj rzeczywistej automatyki przed testami i weryfikacją czujników.

## 0.1.1

Skaner QR używa CameraX i lokalnego dekodera ZXing. Uprawnienie CAMERA jest żądane po naciśnięciu skanera; brak dostępu lub błąd inicjalizacji umożliwia ręczne parowanie. Kompilacja nie zastępuje testu na urządzeniu.

## 0.1.2

Wymaga integracji 0.5.5. Sprawdzenie parowania przez /status podczas otwartej aplikacji lub uruchomionej usługi co około 10 sekund, niezależnie od GPS i Bluetooth. Potwierdzone unieważnienie usuwa klucz lokalny; blokada zachowuje klucz, ale zatrzymuje usługę. Po odblokowaniu uruchom udostępnianie ręcznie. Brak sieci i błędy pośrednika nie kasują parowania. Gdy aplikacja i usługa są zamknięte, stan jest sprawdzany po ponownym otwarciu.

## 0.2.0
Nowy interfejs z trzema zakładkami, stan bramy (animacja wskazuje szacowany kierunek), autostart po BOOT_COMPLETED i MY_PACKAGE_REPLACED po wyrażeniu zgody, START_STICKY przy odzyskiwaniu procesu, lokalizacja w tle, wybór wielu sparowanych samochodów, adaptacyjna częstotliwość odczytu GPS, diagnostyka i eksport ostatnich zdarzeń z pamięci, powiadomienia opcjonalne, jasny motyw, widżet ostatniego odczytu, rozparowanie serwerowe. Blokada administracyjna wstrzymuje odczyty GPS i raporty, pozostawia kontrolę statusu, odblokowanie wznawia działanie wyłącznie przy wcześniej włączonej usłudze. Ręczne zatrzymanie zapisuje wyłączenie. Android nie gwarantuje działania po force stop, ograniczeniach HyperOS ani przed pierwszym odblokowaniem telefonu. Widżet opisuje ostatni odczyt, nie stan na żywo. Raport v2 bez współrzędnych i bez fizycznego sterowania. Testy telefonów i pojazdów nadal konieczne.

### Podpisywanie i aktualizacje
Workflow Smart Gate signed Android release uruchamiany ręcznie na main. Wymaga jednorazowo prywatnego keystore właściciela oraz czterech GitHub Actions Secrets: SG_KEYSTORE_B64, SG_STORE_PASSWORD, SG_KEY_ALIAS, SG_KEY_PASSWORD. Nie przechowuj ich w repo ani w czacie. Zabezpiecz kopię keystore offline. Workflow weryfikuje podpis apksigner i publikuje APK jako testowy prerelease android-vX.Y.Z, żeby nie mieszać ze stabilnymi wydaniami HACS. Aplikacja przegląda publiczne wydania Androida, sprawdza wersję, rozmiar, sumę SHA-256 jeśli jest dostępna, identyfikator pakietu, versionCode i zgodność certyfikatu z zainstalowaną aplikacją. WorkManager sprawdza około raz dziennie, z ograniczeniami systemu; pobieranie automatyczne i Wi-Fi są opcjonalne. Instalacja wymaga zgody Androida. Debug APK nie przejdzie aktualizacji podpisanej innym kluczem — jednorazowo odinstaluj testową wersję i sparuj ponownie po instalacji podpisanego APK. Nie publikuj kluczy i nie zmieniaj klucza pomiędzy wydaniami. Pierwsze wydanie podpisane wymaga konfiguracji właściciela i scalenia kodu do main. Nie włączaj rzeczywistego otwierania bez testów bezpieczeństwa.

## 0.2.1

Istniejące banery Smart Gate z integracji HA w nagłówku, wersja odczytywana z pakietu APK, osobny skrót do autostartu Xiaomi/HyperOS. Próba otwarcia ekranu producenta, następnie akcja systemowa MIUI, a gdy niedostępne — instrukcja i ustawienia aplikacji systemu. Użytkownik sam nadaje zgodę; aplikacja nie odczytuje stanu prywatnego przełącznika HyperOS. Integracja HA 0.5.6 pozostaje bez zmian.

### Automatyczna publikacja

Zmiana android/app/build.gradle na main (lub zmiana workflow publikacji) uruchamia automatyczny proces podpisywania. Preflight sprawdza, czy wydanie android-vX.Y.Z już istnieje; jeśli tak, pomija budowanie i nie nadpisuje pliku. Nowe wydanie jest publikowane dopiero po przejściu testów Androida i weryfikacji podpisu. Publikacja pozostaje prerelease i nie zmienia wersji HACS. Ręczne uruchomienie workflow nadal możliwe. Nie publikujemy podpisanych APK z pull requestów. Przy kolejnej aktualizacji zwiększ versionCode i versionName. Pierwsze przejście z APK debug wymaga odinstalowania starej aplikacji i ponownego parowania; późniejsze wydania zachowują dane przy tym samym podpisie.

### Android 0.2.2

Lista wymaganych ustawień na ekranie głównym, komunikaty i skróty do konfiguracji, niezależne blokady, aktualizacja na ekranie głównym, zmiana samochodów bez ręcznego restartu, ostrzeżenia o zatrzymaniu i brakujących uprawnieniach. Kontrola działania jest okresowa i zależy od Androida; wymuszone zatrzymanie aplikacji lub brak powiadomień może uniemożliwić ostrzeżenie. Integracja 0.5.7 dodaje walidację stref i odliczanie z HA. Aplikacja nadal wyłącznie testowa, bez trwałej lokalnej historii.

### Android 0.2.3

Sekcja Powiadomienia zawiera objaśnienie stałego powiadomienia i skrót do ustawień systemowego kanału `smart_gate_tracking`. Użytkownik sam wybiera jego widoczność, bez zmiany działania usługi lub innych kanałów. W razie braku bezpośredniego ekranu aplikacja pokazuje instrukcję i skrót do powiadomień aplikacji. Integracja HA 0.5.7 pozostaje bez zmian.
