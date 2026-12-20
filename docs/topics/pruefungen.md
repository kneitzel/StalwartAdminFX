# Messungen ausführen und Verlauf lesen

[Produkthandbuch](../README.md) · [Queue-Ereignisse und Messwerte korrelieren](telemetrie.md) · [DNS, Listener und Protokollstufen unterscheiden](protokoll.md)

## Bedienung
<!-- doc: id=pruefungen.use kind=task audience=user -->
<!-- relates: CHECK-01 CHECK-02 -->

Wählen Sie im Fenster **Betrieb** das Prüfprofil. Starten Sie eine Prüfung. Lesen Sie im Verlauf den Messpunkt und die letzte erfolgreiche Phase vor dem Fehler. Kontrollieren Sie die Aufbewahrung, bevor Sie sie verkürzen.

Das Standardprofil prüft den Arbeitsplatz. Für ein Serverprotokoll oder eine Zustellung benötigen Sie ein eigenes Ziel. Eine fehlende Messung ist kein Beleg für einen ausgefallenen Server.

## Functional specification

| ID | Ausgangslage und Handlung | Ergebnis |
| --- | --- | --- |
| CHECK-01 | Ein Lauf ist beim Neustart unvollständig | Der Verlauf markiert den Abbruch und behält die letzte bestätigte Phase. |
| CHECK-02 | Das Schreiben des Abschlusses scheitert vorübergehend | Die Speicherung kann ohne erneute Probe nachgeholt werden. |

## Umsetzung
<!-- doc: id=pruefungen.design kind=implementation audience=developer -->
<!-- relates: CHECK-01 CHECK-02 -->

CheckEngine verwaltet unabhängige Ausführungen. CheckHistory schreibt technische Ergebnisse nach `checks/history.json`. Die Aufbewahrung gilt pro Profil, standardmäßig 30 Tage mit einem Bereich von 1 bis 3650 Tagen. Verkürzen kann bereits abgeschlossene Läufe sofort entfernen.

[OperationsView.java](../../src/main/java/de/neitzel/stalwartadminfx/OperationsView.java) · [CheckPlan.java](../../src/main/java/de/neitzel/stalwartadminfx/checks/CheckPlan.java) · [CheckRun.java](../../src/main/java/de/neitzel/stalwartadminfx/checks/CheckRun.java) · [CheckSession.java](../../src/main/java/de/neitzel/stalwartadminfx/CheckSession.java)

## Betrieb
<!-- doc: id=pruefungen.run kind=troubleshooting audience=operator -->
<!-- relates: CHECK-01 CHECK-02 -->

Bei Schreibfehlern Speicherplatz und Exklusivzugriff prüfen. Die Anwendung kann einen ausstehenden Abschluss erneut speichern. Nach Prozessabbruch den letzten belegten Schritt auswerten. Kein zweites Programm auf dieselbe Verlaufsdatei ansetzen.

## Verification by rule

| Regel | Code | Nachweis und Grenzen |
| --- | --- | --- |
| CHECK-01 | [CheckHistory.java](../../src/main/java/de/neitzel/stalwartadminfx/checks/CheckHistory.java#L145) | [CheckEngineTest.java](../../src/test/java/de/neitzel/stalwartadminfx/checks/CheckEngineTest.java#L93) · Neustart und profilspezifische Aufbewahrung werden zusammen geprüft. |
| CHECK-02 | [CheckEngine.java](../../src/main/java/de/neitzel/stalwartadminfx/checks/CheckEngine.java#L162) | [CheckEngineTest.java](../../src/test/java/de/neitzel/stalwartadminfx/checks/CheckEngineTest.java#L137) · Der Test zählt die Ausführung der Probe beim erneuten Schreiben. |

[Produkthandbuch](../README.md)
