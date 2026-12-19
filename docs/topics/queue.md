# Einen Empfänger in der Zustellqueue untersuchen

[Produkthandbuch](../README.md) · [DNS-Sollwerte und Zertifikate vergleichen](einrichtung.md) · [Queue-Ereignisse und Messwerte korrelieren](telemetrie.md)

## Bedienung
<!-- doc: id=queue.use kind=task audience=user -->
<!-- relates: QUEUE-01 QUEUE-02 -->

Öffnen Sie **Warteschlange** und suchen Sie einen Teil der Empfängeradresse. Öffnen Sie die Nachricht über Eingabe. Kontrollieren Sie für jeden Empfänger den letzten Status und die Antwort. Über **Empfängerdomain öffnen** gelangen Sie zum Eintrag oder zur gefilterten Suche.

Prüfen Sie bei einem Fehler die Rechte `sysQueuedMessageQuery` und `sysQueuedMessageGet` getrennt. Das Öffnen einer bekannten ID benötigt nur das Leserecht für das Objekt.

## Functional specification

| ID | Ausgangslage und Handlung | Ergebnis |
| --- | --- | --- |
| QUEUE-01 | Zur nächsten Seite wechseln | Der Detailabruf beschränkt sich auf die Nachrichten der sichtbaren Seite. |
| QUEUE-02 | Ein Empfänger hat einen temporären Fehler | Die Antwort wird nur diesem Empfänger zugeordnet. |

## Umsetzung
<!-- doc: id=queue.design kind=implementation audience=developer -->
<!-- relates: QUEUE-01 QUEUE-02 -->

QueuePanel trennt die Abfrage der IDs vom Abruf der aktuellen Seite. Der Nachrichteneditor ist an Profil und Nachricht gebunden. Die Domain eines einzelnen Empfängers ist ein anderer Filter als die Ereignissuche nach Queue-ID.

[QueueLocation.java](../../src/main/java/de/neitzel/stalwartadminfx/QueueLocation.java) · [QueueDocument.java](../../src/main/java/de/neitzel/stalwartadminfx/QueueDocument.java) · [QueuePanel.java](../../src/main/java/de/neitzel/stalwartadminfx/QueuePanel.java)

## Betrieb
<!-- doc: id=queue.run kind=troubleshooting audience=operator -->
<!-- relates: QUEUE-01 QUEUE-02 -->

Bei einer leeren Seite den Filter und die Seite prüfen. Bei Zugriffsverweigerung die Sitzung erhalten und Rechte klären. Bei vorübergehendem Ausfall die Ansicht erneut laden. Der Editor dient der Untersuchung und löst keine erneute Zustellung aus.

## Verification by rule

| Regel | Code | Nachweis und Grenzen |
| --- | --- | --- |
| QUEUE-01 | [QueuePanel.java](../../src/main/java/de/neitzel/stalwartadminfx/QueuePanel.java#L548) | [QueueWorkspaceTest.java](../../src/test/java/de/neitzel/stalwartadminfx/QueueWorkspaceTest.java#L368) · Der Test zählt 25 und danach einen weiteren Datensatz. |
| QUEUE-02 | [QueuePanel.java](../../src/main/java/de/neitzel/stalwartadminfx/QueuePanel.java#L282) | [QueueWorkspaceTest.java](../../src/test/java/de/neitzel/stalwartadminfx/QueueWorkspaceTest.java#L206) · Zwei Empfänger behalten getrennte Meldungen. |

[Produkthandbuch](../README.md)
