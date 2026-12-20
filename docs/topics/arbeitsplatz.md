# Arbeitsplatz und Notizen wiederherstellen

[Produkthandbuch](../README.md) · [Serverprofil und Identität prüfen](anmeldung.md)

## Bedienung
<!-- doc: id=arbeitsplatz.use kind=task audience=user -->
<!-- relates: DESK-01 DESK-02 -->

Öffnen Sie Notizen zu Domain und Queue. Teilen Sie am Tabkopf mit **Umschalt+F10** die Gruppe. Ein Stern zeigt ungesicherte Eingaben an. Beim Schließen können Sie speichern, verwerfen oder am Entwurf weiterarbeiten.

Wechseln Sie Sprache oder Farbschema und speichern Sie das Layout. Prüfen Sie beim nächsten Start zuerst das aktive Profil, bevor Sie einen wiederhergestellten Tab verwenden.

## Functional specification

| ID | Ausgangslage und Handlung | Ergebnis |
| --- | --- | --- |
| DESK-01 | Einen ungesicherten Editor verschieben und das Schließen abbrechen | Der Entwurf bleibt editierbar und ungespeichert. |
| DESK-02 | Ein unlesbares Layout vor dem Beenden ausdrücklich zurücksetzen | Das Beenden darf eine neue Anordnung schreiben. |

## Umsetzung
<!-- doc: id=arbeitsplatz.design kind=implementation audience=developer -->
<!-- relates: DESK-01 DESK-02 -->

Workspace koordiniert Docking, Editoren, Sitzungen und Schließen. WorkspaceFiles trennt Layout und Textdateien. Ein Layout beschreibt die Ansicht. Eine Notiz ändert keinen Servereintrag.

[StalwartAdminApp.java](../../src/main/java/de/neitzel/stalwartadminfx/StalwartAdminApp.java) · [Main.java](../../src/main/java/de/neitzel/stalwartadminfx/Main.java) · [WorkspaceJson.java](../../src/main/java/de/neitzel/stalwartadminfx/WorkspaceJson.java) · [Draft.java](../../src/main/java/de/neitzel/stalwartadminfx/Draft.java)

## Betrieb
<!-- doc: id=arbeitsplatz.run kind=troubleshooting audience=operator -->
<!-- relates: DESK-01 DESK-02 -->

Für einen Test ein leeres Verzeichnis mit `--store=/absoluter/pfad` wählen. Bei beschädigter `layout.json` die vorhandene Datei vor **Layout zurücksetzen** sichern. Die Notizen separat kontrollieren. Die [Standardpfade](../../README.md#arbeitsplatz-bedienen) hängen vom Betriebssystem ab.

## Verification by rule

| Regel | Code | Nachweis und Grenzen |
| --- | --- | --- |
| DESK-01 | [Workspace.java](../../src/main/java/de/neitzel/stalwartadminfx/Workspace.java#L422) | [WorkspaceTest.java](../../src/test/java/de/neitzel/stalwartadminfx/WorkspaceTest.java#L143) · Die Prüfung kontrolliert Feldidentität, Änderungsanzeige und fehlende Datei. |
| DESK-02 | [Workspace.java](../../src/main/java/de/neitzel/stalwartadminfx/Workspace.java#L260) | [WorkspaceTest.java](../../src/test/java/de/neitzel/stalwartadminfx/WorkspaceTest.java#L272) · Der Test belegt den ausdrücklich freigegebenen Ersatz. |

[Produkthandbuch](../README.md)
