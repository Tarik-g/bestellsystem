# Bestellsystem

Digitales Bestellsystem für Vereinsfeste: Zwei Kassen erfassen Bestellungen, ein Grilltablet zeigt offene Essensbestellungen in Echtzeit. Läuft lokal auf einem Raspberry Pi, kein Internet nötig. Konzept: [PDF](Bestellsystem_Vereinsfest_Konzept_Kompakt.pdf)

**Projektboard:** [GitHub-Projektboard](https://github.com/Tarik-g/bestellsystem/projects)

## Systemübersicht

- **Geräte:** 2 Kassenhandys, 1 Grilltablet, Raspberry Pi (WLAN, Server, Datenbank)
- **Zieltechnik:** React-Webapp, Spring Boot (REST + WebSockets), PostgreSQL
- **Stand heute:** Spring-Boot-Grundgerüst mit H2-Datenbank. PostgreSQL, Security und WebSocket sind in der `pom.xml` auskommentiert. Das Frontend fehlt noch.

## Voraussetzungen

- Java 21 ([Temurin](https://adoptium.net/de/temurin/releases?version=21&os=any&arch=any))
- Git
- IntelliJ IDEA mit Lombok-Plugin und aktiviertem Annotation Processing
- Maven ist nicht nötig, der Wrapper (`mvnw`) ist dabei

## Starten

```bash
git clone https://github.com/Tarik-g/bestellsystem.git
cd bestellsystem
./mvnw spring-boot:run      # Windows: mvnw.cmd spring-boot:run
./mvnw test                 # Tests
```

App: http://localhost:8081

H2-Konsole: http://localhost:8081/h2-console
JDBC-URL `jdbc:h2:file:./data/productdb`, User `sa`, Passwort leer.

Achtung: `ddl-auto=create` legt das Schema bei jedem Start neu an, alle Daten sind dann weg.

## Verzeichnisstruktur

```text
src/main/java/com/bestellsystem/     Anwendungscode
src/main/resources/                  application.properties (Port, DB, H2)
src/test/java/com/bestellsystem/     Tests
data/                                H2-Datenbankdatei (lokal)
pom.xml                              Build und Dependencies
Bestellsystem_...Konzept_Kompakt.pdf Fachliches Konzept
```

## Branch- und Pull-Request-Workflow

Nie direkt auf `main` pushen.

1. Ticket im [Board](https://github.com/Tarik-g/bestellsystem/projects) wählen und dir zuweisen.
2. `git switch main && git pull`
3. `git switch -c feature/kurze-beschreibung` (auch `fix/`, `docs/`, `chore/`)
4. Committen und pushen.
5. Vor dem PR: `main` einarbeiten und `./mvnw test` ausführen.
6. Pull Request gegen `main` öffnen: kurz beschreiben, was sich ändert, Ticket verlinken (`Closes #Nr`).
7. Nach der Freigabe mergt der Autor per **Squash and merge** und löscht den Branch.

## Commits

- Kleine Commits, einer pro Änderung.
- Format: `<typ>: <Beschreibung im Imperativ>` mit Typ `feat`, `fix`, `docs`, `test`, `refactor` oder `chore`.
- Beispiel: `feat: Füge Endpunkt zum Anlegen einer Bestellung hinzu`
- Keine Passwörter, kein `target/`, kein Code, der den Build bricht.

## Reviews

- Mindestens **1 Approve** von einem anderen Teammitglied, nie selbst freigeben.
- Review beginnt innerhalb von **1 Arbeitstag**.
- Geprüft wird: Ticket erfüllt, Code verständlich, Tests vorhanden und grün, keine Zugangsdaten im Commit.
- Kleinigkeiten mit `Nit:` markieren, bei echten Problemen *Request changes*.
- PRs klein halten (Richtwert unter 400 Zeilen).
