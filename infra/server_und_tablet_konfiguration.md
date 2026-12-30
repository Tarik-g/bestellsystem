# Frage: Kann der Raspberry PI am Grillplatz gleichzeitig als Server dienen? 
- eventuell könnte man den Mini-PC einsparen 
- hat 4 GB RAM, 20 GB Speicher 

## Was muss auf dem PI dann laufen: 
1. DNS und DHCP Server → wenig Ressourcenverbrauch
2. Anwendung muss hier in Docker Containern laufen 
3. Per Browser auf die Webseite zugreifen 

## Konfigurationsmaßnahmen: 
0. Neuinstallieren vom RASPI OS 

1. Installieren von allen wichtigen Diagnose-Programmen:
```shell
sudo apt update && sudo apt install -y \
  curl wget git vim nano \
  htop btop tree jq \
  lsof strace \
  usbutils pciutils \
  rsync unzip zip \
  pavucontrol \
  iproute2 iputils-ping \
  bind9-dnsutils traceroute \
  tcpdump tshark \
  nmap netcat-openbsd \
  iperf3 ethtool \
  iw rfkill \
  arp-scan \ 
  dnsmasq
```
    
2. Audio Einstellungen 
```shell
systemctl --user restart pipewire pipewire-pulse wireplumber pulseaudio 2>/dev/null
pavucontrol
```
- in Pavucontrol dann Einstellen: 
    - unter Configuration nur Built in Audio Digital Stereo HDMI Output machen 
        - alles andere OFF 
    - unter Output Devices 
        - Lock Channels together → On
        - Set as Default → On 
        - Silence auf 100% (0dB) stellen  


3. Display-Einstellungen: 
    - Screen Blanking → Aus 
    - On-Screen Keyboard → Enabled Always 
    - On-Screen Keyboard-Location HDMI-A-1 


4. Docker-Installieren 

```shell
curl -fsSL https://get.docker.com | sudo sh
sudo usermod -aG docker $USER
sudo reboot

# Testen 
docker run hello-world 
docker compose version 
```

5. Netzwerkeinstellungen
- statische IP 
- DNSMASQ konfigurieren 
- wird hostapd gebraucht??? 

6. Docker 

## Anwendungsdocker Image auf den PI holen

### erst auf normalem PC 

```shell
echo "$GITHUB_TOKEN" | docker login ghcr.io -u <DEIN_GITHUB_USER> --password-stdin
docker pull --platform linux/arm64 ghcr.io/<org>/<repo>:<tag>
# Org: Github Username, Repo → Repo Name in Github, Tag Versionsnummer vom Image z.B. latest 
docker save ghcr.io/<org>/<repo>:<tag> | gzip > app-image.tar.gz
scp app-image.tar.gz compose.yaml <pi-user>@<pi-ip>:~/app/
```
### auf PI 
```shell
cd ~/app && docker load -i app-image.tar.gz

# Setze in eurer compose.yaml die Option pull_policy: never und pinne einen festen Tag (statt latest), damit Docker ohne Internet gar nicht erst versucht, online nach Updates zu fragen


docker compose up -d
```


7. Alles muss beim Neustart automatisch gestartet werden: 
- auch Kioskmodus? → Passwort beim Neustarten nötig ?? 