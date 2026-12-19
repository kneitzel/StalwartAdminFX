# Adressen, Inhaber und Beziehungen finden

[Produkthandbuch](../README.md) · [Serverprofil und Identität prüfen](anmeldung.md) · [Änderungen einzeln vergleichen und bestätigen](bearbeitung.md)

## Bedienung
<!-- doc: id=verzeichnis.use kind=task audience=user -->
<!-- relates: DIR-01 DIR-02 -->

Fokussieren Sie die Suche mit Strg+K oder ⌘K. Filtern Sie nach Typ und öffnen Sie einen Treffer mit Eingabe. Vergleichen Sie Profil, Objekt und Inhaber im Inspektor. Über einen eindeutig aufgelösten Pfeil gelangen Sie zum Ziel.

Bei einem Alias zuerst den gespeicherten Empfängertext prüfen. Ein unbekanntes oder mehrdeutiges Ziel bleibt ohne Verknüpfung. Bei **Unvollständig** die angegebene Quelle und die Leserechte prüfen.

## Functional specification

| ID | Ausgangslage und Handlung | Ergebnis |
| --- | --- | --- |
| DIR-01 | Während des Ladens einer weiteren Quelle abbrechen | Bestätigte Datensätze bleiben sichtbar. |
| DIR-02 | Einen gespeicherten Empfänger über einen Domainalias auflösen | Der passende Inhaber öffnet sich in einem eigenen Detailkontext. |

## Umsetzung
<!-- doc: id=verzeichnis.design kind=implementation audience=developer -->
<!-- relates: DIR-01 DIR-02 -->

DirectoryLoad liest die erlaubten Quellen schrittweise. DirectoryIndex ordnet IDs, Namen und Adressen einem Leselauf zu. Das Detail zeigt Beziehungen im Kontext des jeweiligen Profils. Mehrere Editoren können gleichzeitig bestehen.

[DirectoryBrowser.java](../../src/main/java/de/neitzel/stalwartadminfx/DirectoryBrowser.java) · [DirectoryDetails.java](../../src/main/java/de/neitzel/stalwartadminfx/DirectoryDetails.java) · [DirectoryLocation.java](../../src/main/java/de/neitzel/stalwartadminfx/DirectoryLocation.java) · [DirectoryWorkspace.java](../../src/main/java/de/neitzel/stalwartadminfx/DirectoryWorkspace.java)

## Betrieb
<!-- doc: id=verzeichnis.run kind=troubleshooting audience=operator -->
<!-- relates: DIR-01 DIR-02 -->

Nach Abbruch ist der sichtbare Bestand eine Teilmenge. Verwenden Sie **Verzeichnis neu laden** und warten Sie die betroffene Quelle ab, bevor Sie aus einem leeren Ergebnis Schlüsse ziehen.

## Verification by rule

| Regel | Code | Nachweis und Grenzen |
| --- | --- | --- |
| DIR-01 | [DirectoryLoad.java](../../src/main/java/de/neitzel/stalwartadminfx/DirectoryLoad.java#L76) | [DirectoryWorkspaceTest.java](../../src/test/java/de/neitzel/stalwartadminfx/DirectoryWorkspaceTest.java#L360) · Der Test blockiert die folgende Quelle und prüft die verbleibende Sicht. |
| DIR-02 | [DirectoryIndex.java](../../src/main/java/de/neitzel/stalwartadminfx/DirectoryIndex.java#L282) | [DirectoryWorkspaceTest.java](../../src/test/java/de/neitzel/stalwartadminfx/DirectoryWorkspaceTest.java#L130) · Aliasnavigation und getrennte Tabs sind geprüft. |

[Produkthandbuch](../README.md)
