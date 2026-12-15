# Bestellsystem

Digitales Bestellsystem für Vereinsfeste: Zwei Kassen erfassen Bestellungen, ein Grilltablet zeigt offene Essensbestellungen in Echtzeit. Läuft lokal auf einem Raspberry Pi, kein Internet nötig. Konzept: [PDF](Bestellsystem_Vereinsfest_Konzept_Kompakt.pdf)

**Projektboard:** [GitHub-Projektboard](https://github.com/Tarik-g/bestellsystem/projects)

## Systemübersicht

- **Geräte:** 2 Kassenhandys, 1 Grilltablet, Raspberry Pi (WLAN, Server, Datenbank)
- **Zieltechnik:** React-Webapp, Spring Boot (REST + WebSockets), PostgreSQL
- **Stand heute:** Grundgerüst mit React-Frontend, Spring-Boot-Backend und PostgreSQL (Docker Compose). H2 läuft als Standard-Profil weiter. Security und WebSocket sind in der `pom.xml` auskommentiert.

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

**Backend mit H2 (ohne Docker):**

```bash
cd backend
./mvnw spring-boot:run
```

H2-Konsole: http://localhost:8081/h2-console, JDBC-URL `jdbc:h2:file:./data/productdb`, User `sa`, Passwort leer.
Achtung: `ddl-auto=create` legt das Schema im H2-Profil bei jedem Start neu an.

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

## Tests und Formatierung

```bash
cd backend && ./mvnw test
cd frontend && npm test
cd frontend && npm run lint
cd frontend && npm run format         # formatieren
cd frontend && npm run format:check   # nur prüfen
```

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
