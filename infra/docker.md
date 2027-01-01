# Festkasse mit Docker Compose

Die Installation benötigt Docker mit Compose und Linux-Containern. Getestet mit Docker Desktop und Compose 5.4.0. Für die HTTPS-Erweiterung muss Compose [`!reset`](https://docs.docker.com/reference/compose-file/merge/) unterstützen. Die ARM64-Variante benötigt ein 64-Bit-System. Der Server braucht im Betrieb weder Node.js noch eine separate Java-Installation.

## Konfiguration

Alle Befehle im Verzeichnis der Compose-Dateien ausführen. Die App verwendet das Compose-Projekt `festkasse`. Die Entwicklerdatenbank aus `docker-compose.yml` bleibt getrennt.

1. `.env.fest.example` einmalig als `.env.fest` kopieren. Die Datei enthält Zugangsdaten und gehört nur auf den Server. Unter Linux mit `chmod 600 .env.fest` schützen.
2. Vor dem ersten Start ein eigenes zufälliges `DB_PASSWORD` eintragen. Das PostgreSQL-Image initialisiert das Volume einmal. Spätere Änderungen der Datei ändern kein bestehendes Datenbankpasswort.
3. Je einen BCrypt-Hash für das Adminpasswort und für drei unterschiedliche sechsstellige PINs vorbereiten. Auf einem Rechner mit Docker geht das interaktiv mit `docker run --rm -it httpd:2.4-alpine htpasswd -nBC 12 admin`. Jeweils nur den Teil nach `admin:` zwischen die einfachen Anführungszeichen kopieren. So bleiben die Dollarzeichen erhalten. Leere Hashes sperren den jeweiligen Arbeitsplatz.
4. Gleichnamige Umgebungsvariablen in der Shell haben Vorrang. Insbesondere vor einem Wechsel zwischen Test und Fest prüfen, welche Konfiguration verwendet wird.

## Lokaler Start mit Internet zum Bauen

```sh
docker compose --env-file .env.fest -f compose.app.yaml build app
docker compose --env-file .env.fest -f compose.app.yaml up -d --wait --no-build
```

[Startseite](http://127.0.0.1:8081) und [Healthcheck](http://127.0.0.1:8081/actuator/health) sind nur auf dem Server erreichbar. PostgreSQL hat keinen veröffentlichten Port. Spring Boot liefert das gebaute Frontend aus, führt beim Start die Flyway-Migrationen aus und nutzt den internen Datenbanknamen `db`.

## Offline-Paket für den Pi vorbereiten

Auf dem Build-Rechner mit Internet und einem Docker-Image-Speicher mit Unterstützung für mehrere Plattformen ausführen. Das Archiv nach jeder Änderung an der Anwendung neu erstellen. Die Tags von PostgreSQL und Caddy können sich bei späteren Downloads ändern. Für einen reproduzierbaren Einsatz das geprüfte Archiv aufbewahren.

```sh
docker buildx build --platform linux/arm64 --load -t bestellsystem:pi .
docker pull --platform linux/arm64 postgres:16
docker pull --platform linux/arm64 caddy:2-alpine
docker image save --platform linux/arm64 -o festkasse-arm64.tar bestellsystem:pi postgres:16 caddy:2-alpine
```

Diese Dateien zusammen auf den Pi kopieren.

- `festkasse-arm64.tar`
- `compose.app.yaml` und `compose.https.yaml`
- `Caddyfile`
- `.env.fest.example` als Vorlage für die lokale Konfiguration

Auf dem Pi die Konfiguration wie oben anlegen. `APP_IMAGE=bestellsystem:pi` setzen. Für den Festbetrieb `FEST_HOST` auf die feste LAN-IP oder den im Festnetz auflösbaren Namen ohne Protokoll und Port setzen. `HTTPS_BIND` ist die lokale LAN-IP des Servers, zum Beispiel `192.168.10.2`. Der Standardwert `127.0.0.1` ist nur für lokale Tests geeignet. `HTTPS_PORT=443` kann unverändert bleiben.

```sh
docker image load -i festkasse-arm64.tar
fest() {
  docker compose --env-file .env.fest -f compose.app.yaml -f compose.https.yaml "$@"
}
fest up -d --wait --no-build --pull never
fest ps
```

Die Shell-Funktion `fest` gilt für das aktuelle Terminal. Für HTTPS auf einem lokal gebauten System mit `APP_IMAGE=bestellsystem:local` zuerst `docker pull caddy:2-alpine` ausführen und den Import des ARM64-Archivs überspringen.

## HTTPS und Endgeräte

Nur Caddy veröffentlicht den HTTPS-Port. [Caddy leitet auch WebSockets weiter](https://caddyserver.com/docs/caddyfile/directives/reverse_proxy). Die Sitzungscookies der HTTPS-Variante tragen das Secure-Attribut. Für den lokalen Betrieb erzeugt Caddy eine [eigene Zertifizierungsstelle](https://caddyserver.com/docs/automatic-https#local-https). Eine öffentliche Domain oder ein Internetzugang sind dafür nicht erforderlich.

```sh
fest cp proxy:/data/caddy/pki/authorities/local/root.crt ./fest-root.crt
```

Nur dieses öffentliche Stammzertifikat über einen vertrauenswürdigen Weg an die vorgesehenen Geräte verteilen. Herkunft vor dem Installieren überprüfen und auf den Testgeräten für TLS als vertrauenswürdig einrichten. Keine privaten Schlüssel verteilen und keine Browserwarnungen übergehen. Die Uhrzeit der Geräte und des Pi prüfen. Auf allen Geräten dieselbe Adresse `https://<FEST_HOST>` öffnen und die Live-Verbindung prüfen. Bei einem anderen Port diesen anfügen. Die Einrichtung des WLANs und der Namensauflösung liegt außerhalb des Docker-Projekts.

## Erste Veranstaltung und Betrieb

Eine leere Datenbank enthält keine Veranstaltung. In der HTTPS-Variante öffnet dieser Befehl eine SQL-Sitzung. Für den lokalen HTTP-Start nur `-f compose.app.yaml` verwenden.

```sh
fest exec db sh -c 'psql -U "$POSTGRES_USER" -d "$POSTGRES_DB"'
```

Vorher die vorhandenen Veranstaltungen mit `SELECT id, name, active FROM event;` prüfen. Nur beim ersten Fest den Namen und Zeitraum anpassen und einmalig ausführen.

```sql
INSERT INTO event (name, start_date, end_date, active)
VALUES ('Sommerfest', CURRENT_DATE, CURRENT_DATE + 2, true);
```

Mit `\q` schließen. In **Administration** Produkte anlegen und für das Fest auswählen. Testverkäufe mit einer separaten Testinstallation durchführen, da abgeschickte Bestellungen erhalten bleiben.

- `fest logs --tail 100` zeigt die letzten Meldungen.
- `fest down` entfernt die Container. `fest up -d --wait --no-build --pull never` nutzt dieselben Volumes wieder. Den Projektnamen beibehalten.
- Die Dienste verwenden `restart: unless-stopped`. Für den Neustart des Pi muss der Docker-Dienst automatisch starten. Zuvor heruntergefahrene Container müssen wieder mit `up` gestartet werden.
- **Kein `down -v` im Festbetrieb.** Das würde auch die Datenbank und die lokale Zertifizierungsstelle löschen. Persistente Volumes ersetzen keine geprüfte Datensicherung.

## Automatischer Test

Nach `npm ci` im Verzeichnis `frontend` auf dem Entwicklungsrechner aus dem Projektstamm ausführen. Die Browser-Voraussetzungen stehen in der [README](../README.md#tests-und-formatierung).

```sh
npm --prefix frontend run test:docker
npm --prefix frontend run test:docker -- --pi
```

Der erste Lauf baut das App-Image lokal. Der zweite verwendet bereits vorhandene ARM64-Images ohne Downloads und setzt auf x86 einen Emulator voraus. Beide verwenden ein zufällig benanntes Compose-Projekt, eigene Testzugänge und freie lokale Ports. Der Test verkauft F001, entfernt die Container, startet mit denselben Daten über HTTPS und prüft F001, F002 und die Live-Übergabe. Node prüft die TLS-Verbindung gegen das öffentliche Test-Stammzertifikat. Die isolierten Browserkontexte akzeptieren die Test-CA ohne Systeminstallation. Abschließend werden nur die temporären Testvolumes entfernt. Die [Abnahme auf echten Geräten](abnahme.md) umfasst zusätzlich das WLAN, das Zertifikatsvertrauen und einen Pi-Neustart.
