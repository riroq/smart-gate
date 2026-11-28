# Smart Gate 0.4.3 (symulacja)

Integracja Home Assistant do zarządzania telefonami i przygotowania automatycznego otwierania bramy. **Nie steruje jeszcze bramą.** Nie podłączaj encji testowych do fizycznego sterowania.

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
