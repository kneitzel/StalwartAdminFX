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

**Warteschlange** öffnet eine lesende Ansicht für das angemeldete Serverprofil. Für die Nachrichtenliste benötigt das Konto `sysQueuedMessageQuery` und `sysQueuedMessageGet`, für einen bekannten Nachrichteneditor genügt `sysQueuedMessageGet`. Fehlende Rechte, eine leere Trefferliste und Verbindungsfehler erhalten eigene Meldungen.

Die Suche sendet den eingegebenen Teil der Empfängeradresse an Stalwart. Die App liest die passenden Queue-IDs in Seiten und lädt die Nachrichten mit ihren Details jeweils für die aktuell angezeigten 25 IDs. **Vorherige Seite** und **Nächste Seite** wechseln die angezeigten Nachrichten. Die Wartezeit berechnet sich aus dem Erstellungszeitpunkt und dem Zeitpunkt der Anzeige. Wartezeit, Fehler und nächster Zustellversuch sind Anzeigefelder. Die Zeitangaben verwenden die lokale Systemzeitzone.

Eine Zeile auswählen und **Nachricht untersuchen** wählen, die Eingabetaste drücken oder doppelklicken. Jede Empfängeradresse erhält eine eigene Zeile für Zustellstatus, letzten Fehler, SMTP-Antwort, nächsten Versuch und Wiederholungen. Fehlende Angaben erscheinen als **Unbekannt**. **Queue aktualisieren** liest im Nachrichteneditor dieselbe Queue-ID erneut. Hat die Nachricht die Queue inzwischen verlassen, bleibt der Editor mit einer entsprechenden Meldung geöffnet. Beim Profilwechsel oder Abmelden sperren sich Nachrichten- und Übersichtsfenster. Das gespeicherte Layout bindet sie an das ursprüngliche Profil, Ziel und Konto.

Der Standardtest `QueueWorkspaceTest` prüft die Bedienung mit einer HTTP-Fixture. Der optionale `ControlledQueueIT` verwendet ein eigenes HTTPS-Loopback-Testsystem mit Stalwart 1.2.1, einem reinen Queue-Lesekonto und einer verzögerten internen Zustellung. `STALWART_FX_FIXTURE` verweist auf das private Verzeichnis mit `profile.json` (Ursprung und Truststore-Konfiguration), `desktop-keys.json` (Queue-Testschlüssel) und `queue-ref.json` (ID und Empfängerdomain des Auftrags). Aufruf mit `./mvnw -Dtest=ControlledQueueIT test`.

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

Die Standardtests verwenden lokale DNS-, SMTP-, HTTPS- und TLS-Gegenstellen, darunter eine kurzlebige, im Test erzeugte PKI. Der optionale `ControlledProtocolIT` bedient das Betriebsfenster mit dem privaten Stalwart-1.2.1-Testprofil. `STALWART_FX_FIXTURE` verweist auf das Testverzeichnis mit `profile.json` (Loopback-Ursprung, Truststore und SMTP-/IMAP-Ports) sowie `desktop-keys.json` (lesendes Directory-Testkonto). Start mit `./mvnw -Dtest=ControlledProtocolIT test`.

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

**Live-Abnahme.** `ControlledMailCheckIT` verwendet zwei verschiedene kontrollierte Konten desselben Stalwart-1.2.1-Servers und bedient das Betriebsfenster. Geprüft werden JMAP→JMAP, JMAP→IMAPS, SMTPS→JMAP und SMTPS→IMAPS sowie unveränderte Seen-Flags beim Lesen per IMAP. Dafür `STALWART_FX_FIXTURE` auf das private Testverzeichnis setzen und `STALWART_PROBE_SENDER` bzw. `STALWART_PROBE_RECEIVER` aus der Testumgebung bereitstellen. Aufruf mit `./mvnw -Dtest=ControlledMailCheckIT test`. Die Matrix versendet vier Nachrichten. Wiederholungen entsprechend den SMTP-Drosselungsregeln des Testservers einplanen. Die Abnahme verwendet interne Zustellung. Ein externer ein- bzw. ausgehender Nachweis erfordert ein eingerichtetes externes Testkonto.
