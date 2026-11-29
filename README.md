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

## Serverprofile und Anmeldung

Unter **Neues Profil** Name, Umgebung, Serveradresse und Anmeldeverfahren eintragen. Die Adresse ist der HTTPS-Ursprung des Stalwart-Servers, beispielsweise `https://mail.example.org`. Für lokale Tests unterstützt der Desktop ausdrücklich auch HTTP auf numerischem Loopback.

- Für **OAuth** einen öffentlichen Client ohne Secret bei Stalwart registrieren und seine Client-ID in das Profil eintragen. Der Client benötigt Authorization Code, für erneuerbare Sitzungen Refresh Token, den freigegebenen Scope `urn:stalwart:oauth:scope:full` und die Redirect-URI `http://127.0.0.1/callback`. Stalwart 1.2.1 akzeptiert bei numerischem Loopback den wechselnden Port. **Anmelden** öffnet den Systembrowser. Der Desktop bindet den Callback an seinen einmaligen State und tauscht den Code mit dem ursprünglichen PKCE-Verifier ein. [Stalwart-Clientregistrierung](https://stalw.art/docs/auth/oauth/clients/) · [Redirect-Abgleich in Stalwart 1.2.1](https://github.com/stalwartlabs/stalwart/blob/v1.2.1/crates/common/src/auth/oauth/registration.rs)
- Für **API-Key** einen auf die benötigten Rechte begrenzten Bearer-Schlüssel in das verdeckte Eingabefeld eintragen. Nach **Anmelden** zeigt die Statuszeile Profil, Identität, Konto und Verbindung an. Das Serverrecht `sysDomainQuery` schaltet **Verzeichnis** frei, `sysQueuedMessageQuery` die **Warteschlange**. Die Bereichsansicht zeigt wirksames Recht, Edition und Schemarevision.
- **Systemschlüsselbund verwenden** ist optional. Bei Erfolg speichert der Desktop API-Schlüssel oder OAuth-Refresh-Token im nativen Anmeldedatenspeicher. Eine spätere Anmeldung kann den gespeicherten Eintrag mit diesem Häkchen erneut verwenden. Ein rotierter Refresh-Token wird sofort gesichert, auch wenn das anschließende Laden des Schemas vorübergehend fehlschlägt. Gewährt der Server nur einen Access-Token, bleibt die Sitzung bis zu seinem Ablauf geöffnet. Ohne verfügbaren Schlüsselbund bleibt die laufende Sitzung nutzbar. **Abmelden** beendet die Sitzung. Ein Profilwechsel bricht auch einen wartenden Browser-Login ab.
- **Zugriff prüfen** liest die aktuellen Rechte sofort neu. Bei geöffneter App erfolgt diese Prüfung zusätzlich einmal pro Minute. Nach Logout, Wechsel oder Ablauf sperren sich alte Bereichstabs. Beim Neustart zeigen gespeicherte Tabs ihre Serverdaten erst nach erneuter Prüfung von Profil, Identität und Recht.

`profiles.json` enthält die Profilmetadaten. `layout.json` verwendet für servergebundene Tabs opake Namensräume aus Profil, Ziel und authentifiziertem Konto. Zugangsdaten werden ausschließlich im Sitzungsspeicher und bei ausdrücklicher Auswahl im Betriebssystem-Schlüsselbund gehalten.
