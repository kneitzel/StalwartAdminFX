# StalwartAdminFX · Betrieb und Fehlerbehebung

[Benutzerhandbuch](USER_GUIDE.md) · [Entwicklung](DEVELOPMENT.md) · [Spezifikation](SPECIFICATION.md) · [Prüfbewertung](VERIFICATION.md) · [Übersicht](README.md)

Wählen Sie den betroffenen Arbeitsablauf. Prüfen Sie vor der Wiederholung eines Schreibvorgangs zuerst den gespeicherten Zustand.

Zur Abnahme · [Alarmzustellung nach Neustart](#alarmzustellung-nach-neustart)

## Inhalt

1. [Arbeitsplatz und Notizen wiederherstellen](#arbeitsplatz-und-notizen-wiederherstellen)
2. [Serverprofil und Identität prüfen](#serverprofil-und-identität-prüfen)
3. [Adressen, Inhaber und Beziehungen finden](#adressen-inhaber-und-beziehungen-finden)
4. [Änderungen einzeln vergleichen und bestätigen](#änderungen-einzeln-vergleichen-und-bestätigen)
5. [Standarddomain wechseln](#standarddomain-wechseln)
6. [Eine Domain-Löschung beurteilen](#eine-domain-löschung-beurteilen)
7. [DNS-Sollwerte und Zertifikate vergleichen](#dns-sollwerte-und-zertifikate-vergleichen)
8. [Einen Empfänger in der Zustellqueue untersuchen](#einen-empfänger-in-der-zustellqueue-untersuchen)
9. [Queue-Ereignisse und Messwerte korrelieren](#queue-ereignisse-und-messwerte-korrelieren)
10. [Messungen ausführen und Verlauf lesen](#messungen-ausführen-und-verlauf-lesen)
11. [DNS, Listener und Protokollstufen unterscheiden](#dns-listener-und-protokollstufen-unterscheiden)
12. [Annahme und tatsächliche Zustellung trennen](#annahme-und-tatsächliche-zustellung-trennen)
13. [Prüfungen ohne Desktop betreiben](#prüfungen-ohne-desktop-betreiben)

## Arbeitsplatz und Notizen wiederherstellen
<!-- doc: id=arbeitsplatz.run kind=troubleshooting audience=operator -->
<!-- relates: DESK-01 DESK-02 -->

Für einen Test ein leeres Verzeichnis mit `--store=/absoluter/pfad` wählen. Bei beschädigter `layout.json` die vorhandene Datei vor **Layout zurücksetzen** sichern. Die Notizen separat kontrollieren. Die [Standardpfade](../README.md#arbeitsplatz-bedienen) hängen vom Betriebssystem ab.

## Serverprofil und Identität prüfen
<!-- doc: id=anmeldung.run kind=troubleshooting audience=operator -->
<!-- relates: AUTH-01 AUTH-02 -->

Nach einem Wechsel alte Tabs erst nach erneuter Rechteprüfung benutzen. Bei fehlender Erneuerung die Gültigkeit und das ausgewählte Anmeldeverfahren prüfen. Keine Token in Notizen oder Diagnoseauszüge übernehmen.

## Adressen, Inhaber und Beziehungen finden
<!-- doc: id=verzeichnis.run kind=troubleshooting audience=operator -->
<!-- relates: DIR-01 DIR-02 -->

Nach Abbruch ist der sichtbare Bestand eine Teilmenge. Verwenden Sie **Verzeichnis neu laden** und warten Sie die betroffene Quelle ab, bevor Sie aus einem leeren Ergebnis Schlüsse ziehen.

## Änderungen einzeln vergleichen und bestätigen
<!-- doc: id=bearbeitung.run kind=troubleshooting audience=operator -->
<!-- relates: EDIT-01 EDIT-02 -->

Bei unklarer Anlage ohne bestätigte ID den Serverbestand unabhängig klären. Ein gleichnamiger Eintrag reicht zur Zuordnung nicht aus. Vor einem erneuten Schreibversuch den Vergleich und die Bestätigung wiederholen.

## Standarddomain wechseln
<!-- doc: id=standard.run kind=troubleshooting audience=operator -->
<!-- relates: DEFAULT-01 DEFAULT-02 -->

Nach einem Verbindungsabbruch zuerst den aktuellen Wert lesen. Bei geändertem Ausgangswert den Vorschlag neu bewerten. Eine anschließende Domain-Löschung separat vorbereiten.

## Eine Domain-Löschung beurteilen
<!-- doc: id=loeschung.run kind=troubleshooting audience=operator -->
<!-- relates: DELETE-01 DELETE-02 -->

Bei `objectIsLinked` den aktuellen Stand lesen. Unbekannte Abhängigkeiten klären und erneut auswählen. Ein Abbruch stoppt Folgeaktionen. Er stellt entfernte Objekte nicht wieder her. Nach Sitzungsverlust die Wirkung des letzten Schritts separat feststellen.

## DNS-Sollwerte und Zertifikate vergleichen
<!-- doc: id=einrichtung.run kind=troubleshooting audience=operator -->
<!-- relates: ZONE-01 ZONE-02 -->

Vergleichen Sie bei widersprüchlichen Ergebnissen dieselbe Vorgabe über die vorgesehenen Resolver. Ein fehlender Record, eine andere Antwort und ein Messfehler benötigen unterschiedliche Maßnahmen. Bei fehlendem Task-Recht bleiben andere Schritte aussagefähig.

## Einen Empfänger in der Zustellqueue untersuchen
<!-- doc: id=queue.run kind=troubleshooting audience=operator -->
<!-- relates: QUEUE-01 QUEUE-02 -->

Bei einer leeren Seite den Filter und die Seite prüfen. Bei Zugriffsverweigerung die Sitzung erhalten und Rechte klären. Bei vorübergehendem Ausfall die Ansicht erneut laden. Der Editor dient der Untersuchung und löst keine erneute Zustellung aus.

## Queue-Ereignisse und Messwerte korrelieren
<!-- doc: id=telemetrie.run kind=troubleshooting audience=operator -->
<!-- relates: OBS-01 OBS-02 -->

Bei einer Lücke oder abgeschnittenen Treffern das Zeitfenster eingrenzen und die Quelle direkt prüfen. Fehlende Editionsmerkmale, fehlende Rechte und fehlende Datei-Tracer getrennt untersuchen. Nach einem Zählerneustart eine neue Basis abwarten.

## Messungen ausführen und Verlauf lesen
<!-- doc: id=pruefungen.run kind=troubleshooting audience=operator -->
<!-- relates: CHECK-01 CHECK-02 -->

Bei Schreibfehlern Speicherplatz und Exklusivzugriff prüfen. Die Anwendung kann einen ausstehenden Abschluss erneut speichern. Nach Prozessabbruch den letzten belegten Schritt auswerten. Kein zweites Programm auf dieselbe Verlaufsdatei ansetzen.

## DNS, Listener und Protokollstufen unterscheiden
<!-- doc: id=protokoll.run kind=troubleshooting audience=operator -->
<!-- relates: WIRE-01 WIRE-02 -->

Bei einer Abweichung dieselbe Stufe am selben Messpunkt wiederholen. Zertifikatsname, Gültigkeit, TLS-Modus und gemeldeten Gesundheitszustand getrennt prüfen. Die [Zieltypen](../README.md#dns-listener-und-serverzustand-prüfen) enthalten die Voraussetzungen.

## Annahme und tatsächliche Zustellung trennen
<!-- doc: id=post.run kind=troubleshooting audience=operator -->
<!-- relates: MAIL-01 MAIL-02 -->

Nach verlorener Bestätigung den Zielzustand untersuchen. Vermeiden Sie eine zweite Sendung allein wegen der fehlenden Antwort. Bei nicht lesbarem Ziel zuerst das Prüfkontorecht klären. Nur kontrollierte Postfächer für die [Live-Abnahme](../README.md#eine-e-mail-zustellung-nachweisen) verwenden.

## Prüfungen ohne Desktop betreiben
<!-- doc: id=runner.run kind=troubleshooting audience=operator -->
<!-- relates: RUN-01 RUN-02 -->

Bei fehlenden Messungen zuerst Uhr, Wartungsfenster, Prozess und Schreibzugriff prüfen. Änderungen an [Zeitplan und Referenzen](../README.md#zeitgesteuerte-prüfungen-ohne-desktop) benötigen einen Neustart. Prüfen Sie nach einem Ausfall den unabhängigen Alarmweg sowie das Ergebnis pro Ziel.

## Alarmzustellung nach Neustart

**RUN-02/A · Betrieb und Empfängerverantwortliche.** Ein Testfenster vereinbaren und eine getrennte Route am betriebenen Alarmkanal bereitstellen. Sie darf keine Rufbereitschaft auslösen. Ausschließlich ein temporäres Runner-Verzeichnis und ein synthetisches fehlerhaftes Mailziel verwenden. Ohne bestätigte Trennung abbrechen.

1. Revision, Testzeitraum und Prüfer festhalten. Nur auf der Testroute vorübergehend HTTP 503 zurückgeben. Einen Testalarm erzeugen, die ausstehende Zustellung prüfen und den Runner geordnet stoppen.
2. Dieselbe Route auf eine erfolgreiche Antwort umstellen und mit demselben Verzeichnis neu starten. Der unabhängige Empfänger bestätigt Eingang und Zuordnung zum Testfall. Ereignis-ID und Idempotenzschlüssel müssen beim Wiederholungsversuch übereinstimmen.
3. Nach der Bestätigung den nächsten Zustellzyklus abwarten. Der Eintrag muss aus der Warteschlange verschwunden sein und der Empfänger darf keine weitere Zustellung für dieses Ereignis melden.
4. Test stoppen, Route zurücksetzen, Konfiguration und Testverzeichnis entfernen. Bei unerwarteten Adressaten sofort stoppen und den Betrieb informieren. Nur Zeitpunkte, Statuscodes, Vergleichsergebnis, Anzahl der Zustellungen und anonymisierte Empfängerbestätigung festhalten. Keine Schlüssel, Nutzdaten oder Zugangsdaten übernehmen.
