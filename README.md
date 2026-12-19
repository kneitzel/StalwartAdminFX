# StalwartAdminFX

StalwartAdminFX ist ein JavaFX-Arbeitsplatz zur Verwaltung und Überwachung von Stalwart. Im Explorer finden Sie Domains, Konten, Gruppen, Listen und Aliase. Andockbare Editoren, Inspektor, Zustellqueue, Protokolle und Prüfverlauf lassen sich für mehrere Serverprofile anordnen. Die JavaFX-Oberfläche unterstützt Deutsch und Englisch.

**[Produkthandbuch](docs/README.md)** · [Zustellprobleme untersuchen](docs/README.md#einsteigen-nach-anlass) · [Regeln, Code und Tests](docs/README.md#funktionsverzeichnis) · [Wiederanlauf](docs/README.md#wiederanlauf-und-abnahme)

## Bauen und starten

Voraussetzung ist ein JDK 25 ab Wartungsstand 25.0.5.1. Maven bezieht NeitzelLib 1.0.11 aus der Gitea-Maven-Registry. Mit `./mvnw -v` lässt sich das tatsächlich verwendete JDK prüfen. Unter Linux benötigt der Image-Build außerdem `objcopy` (auf Debian und Ubuntu im Paket `binutils`).

```sh
./mvnw clean verify
./mvnw javafx:run
```

Die späteren Unix-Beispiele mit `$repo` verwenden den absoluten Pfad zu einem lokalen Maven-Repository. Setzen Sie beispielsweise `repo="$HOME/.m2/repository"` oder lassen Sie das Argument `"-Dmaven.repo.local=$repo"` für die Maven-Standardeinstellung weg. `$fixture` bezeichnet ausschließlich ein vorbereitetes privates Testverzeichnis. Die Live- und Schreibprüfungen gehören nicht zum normalen Start.

Die Maven-Phase `package` erzeugt mit `jpackage` automatisch ein App-Image für das aktuelle Betriebssystem und die aktuelle Architektur. Auch der oben gezeigte `clean verify`-Aufruf baut dieses Image. Das Image enthält den Desktop-Launcher, JavaFX und die Java-Laufzeit. Zum Weitergeben das vollständige Bundle bzw. Verzeichnis kopieren.

| Plattform | Anwendung starten |
| --- | --- |
| macOS | `open target/app/StalwartAdminFX.app` |
| Windows | `target\app\StalwartAdminFX\StalwartAdminFX.exe` |
| Linux | `target/app/StalwartAdminFX/bin/StalwartAdminFX` |

Mit `-Prunner` entstehen im selben Build zusätzlich die Runner-JAR und `target/runner-lib/`.

Die Tests starten JavaFX mit dem Headless-Toolkit. Sie bedienen die echten Fenster, Editoren und Schließdialoge. `verify` prüft die Javadoc von Produktions- und Testcode einschließlich privater Deklarationen mit Doclint. Die HTML-Dokumentation steht unter `target/reports/apidocs/` und `target/reports/testapidocs/`. Die Produktionsdokumentation enthält auch die von Lombok generierten Methoden.

## Arbeitsplatz bedienen

- **Hilfe → Über StalwartAdminFX** zeigt Version, Lizenz und Laufzeit an. Unter macOS stehen die Menüs oben am Bildschirm, unter Windows und Linux im jeweiligen Fenster.
- **Fenster** öffnet Explorer, Domainnotizen, Queue-Notizen, Inspektor und Betrieb. Mit Strg+1 bis Strg+5 gelangt man zum jeweiligen Fenster. Auf macOS verwendet man ⌘ statt Strg. Die Menüs und Tastenkürzel stehen auch in abgedockten Fenstern zur Verfügung.
- In den **Notizen** Text eingeben. Ein Stern kennzeichnet Änderungen. Beim Schließen stehen Speichern, Verwerfen und Weiterarbeiten zur Auswahl. Während des Schließens bleiben die betroffenen Notizen schreibgeschützt. Nach Abbruch oder einem Speicherfehler können Sie im offenen Entwurf weiterarbeiten.
- Am Tabkopf öffnet **Umschalt+F10** das Menü zum Teilen, Verschieben und Abdocken. Beim Öffnen verwendet das Menü die aktuelle Sprache. Ein verschobener Tab behält den Entwurf.
- **Arbeitsplatz → Layout speichern** merkt sich Fensterpositionen und Tabs. Beim normalen Beenden speichert die Anwendung nach den Rückfragen ebenfalls das Layout. **Layout zurücksetzen** stellt die Anordnung der geöffneten Ansichten zurück. Geschlossene Ansichten lassen sich im Fenstermenü erneut öffnen. Ist das gespeicherte Layout unlesbar, bleibt die Datei beim Beenden erhalten. Durch **Layout zurücksetzen** geben Sie die neue Anordnung zum Speichern beim Beenden frei.
- Unter **Darstellung** zwischen Deutsch und Englisch sowie Hell und Dunkel wechseln. Das nächste gespeicherte Layout enthält diese Auswahl.

Die Anwendung legt ihr Arbeitsverzeichnis unter macOS in `~/Library/Application Support/StalwartAdminFX`, unter Windows in `%APPDATA%/StalwartAdminFX` und unter Linux im XDG-Konfigurationsverzeichnis an. `layout.json` enthält Anordnung, Geometrie und Darstellungseinstellungen. Erst nach dem Speichern eines Editors entsteht die jeweilige Textdatei `domain-note.txt` oder `queue-note.txt`. Für einen separaten Arbeitsplatz kann die Anwendung mit dem JavaFX-Argument `--store=/absoluter/pfad` gestartet werden.

## Prüfläufe und Verlauf

Unter **Fenster → Betrieb** prüft **Prüfung starten** vom Messpunkt Desktop aus, ob das Verzeichnis des ausgewählten Prüfprofils lesbar ist und ob sich eine temporäre Textdatei schreiben und zurücklesen lässt. Die Datei wird anschließend entfernt. Diese Prüfung hat eine gemeinsame Frist von zehn Sekunden für beide Schritte. Für eine Server- oder Zustellprüfung ist ein entsprechender Prüfplan mit seinen Messpunkten erforderlich.

Die Profilauswahl filtert den Verlauf und bestimmt das Ziel für die nächste manuelle Ausführung. Wählen Sie einen Lauf im Verlauf aus. Die Detailansicht zeigt Lauf-ID, Profil-ID, Auslöser, Frist, letzte erfolgreiche Stufe und deren Messpunkt. Bei jeder begonnenen Stufe stehen Beginn, Befund und gemessene Dauer. Mit **Lauf abbrechen** stoppen Sie die gewählte laufende Prüfung. Ein fehlender Messwert, eine abgelaufene Frist und ein vom Benutzer abgebrochener Lauf haben eigene Zustände.

**Aufbewahrung (Tage)** legt für das ausgewählte Prüfprofil 1 bis 3650 Tage fest. Der Standard beträgt 30 Tage. Eine kürzere Aufbewahrung entfernt abgelaufene abgeschlossene Läufe dieses Profils sofort. Die Datei `checks/history.json` im Arbeitsplatz enthält technische Ziel- und Stufenbezeichner, IDs, Zeitpunkte, Messpunkte und Zustände. Probeninhalte, Zugangsdaten und Ausnahmetexte werden nicht aufgenommen. Beim Öffnen markiert die Anwendung nach einem Prozessabbruch unvollständig gespeicherte Läufe als unterbrochen. Der letzte belegte Zeitpunkt dient dann als Ende. Bei einem vorübergehenden Schreibfehler hält der laufende Prozess das letzte Prüfergebnis im Speicher. Sobald das Journal wieder beschreibbar ist, speichert der nächste Abruf, Start oder Schließversuch das Ergebnis ohne erneute Probe. Eine zweite Instanz kann denselben Verlauf erst öffnen, nachdem die erste ihn freigegeben hat.

### Weitere lokale Prüfprofile

Ohne Konfiguration steht das Profil **Arbeitsplatz** bereit. Weitere Verzeichnisse lassen sich über `check-profiles.json` im Arbeitsplatz konfigurieren. Die Anwendung liest die Konfiguration beim ersten Zugriff auf den Prüfverlauf ein. Änderungen gelten ab dem nächsten Programmstart. Das folgende Beispiel prüft ein bestehendes Verzeichnis relativ zum Arbeitsplatz. Absolute Pfade sind ebenfalls möglich.

```json
[
  {
    "id": "565a23c2-65a5-4f0b-92fb-ea121209bae1",
    "name": "Archiv",
    "target": "archiv",
    "directory": "archiv"
  }
]
```

Jedes Profil benötigt eine eigene dauerhafte UUID und einen aussagekräftigen Namen. Der öffentliche Zielbezeichner beginnt mit einem Kleinbuchstaben und besteht aus bis zu 64 Kleinbuchstaben, Ziffern oder Bindestrichen. Die Prüfung erzeugt eine temporäre Datei im Zielverzeichnis. Entfernte Profile bleiben mit Zielbezeichner und UUID im Verlauf wählbar, solange noch Befunde vorliegen. Eine erneute Ausführung setzt einen konfigurierten Prüfplan voraus.

### Prüfpläne erweitern

Der JavaFX-unabhängige Kern liegt im Paket `de.neitzel.stalwartadminfx.checks`. Jeder `CheckPlan` erhält eine stabile Profil-UUID, einen öffentlichen Zielbezeichner, eine gemeinsame Frist und geordnete Schritte. Jeder Schritt definiert einen öffentlichen Bezeichner, einen Messpunkt und eine `Probe`. Die Bezeichner stammen aus der Konfiguration. Adapter halten Verbindungsparameter und Anmeldedaten ausschließlich im Speicher. Jede Probe beachtet die übergebene Frist, reagiert auf Thread-Unterbrechung und gibt ihre Ressourcen vor der Rückkehr frei.

`CheckEngine.start(plan, source)` liefert Lauf-ID und einen Abschluss, an dem der Aufrufer den letzten gespeicherten Zustand oder einen Speicherfehler erhält. `cancel(id)` unterbricht die einzelne Messung. Journalzugriffe und `close()` gehören auf einen Hintergrundthread. Die JavaFX-Anbindung serialisiert diese Aufrufe. Der Prüfkern führt die Pläne verschiedener Profile auf unabhängigen virtuellen Threads aus.

## Serverprofile und Anmeldung

Unter **Neues Profil** Name, Umgebung, Serveradresse und Anmeldeverfahren eintragen. Die Adresse ist der HTTPS-Ursprung des Stalwart-Servers, beispielsweise `https://mail.example.org`. Für lokale Tests unterstützt der Desktop ausdrücklich auch HTTP auf numerischem Loopback.

- Für **OAuth** einen öffentlichen Client ohne Secret bei Stalwart registrieren und seine Client-ID in das Profil eintragen. Der Client benötigt Authorization Code, für erneuerbare Sitzungen Refresh Token, den freigegebenen Scope `urn:stalwart:oauth:scope:full` und die Redirect-URI `http://127.0.0.1/callback`. Stalwart 1.2.1 akzeptiert bei numerischem Loopback den wechselnden Port. **Anmelden** öffnet den Systembrowser. Der Desktop bindet den Callback an seinen einmaligen State und tauscht den Code mit dem ursprünglichen PKCE-Verifier ein. [Stalwart-Clientregistrierung](https://stalw.art/docs/auth/oauth/clients/) · [Redirect-Abgleich in Stalwart 1.2.1](https://github.com/stalwartlabs/stalwart/blob/v1.2.1/crates/common/src/auth/oauth/registration.rs)
- Für **API-Key** einen auf die benötigten Rechte begrenzten Bearer-Schlüssel in das verdeckte Eingabefeld eintragen. Nach **Anmelden** zeigt die Statuszeile Profil, Identität, Konto und Verbindung an. Das Serverrecht `sysDomainQuery` schaltet **Verzeichnis** frei, `sysQueuedMessageQuery` die **Warteschlange**. Die Bereichsansicht zeigt wirksames Recht, Edition und Schemarevision.
- **Systemschlüsselbund verwenden** ist optional. Bei Erfolg speichert der Desktop API-Schlüssel oder OAuth-Refresh-Token im nativen Anmeldedatenspeicher. Eine spätere Anmeldung kann den gespeicherten Eintrag mit diesem Häkchen erneut verwenden. Ein rotierter Refresh-Token wird sofort gesichert, auch wenn das anschließende Laden des Schemas vorübergehend fehlschlägt. Gewährt der Server nur einen Access-Token, bleibt die Sitzung bis zu seinem Ablauf geöffnet. Ohne verfügbaren Schlüsselbund bleibt die laufende Sitzung nutzbar. **Abmelden** beendet die Sitzung. Ein Profilwechsel bricht auch einen wartenden Browser-Login ab.
- **Zugriff prüfen** liest die aktuellen Rechte sofort neu. Bei geöffneter App erfolgt diese Prüfung zusätzlich einmal pro Minute. Nach Logout, Wechsel oder Ablauf sperren sich alte Bereichstabs. Beim Neustart zeigen gespeicherte Tabs ihre Serverdaten erst nach erneuter Prüfung von Profil, Identität und Recht.

`profiles.json` enthält die Profilmetadaten. `layout.json` verwendet für servergebundene Tabs opake Namensräume aus Profil, Ziel und authentifiziertem Konto. Zugangsdaten werden ausschließlich im Sitzungsspeicher und bei ausdrücklicher Auswahl im Betriebssystem-Schlüsselbund gehalten.

## Zustellqueue untersuchen

**Warteschlange** öffnet eine lesende Ansicht für das angemeldete Serverprofil. Für die Nachrichtenliste benötigt das Konto `sysQueuedMessageQuery` und `sysQueuedMessageGet`, für einen bekannten Nachrichteneditor genügt `sysQueuedMessageGet`. Lehnt der Server den Abruf mit HTTP 403 oder einem JMAP-Rechtefehler ab, zeigt die Ansicht die benötigten Rechte an. Die Sitzung bleibt angemeldet. Eine leere Trefferliste und ein vorübergehender Server- oder Verbindungsfehler erhalten eigene Meldungen.

Die Suche sendet den eingegebenen Teil der Empfängeradresse an Stalwart. Die App liest die passenden Queue-IDs in Seiten und lädt die Nachrichten mit ihren Details jeweils für die aktuell angezeigten 25 IDs. **Vorherige Seite** und **Nächste Seite** wechseln die angezeigten Nachrichten. Die Wartezeit berechnet sich aus dem Erstellungszeitpunkt und dem Zeitpunkt der Anzeige. Wartezeit, Fehler und nächster Zustellversuch sind Anzeigefelder. Die Zeitangaben verwenden die lokale Systemzeitzone.

Eine Zeile auswählen und **Nachricht untersuchen** wählen, die Eingabetaste drücken oder doppelklicken. Jede Empfängeradresse erhält eine eigene Zeile für Zustellstatus, letzten Fehler, SMTP-Antwort, nächsten Versuch und Wiederholungen. Fehlende Angaben erscheinen als **Unbekannt**. **Queue aktualisieren** liest im Nachrichteneditor dieselbe Queue-ID erneut. Hat die Nachricht die Queue inzwischen verlassen, bleibt der Editor mit einer entsprechenden Meldung geöffnet. Beim Profilwechsel oder Abmelden sperren sich Nachrichten- und Übersichtsfenster. Das gespeicherte Layout bindet sie an das ursprüngliche Profil, Ziel und Konto.

Der Standardtest `QueueWorkspaceTest` prüft die Bedienung mit einer HTTP-Fixture. Der optionale `ControlledQueueIT` verwendet ein eigenes HTTPS-Loopback-Testsystem mit Stalwart 1.2.1, einem reinen Queue-Lesekonto und einer verzögerten internen Zustellung. `STALWART_FX_FIXTURE` verweist auf das private Verzeichnis mit `profile.json` (Ursprung und Truststore-Konfiguration), `desktop-keys.json` (Queue-Testschlüssel) und `queue-ref.json` (ID und Empfängerdomain des Auftrags). Aufruf mit `./mvnw "-Dmaven.repo.local=$repo" -Dtest=ControlledQueueIT test`.

## Passive Betriebsansicht

**Fenster → Passive Betriebsansicht** (Strg+6, auf macOS ⌘6) öffnet das untere Werkzeugfenster. Nach der Anmeldung lässt sich zwischen Knotenprotokoll, Trace-Verlauf, Metrikverlauf, Prometheus, Live-Ereignissen und Live-Metriken wechseln. Über die Auswahlliste reicht das Zeitfenster von fünf Minuten bis sieben Tage. Der Endpunkt stammt aus dem aktiven Profil. Hinter einem Loadbalancer bezeichnet er dessen Adresse. Liefert der Server eine Knoten-ID, steht sie neben dem Endpunkt. Im Knotenfeld eine genaue ID oder Endpunktadresse eingeben und die Eingabetaste drücken. Zum Wechsel auf einen anderen Server dessen Profil anmelden.

Die Messzeit stammt aus dem Quelldatensatz, die Abrufzeit vom Desktop. Fehlt der Zeitstempel, steht bei der Messzeit **Unbekannt**. In der Spalte **Rate/s** erscheint eine Rate zwischen zwei vergleichbaren kumulativen Beobachtungen desselben Knotens und derselben Serie. Ein niedrigerer Counter nach einem Neustart beginnt eine neue Vergleichsperiode. Bei historischen Intervallwerten, Gauges und fehlender Vergleichsprobe bleibt die Rate offen.

Das Telemetrie-DataGrid unterstützt lokale Spaltenfilter, Sortierung und Seitenwechsel im eingelesenen Bestand. Zeit und Rate sortieren nach ihrem Messwert. Gleiche Ereignisse bleiben einzeln auswählbar.

Ein Queue-Nachrichteneditor öffnet über **Zugehörige Ereignisse** die Betriebsansicht mit der Queue-ID. Die App erweitert bei Bedarf das Zeitfenster bis kurz vor die Einlieferung. Der Enterprise-Trace-Verlauf unterstützt die Queue-ID als Serverfilter. Im Community-Protokoll dient die numerische Stalwart-ID zur Vorauswahl, anschließend prüft die App das Feld `queueId`. Ein bestätigtes Ereignis kann über **Zugehörige Queue-Nachricht untersuchen** wieder den ursprünglichen Queue-Editor öffnen, sofern das Konto Leserecht besitzt. Aggregierte Metriken zeigen den Kontext des Knotens und Zeitfensters. Für eine einzelne Nachricht gibt es dort keinen Zuordnungsnachweis. Ein leerer Zeitraum und ein fehlender Queue-Bezug erhalten eigene Meldungen.

Logabfragen benötigen `sysLogQuery` und `sysLogGet` sowie einen Datei-Tracer auf dem abgefragten Knoten. Historische Traces und Metriken sowie die Live-Streams erfordern Enterprise und eigene Rechte. Die Ansicht unterscheidet verweigerte Rechte, fehlende Edition, ausdrücklich fehlenden Datei-Tracer, unbekannte Verfügbarkeit und unterbrochene Beobachtung. Für einen geschützten Prometheus-Endpunkt kann ein separater HTTP-Authorization-Wert im verdeckten Feld eingegeben werden. Beim Profilwechsel und Schließen wird er verworfen. Ohne Eingabe erfolgt der Abruf anonym.

**Stream pausieren** stoppt die HTTP-Verbindung. **Abrufen / neu verbinden** startet ein neues Abonnement. Eine sichtbare Lückenmarkierung enthält den Unterbrechungszeitpunkt. Die Ansicht hält bis zu 500 Zeilen im Arbeitsspeicher und markiert abgeschnittene Ergebnisse. Beim Elementwechsel, Abmelden oder Schließen endet das jeweilige Abonnement. Für langfristige Historie kann jedes Profil im Profileditor eine **URL zum externen Monitoring** (HTTPS) hinterlegen. **Externen Verlauf öffnen** startet das konfigurierte Dashboard im Systembrowser.

`TelemetryWorkspaceTest` bedient das Dock mit Community- und Enterprise-Wire-Fixtures, getrenntem Scrape-Zugang sowie einem echten, unterbrechbaren HTTP-Ereignisstream. Der optionale `ControlledTelemetryIT` verwendet wie `ControlledQueueIT` das lokale HTTPS-Testsystem. Er benötigt zusätzlich `telemetry-key.json` mit dem zugriffsbeschränkten Testschlüssel im Feld `token` und mindestens einen aktuellen Eintrag eines lesbaren Datei-Tracers. Für den Sprung aus der Queue zusätzlich die ID einer zurückgestellten Nachricht in `queue-m3-ref.json` unter `id` hinterlegen. Der Datei-Tracer muss bereits bei Einlieferung aktiv sein. Mit gesetztem `STALWART_FX_FIXTURE` startet `./mvnw "-Dmaven.repo.local=$repo" -Dtest=ControlledTelemetryIT test` die Prüfung. Der Community-Test liest echte Ereignisse mit Messzeit, Abrufzeit und Zieladresse und prüft die Editionsanzeige für den Trace-Verlauf.

## DNS, Listener und Serverzustand prüfen

In **Betrieb** öffnet **Prüfziel hinzufügen** das Formular für einen einzelnen Prüfendpunkt. Name und öffentlicher Verlaufsbezeichner identifizieren die Messung. Eine Methode, ein Referenzhost und ein Port bestimmen das Ziel. Nach dem Speichern **Prüfung starten** wählen. **Prüfziel bearbeiten** ändert den gewählten Eintrag. Die Historie bleibt seiner UUID zugeordnet. Je Methode und Messpunkt einen eigenen Eintrag anlegen, etwa „SMTP Submission“, „HTTPS-Liveness“ und „HTTPS-Readiness“. Datum, Frist, Startquelle, Messpunkt und Laufzeit stehen im Ergebnis. Zertifikatswarnungen haben einen eigenen Status.

| Methode | Konfiguration und Aussage |
| --- | --- |
| DNS MX, A, AAAA | Vollständigen Abfragenamen, Resolverport (normalerweise 53) und optional die numerische Resolver-IP eintragen. Bei leerer IP wird der konfigurierte Systemresolver verwendet. Der Befund nennt Resolver, Namen, Recordtyp und gefundene Werte. |
| DNS SPF, DKIM, DMARC | Den genauen TXT-Namen eingeben, etwa `example.org`, `selector._domainkey.example.org` oder `_dmarc.example.org`. SPF zeigt den veröffentlichten Richtlinientext, DMARC den veröffentlichten Policy-Wert und DKIM den SHA-256-Fingerabdruck des dekodierten öffentlichen Schlüssels. Andere TXT-Einträge werden ausgeblendet. Diese Abfragen prüfen die Veröffentlichung. Eine konkrete Nachrichtenauthentifizierung benötigt zusätzlich Nachricht und Senderkontext. |
| TCP, SMTP, IMAP | Ein TCP-Erfolg bestätigt die Verbindung zum angegebenen Port. SMTP und IMAP prüfen danach die Begrüßung auf einer eigenen Verbindung. Ein erreichbarer Port kann daher einen erfolgreichen TCP-Befund und eine fehlgeschlagene Begrüßungsprüfung haben. |
| SMTP/IMAP STARTTLS | Nach der Begrüßung muss der Server STARTTLS per EHLO bzw. CAPABILITY ankündigen und den Upgradebefehl akzeptieren. Erst danach startet der TLS-Handshake. Die Listenerprüfung verwendet keine Anmeldedaten. [SMTP STARTTLS](https://www.rfc-editor.org/rfc/rfc3207) · [IMAP STARTTLS](https://www.rfc-editor.org/rfc/rfc2595) |
| TLS, SMTPS, IMAPS | Der Referenzhost bestimmt SNI für DNS-Namen und die Prüfung der passenden DNS-/IP-SAN. Eine zusätzliche numerische Verbindungs-IP kann beispielsweise einen bestimmten Clusterknoten auswählen. Die JVM prüft die Zertifikatskette gegen ihre Vertrauensanker. Der Befund enthält Kettenlänge, TLS-Version und den frühesten Ablaufzeitpunkt der gelieferten Kette. Die Warnschwelle wird in verbleibenden ganzen Tagen angegeben. SMTPS und IMAPS prüfen außerdem die Begrüßung im verschlüsselten Kanal. |
| HTTPS-Liveness und HTTPS-Readiness | Zwei Prüfziele am HTTPS-Host konfigurieren. Der Adapter liest anonym `/healthz/live` bzw. `/healthz/ready`. HTTP 200 gilt als Erfolg, sonst erscheint der gemessene Status wie 503 im jeweiligen Verlauf. |
| Angemeldeter JMAP-Lesezugriff | Originhost, Port und UUID des eingerichteten Stalwart-Profils müssen zur aktuellen Sitzung passen. Die Messung liest das Registerobjekt `x:SystemSettings/get` mit `sysSystemSettingsGet` und speichert nur den Ergebnisstatus. |
| Direkte MX-Empfängerprüfung | Den zum Stalwart-Profil gehörenden Origin und eine kontrollierte Empfängeradresse konfigurieren. Stalwart benötigt `liveDeliveryTest` und prüft von seinem eigenen Netz aus den direkten MX-Weg bis RCPT TO. Der Befund nennt den Server als Messpunkt und die beobachtete Zustellphase samt Zeit. Diese Prüfung überträgt keinen Nachrichteninhalt. [Stalwart-Implementierung 1.2.1](https://github.com/stalwartlabs/stalwart/blob/v1.2.1/crates/http/src/api/diagnose.rs) |

Die nicht geheimen Einstellungen liegen in `protocol-targets.json` im Arbeitsverzeichnis. Das Zertifikatsvertrauen richtet sich nach dem Truststore der gestarteten JVM. Für eine interne CA kann beim Start ein administrativ gepflegter Truststore über `-Djavax.net.ssl.trustStore=…` ausgewählt werden. Zugangsdaten für authentifizierte Prüfungen bezieht der Desktop aus dem angemeldeten Serverprofil.

Für andere Aufrufer liest `ProtocolTargets.load(workspace)` die validierte Konfiguration. `ProtocolChecks.plan(target, CheckPlan.Point.RUNNER, service)` liefert den ausführbaren Plan für `CheckEngine.start(plan, CheckPlan.Source.SCHEDULED)`. Der Laufzeitadapter `ProtocolChecks.Service` ist nur für JMAP und direkte MX-Diagnose erforderlich. Jede Messung erhält dieselbe absolute Frist. Historien aus älteren Versionen lassen sich weiterhin öffnen.

Die Standardtests verwenden lokale DNS-, SMTP-, HTTPS- und TLS-Gegenstellen, darunter eine kurzlebige, im Test erzeugte PKI. Der optionale `ControlledProtocolIT` bedient das Betriebsfenster mit dem privaten Stalwart-1.2.1-Testprofil. `STALWART_FX_FIXTURE` verweist auf das Testverzeichnis mit `profile.json` (Loopback-Ursprung, Truststore und SMTP-/IMAP-Ports) sowie `desktop-keys.json` (lesendes Directory-Testkonto). Start mit `./mvnw "-Dmaven.repo.local=$repo" -Dtest=ControlledProtocolIT test`.

## Verzeichnis und Adresssuche

Nach der Anmeldung öffnet **Verzeichnis** den Datenbestand des aktiven Profils.
Der Einstieg steht auch links im Explorer und über **Fenster → Adresse, Inhaber oder Aktion suchen**
zur Verfügung. Strg+K (macOS ⌘K) fokussiert das Suchfeld. Suche, Typauswahl und
sortierbare Spalten wirken auf alle geladenen Seiten. Die Typauswahl trennt
Benutzer, Gruppen, Ressourcen, Mailinglisten, Aliase, Domains, DKIM-Signaturen
und Tasks. Aktionen wie **Verzeichnis neu laden** sind ebenfalls durchsuchbar.
Jeder Treffer zeigt sein Profil.

Die Fortschrittszeile nennt die aktuelle Quelle und den Stand der geladenen IDs.
**Laden abbrechen** beendet die laufende Abfrage und behält bestätigte Datensätze.
Eine unvollständige Sicht nennt die betroffene Quelle und den Grund, etwa ein
fehlendes Leserecht, einen geänderten Zustand oder nicht verfügbare Felder.
**Verzeichnis neu laden** beginnt eine neue Abfrage der zugänglichen Quellen.

**Öffnen**, Eingabe oder Doppelklick öffnet das gewählte Objekt in einem teilbaren
Tab. Eine Auswahl im Raster aktualisiert den Inspektor rechts. Im Detail
erscheinen Beziehungen mit einem Pfeil, sofern das Ziel aus diesem Profil und
Leselauf bekannt ist. **Verknüpftes Objekt öffnen** oder Eingabe öffnet es.
Erneutes Öffnen aktiviert denselben Tab. Beim Wechsel von Profil oder Identität
sperren sich die alten Tabs. Layoutdateien enthalten für die Objekteditoren
opake Bezeichner. Ein wiederhergestellter Editor prüft die Leserechte erneut.

Eine Domain zeigt ihre DNS-Aliasnamen, Aktivierung, Standarddomain-Status und
zugehörige Objekte einschließlich zugänglicher Tasks. Bei E-Mail-Aliasen sind
Inhaber, Primäradresse des Inhabers, Aliasdomain, Aktivierung und der originale
Speicherschlüssel getrennt sichtbar. Liefert der Server keine berechnete Primäradresse,
setzt die App sie aus dem gelesenen lokalen Namen und der primären Domain zusammen.
Fehlende Namen, Aliasdomains oder Beziehungsfelder kennzeichnet die Fortschrittszeile
als unvollständig. Die Empfängerliste zeigt den gespeicherten
Text. Zur Navigation löst die App auch einen alternativen Domainnamen auf. Ein
mehrdeutiges oder fehlendes Ziel bleibt ohne Link. DKIM-Signaturen zeigen
Selektor, Algorithmus, Rotationsphase und verfügbare Zeitpunkte.

Für die kontrollierte lokale Community-1.2.1-Umgebung startet
`STALWART_FX_FIXTURE=<Fixture-Verzeichnis> ./mvnw -Dmaven.repo.local=<Entwicklungsablage> -Dtest=ControlledDirectoryIT test`
den lesenden JavaFX-Integrationstest mit dem eingeschränkten Verzeichnisprofil.

### Domain und Zustellung nebeneinander lesen

Die Domain im Verzeichnis öffnen und **Empfängerwarteschlange öffnen** wählen.
Die Queue zeigt Nachrichten mit mindestens einem Empfänger der gewählten DNS-Domain.
Für einen Domainalias zunächst dessen Feld im Domaineditor markieren. Bei mehreren
Empfängern öffnet **Nachricht untersuchen** den vollständigen Umschlag. Dort einen
Empfänger markieren und **Empfängerdomain öffnen** wählen. Für einen bereits erfassten
Domainnamen oder Alias öffnet sich derselbe Domaineditor. Bei noch ausstehender
Erfassung oder unbekannter Domain öffnet sich die gefilterte Verzeichnissuche.

Am Tabkopf mit Umschalt+F10 die Editorgruppe teilen. So lassen sich Verzeichniseintrag
und Empfängerstatus nebeneinander lesen. Ein Sprachwechsel erhält die geöffneten Objekte.
Ein reiner Queue-Lesezugang kann auch ohne Domainrechte Empfänger untersuchen. Die
Profilzeile nennt die fehlenden Domainrechte. Im Verzeichnis kennzeichnet **Unvollständig**
die betroffenen Quellen, etwa bei fehlenden Rechten für optionale Aufgaben.

Der Standardtest `StandardCoreExampleTest` zeigt Java-Code für Discovery und
`Core/echo` auf einer Loopback-Gegenstelle, die ausschließlich JMAP Core ankündigt.
Für die gemeinsame Desktop-Abnahme startet `ControlledReadWorkbenchIT` den Arbeitsplatz
mit einem vorbereiteten lokalen HTTPS-Testserver. Zusätzlich zu `profile.json` und
`queue-ref.json` benötigt die Fixture `read-workbench-key.json` mit dem Feld `token`.
Diesen kurzlebigen Schlüssel in der privaten Fixture mit Queue- und Verzeichnis-Leserechten
einrichten und ihm die optionalen Task-Rechte entziehen. Der reine Queue-Test verwendet
weiterhin den Eintrag `queue` aus `desktop-keys.json`.

```sh
./mvnw "-Dmaven.repo.local=$repo" -Dtest=StandardCoreExampleTest,DirectoryWorkspaceTest test
STALWART_FX_FIXTURE="$fixture" ./mvnw "-Dmaven.repo.local=$repo" \
  -Dtest=ControlledReadWorkbenchIT,ControlledQueueIT test
```

### Standarddomain ändern

**Servereinstellungen** zeigt die aktuelle Standarddomain des angemeldeten Profils. Eine aktivierte Domain auswählen und den angezeigten Wechsel von der alten zur neuen Domain bestätigen. Die Aktion erfordert Leserechte auf Domains, das Änderungsrecht auf die Einstellungen und ein qualifiziertes Stalwart-Schema. Vor dem Patch prüft der Editor Ausgangswert und Ziel erneut. Anschließend liest er die Servereinstellung zurück und aktualisiert die geöffneten Verzeichnisansichten.

Bei einem Konflikt die Einstellung neu laden, den erhaltenen Vorschlag prüfen und erneut bestätigen. Bei unklarer Schreibantwort liest der Editor die Einstellung automatisch zurück. Eine weitere Änderung ist erst nach Klärung des tatsächlichen Werts möglich.

Der optionale Test `ControlledDefaultDomainIT` wechselt die Standarddomain auf dem isolierten Zwei-Domain-Server und stellt sie wieder her. Er verwendet `profile.json` sowie eine private `write-fixture.json` mit dem eingeschränkten Schlüssel `key` und den Domain-IDs `original` und `alternate` für `fx.test` und `alternate-write.fx.test`.

## Geführte Domain-Löschung

Im Detail einer Domain öffnet **Domain-Löschung prüfen** die Vorschau für das angemeldete Profil, die aktuelle Identität und die gewählte Domain. Der Einstieg benötigt das effektive Recht `sysDomainDestroy` und ein für Schreiboperationen qualifiziertes Registry-Schema. Die Vorschau liest zunächst ausschließlich. Die angezeigte Wirkung nennt das Ziel und dessen ID. Ein Fremdalias wird über seinen ursprünglichen Schlüssel am Inhaber entfernt, eine Mitgliedschaft über die Gruppen-ID am Benutzer. Inhaber und Benutzer bleiben dabei erhalten. Eigene Konten, Listen und DKIM-Selektoren haben eigene Löschzeilen. Tasks dienen der Information.

Zeilen einzeln oder über **Alle auswählen** markieren und **Ausgewählte Schritte ausführen** drücken. Die Domain ist fest ausgewählt und steht zuletzt. Für jeden Schritt liest der Desktop die effektiven Rechte, Verzeichnisbeziehungen und das Zielobjekt erneut. Liefert Get einen Collection-State, muss er zur aktuellen Vorschau passen. Die Stalwart-1.2.1-Registry kann diesen State weglassen. Dann vergleicht der Desktop die gelesene Objektprojektion unmittelbar vor dem Schreiben. Diese Prüfungen und der Schreibzugriff sind getrennte Serveraufrufe. Ein abschließender Get prüft die Wirkung. Standarddomain, unbekannte Standardeinstellung, ungeklärte Abhängigkeiten und fehlende Rechte sperren die betroffenen Schritte.

Meldet Stalwart über `objectIsLinked` weitere Blockierer, hält der Durchlauf an. Die Einträge erscheinen am Listenanfang. **Aktuellen Stand lesen** lädt den aktuellen Zustand, danach müssen die gewünschten Schritte erneut ausgewählt und gestartet werden. Bei einem nicht auflösbaren Blockierer bleibt die Domain geschützt. **Durchlauf abbrechen**, Schließen und der Wechsel der Sitzung stoppen weitere Schreibzugriffe. Eine unterwegs verlorene Antwort erscheint als **Ergebnis unklar**. Nach erneutem Öffnen zählt nur der bestätigte Serverzustand. Der Verlauf bleibt innerhalb der laufenden Anwendung nach Profil, Identität und Domain getrennt.

Der Test `ControlledDeletionWireIT` verwendet einen lokalen HTTP-Simulator mit dem unveränderten komprimierten Schema von Stalwart 1.2.1. `STALWART_SCHEMA_121=src/test/resources/stalwart-1.2.1/schema_oss.json.gz ./mvnw "-Dmaven.repo.local=$repo" -Dtest=ControlledDeletionWireIT test` prüft die Bedienung im Fenster, beide gezielten Patches und die Reihenfolge der Löschaufrufe.

## Eine E-Mail-Zustellung nachweisen

Unter **Betrieb → E-Mail-Zustellprobe** einen eigenen Prüfweg konfigurieren. Auf der Registerkarte **Zustellweg** Name, öffentlichen Verlaufsbezeichner und Richtung auswählen. Intern, ausgehend oder eingehend beschreibt die Platzierung der verwendeten Testkonten. Für jeden Weg Sender und Zielpostfach getrennt einrichten. **Prüfung starten** löst einen einzelnen Versand an die konfigurierte Envelope-Adresse aus.

- **Absender** unterstützt JMAP über HTTPS, SMTP Submission mit direktem TLS (typisch Port 465) und SMTP Submission mit vorgeschriebenem STARTTLS (typisch Port 587). JMAP benötigt die Mail- und Submission-Capability sowie eine zur Absenderadresse passende Identity. Als Postfach-ID lässt sich der Entwurfsordner auswählen. Ohne Angabe verwendet die App die Rolle `drafts`.
- **Zielpostfach** unterstützt JMAP über HTTPS sowie IMAP mit direktem TLS (typisch 993) oder vorgeschriebenem STARTTLS (typisch 143). Ohne Postfachangabe liest JMAP die Rolle `inbox`, IMAP den Ordner `INBOX`. Für JMAP kann eine konkrete Konto-ID angegeben werden. Andernfalls gilt das authentifizierte primäre Mailkonto. Referenzhost und Port gehören zum jeweiligen Konto. SMTP und IMAP prüfen das Zertifikat des TLS-Peers.
- **Passwortvariable** benennt die Umgebungsvariable mit dem kontospezifischen Passwort bzw. App-Passwort des ausführenden Prozesses. Nur den Variablennamen ins Formular eintragen. Die eingetragenen Konten sind eigenständige Prüfkonten und können auf unterschiedlichen Hosts liegen. Die Einstellungen werden ohne Passwörter in `mail-targets.json` gespeichert.
- **Erwarteter Eingang** beginnt bei der bestätigten Annahme. Während der **Nachbeobachtung** lässt sich ein später bestätigter Header noch als verspäteter Eingang zuordnen. Die Gesamtfrist deckt zusätzlich Anmeldung, Versand und Abschluss ab. Fehlender Empfang bis zum Ende des Beobachtungsfensters, ungeprüfter Empfängerzugriff und unklare Annahme werden getrennt aufgezeichnet. Nach Verlust der Sendeantwort erfolgt innerhalb dieses Laufs kein zweiter Versand. Ein weiterer manueller Start sendet eine neue Probe mit einer neuen Message-ID.
- **Zustellberichte** kann ein separates, lesend geöffnetes IMAP-Postfach des Absenders auf DSNs prüfen. Ein Bounce benötigt die ursprüngliche Message-ID, den konkreten fehlgeschlagenen Empfänger und `Action: failed`. Bei JMAP-Versand zieht die App außerdem den empfängerspezifischen Status `delivered=no` der bestätigten Submission heran. Ein DSN-Verweis allein genügt nicht. Die Prüfung kann einen eingehenden Bounce nur im eingestellten Beobachtungsfenster feststellen.
- **Aufräumen** betrifft bestätigte JMAP-Nachrichten und die eigene Submission nach erfolgreichem Eingang. Jeder Löschaufruf verwendet einen zuvor konkret zugeordneten Objekt-Handle. IMAP öffnet das Ziel und das optionale Berichtsfach mit `READ_ONLY`, liest über PEEK und schließt ohne Expunge. Über IMAP nachgewiesene Nachrichten verbleiben deshalb im Prüfpostfach. Bei unklarem, ausgebliebenem oder verspätetem Eingang bleiben die Prüfobjekte für die Nachverfolgung erhalten.

SMTP-Submission setzt eine erfolgreiche Authentifizierung am eingerichteten Listener voraus. Fehlt dessen AUTH-Angebot nach dem TLS-Handshake, endet der Lauf bereits in der Absenderphase.

Im Verlauf haben Absenderanmeldung, Annahme und Zielnachweis jeweils eigene Phasen, Zeiten und Messpunkte. Eine bloße Übereinstimmung im Betreff genügt weder bei JMAP noch bei IMAP. Der Betreff grenzt die Kandidaten ein, danach muss die vollständige Message-ID im ausgewählten Zielpostfach übereinstimmen. Der technische Headerwert im Befund erlaubt die Nachverfolgung einer einzelnen Probe. [JMAP Mail und Submission](https://www.rfc-editor.org/rfc/rfc8621) · [Delivery Status Notifications](https://www.rfc-editor.org/rfc/rfc3464)

Ein Runner liest die Konfiguration mit `MailTargets.load(workspace)`. Für jeden geplanten Lauf erzeugt `MailChecks.start(engine, target, CheckPlan.Point.RUNNER, CheckPlan.Source.SCHEDULED, secretLookup)` einen frischen Versandkontext. Der Provider `MailChecks.Secrets` stellt das zu einer Referenz gehörige Passwort für diese Ausführung bereit.

**Live-Abnahme.** `ControlledMailCheckIT` verwendet zwei verschiedene kontrollierte Konten desselben Stalwart-1.2.1-Servers und bedient das Betriebsfenster. Geprüft werden JMAP→JMAP, JMAP→IMAPS, SMTPS→JMAP und SMTPS→IMAPS sowie unveränderte Seen-Flags beim Lesen per IMAP. Dafür `STALWART_FX_FIXTURE` auf das private Testverzeichnis setzen und `STALWART_PROBE_SENDER` bzw. `STALWART_PROBE_RECEIVER` aus der Testumgebung bereitstellen. Aufruf mit `./mvnw "-Dmaven.repo.local=$repo" -Dtest=ControlledMailCheckIT test`. Die Matrix versendet vier Nachrichten. Wiederholungen entsprechend den SMTP-Drosselungsregeln des Testservers einplanen. Die Abnahme verwendet interne Zustellung. Ein externer ein- bzw. ausgehender Nachweis erfordert ein eingerichtetes externes Testkonto.

### Vom betroffenen Empfänger zum Prüfprofil

Im Domaineditor, im Inspektor oder bei einem ausgewählten Queue-Empfänger öffnet **Passendes Prüfprofil öffnen** den lokalen Prüfverlauf. Eine markierte Domainalias-Zeile verwendet den bestätigten Alias. Ein Zustellprofil passt über die Domain der konfigurierten Empfängeradresse, eine DNS-Prüfung über den Abfragenamen, eine DKIM-Prüfung über den Selektor und eine DMARC-Prüfung über den Policy-Namen. Bei einer serverseitigen MX-Diagnose müssen auch Serverprofil und Empfängerdomain passen. Listen mehrere Profile denselben Namen, zeigt die Auswahl zusätzlich ihre UUID. Der Operator kann den Verlauf lesen und bei Bedarf eine eigene Messung starten.

Die Schaltfläche **Zugehörige Ereignisse** im Nachrichteneditor sucht dagegen die Ereignisse der einzelnen Queue-ID. Ein Prüflauf mit demselben Domainziel beschreibt einen eigenständigen Zustellversuch mit eigener Nachrichtenkennung.

## Verzeichnisobjekte bearbeiten

Unter **Verzeichnis** stehen **Verzeichnisobjekt anlegen** und im geöffneten Objekt **Verzeichnisobjekt bearbeiten** zur Verfügung. Bearbeitbar sind Domains, Benutzer, Gruppen, Ressourcen und Mailinglisten. Die gewünschte Operation auswählen, Werte eingeben und **Zum Vergleich hinzufügen** wählen. Bei einer Gruppenmitgliedschaft zeigt der Editor das betroffene Benutzerkonto. Listenempfänger behalten ihre gespeicherte Schreibweise. Aliase können über die Suche oder ihren Inhaber geöffnet, geändert, deaktiviert und entfernt werden. Das gilt auch für Aliase einer anderen Domain.

**Änderungen bestätigen und anwenden** prüft vor jedem Eintrag das aktuelle Feld, sendet den gezielten Patch und liest den Inhaber wieder ein. Andere Mitgliedschaften, Empfänger und Aliasschlüssel bleiben erhalten. Nach einem Teilfehler zeigt der Vergleich weiterhin Soll- und Ist-Werte je Eintrag. **Erneut vergleichen (nur lesen)** lädt nach einem Konflikt eine frische Grundlage. Eine neue Schreiboperation erfordert eine ausdrückliche Bestätigung. Bleibt eine Anlage ohne bestätigte Objekt-ID, ist ihr Ausgang ungeklärt. Zwischen Vorprüfung und Mutation können konkurrierende Änderungen eintreffen, da Stalwart 1.2.1 keine atomare Prüfung des einzelnen Feldes für beide Schritte garantiert. Bestätigte Änderungen aktualisieren den gemeinsamen Verzeichnisindex. Schließen verwirft den lokalen Entwurf.

Der optionale `ControlledDirectoryEditIT` bedient die Oberfläche mit einem Stalwart-1.2.1-Server auf Loopback. Er braucht `profile.json`, die geschützte Datei `directory-edit-key.json` mit eingeschränktem `token` und eine zweite Domain `alternate-write.<domain>`. Der Lauf erstellt ein eindeutig benanntes Testkonto und entfernt es nach Prüfung der zurückgegebenen ID und des Namens.

Beim Anlegen eines Benutzers prüft Stalwart zusätzlich, ob der Aussteller dessen geerbte Rechte vergeben darf. Ein Schlüssel mit reinem Registry-Schreibzugriff kann deshalb trotz angekündigter Account-Create-Berechtigung ein objektbezogenes `forbidden` erhalten.


### Schreibabnahme auf einer isolierten VM

Für die wiederholbare M2-Abnahme benötigt die private 1.2.1-Community-Fixture HTTPS auf Loopback, die lokale Domain `fx.test`, ihren SMTP-Submission-Port, die Test-CA und die private Konfiguration `profile.json`. Der HTTP-Client und die Seed-/Cleanup-Skripte liegen unter `src/test/fixtures/` und verwenden die Python-Standardbibliothek. Ein Betreiberzugang richtet kurzlebige, im Manifest identifizierte Objekte ein und entfernt sie am Ende. Die Desktop-Anmeldung nutzt einen eigenen eingeschränkten Testschlüssel. Die beiden fremden Konten haben ein effektives Recht, das dieser Schlüssel beim Aktualisieren gewähren darf. Der Testschlüssel ist einem separaten Fixture-Konto zugeordnet.

Die Ausgangs-Standarddomain der isolierten VM muss `fx.test` sein. Der Betreiber benötigt Zugriff auf Session, Konto-Berechtigungen und Registry einschließlich Anlage eigener Testkonten und beschränkter API-Schlüssel. Ein separates Testpostfach unter `fx.test` dient zur authentifizierten SMTP-Empfängerprüfung via implizitem TLS. Das TLS-Zertifikat des Servers muss für die Loopback-IP gültig und von der Test-CA signiert sein.

Folgende Felder in `$fixture/profile.json` eintragen. Die Werte in spitzen Klammern sind Platzhalter. Die privaten Dateien außerhalb des Checkouts mit eingeschränkten Dateirechten ablegen. In `base_url` den tatsächlich auf `127.0.0.1` erreichbaren HTTPS-Port und in `smtp_port` den SMTPS-Port eintragen.

```json
{
  "base_url": "https://127.0.0.1:8443",
  "domain": "fx.test",
  "admin": "<Betreiber-Anmeldung>",
  "admin_password": "<Betreiberpasswort>",
  "sender": "<SMTP-Benutzer>@fx.test",
  "sender_password": "<SMTP-Passwort>",
  "smtp_port": 8465,
  "ca_file": "/absoluter/pfad/ca.pem",
  "truststore_file": "/absoluter/pfad/m2-trust.p12",
  "truststore_password": "<Truststore-Passwort>"
}
```

Den PKCS12-Truststore für den JavaFX-Test einmal mit derselben Test-CA anlegen. `keytool` fragt das Passwort interaktiv ab. Den Fingerabdruck der CA mit dem des eigenen Testsystems vergleichen und den Import bestätigen.

```sh
keytool -importcert -alias m2-ca -file "$fixture/ca.pem" \
  -storetype PKCS12 -keystore "$fixture/m2-trust.p12"
python3 -B -m unittest discover -s src/test/fixtures
```

```sh
python3 src/test/fixtures/m2.py "$fixture" prepare
STALWART_FX_FIXTURE="$fixture" STALWART_M2_WRITE=1 ./mvnw \
  "-Dmaven.repo.local=$repo" -Dtest=ControlledWriteWorkbenchIT test
python3 src/test/fixtures/m2.py "$fixture" check
python3 src/test/fixtures/m2.py "$fixture" cleanup
```

`prepare` erzeugt zwei neue Domains, eine lokale Gruppe, einen externen Aliasinhaber und ein externes Gruppenmitglied. Direkt nach dem Anlegen jeder Domain wartet die Fixture auf beide automatischen DKIM-Selektoren (Ed25519 und RSA) und sichert ID, Domain, Selektor und Algorithmus im privaten Manifest. Die Desktop-Prüfung wechselt die Standarddomain, überprüft deren Löschsperre und löst die zweite Domain in zwei ausdrücklich gestarteten Durchläufen auf. `check` prüft die erhaltenen Primäradressen per authentifiziertem SMTP mit `RCPT TO` und anschließendem `RSET`. `cleanup` verifiziert die Identität der zu entfernenden Testobjekte und stellt bei einem unterbrochenen Lauf die gesicherte Standarddomain wieder her. Ein zusätzlicher, verschobener oder veränderter DKIM-Schlüssel sperrt die Bereinigung. Die Oberfläche prüft die Zielmenge vor beiden Teildurchläufen. Die erzeugte private Manifestdatei gehört ausschließlich ins Fixture-Verzeichnis. Für eine weitere Abnahme nach der Bereinigung wieder bei `prepare` beginnen.

## Zeitgesteuerte Prüfungen ohne Desktop

Der Runner verwendet dieselben Protokoll- und E-Mail-Ziele wie das Betriebsfenster. Er startet auf JDK 25 ohne grafische Sitzung. Das Maven-Profil `runner` erzeugt eine startbare JAR-Datei mit dem zugehörigen Verzeichnis `runner-lib`. Für die Installation beide nebeneinander ablegen.

```sh
./mvnw "-Dmaven.repo.local=$repo" -Prunner package
java -jar target/stalwartadminfx-0.1.0-SNAPSHOT-runner.jar daemon /pfad/zum/arbeitsplatz
```

`daemon` prüft regelmäßig auf fällige Ziele. Ein Dienstmanager kann diesen Prozess beim Systemstart ausführen und bei einem Fehler neu starten. Für einen externen Timer bearbeitet `once` einen einzelnen Durchgang und wartet auf dessen Ergebnisse. `status` eignet sich als eigener Kontrollbefehl. Rückgabewert 0 meldet einen aktuellen Herzschlag, 2 einen fehlenden oder abgelaufenen Herzschlag und 1 einen Konfigurations- oder Speicherfehler. Ein Runner hält eine exklusive Schreibsperre. Im parallel geöffneten Desktop sind die Ergebnisse im Verlauf des jeweiligen Profils mit Messpunkt-ID und Quelle **Zeitgesteuert** sichtbar.

Die Datei `runner.json` liegt neben `protocol-targets.json` und `mail-targets.json`. Das Feld `profile` verwendet die UUID des dort eingerichteten Prüfziels. Eine Konfiguration gilt ab dem nächsten Runner-Start.

```json
{
  "point": "rechenzentrum-west",
  "heartbeatSeconds": 5,
  "staleSeconds": 30,
  "prometheusFile": "/var/lib/node_exporter/textfile_collector/stalwart-admin.prom",
  "webhookUrlEnvironment": "ADMIN_MONITORING_URL",
  "webhookTokenEnvironment": "ADMIN_MONITORING_TOKEN",
  "managementCredentials": {
    "47bedaa7-f57d-4b6f-a081-86008a4fb791": "STALWART_READ_KEY"
  },
  "schedules": [
    {
      "profile": "76fd3c5a-206d-4cf7-868f-773eae349cb8",
      "intervalSeconds": 300,
      "failures": 3,
      "retentionDays": 30,
      "maintenance": [
        {"from": "2027-01-17T02:00:00Z", "until": "2027-01-17T03:00:00Z"}
      ]
    }
  ]
}
```

- **Messpunkt und Historie.** `point` ist der dauerhafte öffentliche Bezeichner dieses Messpunkts (Kleinbuchstaben, Ziffern und Bindestrich, beginnend mit einem Buchstaben). Ein neuer Messpunkt erhält einen eigenen Arbeitsplatz. `runner/checks/history.json` enthält den atomar veröffentlichten Prüfverlauf, `runner/state.json` den Zeitplanfortschritt, Herzschlag, Alarmverlauf und noch ausstehende Meldungen. Der Desktop liest den Runner-Verlauf auch während des Betriebs. Ist diese Quelle unlesbar, erscheint ein eigener Hinweis. Lokale Prüfungen und der Desktop-Verlauf sind weiter bedienbar. Die Aufbewahrung des Runners gilt je Ziel für 1 bis 3650 Tage. Der Spinner im Desktop verwaltet den lokalen Desktop-Verlauf.
- **Zeitplan.** Neue Ziele sind beim ersten Start fällig. Der Runner reserviert den nächsten Termin vor der Ausführung auf Datenträger. Er startet pro Ziel höchstens einen Lauf gleichzeitig. Bei einer längeren Unterbrechung holt er eine fällige Messung nach. Ein unklarer alter Mailversand wird nicht wiederholt. Ein neuer Termin verwendet eine neue Message-ID. Für Zustellproben das Intervall so wählen, dass die SMTP-Ratenbegrenzung des Prüfservers eingehalten wird.
- **Wartung und Alarmstatus.** Wartungsfenster verwenden absolute RFC-3339-Zeitpunkte, einschließlich Beginn und ausschließlich Ende. Während der Wartung pausieren neue Läufe. Der Beginn unterbricht die Fehlerserie, ein vorhandener Alarm bleibt bis zum nächsten Erfolg offen. Fehlgeschlagene, nicht messbare und abgelaufene Prüfungen zählen zur Schwelle. Eine Warnung, ein Abbruch oder ein nach Neustart unterbrochener Lauf unterbricht die Serie. Die erste Schwellenüberschreitung erzeugt `ALARM`, der nächste echte Erfolg `RECOVERY`. Kommt der Runner nach fehlendem Herzschlag zurück, protokolliert er `RUNNER_GAP`. Erfolge und Fehler der einzelnen Phasen bleiben im Prüfverlauf erhalten.
- **Unabhängiger Kanal.** Die optionale Webhook-URL und ein optionaler Bearer-Token werden im Dienstprozess aus den angegebenen Umgebungsvariablen bezogen. Die öffentliche JSON-Nachricht enthält `id`, `point`, bei profilbezogenen Ereignissen `profile`, den Ereigniscode und die UTC-Zeit in Millisekunden. Der HTTPS-Empfänger quittiert mit 2xx und dedupliziert nach der identischen `Idempotency-Key`-UUID. Ausstehende Ereignisse bleiben über Neustarts bis zum Ende ihrer Aufbewahrung erhalten. Nach einem Fehler erfolgt der nächste Zustellversuch frühestens nach 30 Sekunden im laufenden Prozess. Lokales HTTP ist für einen Empfänger auf der numerischen Loopback-Adresse ohne Token möglich. Antworttexte, Adressen von Prüfpostfächern, Message-IDs, Header und Zugangsdaten werden nicht exportiert. Für Alarmierung bei einem Mailausfall den Empfänger über eine vom geprüften Mailsystem unabhängige Infrastruktur betreiben.
- **Unabhängige Ausfallerkennung.** Der optionale Prometheus-Textfile-Export schreibt Herzschlag, konfiguriertes Ausfallfenster, Anzahl ausstehender Benachrichtigungen und pro Profil Alarmzustand, aufeinanderfolgende Fehler, Wartung und letzten Befund. Ein separater Collector kann den Ausfall bereits während des Stillstands feststellen. Beispiel für den bekannten Messpunkt ist `time() - stalwart_admin_runner_heartbeat_seconds{point="rechenzentrum-west"} > on(point) stalwart_admin_runner_stale_after_seconds`. `absent(stalwart_admin_runner_heartbeat_seconds{point="rechenzentrum-west"})` erfasst einen vollständig ausgefallenen Collector oder eine fehlende Datei.
- **Laufzeitidentitäten.** Die Umgebungsvariablen der E-Mail-Prüfkonten entsprechen den Referenzen in `mail-targets.json`. Für geschützte JMAP-/MX-Messungen ein eigenes API-Key-Serverprofil konfigurieren. `managementCredentials` bindet seine Serverprofil-UUID an die Variable des eingeschränkten API-Schlüssels. Das Ziel muss dessen Origin entsprechen. OAuth-Browseranmeldung ist dem interaktiven Desktop vorbehalten. Öffentliche DNS-, TLS- und Listenerprüfungen benötigen keine Zugangsdaten.

## Domain-Einrichtung und DNS-Abgleich

**Domain-Einrichtung** im Domaineditor bzw. Inspektor öffnet die Prüfschritte für genau diese
Domain. Nach dem Anlegen führt dieselbe Schaltfläche unmittelbar vom bestätigten
Ergebnis dorthin. Bei mehreren Ergebnissen zuerst die gewünschte bestätigte Domain markieren.
**Zur Domain zurückkehren** öffnet den Domaineditor. Die Einrichtung behält beim erneuten
Öffnen innerhalb dieser Profilsitzung den gewählten Schritt und dessen letzten Messwert.

Die Sollwerte stammen aus Stalwarts generierter Ansicht `x:Domain.dnsZoneFile`. Der Desktop
vergleicht die DNS-Records mit der Antwort der angegebenen Resolver-IP und ihres Ports.
Jeder Schritt zeigt Soll, beobachtete Daten, Messpunkt und Zeitpunkt. Ein CNAME anstelle eines vorgesehenen direkten TXT-Records erscheint mit Zielname als Abweichung. Weitere SPF- oder DMARC-Policies werden neben dem erwarteten Wert als Konflikt angezeigt. Ein fehlender Record,
ein abweichender Wert und eine fehlgeschlagene Messung haben eigene Zustände.
**Gewählten Schritt wiederholen** prüft dieselbe Vorgabe nach Änderung des veröffentlichten
DNS erneut. **Sollwerte und Registry neu lesen** lädt auch eine geänderte Stalwart-Vorgabe.

Für den TLS-Schritt Referenznamen und Port des tatsächlich geprüften **impliziten TLS-Dienstes**
angeben. Eine optionale IP legt die Verbindung fest, während Zertifikatsname und SNI sich
weiter nach dem Referenznamen richten. Der Schritt prüft die ausgelieferte Zertifikatskette,
Identität und konfigurierbare Restlaufzeit. Er zeigt Ablaufzeit und SHA-256-Fingerabdruck des präsentierten Endzertifikats. Die getrennte Registry-Anzeige nennt DKIM-Selektoren,
Phase und Übergang sowie zur Domain gehörende ACME-Aufgaben mit Status und Fälligkeit.
Fehlende Task-Rechte erscheinen dort und lassen DNS- und TLS-Prüfungen zugänglich.

Die opt-in-Prüfung `ControlledDomainSetupIT` benötigt die lokale Stalwart-1.2.1-Fixture,
deren Test-CA und einen kurzlebigen Token im privaten `domain-setup-key.json`
(Feld `token`). Er benötigt Domain Get/Query/Create/Destroy und DKIM Get/Query/Destroy,
jedoch keine Task-Rechte. Der Test legt eine neue zufällig benannte Subdomain von `fx.test`
an, misst eine falsche und die korrigierte MX- und DKIM-Antwort über einen temporären
lokalen UDP-Resolver und prüft das tatsächlich ausgelieferte TLS-Zertifikat des Stalwart-Ports.
Zur Bereinigung werden nur die bei der Anlage bestätigten Schlüssel-IDs nach Abgleich von
Domain, Selektor und Algorithmus verwendet. Ein zusätzlicher oder geänderter Schlüssel stoppt
die Bereinigung. Registry-ID und generierter Domainname werden erneut geprüft. Die Prüfung lässt sich aus dem Projektverzeichnis starten.

```sh
STALWART_DOMAIN_SETUP_WRITE=1 STALWART_FX_FIXTURE="$fixture" ./mvnw "-Dmaven.repo.local=$repo" -Dtest=ControlledDomainSetupIT test
```

## Lizenz

Dieses Projekt steht unter der [MIT-Lizenz](LICENSE).
