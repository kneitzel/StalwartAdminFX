# Queue-Ereignisse und Messwerte korrelieren

[Produkthandbuch](../README.md) · [Einen Empfänger in der Zustellqueue untersuchen](queue.md) · [Messungen ausführen und Verlauf lesen](pruefungen.md)

## Bedienung
<!-- doc: id=telemetrie.use kind=task audience=user -->
<!-- relates: OBS-01 OBS-02 -->

Wählen Sie im Nachrichteneditor **Zugehörige Ereignisse** oder öffnen Sie **Fenster → Passive Betriebsansicht**. Stellen Sie Zeitfenster und Quelle ein. Vergleichen Sie den Knoten mit dem Profilendpunkt. Ein Loadbalancer kann mehrere Knoten verdecken.

Trennen Sie Messzeit und Abrufzeit. Bei angehaltenem Stream markieren Sie die Unterbrechung in Ihrer Auswertung. **Abrufen / neu verbinden** beginnt ein neues Abonnement.

## Functional specification

| ID | Ausgangslage und Handlung | Ergebnis |
| --- | --- | --- |
| OBS-01 | Das Abonnement wird pausiert und neu geöffnet | Die bisherige Verbindung endet. Die Ansicht zeigt die Unterbrechung. |
| OBS-02 | Ein Zähler beginnt nach einem Neustart von vorn | Die Rate erhält eine neue Basis. Der Abruf ersetzt keine fehlende Messzeit. |

## Umsetzung
<!-- doc: id=telemetrie.design kind=implementation audience=developer -->
<!-- relates: OBS-01 OBS-02 -->

Die Ansicht trennt Logs, Traces, Metriken und Live-Quellen. TelemetryInbox begrenzt die Übergabe an JavaFX. Der Verlauf im Fenster enthält höchstens 500 Zeilen. Ein externer Verlauf öffnet nur auf Anforderung.

[TelemetryPanel.java](../../src/main/java/de/neitzel/stalwartadminfx/TelemetryPanel.java) · [TelemetryDocument.java](../../src/main/java/de/neitzel/stalwartadminfx/TelemetryDocument.java) · [TelemetryGrid.java](../../src/main/java/de/neitzel/stalwartadminfx/TelemetryGrid.java) · [TelemetryRows.java](../../src/main/java/de/neitzel/stalwartadminfx/TelemetryRows.java)

## Betrieb
<!-- doc: id=telemetrie.run kind=troubleshooting audience=operator -->
<!-- relates: OBS-01 OBS-02 -->

Bei einer Lücke oder abgeschnittenen Treffern das Zeitfenster eingrenzen und die Quelle direkt prüfen. Fehlende Editionsmerkmale, fehlende Rechte und fehlende Datei-Tracer getrennt untersuchen. Nach einem Zählerneustart eine neue Basis abwarten.

## Verification by rule

| Regel | Code | Nachweis und Grenzen |
| --- | --- | --- |
| OBS-01 | [TelemetryPanel.java](../../src/main/java/de/neitzel/stalwartadminfx/TelemetryPanel.java) | [TelemetryWorkspaceTest.java](../../src/test/java/de/neitzel/stalwartadminfx/TelemetryWorkspaceTest.java#L538) · Die HTTP-Fixture beobachtet das Schließen und erneute Abonnieren. |
| OBS-02 | [TelemetryRows.java](../../src/main/java/de/neitzel/stalwartadminfx/TelemetryRows.java#L66) | [TelemetryRowsTest.java](../../src/test/java/de/neitzel/stalwartadminfx/TelemetryRowsTest.java#L22) · Die Auswertung prüft Rate und beide Zeitangaben. |

[Produkthandbuch](../README.md)
