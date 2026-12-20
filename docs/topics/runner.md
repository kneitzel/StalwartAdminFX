# Prüfungen ohne Desktop betreiben

[Produkthandbuch](../README.md) · [Annahme und tatsächliche Zustellung trennen](post.md)

## Bedienung
<!-- doc: id=runner.use kind=task audience=user -->
<!-- relates: RUN-01 RUN-02 -->

Legen Sie die Runner-JAR und `runner-lib` nebeneinander ab. Ordnen Sie in `runner.json` die dauerhafte Ziel-UUID, den Messpunkt und den Zeitplan zu. Beginnen Sie mit einem unkritischen Testziel. Nutzen Sie **once** für einen externen Timer oder **daemon** für Dauerbetrieb.

Prüfen Sie den Herzschlag unabhängig mit **status**. Code 0 bedeutet aktuell, 2 fehlend oder abgelaufen und 1 einen Konfigurations- oder Speicherfehler. Ein aktueller Herzschlag sagt nichts über den Erfolg einzelner Ziele aus.

## Functional specification

| ID | Ausgangslage und Handlung | Ergebnis |
| --- | --- | --- |
| RUN-01 | Die vorherige Prüfung dauert länger als das Intervall | Eine zweite Prüfung desselben Ziels läuft nicht parallel an. |
| RUN-02 | Ein Alarmweg wird nach einem Ausfall erneut verfügbar | Eine ausstehende Benachrichtigung kann nach Neustart über einen getrennten Kanal zugestellt werden. |

## Umsetzung
<!-- doc: id=runner.design kind=implementation audience=developer -->
<!-- relates: RUN-01 RUN-02 -->

ScheduledRunner reserviert Termine vor der Ausführung. Ein exklusiver Schreiber führt den Verlauf unter `runner/checks`. Wartungsfenster schließen den Beginn ein und das Ende aus. Benachrichtigungen und Prometheus-Export haben eigene Zustände.

[RunnerMain.java](../../src/main/java/de/neitzel/stalwartadminfx/RunnerMain.java) · [RunnerConfig.java](../../src/main/java/de/neitzel/stalwartadminfx/RunnerConfig.java) · [RunnerLedger.java](../../src/main/java/de/neitzel/stalwartadminfx/RunnerLedger.java) · [RunnerExport.java](../../src/main/java/de/neitzel/stalwartadminfx/RunnerExport.java) · [RunnerTargets.java](../../src/main/java/de/neitzel/stalwartadminfx/RunnerTargets.java)

## Betrieb
<!-- doc: id=runner.run kind=troubleshooting audience=operator -->
<!-- relates: RUN-01 RUN-02 -->

Bei fehlenden Messungen zuerst Uhr, Wartungsfenster, Prozess und Schreibzugriff prüfen. Änderungen an [Zeitplan und Referenzen](../../README.md#zeitgesteuerte-prüfungen-ohne-desktop) benötigen einen Neustart. Prüfen Sie nach einem Ausfall den unabhängigen Alarmweg sowie das Ergebnis pro Ziel.

## Verification by rule

| Regel | Code | Nachweis und Grenzen |
| --- | --- | --- |
| RUN-01 | [ScheduledRunner.java](../../src/main/java/de/neitzel/stalwartadminfx/ScheduledRunner.java#L108) | [RunnerTest.java](../../src/test/java/de/neitzel/stalwartadminfx/RunnerTest.java#L155) · Die Prüfung blockiert ein Ziel über den nächsten Termin hinaus. |
| RUN-02 | [ScheduledRunner.java](../../src/main/java/de/neitzel/stalwartadminfx/ScheduledRunner.java#L218) | **Teilweise** · [RunnerNotificationTest](../../src/test/java/de/neitzel/stalwartadminfx/RunnerNotificationTest.java) (8e20ed3, macOS ARM64, OpenJDK 25.0.5.1) · Der lokale HTTPS-Empfänger meldete 503, nach dem Neustart 204 für dieselbe Ereignis-ID und denselben Idempotenzschlüssel. In 35 weiteren simulierten Sekunden blieb es bei zwei Anfragen. Das freigegebene Zeitfenster und ein separates Ziel ohne Alarmierung im betriebenen Alarmsystem fehlen. |

[Produkthandbuch](../README.md)
