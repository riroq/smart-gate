# Smart Gate AK 52 Android 0.1.2 — wersja testowa

Aplikacja Android (8.0+, Java, SDK 35), niezależna od HA Companion. Współpracuje z protokołem 2 integracji Smart Gate 0.5.4; nie ma dostępu do konta HA i nie wysyła poleceń otwarcia.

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
