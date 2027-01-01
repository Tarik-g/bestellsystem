# Projektcheck nach #13

Stand 01.01.2027. Die bisherigen Entscheidungen gelten auch dort, wo ältere GitHub-Issues noch andere Abläufe nennen. Abschicken bedeutet bezahlt, Bestellungen bleiben erhalten. Getränke verbrauchen keine Nummer. Der Grill sieht nur Essen und bestätigt die Ausgabe mit **Fertig**. Die Frauenkasse erhält eine Meldung bis zur Bestätigung.

## Docker-Test #13

Der [Compose-Test](../frontend/docker/check.mjs) lief auf x86-64 und unter ARM64-Emulation mit den lokalen Images erfolgreich. Nach dem Entfernen und Neuerstellen der Container war F001 weiterhin offen. Die Kasse erhielt F002, der Grill schloss den Auftrag ab und die Fertigmeldung kam über HTTPS und WebSocket zurück. Die HTTPS-Variante veröffentlichte weder den App-Port noch die Datenbank.

Beim ersten ARM64-Lauf endete die Browserprüfung nach fünf Sekunden während der Übertragung von F002. Das Testlimit beträgt unter Emulation jetzt 15 Sekunden, das Zeitlimit der Anwendung weiterhin zwölf Sekunden. Im Wiederholungslauf erschienen die Nummern nach 2,7 und 3,2 Sekunden. Diese Zeiten sagen nichts über die Geschwindigkeit des Raspberry Pi vor Ort aus. Das Vertrauen der echten Geräte in das lokale Zertifikat bleibt Teil der [Abnahme](abnahme.md).

## Vor dem ersten Fest klären

| Priorität | Beobachtung | Auswirkung und nächster Abnahmetest |
|---|---|---|
| 1 | Eine ausstehende Zahlung ist im Browser nur an die Kassenrolle gebunden. Der Server prüft den Anfrageschlüssel innerhalb des aktuell aktiven Fests. | Nach einem Festwechsel kann **Erneut senden** bei unverändertem Sortiment und Betrag einen Verkauf im neuen Fest erzeugen. Das Fest bereits beim Verkauf eindeutig festhalten. Eine verlorene Antwort simulieren, Fest wechseln und erneut senden. Der Umsatz des neuen Fests muss unverändert bleiben. |
| 2 | Bei leerer Datenbank gibt es kein Fest. Der Admin kann vorhandene Feste lesen und ihr Sortiment bearbeiten. Anlegen, Aktivieren und Beenden erfolgen noch über SQL. | Eine verantwortliche Person muss das Testfest und das echte Fest getrennt vorbereiten. Für die spätere Adminfunktion das Beenden mit offenen Aufträgen absichern und pro Kasse beim neuen Fest wieder bei 001 starten. |
| 3 | Wenn ein Handy ausfällt, hält der Server dessen Kasse bis zur Abmeldung oder zum Sitzungsablauf belegt. Das Inaktivitätslimit beträgt zwölf Stunden. | Ersatzhandy mit derselben Rolle kann blockiert sein. Eine kontrollierte Freigabe durch den Admin vorsehen. Nach der Freigabe dürfen die alte Sitzung und ihre Live-Verbindung keine weiteren Verkäufe ermöglichen. |
| 4 | Das Docker-Volume übersteht neu erstellte Container. Eine Wiederherstellung auf einem anderen Datenträger wurde nicht geprüft. | Vor dem Echtbetrieb Datenbank und HTTPS-Konfiguration sichern, isoliert wiederherstellen und Belege, offene Aufträge, Nummern sowie den Zertifikatszugang prüfen. |
| 5 | Die lokale Abnahme ersetzt keinen Test am Veranstaltungsort. | Den [Abnahmeplan](abnahme.md) mit beiden Handys, Grill, tatsächlichem WLAN und Neustart ausführen. Lautstärke, Lesbarkeit, Zertifikatsvertrauen und Stromversorgung prüfen. Der Stundenlauf ist vorbereitet. |

**Bis zum Festwechsel** alle offenen Bestellungen am Grill abschließen und auf beiden Kassen prüfen, ob eine Sendebestätigung fehlt. Ausstehende Zahlungen vor dem Wechsel im bisherigen Fest klären. Bei unklarer Buchung keinen zweiten Verkauf anlegen.

## Weitere Fälle für die Abnahme

- **Abbruch während der Zahlung.** Der Auftragsschlüssel lebt im Sitzungsspeicher des aktuellen Tabs. Der Test mit Neuladen prüft das erneute Senden im selben Tab. Beim Geräteverlust hat das Ersatzhandy diesen Schlüssel nicht. Gerade reine Getränke sind sofort abgeschlossen und fehlen in der offenen Liste. Eine Belegsuche je Kasse würde den letzten Verkauf vor einer erneuten Buchung überprüfbar machen.
- **Änderung mit gleicher Gesamtsumme.** Die Oberfläche prüft Artikeländerungen bei der Live-Aktualisierung. Der Server vergleicht beim Absenden die erwartete Summe. Ändert sich unmittelbar vor dem Absenden beispielsweise nur die Kategorie von Essen zu Getränk, kann die Summe gleich bleiben, obwohl sich die Ausgabe am Grill ändert. Eine Menüversion oder ein Vergleich der erwarteten Positionen würde auch diesen Fall abdecken. Beide Fälle sind aus dem Code abgeleitet und noch nicht als Ausfall auf echten Geräten beobachtet.

## Danach sinnvoll

- **Tagesabschluss im Adminbereich.** Die Verkaufs-API liefert Mengen und Umsatz je Veranstaltung. Die Oberfläche zeigt bisher Produkte und Sortiment. Eine lesbare Auswertung und ein Export würden den Kassenabschluss erleichtern.
- **Bon für die Frauenausgabe.** Die Fertigmeldung existiert. Für den späteren Druck fehlen Druckeranbindung, Beleglayout und Schutz vor Doppeldruck nach Verbindungsverlust. Der Grillablauf bleibt bei einem Tipp auf **Fertig**.
- **Testläufe bei Änderungen.** Build, Formatprüfung, Backend-, Komponenten-, Browser- und Docker-Tests automatisiert ausführen und die Ergebnisse für den geprüften Stand aufbewahren.

## Belege im Projekt

- [Browser und ausstehende Verkäufe](../frontend/src/checkout.ts), [Bestellerstellung](../backend/src/main/java/com/bestellsystem/OrderService.java) und [Test zum Festwechsel](../backend/src/test/java/com/bestellsystem/OrderApiTests.java) zeigen die Bindung an Rolle bzw. aktive Veranstaltung. Der bestehende Test verwendet beim Wechsel neu angelegte Produkt-IDs. Der Verlust der Antwort mit identischen Produkten über den Wechsel hinweg wurde als Risiko beim Lesen des Codes erkannt.
- [Kassenbelegung](../backend/src/main/java/com/bestellsystem/RegisterSessions.java) und [Sitzungsdauer](../backend/src/main/resources/application.properties) regeln die Freigabe.
- [Veranstaltungs-API](../backend/src/main/java/com/bestellsystem/AdminEventController.java) und [Adminoberfläche](../frontend/src/Admin.tsx) zeigen den aktuellen Bedienumfang.
- [Docker-Betrieb](docker.md) und [Testbericht](abnahme.md) trennen lokale Prüfungen von der Abnahme auf den vorgesehenen Geräten.

## GitHub-Stand

Beim Abgleich waren #1 bis #9 sowie #14 geschlossen. #10, #12 und #13 waren auf GitHub offen und lokal in Arbeit. #11 bleibt auf Wunsch zurückgestellt. Es wurden keine Issues geändert.
