# Smart Gate 0.4.2 (symulacja)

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

## Protokół testowy

POST /api/smart_gate/pair: JSON {"code":"..."}; zwraca id, token, interval, privacy, test_mode.
POST /api/smart_gate/report: nagłówki X-Smart-Gate-Id, X-Smart-Gate-Key; JSON {"bluetooth_connected":true,"near_gate":false,"moving":true}. Opcjonalnie near_reset, near_home jako wartości logiczne, oraz speed_kmh, gps_accuracy (m), gps_age_s (s) jako liczby. Do symulacji wymagane są kompletne aktualne dane jakości GPS, prędkości i stref. Raporty bez tych pól są przyjmowane, ale nie otwierają symulacji. Odpowiedź zwraca również thresholds. Odpowiedź zawiera geofence (zgodność z 0.2.0) oraz geofences (gate/reset/home). Brak GPS użytkownika w raportach. TLS musi być weryfikowany. Nie loguj kluczy ani zaproszeń.

Nie testowano jeszcze integracji na działającym HA.
