# StalwartAdminFX

StalwartAdminFX eröffnet einen lokalen JavaFX-Arbeitsplatz für die Stalwart-Administration. Der erste Ausbaustand bietet einen Explorer, zwei getrennte Notizeditoren, einen Inspektor und ein Betriebsfenster.

## Bauen und starten

Voraussetzungen sind JDK 25 und das zum POM passende NeitzelLib-Snapshot. Der Maven-Wrapper liegt im Checkout. Die folgenden Befehle verwenden vom StalwartAdminFX-Checkout aus eine separate lokale Maven-Ablage für diesen Entwicklungsstand. Bei einem anderen Verzeichnislayout den Pfad zum NeitzelLib-Checkout anpassen.

```sh
repo="$PWD/target-maven-repository"
../NeitzelLib/mvnw -f ../NeitzelLib/pom.xml "-Dmaven.repo.local=$repo" \
  -pl fx-injection,fx-test -am -DskipTests install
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
