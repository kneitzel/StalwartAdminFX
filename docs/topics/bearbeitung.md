# Änderungen einzeln vergleichen und bestätigen

[Produkthandbuch](../README.md) · [Adressen, Inhaber und Beziehungen finden](verzeichnis.md) · [Standarddomain wechseln](standard.md)

## Bedienung
<!-- doc: id=bearbeitung.use kind=task audience=user -->
<!-- relates: EDIT-01 EDIT-02 -->

Wählen Sie **Verzeichnisobjekt anlegen** oder **Verzeichnisobjekt bearbeiten**. Prüfen Sie Inhaber, Feld und Änderung im Vergleich. Wählen Sie **Änderungen bestätigen und anwenden** erst nach Prüfung aller Zeilen.

Nach einem Teilfehler lesen Sie jede Zeile separat. Bereits verifizierte Änderungen bleiben wirksam. Verwenden Sie **Erneut vergleichen (nur lesen)** für die verbleibenden Unterschiede.

## Functional specification

| ID | Ausgangslage und Handlung | Ergebnis |
| --- | --- | --- |
| EDIT-01 | Der Ausgangswert wurde zwischenzeitlich geändert | Die betroffene Zeile erhält einen Konflikt. Erst eine neue Bestätigung kann schreiben. |
| EDIT-02 | Die Antwort auf eine Anlage geht verloren | Die Anlage bleibt ohne bestätigte ID ungeklärt und wird nicht automatisch wiederholt. |

## Umsetzung
<!-- doc: id=bearbeitung.design kind=implementation audience=developer -->
<!-- relates: EDIT-01 EDIT-02 -->

DirectoryPlan verwaltet pro Änderung Ausgangswert, Vorschlag und beobachteten Zustand. Der Gateway liest das Zielfeld vor dem Patch und danach den Inhaber. Zwischen beiden Aufrufen kann ein weiterer Autor schreiben. Eine Gruppe von Zeilen ist keine Transaktion.

[DirectoryEditDialog.java](../../src/main/java/de/neitzel/stalwartadminfx/DirectoryEditDialog.java) · [DirectoryEditGateway.java](../../src/main/java/de/neitzel/stalwartadminfx/DirectoryEditGateway.java)

## Betrieb
<!-- doc: id=bearbeitung.run kind=troubleshooting audience=operator -->
<!-- relates: EDIT-01 EDIT-02 -->

Bei unklarer Anlage ohne bestätigte ID den Serverbestand unabhängig klären. Ein gleichnamiger Eintrag reicht zur Zuordnung nicht aus. Vor einem erneuten Schreibversuch den Vergleich und die Bestätigung wiederholen.

## Verification by rule

| Regel | Code | Nachweis und Grenzen |
| --- | --- | --- |
| EDIT-01 | [DirectoryPlan.java](../../src/main/java/de/neitzel/stalwartadminfx/DirectoryPlan.java#L167) | [DirectoryPlanTest.java](../../src/test/java/de/neitzel/stalwartadminfx/DirectoryPlanTest.java#L69) · Der Test zählt Schreibzugriffe vor und nach dem neuen Vergleich. |
| EDIT-02 | [DirectoryPlan.java](../../src/main/java/de/neitzel/stalwartadminfx/DirectoryPlan.java#L262) | [DirectoryPlanTest.java](../../src/test/java/de/neitzel/stalwartadminfx/DirectoryPlanTest.java#L121) · Der Test prüft den Status, die fehlende ID und genau einen Versuch. |

[Produkthandbuch](../README.md)
