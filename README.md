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

## Geführte Domain-Löschung

Im Detail einer Domain öffnet **Domain-Löschung prüfen** die Vorschau für das angemeldete Profil, die aktuelle Identität und die gewählte Domain. Der Einstieg benötigt das effektive Recht `sysDomainDestroy` und ein für Schreiboperationen qualifiziertes Registry-Schema. Die Vorschau liest zunächst ausschließlich. Die angezeigte Wirkung nennt das Ziel und dessen ID. Ein Fremdalias wird über seinen ursprünglichen Schlüssel am Inhaber entfernt, eine Mitgliedschaft über die Gruppen-ID am Benutzer. Inhaber und Benutzer bleiben dabei erhalten. Eigene Konten, Listen und DKIM-Selektoren haben eigene Löschzeilen. Tasks dienen der Information.

Zeilen einzeln oder über **Alle auswählen** markieren und **Ausgewählte Schritte ausführen** drücken. Die Domain ist fest ausgewählt und steht zuletzt. Für jeden Schritt liest der Desktop die effektiven Rechte, Verzeichnisbeziehungen und das Zielobjekt erneut. Liefert Get einen Collection-State, muss er zur aktuellen Vorschau passen. Die Stalwart-1.2.1-Registry kann diesen State weglassen. Dann vergleicht der Desktop die gelesene Objektprojektion unmittelbar vor dem Schreiben. Diese Prüfungen und der Schreibzugriff sind getrennte Serveraufrufe. Ein abschließender Get prüft die Wirkung. Standarddomain, unbekannte Standardeinstellung, ungeklärte Abhängigkeiten und fehlende Rechte sperren die betroffenen Schritte.

Meldet Stalwart über `objectIsLinked` weitere Blockierer, hält der Durchlauf an. Die Einträge erscheinen am Listenanfang. **Aktuellen Stand lesen** lädt den aktuellen Zustand, danach müssen die gewünschten Schritte erneut ausgewählt und gestartet werden. Bei einem nicht auflösbaren Blockierer bleibt die Domain geschützt. **Durchlauf abbrechen**, Schließen und der Wechsel der Sitzung stoppen weitere Schreibzugriffe. Eine unterwegs verlorene Antwort erscheint als **Ergebnis unklar**. Nach erneutem Öffnen zählt nur der bestätigte Serverzustand. Der Verlauf bleibt innerhalb der laufenden Anwendung nach Profil, Identität und Domain getrennt.

Der Test `ControlledDeletionWireIT` verwendet einen lokalen HTTP-Simulator mit dem unveränderten komprimierten Schema von Stalwart 1.2.1. `STALWART_SCHEMA_121=/pfad/zu/schema_oss.json.gz ./mvnw -Dtest=ControlledDeletionWireIT test` prüft die Bedienung im Fenster, beide gezielten Patches und die Reihenfolge der Löschaufrufe.
