# Smart Gate 1.0.3

Wersja 1.0.3: na Androidzie dodatkowy skrót do Chrome przez Intent URI obsługiwany przez HA Companion. Przekazuje wyłącznie adres panelu HTTPS, bez kodu i tokenów; może wymagać zalogowania oraz ponownego wyświetlenia istniejącego zaproszenia. Jeśli system nie otworzy Chrome, można skopiować adres panelu i otworzyć go ręcznie. Nie zmienia sposobu parowania ani sterowania bramą.

Wersja 1.0.2: udostępnianie zaproszeń przez systemowe menu, karta PNG z kodem QR, kopiowanie tekstu i obrazu, link do APK wybierany z publicznych wydań Androida. Karta powstaje lokalnie w przeglądarce. Przy braku obsługi Web Share API użyj kopiowania lub pobrania; komunikator może pominąć tekst lub załącznik. Przy niedostępnym GitHub API link wraca do znanego APK 1.0.0 z ostrzeżeniem. Nie publikuj jednorazowych zaproszeń na grupie, ponieważ każdy odbiorca może wykorzystać kod. Android pozostaje bez zmian.

Wersja 1.0.1: adres pliku panelu HA jest generowany z wersji manifestu, aby przeglądarka nie używała panelu z poprzedniego wydania. Android pozostaje w wersji 1.0.0.

Integracja Home Assistant do automatycznego otwierania bramy z HA Companion i Smart Gate AK 52 Android. Brak trybu symulacji. Domyślnie automatyka jest wyłączona. Aktualizacja z 0.x zachowuje parowania, konfigurację, historię i blokadę globalną, ale wyłącza automatykę i ustawia blokady indywidualne do ponownego zatwierdzenia.

## Uruchomienie
1. Zrób kopię HA i zaktualizuj integrację w HACS. Uruchom ponownie HA.
2. Zaktualizuj podpisaną aplikację do 1.0.0. Nie usuwaj parowania ani plików .storage/smart_gate i .storage/smart_gate_key.
3. Wyłącz starą automatyzację sterującą bramą. Sprawdź fizyczne zabezpieczenia napędu (fotokomórki, wykrywanie przeszkód), przycisk impulsowy i oba czujniki pozycji oraz strefy. Upewnij się, że wszystkie odblokowane telefony są zaufane.
4. Przy nieruchomej, całkowicie zamkniętej bramie włącz automatykę w panelu HA i potwierdź warunki. Pierwsze przejazdy wykonaj pod nadzorem. W razie problemu wyłącz automatykę w HA.
5. Sprawdź historię, stan blokad i diagnostykę. Integracja nie steruje zamykaniem i nie zastępuje zabezpieczeń napędu. Nie koordynuje innych pilotów ani automatyzacji.

## Model zaufania i prywatność
Telefon przesyła przez HTTPS tylko strefy, stan Bluetooth, prędkość i jakość/wiek GPS; nie przesyła współrzędnych. Klucz telefonu jest poświadczeniem zaufanego urządzenia, nie dowodem prawdziwości GPS/Bluetooth. Posiadacz klucza może sfabrykować raport; blokuj lub usuwaj utracone urządzenia i nie udostępniaj kluczy. Zabezpiecz dostęp z Internetu. Serwer ocenia raport, rezerwuje pojedynczy impuls przed wywołaniem przycisku i ponownie sprawdza świeżość, czujniki i dostępność. Nie ponawia automatycznie niepotwierdzonego impulsu. Brak testów na fizycznym napędzie – wydanie 1.0.0 nie stanowi certyfikacji bezpieczeństwa.

## Instalacja przez HACS
Dodaj https://github.com/riroq/smart-gate w kategorii Integration. Wybierz wydanie HA v1.0.0. Nie wybieraj wydania Android. Zrestartuj HA. Android pobierz z oddzielnego wydania android-v1.0.0; używa tego samego klucza podpisu.

## Dokumentacja protokołu
Zachowano format raportów v2 i istniejące poświadczenia. Status API 4 dodaje ostatni faktycznie wysłany impuls (last_open_command) i informację app_can_actuate. Pole test_mode=false pozostaje wyłącznie dla zgodności starszych klientów. Pole app_can_actuate oznacza globalną zgodę na ocenę raportów, nie bezpośrednie polecenie z telefonu.

## Historia wersji 0.x (archiwum)
# Smart Gate 0.5.7 — wersja do testów

Integracja Home Assistant do automatycznego otwierania bramy. Domyślnie automatyka jest wyłączona, a tryb testowy nie wysyła impulsów. Nie uruchamiaj trybu rzeczywistego bez sprawdzenia czujników, napędu i wyłączenia starej automatyzacji.

## Instalacja przez HACS

Zrób kopię zapasową HA. W HACS wybierz menu ⋮ → Custom repositories, dodaj `https://github.com/riroq/smart-gate` w kategorii Integration, otwórz Smart Gate i pobierz. Uruchom ponownie HA. Jeśli integracja była już dodana, nie usuwaj jej ani pliku `.storage/smart_gate`. Jeśli nie, dodaj Smart Gate w Ustawienia → Urządzenia oraz usługi.

## Konfiguracja

Panel administratora Smart Gate: wybierz encję bramy, strefę bramy, strefę bezpieczeństwa/resetu oraz strefę domu, zewnętrzny adres HTTPS i interwał 1/2/5 s. Istniejący wybór strefy z 0.2.0 zostaje zachowany. Strefy bezpieczeństwa i domu wymagają potwierdzenia. Nie zmieniaj dotychczasowej automatyzacji.

Parowanie przez jednorazowy 12-cyfrowy kod lub QR (5 min/1 h/24 h/7 dni). Możesz blokować i usuwać telefony oraz unieważniać zaproszenia. Telefon nie otrzymuje konta HA. Serwer nie przyjmuje surowych współrzędnych telefonu.

## Dodawanie Companion (0.4.1)

Wybierz telefon z rejestru urządzeń Mobile App. Formularz ogranicza lokalizatory i sensory Bluetooth do tego telefonu i automatycznie wybiera encję, jeśli jest tylko jedna. Wybierz samochód z atrybutu `paired_devices` sensora Bluetooth Connection (nie musi być aktualnie połączony). Jeśli lista jest pusta, włącz sensor i uprawnienia Bluetooth w Companion, zaktualizuj sensory i odśwież listę. Backend weryfikuje przynależność encji oraz MAC. Istniejące wpisy telefonów pozostają bez zmian. Funkcjonalność nadal w trybie symulacji.

## Parowanie (0.4.2)

Najpierw zapisz konfigurację z adresem HTTPS, następnie wpisz nazwę telefonu i wygeneruj kod. Panel wyświetla potwierdzenie zapisu i trwały komunikat o powodzeniu lub błędzie obok przycisku. Kod ręczny jest zapisywany przed próbą renderowania QR i pozostaje dostępny, jeśli renderowanie QR się nie powiedzie. Nie zmienia to protokołu ani dotychczasowych ustawień.

## Zakres i ograniczenia

0.4.0 dodaje czujnik stanu bramy, konfigurowalne progi GPS/prędkości, telefon HA Companion, diagnostykę oraz indywidualne, trwałe blokady ponownego otwarcia w symulacji. Nowe telefony są domyślnie zablokowane; reset poza strefą bezpieczeństwa lub po 120 s ciągłych aktualnych danych Bluetooth rozłączonego w domu. Brak fizycznego sterowania i aplikacji Android. Poprzednia automatyzacja nadal powinna działać. Źródło Companion używa atrybutu speed w m/s i connected_paired_devices; świeżość jest szacowana na podstawie last_reported HA, a nie niezależnego znacznika pomiaru GPS. Raporty testowe mogą być fałszowane przez posiadacza klucza telefonu; nie są podstawą autoryzacji fizycznego otwarcia. Przed produkcyjnym wdrożeniem potrzebne są testy HA, aplikacji Android i zabezpieczeń (m.in. świeżość, powtórzenia, limity ruchu na brzegu sieci, bezpieczny stan bramy, zgoda użytkowników). Historia stanów może być zapisywana przez Recorder.

## Zaproszenia (0.4.3)

Każdy nowy kod jest szyfrowany Fernet; indeks weryfikacyjny HMAC-SHA256. Klucz lokalny znajduje się w `.storage/smart_gate_key`, dane w `.storage/smart_gate`. Oba pliki należy zachować w kopii zapasowej. Dostęp do obu plików umożliwia odzyskanie kodów; nie udostępniaj kopii. Lista nie zawiera kodów; administrator może wyświetlić, skopiować, ukryć, wymienić lub unieważnić zaproszenie. Starych kodów z 0.4.2 nie można odzyskać — wymiana zachowuje termin ważności i unieważnia poprzedni kod. Wygasłe wpisy są usuwane przy starcie i podczas działania. Brak klucza lokalnego powoduje odwołanie zaszyfrowanych zaproszeń, ale nie usuwa telefonów.

## Protokół Android v2 — testowy

Wszystkie żądania przez HTTPS z weryfikacją certyfikatu; odpowiedzi z danymi nie mogą być buforowane. Nie loguj kodów, nagłówków ani tokenów. Aplikacja powinna zapisać token w Android Keystore (np. zaszyfrowane dane z kluczem Keystore), nigdy w logach.

1. POST /api/smart_gate/pair z JSON {"code":"1234-5678-9012"}. Weryfikuje jednorazowy kod i zwraca id, token oraz pełną konfigurację (jak w punkcie 2).
2. POST /api/smart_gate/config bez ciała, nagłówki X-Smart-Gate-Id i X-Smart-Gate-Key. Tworzy nową sesję, unieważnia poprzednią i zwraca protocol=2, session, server_time (Unix sekundy), config_revision, interval, geofences (gate/reset/home), thresholds, privacy, test_mode. Użyj na starcie aplikacji, po restarcie HA lub po błędzie session_required. Nie wywołuj przy każdym raporcie. Sekwencja zaczyna się od 1 dla nowej sesji.
3. POST /api/smart_gate/report, te same nagłówki, JSON: {"session":"...","sequence":1,"sent_at":1730000000.0,"config_revision":"...","data":{"bluetooth_connected":true,"near_gate":false,"moving":true,"near_reset":true,"near_home":false,"speed_kmh":12.5,"gps_accuracy":4.2,"gps_age_s":0.8}}. sent_at to czas wysłania w sekundach Unix z uwzględnieniem różnicy zegara serwera. gps_age_s to wiek rzeczywistego pomiaru w chwili wysłania. Oblicz strefy lokalnie na podstawie aktualnej konfiguracji. Nie wysyłaj surowych współrzędnych. Przy braku GPS nie podawaj fikcyjnej dokładności/prędkości; pomiń opcjonalne liczby (bez nich nie ma symulacji). Utrzymuj najwyżej jeden raport w locie, nie kolejkuj starych pomiarów. Sukces zwraca aktualną konfigurację.
4. 403 access_denied: zatrzymaj raporty i pokaż brak dostępu. 409 session_required: pobierz nową sesję. 409 config_changed: zastosuj zwrócone strefy i rewizję, odrzuć stary pomiar. 409 replay/stale: odrzuć raport i wyślij świeży z wyższą sekwencją. 429 rate_limited: poczekaj. 400 invalid_report: błąd formatu. 503: chwilowa niedostępność, ponów z ograniczeniem częstotliwości. Nie wysyłaj tokenów do innego hosta po przekierowaniu.
5. Zwykły format raportu v1 nie jest już akceptowany. Dotychczasowe klucze telefonów i ważne zaproszenia pozostają obsługiwane. Companion nie korzysta z tego API.

Ochrona przed powtórzeniami obejmuje sesję (zmienia się po restarcie/ponownym połączeniu), rosnącą sekwencję, czas raportu i wersję konfiguracji. Nie dowodzi prawdziwości GPS ani Bluetooth; uprawniony telefon może sfabrykować raport. Przed fizycznym sterowaniem potrzebne są decyzje dotyczące modelu zaufania i niezależne testy bezpieczeństwa, w tym limitowanie ruchu na Cloudflare, bezpieczny czujnik stanu i blokada równoczesnych impulsów. Nie używaj raportów testowych do sterowania bramą.

Nie testowano jeszcze integracji na działającym HA.


## Zmiany w 0.5.0

- Trzy zakładki: Konfiguracja, Telefony, Historia. Dwa istniejące czujniki binary_sensor i trzy różne kombinacje ON/OFF. Nie powstaje dodatkowa encja bramy; nie zmieniamy configuration.yaml.
- Przykład Zamel: OFF/OFF zamknięta, OFF/ON pośrednia, ON/ON otwarta. Kierunek wyłącznie szacowany na podstawie przejść; przy nieznanym położeniu nie wysyłamy impulsów. Po utracie łączności stan pośredni nie pozwala potwierdzić kierunku.
- Wybór istniejących stref HA; czas rozłączenia BT w domu konfigurowalny 10–3600 s (domyślnie 120). Reset po parkowaniu nie wymaga świeżego GPS, ale otwieranie nadal wymaga świeżych danych.
- Globalna blokada zapisywana przed wywołaniem button.press. Po potwierdzeniu niezamkniętego stanu i kolejnym zamknięciu zwalnia się automatycznie. Po 10 s bez reakcji zapisujemy błąd, nie powtarzamy impulsu. Przy braku dowodu zakończenia cyklu (np. restart podczas ruchu, brak zmian czujników) wyłącz automatykę i fizycznie sprawdź zamknięcie przed ręcznym resetem globalnym. HA nie może samodzielnie zweryfikować, czy zatrzymane dane MQTT są rzeczywiście aktualne.
- Tryb testowy nie wysyła impulsów i nie utrzymuje fizycznej blokady cyklu; zapobiega wielokrotnej symulacji w tym samym przebiegu. Indywidualne blokady pozostają trwałe. Tryb rzeczywisty na tym etapie ograniczony do HA Companion i encji button; raporty przyszłej aplikacji Android nie mogą jeszcze uruchamiać napędu. Przed włączeniem konieczne jest wyłączenie starej automatyzacji; integracja nie kontroluje impulsów z pilota, SUPLA ani innych automatyzacji. Nie zastępuje zabezpieczeń napędu.
- Historia przypisuje decyzje użytkownikowi, opcjonalnie samochodowi, i operacje administracyjne administratorowi. Fizyczne zmiany stanu są przypisane systemowi, nie domniemanemu użytkownikowi. Filtry, wyszukiwanie, CSV, czyszczenie, okres 7/14/30/90 dni (domyślnie 30), limit 10 000 wpisów. Brak logowania każdej aktualizacji GPS.
- Po aktualizacji wybierz oba sensory i zapisz ustawienia. Istniejące telefony oraz zaproszenia pozostają zachowane. Poprzednie sekcje README opisują historyczne wersje; w razie rozbieżności obowiązuje ta sekcja.
- Najpierw test na HA bez sterowania fizycznego; dopiero po sprawdzeniu rzeczywistego sprzętu rozważ tryb rzeczywisty. Nie instaluj gałęzi deweloperskiej na produkcji bez kopii zapasowej.

## Mapa (0.5.4)

Czwarta zakładka administratora, Mapa, korzysta z lokalnie zainstalowanej karty HACS [Map Card](https://github.com/nathan-gs/ha-map-card). Instalacja karty jest niezależna od integracji. Smart Gate próbuje wczytać zasób z konfiguracji pulpitu lub standardowej lokalnej ścieżki HACS. Brak karty nie wpływa na automatykę.

Strefy pochodzą z zapisanej konfiguracji Smart Gate (brama zielona, reset czerwony, dom niebieski), a promienie z encji HA, także dla stref pasywnych. Mapa pokazuje pozycje aktywnych użytkowników Companion z istniejących encji device_tracker. Widok wszystkich użytkowników lub okolicy bramy, lista z czasem aktualizacji encji, dokładnością GPS i danymi Bluetooth; pozycje nieaktualne są oznaczone w liście. Brak dostępnego GPS nie daje znacznika. Zablokowane telefony nie są pokazywane na mapie. Nie tworzymy nowych encji ani historii tras, nie zmieniamy automatyki ani protokołu v2. Przyszła aplikacja Android nie przesyła obecnie współrzędnych — jej mapa wymaga oddzielnej aktualizacji protokołu i świadomej zgody użytkownika. Podkład mapy jest pobierany przez Map Card z OpenStreetMap, a dostawca podkładu może otrzymywać żądania kafelków z przeglądarki. Testy na działającym HA pozostają do wykonania.

## 0.5.5 — stan parowania

POST /api/smart_gate/status z tymi samymi nagłówkami ID i Key, bez ciała. Zwraca HTTP 200 {"pairing":"active"} lub {"pairing":"blocked"} dla poprawnego klucza, 403 {"error":"pairing_invalid"} dla usuniętego telefonu lub nieprawidłowego klucza, 503 gdy integracja nie jest gotowa. Nie zmienia sesji ani blokad i nie przyjmuje lokalizacji. Android 0.1.2 sprawdza stan również bez GPS; nie kasuje parowania przy zwykłym błędzie sieci lub blokadzie administracyjnej.

## 0.5.6 — Android 0.2.0

Status aktywnego telefonu zawiera stan bramy, własną nazwę, blokady, świeżość raportu, diagnostykę oraz ostatnią symulację. Nie ujawnia innych telefonów ani współrzędnych. POST /api/smart_gate/unpair unieważnia wyłącznie własny poprawny klucz (również zablokowany). Raporty v2 i algorytm sterowania nie zmieniają się; aplikacja nadal nie może otwierać fizycznej bramy. Przy utracie komunikacji nie należy traktować ostatniego stanu jako bieżącego.

### 0.5.7

Status telefonu zwraca informację o poprawności stref oraz przy aktywnej blokadzie i trwającym resecie w domu szacowany czas pozostały do zwolnienia blokady. Bez zmian w decyzjach o otwarciu, protokole raportowania ani danych parowania. Aktualizacja Android 0.2.2 działa także z 0.5.6, lecz bez tych dodatkowych informacji.
