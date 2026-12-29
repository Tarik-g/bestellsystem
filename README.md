# Bestellsystem

Digitales Bestellsystem für Vereinsfeste: Zwei Kassen erfassen Bestellungen, ein Grilltablet zeigt offene Essensbestellungen in Echtzeit. Läuft lokal auf einem Raspberry Pi, kein Internet nötig. Konzept: [PDF](Bestellsystem_Vereinsfest_Konzept_Kompakt.pdf)

**Projektboard:** [GitHub-Projektboard](https://github.com/Tarik-g/bestellsystem/projects)

## Systemübersicht

- **Geräte:** 2 Kassenhandys, 1 Grilltablet, Raspberry Pi (WLAN, Server, Datenbank)
- **Zieltechnik:** React-Webapp, Spring Boot (REST + WebSockets), PostgreSQL
- **Stand heute:** Das PostgreSQL-Profil stellt den Produktkatalog, die Sortimente und die geschützte Admin-API bereit. H2 bleibt das Standardprofil für den Starttest. React-Oberflächen, Bestelllogik und WebSockets folgen.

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
- PostgreSQL blockiert `DELETE` und `TRUNCATE` auf `orders` und `order_item`. Bei einem Storno setzt das Backend den Status auf `CANCELLED`. Bestellung, Positionen und Bestellnummer bleiben erhalten.
- Die SQL-Sicht `open_grill_items` liefert ausschließlich Essenspositionen offener Bestellungen. Die Grillabfrage filtert nach `event_id` und sortiert nach `created_at` und `order_id`.

Für die Bestelllogik in #5 und #6 gilt folgende Regel. Gäste holen bezahlte Getränke selbst ab. Bei reinen Getränkebestellungen setzt die Kasse mit der Zahlung den Status auf `COMPLETED`. Bei gemischten Bestellungen gilt die Getränkeausgabe mit der Zahlung als erledigt. Das Essen bleibt bis zur Übergabe offen. Die automatische Statusänderung und die Nummernvergabe sind Aufgaben des Backends.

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

`GET /api/session` liefert nach erfolgreicher Anmeldung die serverseitige Rolle und sonst HTTP 401. Die Sitzung läuft nach 12 Stunden Inaktivität ab. Beim Wechsel des Arbeitsplatzes mit `POST /api/logout` abmelden. Die Rollenanzeige bestätigt die Anmeldung. Die Arbeitsoberflächen folgen in #8, #9 und #10.

## Produktverwaltung und Kassen-API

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

Für `./mvnw test` muss Docker laufen. Testcontainers startet ein eigenes PostgreSQL 16 für die Datenbanktests. Der Compose-Dienst kann dabei ausgeschaltet bleiben. Der H2-Starttest nutzt eine separate In-Memory-Datenbank.

```bash
cd backend && ./mvnw test
cd frontend && npm test
cd frontend && npm run test:e2e
cd frontend && npm run lint
cd frontend && npm run format         # formatieren
cd frontend && npm run format:check   # nur prüfen
```

Die Playwright-Tests starten eigene Server auf 127.0.0.1 mit den Ports 15173 und 18081. Sie verwenden eine H2-Datenbank im Speicher und eigene Testzugänge. Unter Windows läuft der Test mit Edge. Auf anderen Systemen zuerst im Frontend `npx playwright install chromium` ausführen. Über `PW_CHANNEL` lässt sich der Browserkanal wählen.

Die `.env` wird nicht eingecheckt, nur `.env.example`.

## Verzeichnisstruktur

```text
backend/                             Spring Boot (pom.xml, src/main, src/test)
frontend/                            React + TypeScript (Vite)
docker-compose.yml                   PostgreSQL für die lokale Entwicklung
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
