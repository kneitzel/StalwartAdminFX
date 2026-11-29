# StalwartAdminFX

StalwartAdminFX eröffnet einen lokalen JavaFX-Arbeitsplatz für die Stalwart-Administration. Serverprofile verbinden den Arbeitsplatz mit einer Stalwart-Instanz. Explorer, zwei getrennte Notizeditoren, Inspektor und Betriebsfenster lassen sich andocken.

## Bauen und starten

Voraussetzungen sind JDK 25 und das zum POM passende NeitzelLib-Snapshot. Der Maven-Wrapper liegt im Checkout. Die folgenden Befehle verwenden vom StalwartAdminFX-Checkout aus eine separate lokale Maven-Ablage für diesen Entwicklungsstand. Bei einem anderen Verzeichnislayout den Pfad zum NeitzelLib-Checkout anpassen.

```sh
repo="$PWD/target-maven-repository"
../NeitzelLib/mvnw -f ../NeitzelLib/pom.xml "-Dmaven.repo.local=$repo" \
  -pl fx-injection,fx-test,net -am -DskipTests install
./mvnw "-Dmaven.repo.local=$repo" clean verify javadoc:javadoc
./mvnw "-Dmaven.repo.local=$repo" javafx:run
```

Die Tests starten JavaFX mit dem Headless-Toolkit. Sie bedienen die echten Fenster, Editoren und Schließdialoge. Die API-Dokumentation entsteht mit Javadoc und aktiviertem Doclint unter `target/reports/apidocs/`.

## Arbeitsplatz bedienen

- **Fenster** öffnet Explorer, Domainnotizen, Queue-Notizen, Inspektor und Betrieb. Mit Strg+1 bis Strg+5 gelangt man zum jeweiligen Fenster. Auf macOS verwendet man ⌘ statt Strg. Die Menüs und Tastenkürzel stehen auch in abgedockten Fenstern zur Verfügung.
- In den **Notizen** Text eingeben. Ein Stern kennzeichnet Änderungen. Beim Schließen stehen Speichern, Verwerfen und Weiterarbeiten zur Auswahl. Während des Schließens bleiben die betroffenen Notizen schreibgeschützt. Nach Abbruch oder einem Speicherfehler können Sie im offenen Entwurf weiterarbeiten.
- Am Tabkopf öffnet **Umschalt+F10** das Menü zum Teilen, Verschieben und Abdocken. Beim Öffnen verwendet das Menü die aktuelle Sprache. Ein verschobener Tab behält den Entwurf.
- **Arbeitsplatz → Layout speichern** merkt sich Fensterpositionen und Tabs. Beim normalen Beenden speichert die Anwendung nach den Rückfragen ebenfalls das Layout. **Layout zurücksetzen** stellt die Anordnung der geöffneten Ansichten zurück. Geschlossene Ansichten lassen sich im Fenstermenü erneut öffnen. Ist das gespeicherte Layout unlesbar, bleibt die Datei beim Beenden erhalten. Durch **Layout zurücksetzen** geben Sie die neue Anordnung zum Speichern beim Beenden frei.
- Unter **Darstellung** zwischen Deutsch und Englisch sowie Hell und Dunkel wechseln. Das nächste gespeicherte Layout enthält diese Auswahl.

Die Anwendung legt ihr Arbeitsverzeichnis unter macOS in `~/Library/Application Support/StalwartAdminFX`, unter Windows in `%APPDATA%/StalwartAdminFX` und unter Linux im XDG-Konfigurationsverzeichnis an. `layout.json` enthält Anordnung, Geometrie und Darstellungseinstellungen. Erst nach dem Speichern eines Editors entsteht die jeweilige Textdatei `domain-note.txt` oder `queue-note.txt`. Für einen separaten Arbeitsplatz kann die Anwendung mit dem JavaFX-Argument `--store=/absoluter/pfad` gestartet werden.

## Prüfläufe und Verlauf

Unter **Fenster → Betrieb** prüft **Lokale Prüfung starten** vom Messpunkt Desktop aus, ob das Verzeichnis des ausgewählten Prüfprofils lesbar ist und ob sich eine temporäre Textdatei schreiben und zurücklesen lässt. Die Datei wird anschließend entfernt. Diese Prüfung hat eine gemeinsame Frist von zehn Sekunden für beide Schritte. Für eine Server- oder Zustellprüfung ist ein entsprechender Prüfplan mit seinen Messpunkten erforderlich.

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

Der Standardtest `QueueWorkspaceTest` prüft die Bedienung mit einer HTTP-Fixture. Der optionale `ControlledQueueIT` verwendet ein eigenes HTTPS-Loopback-Testsystem mit Stalwart 1.2.1, einem reinen Queue-Lesekonto und einer verzögerten internen Zustellung. `STALWART_FX_FIXTURE` verweist auf das private Verzeichnis mit `profile.json` (Ursprung und Truststore-Konfiguration), `desktop-keys.json` (Queue-Testschlüssel) und `queue-ref.json` (ID und Empfängerdomain des Auftrags). Aufruf mit `./mvnw -Dtest=ControlledQueueIT test`.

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
