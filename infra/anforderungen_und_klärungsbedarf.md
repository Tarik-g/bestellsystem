# Infrastruktur Anforderungen für Bestellsystem 

## Erster Infravorschlag: 
![Netzwerkdiagramm](diagramm01.png)


## Hardware-Anforderungen
### Klärungsbedarf:

#### Wie groß soll der Bildschirm sein für denGrillplatz? 
- 10,1 Zoll Tablets
- 21 Zoll Touch-Bildschirm mit z.B. raspi dran 

#### Soll Server ein Raspberry PI 5 sein oder ein Mini PC
- Raspberry PI 4 oder 5 mit 8GB RAM teuer und man muss SSD und Adapter noch zusätzlich kaufen
	- Pi 4 Neupreis 155-180 €, gebraucht 95-120 €
 	- Pi 5 Neupreis 190 €, gebraucht 140-165 €
- gebrauchte Mini-PCs von Händlern haben bessere Preis-Leistung -> deutlich mehr Hardware für günstigeren Preis 
	- mit 80 - 100 Euro ist man da schon gut dabei mit 8 GB RAM und enthaltener SSD
	- Lenovo Tiny M710q (€99): https://www.ebay.de/itm/147688056709?src=urllib
	- Dell OptiPlex 3020 Micro (€83): https://www.ebay.de/itm/860143168714?var=617299183423 

#### WLAN Reichweite
- wir werden wahrscheinlich einen Access Point brauchen damit auf Männerseite und Frauenseite die Verbindung stabil ist 
- eventuell 2 Geräte nötig, eins bei Männerseite eins bei Frauenseite,outdoorgeeignet
	- TP-Link EAP225-Outdoor: (ca. 70€ pro Gerät): https://www.jacob.de/produkt/tp-link-eap225-outdoor-wlan-access-point-ac1200-dual-band-mu-mimo-poe-weiss-4164419/?ref=109&utm_campaign=Preisvergleich&utm_medium=cpc&utm_source=idealo 
- am besten Power over Ethernet PoE nutzen -> dadurch sparen wir ein Netzteil und damit eine Steckdose 
	- wir brauchen dann nur ein LAN-Kabel vom Switch zum Access Point für Stromversorgung und Datenübertragung 
	- wir sind unabhängig wo wir den Access Point aufhängen 	

#### PoE Switch
- damit wir PoE verwenden können brauchen wir einen Netzwerkswitch der PoE unterstützt 
- TP-Link 5-Port Gigabit PoE Switch (TL-SG1005P): 
	- Kosten: ca. 30 € 

#### Stromversorgung bei Stromausfall
- bei Hayir Carsi springt manchmal die Sicherung
- in dem Fall wäre es schlecht, wenn der Server und Switch sich abschalten und die Verbindungen abbrechen
	- eventuell Datenverlust und jemand muss da sein, der den Server wieder einschaltet 
#### Mögliche Lösung für Strom: 
- man könnte eine Unterbrechungsfreie Stromversorgung USV kaufen -> Batterieversorgung wenn Strom weg ist für Server und Switch -> System kann weiterlaufen und Bestellungen gehen nicht verloren
- Server und Switch hängen dann an der USV und werden im Normalfall mit Strom aus dem Netz versorgt
- USV hängt direkt an Steckdose 
- USV: https://www.amazon.de/APC-Easy-UPS-BV500I-GR-Unterbrechungsfreie-Stromversorgung/dp/B07L1MBC2J?th=1
	- Kosten: ca. 50-60 Euro
- Batterien müsste man wenn Dauerbetrieb alle 3-4 Jahre tauschen, bei uns eher nicht der Fall 
	- Kosten für Austausch: ca. 15 - 25 Euro

### Vorraussichtliche Gesamtkosten für die Infrastruktur ohne Tablet + Bondrucker für Grillplatz: 
- Server: 100 € 
- Switch: 30 € 
- USV: 60 €
- 2 Outdoor Access Points: 140 €
- 3 LAN Kabel
- Bondrucker (noch nicht recherchiert aber auf Markt zwischen 100-200 Euro Geräte mit Ethernet)
- Grillplatzsetup (100 - 250 Euro)

- Gesamtkosten: ca. 330 + variable Dinge 


## Software-Anforderungen
- Debian oder Ubuntu Server
- DHCP und DNS Server auf Server -> dnsmasq (beides inklusive) oder kea-dhcp4-server und bind9 (DNS) 
	- statische Reservierungen von IP-Adressen für Server und Tablet über MAC-Adressen
	- dynamische Adressen für Bestellerhandys 
	- DHCP muss Clients gleichzeitig auch DNS-Server mitteilen
	- Anwendung muss im DNS hinterlegt werden
	- eventuell Subdomains? -> keine Ahnung ob nötig aber machbar 
- DHCP, DNS und Anwendung müssen auch bei Reboot gestartet werden und erreichbar sein

## Betriebsanforderungen
- Dauerbetrieb oder wird manchmal der Strom abgeschaltet im Container, wenn nichts los ist? 

## Änderungen: 
- Netzdiagramm überarbeiten mit den Dingen von unten 
- 2 Access Points, wenn möglich dann mit Outdoor wegen Hitzestau und Luftfeuchtigkeit und Kälte finden (hohe Prio)
- geeignetes Touchscreensetup finden (hohe Prio)
- geeigneten Bondrucker finden (mittel)

- USB Stick für Backups
- Bondrucker finden 
- Tablet wird testweise gestellt 
