# Bestellsystem

Digitales Bestellsystem für Vereinsfeste: Zwei Kassen erfassen Bestellungen, ein Grilltablet zeigt offene Essensbestellungen in Echtzeit. Läuft lokal auf einem Raspberry Pi, kein Internet nötig. Konzept: [PDF](Bestellsystem_Vereinsfest_Konzept_Kompakt.pdf)

**Projektboard:** [GitHub-Projektboard](https://github.com/Tarik-g/bestellsystem/projects)

## Systemübersicht

- **Geräte:** 2 Kassenhandys, 1 Grilltablet, Raspberry Pi (WLAN, Server, Datenbank)
- **Zieltechnik:** React-Webapp, Spring Boot (REST + WebSockets), PostgreSQL
- **Stand heute** – Die Kassen erfassen Verkäufe. Der Grillplatz zeigt die Bestellungen live an und schließt die Ausgabe mit einem Tipp auf **Fertig** ab. Das PostgreSQL-Profil stellt außerdem die Produktverwaltung und die Auswertung bereit. H2 bleibt das Standardprofil für den Starttest.

## Betrieb mit Docker

Mit [Docker Compose für das Fest](infra/docker.md) laufen React und Spring Boot in einem App-Container und PostgreSQL in einem zweiten. Für HTTPS und WebSockets im lokalen Netz lässt sich Caddy ergänzen. Die Anleitung enthält auch den Offline-Export für den 64-Bit-Raspberry-Pi und den isolierten Test `npm --prefix frontend run test:docker`.

Der folgende Entwicklungsstart mit separatem Vite-Server verwendet weiterhin `docker-compose.yml` und eine eigene Datenbank.

## Voraussetzungen

- Java 21 ([Temurin](https://adoptium.net/de/temurin/releases?version=21&os=any&arch=any))
- Git
- IntelliJ IDEA mit Lombok-Plugin und aktiviertem Annotation Processing
- Maven ist nicht nötig, der Wrapper (`mvnw`) ist dabei
- Docker mit Docker Compose
- Node.js 20 oder neuer

## Starten

```bash
git clone https://github.com/Tarik-g/bestellsystem.git
cd bestellsystem
cp .env.example .env          # Windows: copy .env.example .env
```

**Backend mit PostgreSQL:**

```bash
docker compose up -d
cd backend
./mvnw spring-boot:run -Dspring-boot.run.profiles=postgres   # Windows: mvnw.cmd ...
```

Flyway legt das Schema im PostgreSQL-Profil beim Start an. Die versionierten SQL-Dateien liegen unter `backend/src/main/resources/db/migration/`. Bereits angewendete Migrationen bleiben unverändert. Für Änderungen kommt eine neue Version hinzu.

**Backend mit H2 (ohne Docker):**

```bash
cd backend
./mvnw spring-boot:run
```

H2-Konsole: http://localhost:8081/h2-console, JDBC-URL `jdbc:h2:file:./data/productdb`, User `sa`, Passwort leer.
Achtung: `ddl-auto=create` legt das Schema im H2-Profil bei jedem Start neu an. Dieses Profil dient dem Starttest. Das fachliche Schema setzt PostgreSQL voraus.

**Frontend:**

```bash
cd frontend
npm ci
npm run dev                   # http://localhost:5173
```

**Health-Check:**

```bash
curl http://localhost:8081/actuator/health    # "status":"UP"
```

## Datenmodell und Bestellablauf

- `product.price_cents` ist der globale Standardpreis. Über `event_product` wählt jede Veranstaltung ihr Sortiment. Mit `price_override_cents` kann sie für ein einzelnes Produkt einen eigenen Preis festlegen. Beide Preise sind ganze Centbeträge ab 1 Cent. Bei `NULL` gilt wieder der aktuelle Standardpreis.
- Die SQL-Sicht `event_menu` liefert je `event_id` und `product_id` den gültigen Preis in `price_cents`. Sie berücksichtigt nur aktive Produkte mit aktiver Zuordnung. Für den Verkauf ist das Menü der aktiven Veranstaltung zu verwenden.
- `event.start_date` und `event.end_date` schließen beide Veranstaltungstage ein. Bei einem eintägigen Fest sind beide Daten gleich. V3 übernimmt bestehende Veranstaltungen als eintägige Feste. Höchstens eine Veranstaltung ist aktiv. Die Bestellnummern sind je Veranstaltung und Kasse eindeutig. F001 und M001 beginnen mit dem nächsten Fest wieder von vorn. Ein Tageswechsel während des Fests setzt die Nummern nicht zurück.
- Beim Bestellen sind Name, Kategorie und gültiger Einzelpreis aus `event_menu` in `order_item` zu übernehmen. Spätere Änderungen am Katalog und am Veranstaltungspreis lassen diese Werte unverändert. Die Position muss zur selben Veranstaltung gehören wie die Bestellung und das angebotene Produkt.
- PostgreSQL blockiert `DELETE` und `TRUNCATE` auf `orders` und `order_item`. Bestellungen haben die Zustände `OPEN` und `COMPLETED`.
- Die SQL-Sicht `open_grill_items` liefert ausschließlich Essenspositionen offener Bestellungen. Die Grillabfrage filtert nach `event_id` und sortiert nach `created_at` und `order_id`.

Die Kasse schickt eine Bestellung direkt bei der Bezahlung ab. Jede neue Bestellung gilt damit als bezahlt (`PAID`). Gäste holen Getränke selbst ab. Reine Getränkebestellungen sind sofort abgeschlossen (`COMPLETED`). Bestellungen mit Essen bleiben bis zur Ausgabe offen (`OPEN`). Am Grill erscheinen nur die Essenspositionen.

## Arbeitsplätze und Anmeldung

Vite leitet im Entwicklungsbetrieb `/api` an `http://127.0.0.1:8081` weiter. Browser und API verwenden damit denselben Ursprung. Für den Einsatz beim Fest sind Oberfläche und API unter derselben HTTPS-Adresse bereitzustellen.

| Auswahl | Rolle in der Sitzung | Konfiguration im PostgreSQL-Profil |
|---|---|---|
| Frauenkasse | `F` | `PIN_F_HASH` |
| Männerkasse | `M` | `PIN_M_HASH` |
| Grillplatz | `GRILL` | `PIN_GRILL_HASH` |
| Administration | `ADMIN` | `ADMIN_PASSWORD_HASH` |

Für jeden Arbeitsplatz eine eigene sechsstellige PIN wählen. Führende Nullen zählen mit. Die PINs wie das Adminpasswort unten einzeln mit BCrypt hashen und die Hashes in der lokalen `.env` hinterlegen. Nach einem Neustart des Backends ist jede konfigurierte Rolle verfügbar. Leere Werte lassen die jeweilige Anmeldung deaktiviert.

Die PIN-Anmeldung verwendet `POST /api/pin/login` mit den Formularfeldern `role` und `pin` sowie einem CSRF-Token. Die fünfte falsche Eingabe innerhalb einer Folge mit weniger als 60 Sekunden Abstand sperrt die Rolle für 60 Sekunden auf allen Geräten. Weitere Versuche liefern HTTP 429 und die verbleibenden Sekunden in `Retry-After`. Die Sperre gilt pro Serverprozess und endet auch bei dessen Neustart.

`GET /api/session` liefert nach erfolgreicher Anmeldung die serverseitige Rolle und sonst HTTP 401. Die Sitzung läuft nach 12 Stunden Inaktivität ab. Beim Wechsel des Arbeitsplatzes mit `POST /api/logout` abmelden.

Pro Kasse ist auf dem Server eine Sitzung gleichzeitig erlaubt. F und M können parallel arbeiten. Ein zweites Handy erhält bei korrekter PIN für eine belegte Kasse HTTP 409. Zum Gerätewechsel auf dem ersten Handy **Abmelden** wählen. Das Schließen des Browsers lässt die Kasse bis zum Sitzungsablauf belegt. Die Sperre gilt pro Serverprozess.

## Bestellungen und Grillplatz

### Verkauf am Handy

1. Nach der Anmeldung zeigt der Buchstabe oben links die Kasse **F** oder **M**. Jedes Tippen auf eine Produktkachel erhöht die Menge um eins. Unter **Offen** sieht jede Kasse nur ihre eigenen offenen Bestellungen. Beim Wechsel zurück bleibt die Auswahl erhalten.
2. Unter **Warenkorb prüfen** lassen sich die Mengen mit Plus und Minus korrigieren. Bei Menge null entfällt die Position. Für die Rückgeldberechnung den erhaltenen Betrag eingeben oder einen Geldschein auswählen. Wer selbst rechnet, lässt das Feld leer.
3. Sobald das Geld vorliegt, **Bezahlt & absenden** antippen. Die Bestellung ist damit endgültig. Nur Bestellungen mit Essen erhalten eine Abholnummer. Nach F001 folgt auch dann F002, wenn dazwischen mehrere Gäste nur Getränke kaufen. Getränke holt der Gast selbst ab.
4. Der Beleg bleibt bis **Nächster Gast** stehen. Fehlt die Bestätigung, im selben Tab **Erneut senden** wählen. Die Kasse behält den Anfrageschlüssel auch beim Neuladen des Tabs. Vor einem Geräte- oder Veranstaltungswechsel die Bestätigung abwarten.

Beim Update auf V8 entfernt die Datenbank die bisher unsichtbaren Nummern abgeschlossener reiner Getränkeverkäufe. Bereits ausgegebene Essensnummern bleiben gültig. Bestehende Lücken vor der höchsten ausgegebenen Nummer bleiben daher erhalten.

### Bestell-API

Nach der PIN-Anmeldung als F oder M sendet die Kasse `POST /api/orders` mit JSON, dem aktuellen CSRF-Token aus `GET /api/csrf` und dem Header `Idempotency-Key`. Die Kasse erzeugt pro neuer Bestellung eine UUID. Die Produkt-IDs stammen aus `GET /api/products`.

```json
{
  "items": [
    { "productId": 1, "quantity": 2 },
    { "productId": 2, "quantity": 1 }
  ]
}
```

- Die Kasse ergibt sich aus der Sitzung. Preise und Gesamtsumme berechnet der Server in Cent aus dem Sortiment des aktiven Fests. Das Backend ignoriert einen mitgesendeten `paymentStatus` und setzt ihn bei der Erstellung immer auf `PAID`.
- Die Kassenoberfläche sendet die angezeigte Summe im optionalen Feld `expectedTotalCents` mit. Weicht die berechnete Summe bei einer neuen Bestellung ab, liefert die API HTTP 409. Die Kasse lädt das Sortiment neu und fordert eine erneute Prüfung an. Bei einer Wiederholung einer bereits gespeicherten Bestellung gilt der ursprüngliche Beleg.
- HTTP 201 liefert den Beleg mit `id`, `orderNumber`, `status`, `paymentStatus`, `totalCents` und `items`. Bei reinen Getränkeverkäufen ist `orderNumber` gleich `null`. Jeder Verkauf hat eine eigene interne `id` und zählt zum Umsatz. Die Positionen einer abgeschickten Bestellung lassen sich weder bearbeiten noch löschen.
- Bei einem Verbindungsabbruch dieselbe UUID und dieselben Positionen in derselben Reihenfolge erneut senden. Innerhalb derselben Veranstaltung und Kasse liefert das Backend den gespeicherten Beleg. Eine neue UUID erzeugt eine neue Bestellung.
- Ungültige Mengen und fehlende Schlüssel führen zu HTTP 400. Bei geändertem Inhalt unter demselben Schlüssel, fehlender aktiver Veranstaltung oder nicht verfügbarem Produkt liefert die API HTTP 409.
- Der Grillplatz ruft als `GRILL` mit `GET /api/grill/orders` die offenen Essensbestellungen beider Kassen für das aktive Fest ab. Die älteste Bestellung erscheint zuerst. Die Liste enthält weder Getränke noch Preise.

### Übergabe und Auswertung

1. Nach der Anmeldung am **Grillplatz** stehen die ältesten Bestellungen oben. F und M zeigen die Kasse an. Die Wartezeit seit Bestellung wird nach 10 Minuten orange und nach 15 Minuten rot. Ein kurzer Ton meldet neue Essensbestellungen. Über **Ton an** lässt er sich ausschalten. Blockiert der Browser die Wiedergabe, **Ton aktivieren** antippen.
2. **Noch zuzubereiten** summiert die offenen Essensmengen beider Kassen. Das Essen dem Gast geben und **Fertig** antippen. Die Bestellung wechselt direkt von `OPEN` auf `COMPLETED` und verschwindet aus Liste und Mengen. Bei fehlender Bestätigung lädt die App den aktuellen Stand erneut.
3. Bei F-Bestellungen sieht die Frauenkasse sofort die fertige Nummer, auch während eines weiteren Verkaufs. **Gesehen** entfernt nur den jeweiligen Hinweis. Ungelesene Hinweise des aktiven Fests erscheinen nach Neuladen oder Wiederverbindung erneut. Für die Männerkasse und bei reinen Getränkeverkäufen gibt es keine solche Meldung.

Beim Update von V9 auf V10 bleiben noch nicht übergebene Bestellungen als offen sichtbar. Bereits erfasste Zeitpunkte bleiben für die Historie erhalten. Für einen späteren Bondruck steht das Ereignis `ORDER_COMPLETED` mit Kasse und Bestell-ID zur Verfügung. Aktuell druckt der Grillplatz keine Bons.

Für die Übergabe die interne `id` aus der Grillübersicht verwenden. Die sichtbare Bestellnummer wie `F001` kann bei einem späteren Fest erneut vorkommen. Die POST-Anfrage benötigt die Sitzung und einen CSRF-Token. Der Body bleibt leer.

| Endpunkt | Rolle | Wirkung |
|---|---|---|
| `POST /api/grill/orders/{id}/complete` | GRILL | Schließt die offene Bestellung ab und speichert den Übergabezeitpunkt. |
| `GET /api/orders/finished` | F | Liefert noch ungelesene F-Nummern des aktiven Fests in Reihenfolge der Ausgabe. |
| `POST /api/orders/finished/{id}/seen` | F | Bestätigt den Hinweis zur Bestellung. Bestellung und Umsatz bleiben erhalten. |
| `GET /api/grill/quantities` | GRILL | Liefert nur noch zuzubereitende Mengen (`OPEN`) beider Kassen im aktiven Fest. |
| `GET /api/admin/events/{eventId}/sales` | ADMIN | Liefert verkaufte Stückzahl (`quantity`) und Umsatz in Cent (`totalCents`) für das gewählte Fest sowie je Produkt (`products`). |

Der Grillplatz kann nur offene Bestellungen des aktiven Fests abschließen. Bei Erfolg liefert die API HTTP 204. Bei doppelter Bestätigung erhält die zweite Anfrage HTTP 409. Eine falsche Rolle erhält HTTP 403. Bei unbekannten IDs und Bestellungen anderer Feste folgt HTTP 404. Die Fehlermeldung steht in `detail`.

Die Auswertung zählt alle bezahlten Bestellungen der Veranstaltung zu den gespeicherten Verkaufspreisen.

### Live-Ansicht und Wiederverbindung

Nach der Anmeldung öffnet die App `/api/orders/live` als WebSocket über denselben Host wie die Oberfläche. Die Sitzung bestimmt den Arbeitsplatz. Beim Betrieb hinter einem Proxy müssen WebSocket-Upgrades für diesen Pfad und das Sitzungscookie weitergeleitet werden. Vite übernimmt das in der Entwicklung. Bei HTTPS verwendet die App `wss`.

| Rolle | Abruf der offenen Bestellungen | Inhalt |
|---|---|---|
| F oder M | `GET /api/orders` | Nur die eigenen offenen Bestellungen des aktiven Fests mit allen Positionen |
| GRILL | `GET /api/grill/orders` | Offenes Essen beider Kassen im aktiven Fest |

1. Erst wenn das Gerät angemeldet und beim Server für Änderungen registriert ist, erhält es `READY`. Es lädt dann seine aktuelle Liste über HTTP.
2. Bei einer neuen Essensbestellung und bei Übergabe erhalten der Grill und die zugehörige Kasse jeweils nach dem Speichern `ORDER_CREATED` oder `ORDER_COMPLETED` mit der `orderId`. Eine reine Getränkebestellung ist direkt abgeschlossen. Sie verändert die offenen Listen nicht.
3. Die App lädt die Liste für jede neue Kombination aus Ereignistyp und Bestell-ID erneut. Doppelte Meldungen innerhalb derselben Verbindung sowie überholte HTTP-Antworten werden verworfen.
4. Alle 15 Sekunden sendet die App `PING`. Bleibt `PONG` sieben Sekunden lang aus oder bricht die Verbindung ab, blendet sie die alte Liste aus. Sie prüft die Sitzung vor jedem neuen Verbindungsversuch. Die Wartezeit steigt von einer auf maximal 15 Sekunden. Nach dem nächsten `READY` lädt sie den aktuellen Stand einschließlich aller verpassten Änderungen. Bei abgelaufener Sitzung erscheint die Anmeldung.

Bei Änderungen an bestehenden Produkten oder an der Zuordnung zu einem Fest erhalten beide Kassen nach dem Speichern `MENU_CHANGED`. Der Grill erhält diese Nachricht nicht. Bei `READY` und `MENU_CHANGED` lesen die Kassen die aktuellen Produkte über `GET /api/products`. Ändert sich ein Artikel im Warenkorb, fordert die Kasse vor dem Bezahlen eine erneute Prüfung an. Nicht mehr angebotene Produkte entfallen. Bereits bezahlte Bestellungen behalten ihre Namen und Preise.

## Produktverwaltung und Kassen-API

Nach der Anmeldung unter **Administration** stehen zwei Bereiche zur Verfügung.

- **Produktkatalog** enthält auch deaktivierte Produkte. Name, Kategorie und Standardpreis gelten für alle Feste. Neue Produkte müssen für das jeweilige Fest ausgewählt werden. Globales Deaktivieren erfordert eine Bestätigung. Beim Reaktivieren gelten bisherige Zuordnungen wieder.
- **Sortiment fürs Fest** zeigt Name und Zeitraum der aktiven Veranstaltung. Über **Ändern** ein Produkt für dieses Fest anbieten oder herausnehmen. Ein abweichender Preis gilt nur für dieses Fest. Das Feld leeren und speichern, um wieder den Standardpreis zu verwenden. Ohne aktive Veranstaltung lässt sich weiterhin der Katalog bearbeiten.

Preise in Euro mit höchstens zwei Nachkommastellen eingeben. Sowohl `1,50` als auch `1.50` entsprechen 150 Cent.

Für den Produktkatalog das Profil `postgres` verwenden. Der Benutzer `admin` wird nur mit konfiguriertem BCrypt-Hash eingerichtet. Ohne Hash bleibt die Verwaltung gesperrt. Die Kasse kann das Sortiment trotzdem lesen.

1. Einen BCrypt-Hash lokal erzeugen. Mit Docker und einem interaktiven Terminal geht das über `docker run --rm -it httpd:2.4-alpine htpasswd -nBC 12 admin`. Das Passwort zweimal im Terminal eingeben.
2. Aus der Ausgabe `admin:$2y$...` nur den Hash ab dem ersten Dollarzeichen als Wert für `ADMIN_PASSWORD_HASH` in der lokalen `.env` im Projektstamm eintragen. Das Passwort selbst gehört weder in die Datei noch in den Quellcode.
3. Das Backend neu starten. Für den Einsatz im Veranstaltungsnetz die Oberfläche und API unter derselben HTTPS-Adresse bereitstellen. Die lokale Entwicklung verwendet HTTP auf localhost.

Die Anmeldung verwendet ein Sitzungscookie. Der Client behält Cookies über alle Anfragen hinweg. Vor dem Anmelden und nach einem Wechsel der Sitzung ruft er `GET /api/csrf` auf. Für alle POST- und PUT-Anfragen sendet er den Wert `token` unter dem in `headerName` angegebenen HTTP-Header. Der Login verwendet `application/x-www-form-urlencoded`, Produkt- und Angebotsdaten verwenden JSON.

| Methode und Pfad | Funktion |
|---|---|
| `GET /api/products` | Öffentliches Sortiment der aktiven Veranstaltung mit effektivem Preis. Ohne aktives Fest ist die Liste leer. |
| `POST /api/admin/login` | `username=admin` und `password` als Formularfelder. Erfolg liefert 204. |
| `POST /api/admin/logout` | Beendet die Sitzung und liefert 204. |
| `GET /api/admin/products` | Globaler Katalog inklusive deaktivierter Produkte |
| `POST /api/admin/products` | Produkt anlegen. Die Antwort enthält die vergebene ID. |
| `PUT /api/admin/products/{id}` | Vollständige Produktdaten ersetzen. Zum Deaktivieren `active` auf `false` setzen. |
| `GET /api/admin/events` | Veranstaltungen mit ID, Name, Zeitraum und Aktivstatus |
| `GET /api/admin/events/{eventId}/products` | Gespeicherte Zuordnungen mit Aktivstatus und optionalem Veranstaltungspreis |
| `PUT /api/admin/events/{eventId}/products/{productId}` | Zuordnung anlegen oder ersetzen. Ein fehlender oder auf `null` gesetzter Preis stellt den Standardpreis wieder her. |

Ein Produkt für den globalen Katalog

```json
{"name":"Köfte","category":"FOOD","priceCents":500,"active":true}
```

Die Zuordnung für ein Fest mit einem Preis von 6,00 €

```json
{"active":true,"priceOverrideCents":600}
```

Eine neue Datenbank enthält noch keine Veranstaltung. Die Admin-API verwaltet Produkte für bereits angelegte Feste. Für eine lokale Testveranstaltung einmalig in einer frischen Entwicklungsdatenbank ausführen

```sql
INSERT INTO event (name, start_date, end_date, active)
VALUES ('Sommerfest', CURRENT_DATE, CURRENT_DATE + 2, true);
```

Bei ungültigen Feldwerten liefert die API HTTP 400 mit Feldmeldungen unter `errors`. HTTP 401 weist auf fehlende oder falsche Anmeldedaten hin. Bei fehlendem oder ungültigem CSRF-Token liefert die API HTTP 403.

## Tests und Formatierung

Der [Abnahmeplan für das Vereinsfest](infra/abnahme.md) beschreibt den gemeinsamen Test beider Kassen mit dem Grill, den WLAN-Ausfall und den Neustart des Raspberry Pi. Die Zielhardware wird getrennt vom lokalen Testlauf bewertet.

Für `./mvnw test` muss Docker laufen. Testcontainers startet ein eigenes PostgreSQL 16 für die Datenbanktests. Der Compose-Dienst kann dabei ausgeschaltet bleiben. Der H2-Starttest nutzt eine separate In-Memory-Datenbank.

```bash
cd backend && ./mvnw test
cd frontend && npm test
cd frontend && npm run test:e2e
cd frontend && npm run lint
cd frontend && npm run format         # formatieren
cd frontend && npm run format:check   # nur prüfen
```

Die Playwright-Tests benötigen ebenfalls Docker. Sie starten eigene Server auf 127.0.0.1 mit den Ports 15173 und 18081 und ein separates PostgreSQL 16 mit Testfest und Testzugängen. Ein Test verbindet Kasse und Grill mit dem echten Backend. Die Tests für Verbindungsverlust, Duplikate und verzögerte Antworten simulieren diese Situationen gezielt im Browser. Unter Windows läuft der Test mit Edge. Auf anderen Systemen zuerst im Frontend `npx playwright install chromium` ausführen. Über `PW_CHANNEL` lässt sich der Browserkanal wählen.

Die `.env` wird nicht eingecheckt, nur `.env.example`.

## Verzeichnisstruktur

```text
backend/                             Spring Boot (pom.xml, src/main, src/test)
frontend/                            React + TypeScript (Vite)
docker-compose.yml                   PostgreSQL für die lokale Entwicklung
Dockerfile                            React-Build und Spring Boot im selben Image
compose.app.yaml                      App und PostgreSQL für den Betrieb
compose.https.yaml, Caddyfile          Optionaler HTTPS-Zugang im Festnetz
.env.example                         Vorlage für Zugangsdaten (.env nicht einchecken)
data/                                H2-Datenbankdatei (lokal, nicht im Git)
infra/                               Infrastruktur-Dokumente
Bestellsystem_...Konzept_Kompakt.pdf Fachliches Konzept
```

## Branch- und Pull-Request-Workflow

Einfach direkt auf `main` pushen.

1. Ticket im [Board](https://github.com/Tarik-g/bestellsystem/projects) wählen und dir zuweisen.
2. `git switch main && git pull`
3. `cd backend && ./mvnw test` und `cd frontend && npm test` ausführen.
4. Committen und pushen.

## Commits

- Kleine Commits, einer pro Änderung.
- Format: `<typ>: <Beschreibung im Imperativ>` mit Typ `feat`, `fix`, `docs`, `test`, `refactor` oder `chore`.
- Beispiel: `feat: Füge Endpunkt zum Anlegen einer Bestellung hinzu`
- Keine Passwörter, kein `target/`, kein Code, der den Build bricht.

## Reviews

- Geprüft wird: Ticket erfüllt, Code verständlich, Tests vorhanden und grün, keine Zugangsdaten im Commit.
- Commits möglichst klein halten .
