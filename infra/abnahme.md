# Abnahme vor dem Vereinsfest

Die Abnahme gilt für die aktuelle Bestelllogik. Jede abgeschickte Bestellung ist bezahlt und bleibt erhalten. Nur der Grill schließt eine offene Essensbestellung mit **Fertig** ab. Getränke sind sofort erledigt und verbrauchen keine Abholnummer.

## Lokaler Testbericht vom 01.01.2027

Getestet wurde der Arbeitsstand zu #10 und #12 unter Windows mit Java 23.0.2, PostgreSQL 16 in Testcontainers, Node.js 24.18.0 und Edge. Die [Testbefehle](../README.md#tests-und-formatierung) stehen in der README. Nach dem Aktualisieren der Entwicklungsabhängigkeiten im Verzeichnis `frontend` zuerst `npm ci` ausführen.

| Prüfung | Ergebnis | Geprüftes Verhalten |
|---|---|---|
| Maven | 114 bestanden, keine übersprungen | Unter anderem HTTP-Validierung fehlerhafter Positionen, Berechtigungen, Datenbankregeln, parallele Verkäufe, Wiederholungen und Auswertungen |
| Vitest | 4 bestanden | Beträge, Rückgeld, Schutz vor versehentlicher Zahlung beim Seitenwechsel und Warnung bei Verbindungsverlust |
| Playwright | 34 bestanden | Unter anderem Anmeldung, Administration, Live-Preise, gleichzeitiger Verkauf an F und M, Übergabe am Grill und Nachholen einer verpassten Übergabe |
| Build, Lint und Formatprüfung | bestanden | TypeScript, Vite, Oxlint und Prettier |

**Gesamtergebnis** · 152 automatisierte Tests bestanden. Im Schnelllauf wurden alle 50 Verkäufe und zehn wiederholten Anfragen in 521 ms beantwortet. Die Nummern, der Umsatz und die offenen Mengen entsprachen den unten genannten Werten. Gemessen wurde ein einzelner lokaler Durchlauf auf dem Entwicklungsrechner.

**Grenzen** · Der Schnelllauf belegt die Verarbeitung der Testmenge. Der einstündige Dauerlauf wurde nicht ausgeführt. Beim Wiederverbindungstest unterbricht Playwright die WebSocket-Verbindung der Frauenkasse und blockiert die Sitzungsprüfung kurzzeitig. Der Grill bestätigt die echte Bestellung während dieser Zeit beim Server. Nach Wiederverbindung erschien genau ein Hinweis. Ein realer WLAN-Ausfall und die Wiederherstellung nach einem Pi-Neustart stehen noch aus.

## Lasttest mit zwei Kassensitzungen

Der Test `OrderApiTests.fiftySalesAcrossBothRegistersSurviveConcurrentRetries` startet Spring mit einer eigenen PostgreSQL-16-Testdatenbank in Docker. Er verwendet die HTTP-Schnittstellen für Anmeldung, Bestellungen, Grill und Auswertung. Ein bestehendes Fest wird dabei nicht verändert.

1. F und M senden in 25 Runden jeweils gleichzeitig eine Bestellung. Jede Kasse verkauft 20-mal zwei Köfte und einen Ayran sowie fünfmal nur einen Ayran.
2. In fünf Runden senden beide Kassen parallel jeweils eine zusätzliche Anfrage mit dem gleichen Bestellschlüssel. Alle zehn Wiederholungen müssen den ursprünglichen Beleg liefern.
3. Die 60 Anfragen müssen genau 50 verschiedene bezahlte Verkäufe ergeben. Die 40 Mischbestellungen erhalten lückenlos F001 bis F020 und M001 bis M020. Zehn reine Getränkeverkäufe sind ohne Nummer abgeschlossen.
4. Vor der ersten Übergabe müssen 40 Aufträge und 80 Köfte am Grill offen sein. 80 Köfte zu 6,00 € plus 50 Ayran zu 1,50 € ergeben 130 Artikel und 555,00 € Umsatz.

Der Schnelllauf gehört zum normalen Backendtest. Für den einstündigen Lauf in PowerShell im Verzeichnis `backend` ausführen

```powershell
.\mvnw.cmd "-Dtest=OrderApiTests#fiftySalesAcrossBothRegistersSurviveConcurrentRetries" "-Dacceptance.hour=true" test
```

Unter Linux `./mvnw` verwenden. Der Stundenlauf startet alle 144 Sekunden ein Bestellungspaar. Nach dem letzten Paar wartet er das restliche Intervall ab und kontrolliert die offenen Mengen und den Umsatz nach einer Stunde. Die ausgegebene Zeit misst vom ersten bis zum letzten beantworteten Auftrag einschließlich der Pausen zwischen den Paaren. Anmeldung, Start der Container und abschließende Abfragen liegen außerhalb der Messung.

## Probelauf auf dem Raspberry Pi

**Stand** · Auf der Zielhardware noch offen. Ein lokaler Testlauf auf dem Entwicklungsrechner prüft weder den automatischen Start des Pi noch das Veranstaltungs-WLAN.

**Aufbau** · Zwei Handys (F und M), Grilltablet und ein Pi mit dem vorgesehenen Server, persistentem PostgreSQL-Speicher und lokalem Netz. Eine frische, isolierte Testveranstaltung ohne Verkäufe verwenden. Die Testverkäufe bleiben gespeichert. Köfte für 6,00 € und Ayran für 1,50 € anbieten. Server, Browser und Datenbank müssen nach dem Neustart dieselbe Installation und dieselben Daten verwenden.

| Schritt | Aktion | Erwartetes Ergebnis |
|---|---|---|
| 1 | F, M und Grill anmelden. F verkauft einen Ayran. Danach **Nächster Gast** antippen. | 1,50 € bezahlt, Selbstabholung, keine Nummer, Grill leer. |
| 2 | Gleichzeitig an F eine Köfte mit einem Ayran und an M zwei Köfte verkaufen. Nummern prüfen, dann jeweils **Nächster Gast** und **Offen** antippen. | F001 für 7,50 € und M001 für 12,00 €. Am Grill genau zwei Aufträge, zusammen drei Köfte, keine Getränke. |
| 3 | WLAN am Handy F ausschalten und bis zur Verbindungswarnung warten. Am Grill F001 mit **Fertig** abschließen. WLAN wieder einschalten. | F verbindet sich automatisch, F001 ist nicht mehr offen. Nur F sieht „F001 ist fertig“. Hinweis vorerst stehen lassen. M001 bleibt mit zwei Köfte offen. |
| 4 | Den Test-Pi regulär neu starten. Browser auf den Handys geöffnet lassen. Zeit vom Neustart bis zur erneuten Bedienbarkeit messen. | Das Netz und die vorgesehenen Dienste kommen zurück. Das System ist unter der bisherigen Adresse erreichbar. Bei abgelaufenen Sitzungen erneut anmelden. Wenn ein Dienst manuell gestartet werden muss, dies als Abweichung dokumentieren. |
| 5 | Offene Aufträge und Hinweise vergleichen, dann auf F **Gesehen** drücken. F neu laden. | Nur M001 ist am Grill offen, genau zwei Köfte. Der Hinweis zu F001 übersteht den Neustart und verschwindet nach der Bestätigung dauerhaft. |
| 6 | An F und M jeweils eine Köfte verkaufen. | Die Nummern laufen mit F002 und M002 weiter. Drei offene Aufträge mit zusammen vier Köfte. |
| 7 | Die drei Aufträge einzeln am Grill fertigstellen. Auf F den Hinweis bestätigen. Umsatz über die Admin-API prüfen. | Grill und beide offenen Listen leer. Nur F hat den neuen Hinweis zu F002 erhalten. Fünf Köfte und zwei Ayran ergeben 33,00 €. |

Für den Umsatz in der angemeldeten Admin-Sitzung über `GET /api/admin/events` die ID der aktiven Veranstaltung ermitteln. `GET /api/admin/events/{id}/sales` muss nach Schritt 7 für `totalCents` den Wert `3300` und für `quantity` den Wert `7` liefern.

## Protokoll für die Zielhardware

| Datum und getesteter Stand | Geräte und Netz | Schritt | Ist-Ergebnis und Dauer | Abweichung oder Nachtest |
|---|---|---|---|---|
| offen | | | | |

Fehlende oder doppelte Verkäufe, falsche Nummern, abweichende Beträge und nach dem Neustart verlorene Aufträge blockieren die Freigabe. Die betroffenen Schritte nach einer Korrektur mit einem neuen Testfest wiederholen.
