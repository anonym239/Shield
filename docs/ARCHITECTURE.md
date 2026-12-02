# Architektur

Shield besteht aus einer Android-App (Kotlin, Compose, Hilt, Room, DataStore, WorkManager) und einem
Go-Netzwerkkern (`gocore/`, per gomobile als AAR eingebunden). Android erlaubt nur **einen** aktiven
`VpnService` – Blocker, Firewall und WireGuard laufen deshalb alle durch `ShieldVpnService`.

## Schichten

```mermaid
flowchart TB
  subgraph UI["ui/ (Compose)"]
    D[Dashboard] --- A[Apps / Firewall] --- L[Protokoll] --- S[Einstellungen + Debug]
    W[Widget] --- T[QS-Kachel]
  end
  subgraph Domain["core/"]
    VC[VpnController] --> VS[ShieldVpnService]
    VS --> A1[DnsOnlyTunnel<br/>Stufe A]
    VS --> B1[Go-Kern<br/>Stufe B]
    VS --> P[BlackholeTunnel<br/>Panik]
    R[DnsResolver] --> FE[FilterEngine]
    R --> FW[FirewallEngine]
    R --> C[DnsCache]
    BL[BlocklistRepository] --> FE
    ST[SelfTestRunner] --> VC
    G[ProtectionGuardian] --> ST
    G --> VC
    G --> BL
    SR[StatusRepository] --> SC[SecurityScore]
    NM[NetworkMonitor] --> FW
    NM --> VS
  end
  subgraph Data["data/ + logging/"]
    DB[(Room: dns_query, security_event,<br/>app_stats, hour_stats, Regeln)]
    DS[(DataStore: Einstellungen)]
    KS[(Keystore + verschlüsselte Dateien:<br/>WireGuard-Profile)]
    EV[EventLogger] --> DB
    QR[QueryRecorder] --> DB
  end
  UI --> Domain
  A1 --> R
  B1 -- Callbacks --> R
  R --> QR
  Domain --> EV
```

## Netzwerk-Kern

### Stufe A – nur DNS durch den Tunnel (Standard)

```mermaid
sequenceDiagram
  participant App
  participant Android as Android-Resolver
  participant TUN as TUN (10.111.222.3)
  participant K as DnsOnlyTunnel + DnsResolver
  participant DoH as DoH-Upstream (Quad9 …)
  App->>Android: getaddrinfo("ads.example.com")
  Android->>TUN: UDP/53 an 10.111.222.3
  TUN->>K: IP-Paket lesen, DNS parsen, UID per getConnectionOwnerUid
  alt Firewall sperrt App
    K-->>TUN: NXDOMAIN
  else Browser + Phishing-/Schadseite oder gefälschte Adresse (Warnseite)
    K-->>TUN: NXDOMAIN
    K->>K: Warnung über dem Browser (SiteWarnings)
  else Domain auf Blockliste
    K-->>TUN: 0.0.0.0 / ::
  else erlaubt
    K->>DoH: HTTPS POST (Socket mit protect())
    DoH-->>K: Antwort (Cache nach TTL)
    K-->>TUN: Antwort
  end
  TUN-->>Android: UDP-Antwort
```

* Routen: nur `10.111.222.3/32` und `fd00:5:1::3/128`, die gleichzeitig als System-DNS gesetzt werden.
* Der übrige Verkehr läuft direkt über das Netz – stabil und akkuschonend.
* Firewall: gesperrte Apps bekommen NXDOMAIN für alle Anfragen (Grenze: hartkodierte IPs, siehe SECURITY.md).

### Stufe B – voller Tunnel (Go-Kern)

```mermaid
flowchart LR
  TUN[TUN 0.0.0.0/0, ::/0] --> NS[gVisor netstack<br/>TCP/UDP-Forwarder]
  NS -->|Port 53, egal welche IP| DNS[DNS-Proxy] -->|FilterDns-Callback| KT[Kotlin DnsResolver]
  DNS -->|erlaubt| DOH[DoH-Client in Go]
  NS -->|neuer Flow| FWC{AllowFlow-Callback<br/>UID + Firewall}
  FWC -->|blockiert| DROP[RST / verwerfen]
  FWC -->|erlaubt, kein VPN| DIRECT[geschützter Socket<br/>VpnService.protect]
  FWC -->|erlaubt, VPN aktiv| WG[wireguard-go<br/>+ eigener netstack]
  WG --> UDP[UDP-Socket protect()] --> Server[(WireGuard-Server)]
  KS{Kill-Switch:<br/>VPN aktiv, aber kein Handshake} -.-> DROP
```

* Jeder neue TCP/UDP-Flow fragt per Callback die UID (`getConnectionOwnerUid`) und die Firewall-Regel ab.
* DNS wird für **jede** Ziel-IP auf Port 53 abgefangen, damit Apps den Filter nicht über eigene Resolver umgehen.
* Mit WireGuard laufen Flows und auch der DoH-Upstream durch den WireGuard-Tunnel; ohne WireGuard über geschützte Sockets.
* Kill-Switch: Ist ein Profil aktiv, aber der letzte Handshake älter als 3 Minuten, werden alle Nicht-DNS-Flows verworfen.
* Panik-Knopf: Der Tunnel wird als „Schwarzes Loch“ neu aufgebaut – alle Pakete werden verworfen, bis der Modus endet.

### Warum ein eigener Kern statt firestack?

firestack (RethinkDNS, MPL-2.0) ist eine gute Vorlage, aber sehr umfangreich
(Proxies, DNSCrypt, eigene UID-Logik). Shield nutzt dieselben Bausteine (wireguard-go + gVisor netstack)
mit einem kleinen, eigenen Go-Paket (`gocore/shieldcore`, ~800 Zeilen) und einer schmalen Callback-Schnittstelle
(`Bridge`), damit Filter-, Firewall- und Logging-Logik an einer Stelle in Kotlin bleiben und testbar sind.

## Filter-Engine

* Formate: hosts, reine Domainlisten, AdGuard-Basis-Syntax (`||domain^`, `@@||domain^`, `$important`).
  Regeln mit Pfaden oder nicht DNS-fähigen Modifikatoren (`$third-party`) werden übersprungen.
* Datenstruktur: Hash-Map `Domain → Liste` mit Suffix-Prüfung (pro Label ein Lookup, < 1 ms).
* Reihenfolge: eigene Erlaubt-Liste > eigene Blockliste > Ausnahmen der Listen > Abo-Listen > erlauben.
* Interne Test-Domain `selftest.shield.invalid` ist immer blockiert (Selbsttest Punkt 3).

## Selbsttest (SPEC §6)

1. VpnService läuft, TUN aktiv · 2. System-DNS zeigt auf die virtuelle Adresse (und kein „Privates DNS“ umgeht sie)
· 3. eindeutige Subdomain der Test-Domain wird über den echten Systempfad blockiert · 4. DoH-Upstream antwortet (Latenz)
· 5. Blocklisten geladen und < 48 h alt · 6. (mit WireGuard) Handshake < 3 Min; auf Knopfdruck zusätzlich IP ≠ Heim-IP, kein DNS-/IPv6-Leak.

Jeder Test erzeugt ein `security_event`. Periodisch (WorkManager, 15 Min) laufen nur lokale Tests.

## Schutz-Wächter (Selbstheilung, ab 1.4.0)

`ProtectionGuardian` (`core/checks/`) sorgt dafür, dass ein Tipp auf den Power-Knopf reicht: Nach jedem (Neu-)Start,
bei jedem Wechsel der VPN-Verbindung, wenn das Netz zurückkommt, auf „Jetzt prüfen“ und alle 15 Min prüft er alle
Schichten und repariert, **bis alles bestanden ist**. Was als Nächstes passiert, entscheidet die reine (unit-getestete)
Funktion `RecoveryPlanner.next()`:

```mermaid
stateDiagram-v2
  [*] --> Prüfen: Schutz an / Tunnel (neu) gestartet
  Prüfen --> OK: alle Tests bestanden
  Prüfen --> Warten: VPN-Handshake bis 30 s, DNS bis 12 s, Listen laden, DoH-Aussetzer
  Prüfen --> Neustart: Tunnel tot / Fehler bleibt
  Prüfen --> Listen: nur Blocklisten fehlen/veraltet
  Prüfen --> Offline: kein Netzwerk
  Prüfen --> Nutzer: Privates DNS, WLAN-Anmeldung, VPN-Erlaubnis
  Warten --> Prüfen: nach 2–5 s
  Neustart --> Prüfen: Pause 0, 2, 5, 10 s ... bis 5 Min
  Listen --> Prüfen: Download (Pause wächst bis 15 Min)
  Offline --> Prüfen: Netz wieder da
  Nutzer --> Prüfen: alle 10–60 s von selbst
  OK --> Prüfen: VPN-Wechsel, Netz, 15-Min-Takt, Tipp
```

* **Warten statt Neustart:** Ein WireGuard-Handshake wird alle 5 s versucht; der alte Ablauf (Test 2,5 s nach dem
  Start, Neustart bei Fehler) hat den Handshake immer wieder abgebrochen. Jetzt wartet Shield bis zu 30 s.
* **Nie aufgeben, nie Endlosschleife:** statt „max. 3× pro Stunde“ wachsen die Pausen zwischen Neustarts bis 5 Min.
* **Probleme, die nur der Nutzer lösen kann**, werden im Dashboard mit Knopf angezeigt (einmal als Benachrichtigung)
  und regelmäßig neu geprüft – nach der Korrektur wird Shield von selbst grün.
* Wiederholte Prüfungen schreiben keine Ereignis-Flut: nur die erste Prüfung einer Reparatur, jede Reparatur
  (`SELF_REPAIR`) und das Endergebnis werden protokolliert.
* Ist „Selbstheilung“ aus, prüft der Wächter nur; ein Tipp auf den Power-Knopf, „Jetzt prüfen“ oder „Reparieren“
  repariert trotzdem (der Nutzer hat es ausdrücklich verlangt).
* Die Status-Benachrichtigung zeigt „Wird geprüft …“ bzw. „Shield braucht dich“, nie zu früh „Geschützt“.

## Warnseite (ab 1.5.0)

Ein Browser fragt nach einer Seite, die auf einer Phishing- oder Schadseiten-Liste steht oder wie die gefälschte Adresse
einer bekannten Seite aussieht. Statt still zu blockieren, hält Shield sie an und fragt:

```mermaid
flowchart TB
  Q["DNS-Anfrage (Stufe A oder B)\nmit App-UID"] --> F["FilterEngine.decide()"]
  F --> R{"SiteWarningRules:\nPhishing/Malware-Liste?\nTestseite?\nLookalikeDetector (nur Browser)?"}
  R -- nein --> N["wie bisher: blockieren\noder auflösen"]
  R -- ja --> A{"„Trotzdem öffnen“\nin der letzten Stunde?"}
  A -- ja --> U["normal auflösen\n(auch CNAME-Ziele)"]
  A -- nein --> B{"Browser?\n(öffnet beliebige http-Links)"}
  B -- nein --> N
  B -- ja --> P{"Erlaubnis\n„Über anderen Apps einblenden“?"}
  P -- nein --> N
  P -- ja --> W["NXDOMAIN ohne SOA\n(niemand speichert die Antwort)"]
  W --> O["Overlay-Fenster über dem Browser\n(TYPE_APPLICATION_OVERLAY, Compose)"]
  O -- "Zurück in Sicherheit" --> X["bleibt angehalten"]
  O -- "Trotzdem öffnen (2. Schritt)" --> T["1 Stunde frei, optional eigene Regel\nNeu laden im Browser lädt die Seite"]
```

* `DnsResolver` fragt pro Anfrage den `SiteWarningHook` (`SiteWarnings`). Beide Stufen laufen über denselben Resolver,
  in Stufe B über `FilterDns` des Go-Kerns – die Warnseite braucht deshalb keinen Go-Code.
* **Warum ein Fenster über dem Browser?** Eine eigene Seite *im* Browser ginge nur für `http://`. Bei HTTPS müsste Shield
  ein falsches Zertifikat vorzeigen (Man-in-the-Middle) – Browser lehnen das ab, und es wäre selbst ein Sicherheitsrisiko.
* **Browser** = Apps, die einen beliebigen `http://`-Link öffnen (`ACTION_VIEW` + `BROWSABLE`); Liste alle 10 Minuten neu,
  auch für Arbeitsprofile. Andere Apps werden nie unterbrochen; die Erkennung gefälschter Adressen läuft nur für Browser.
* **NXDOMAIN ohne SOA** wird weder von Android noch vom Browser zwischengespeichert: nach „Trotzdem öffnen“ lädt die
  Seite beim Neuladen sofort (eine gesperrte `0.0.0.0`-Antwort bliebe 5 Minuten im Cache).
* Ein Browser fragt A, AAAA und HTTPS gleichzeitig: `SiteWarningMemory` zeigt pro Seite eine Warnung (3 s Sperre),
  höchstens eine gleichzeitig (`compareAndSet`).
* `LookalikeDetector` (rein, getestet): vertauschte Zeichen (`1`→`l`, `0`→`o`, `rn`→`m`, `vv`→`w`, `cl`→`d`),
  kyrillische/griechische Doppelgänger und Akzente (Punycode wird dekodiert), gemischte Alphabete in einem Namen,
  Markenname + Anmelde-Wort („login“, „konto“, „verify“ …) auf fremder Domain. Echte Adressen der Marke inkl.
  Länderdomains (`amazon.co.uk`) und regionaler Banken (`sparkasse-hannover.de`) sind ausgenommen.
* Fehlt die Overlay-Erlaubnis, bleibt alles wie vor 1.5.0 (still blockieren), es gibt einen Protokolleintrag und die
  Empfehlung „Warnungen über dem Browser erlauben“ im Dashboard.

## Daten

| Tabelle | Inhalt | Aufbewahrung (Standard) |
|---|---|---|
| `dns_query` | Zeit, UID, App, Domain, Typ, Ergebnis, Regel, Latenz | 7 Tage (oder gar nicht: „Kein Verlauf“) |
| `app_stats` | Anfragen/Blockiert pro App und Tag | 90 Tage |
| `hour_stats` | Zähler pro Stunde (Diagramm), ohne Domains | 90 Tage |
| `security_event` | Zeit, Typ, Schwere, Nachricht, Details-JSON | 30 Tage |
| `custom_rule`, `app_rule`, `homelab_tile`, `wg_profile` | Regeln, Kacheln, Profil-Metadaten | dauerhaft |

WireGuard-Konfigurationen (mit privatem Schlüssel) liegen AES-GCM-verschlüsselt in `noBackupFilesDir`,
der Schlüssel bleibt im Android Keystore.
