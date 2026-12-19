# StalwartAdminFX · Produkthandbuch

[Installation](../README.md#bauen-und-starten) · [Serverprofile](../README.md#serverprofile-und-anmeldung) · [Prüfprofile](../README.md#prüfläufe-und-verlauf) · [Runner](../README.md#zeitgesteuerte-prüfungen-ohne-desktop)

**Entwicklungsstand 0.1.0-SNAPSHOT · Basis 61c4d15 · 19. Dezember 2026.** Der Arbeitsplatz verbindet Verzeichnisverwaltung und Diagnose. Die Funktionen hängen von Profil, Identität, Rechten, Edition und für Registry-Schreibzugriffe vom geprüften Serverschema ab. Für Stalwart 1.2.1 ist der [Schema-Prüfstand](../src/test/resources/stalwart-1.2.1/README.md) dokumentiert.

## Einsteigen nach Anlass

- **Eine Nachricht fehlt.** [Empfänger in der Queue suchen](topics/queue.md), die [passenden Ereignisse einblenden](topics/telemetrie.md) und die [Empfängerdomain prüfen](topics/verzeichnis.md). Halten Sie Queue-ID, Profil, Knoten und Zeitfenster fest. Eine [Zustellprobe](topics/post.md) erzeugt eine andere Nachricht.
- **Eine neue Domain einrichten.** Nach der [bestätigten Anlage](topics/bearbeitung.md) die [Vorgaben mit veröffentlichtem DNS vergleichen](topics/einrichtung.md). Ein Wechsel der [Standarddomain](topics/standard.md) ist eine eigene Entscheidung.
- **Der Dienst meldet einen Ausfall.** Zuerst [Messpunkt und Herzschlag](topics/runner.md), dann die [letzte erfolgreiche Phase](topics/pruefungen.md) und den [Einzelbefund](topics/protokoll.md) prüfen. So lassen sich fehlende Messungen und bestätigte Störungen unterscheiden.

## Funktionsverzeichnis

| Aufgabe | Regeln | Umsetzung | Betrieb | Nachweise |
| --- | --- | --- | --- | --- |
| [Arbeitsplatz und Notizen wiederherstellen](topics/arbeitsplatz.md#bedienung) | [DESK-01 – DESK-02](topics/arbeitsplatz.md#functional-specification) | [Code](topics/arbeitsplatz.md#umsetzung) | [Betrieb](topics/arbeitsplatz.md#betrieb) | [Tests](topics/arbeitsplatz.md#verification-by-rule) |
| [Serverprofil und Identität prüfen](topics/anmeldung.md#bedienung) | [AUTH-01 – AUTH-02](topics/anmeldung.md#functional-specification) | [Code](topics/anmeldung.md#umsetzung) | [Betrieb](topics/anmeldung.md#betrieb) | [Tests](topics/anmeldung.md#verification-by-rule) |
| [Adressen, Inhaber und Beziehungen finden](topics/verzeichnis.md#bedienung) | [DIR-01 – DIR-02](topics/verzeichnis.md#functional-specification) | [Code](topics/verzeichnis.md#umsetzung) | [Betrieb](topics/verzeichnis.md#betrieb) | [Tests](topics/verzeichnis.md#verification-by-rule) |
| [Änderungen einzeln vergleichen und bestätigen](topics/bearbeitung.md#bedienung) | [EDIT-01 – EDIT-02](topics/bearbeitung.md#functional-specification) | [Code](topics/bearbeitung.md#umsetzung) | [Betrieb](topics/bearbeitung.md#betrieb) | [Tests](topics/bearbeitung.md#verification-by-rule) |
| [Standarddomain wechseln](topics/standard.md#bedienung) | [DEFAULT-01 – DEFAULT-02](topics/standard.md#functional-specification) | [Code](topics/standard.md#umsetzung) | [Betrieb](topics/standard.md#betrieb) | [Tests](topics/standard.md#verification-by-rule) |
| [Eine Domain-Löschung beurteilen](topics/loeschung.md#bedienung) | [DELETE-01 – DELETE-02](topics/loeschung.md#functional-specification) | [Code](topics/loeschung.md#umsetzung) | [Betrieb](topics/loeschung.md#betrieb) | [Tests](topics/loeschung.md#verification-by-rule) |
| [DNS-Sollwerte und Zertifikate vergleichen](topics/einrichtung.md#bedienung) | [ZONE-01 – ZONE-02](topics/einrichtung.md#functional-specification) | [Code](topics/einrichtung.md#umsetzung) | [Betrieb](topics/einrichtung.md#betrieb) | [Tests](topics/einrichtung.md#verification-by-rule) |
| [Einen Empfänger in der Zustellqueue untersuchen](topics/queue.md#bedienung) | [QUEUE-01 – QUEUE-02](topics/queue.md#functional-specification) | [Code](topics/queue.md#umsetzung) | [Betrieb](topics/queue.md#betrieb) | [Tests](topics/queue.md#verification-by-rule) |
| [Queue-Ereignisse und Messwerte korrelieren](topics/telemetrie.md#bedienung) | [OBS-01 – OBS-02](topics/telemetrie.md#functional-specification) | [Code](topics/telemetrie.md#umsetzung) | [Betrieb](topics/telemetrie.md#betrieb) | [Tests](topics/telemetrie.md#verification-by-rule) |
| [Messungen ausführen und Verlauf lesen](topics/pruefungen.md#bedienung) | [CHECK-01 – CHECK-02](topics/pruefungen.md#functional-specification) | [Code](topics/pruefungen.md#umsetzung) | [Betrieb](topics/pruefungen.md#betrieb) | [Tests](topics/pruefungen.md#verification-by-rule) |
| [DNS, Listener und Protokollstufen unterscheiden](topics/protokoll.md#bedienung) | [WIRE-01 – WIRE-02](topics/protokoll.md#functional-specification) | [Code](topics/protokoll.md#umsetzung) | [Betrieb](topics/protokoll.md#betrieb) | [Tests](topics/protokoll.md#verification-by-rule) |
| [Annahme und tatsächliche Zustellung trennen](topics/post.md#bedienung) | [MAIL-01 – MAIL-02](topics/post.md#functional-specification) | [Code](topics/post.md#umsetzung) | [Betrieb](topics/post.md#betrieb) | [Tests](topics/post.md#verification-by-rule) |
| [Prüfungen ohne Desktop betreiben](topics/runner.md#bedienung) | [RUN-01 – RUN-02](topics/runner.md#functional-specification) | [Code](topics/runner.md#umsetzung) | [Betrieb](topics/runner.md#betrieb) | [Tests](topics/runner.md#verification-by-rule) |

## Vom Entwurf zum bestätigten Zustand

~~~mermaid
flowchart TD
  A[Profil und Konto] --> B[Verzeichnis lesen]
  B --> C[Entwurf und Vergleich]
  C --> D{Ausgangswert unverändert?}
  D -->|Nein| E[Konflikt prüfen]
  E --> C
  D -->|Ja, freigegeben| F[Einzelne Änderung]
  F --> G[Server erneut lesen]
  G --> H[Bestätigt, abweichend oder unklar]
  A --> I[Queue und Telemetrie]
  J[Desktop oder Runner] --> K[Prüfplan]
  K --> L[Verlauf je Messpunkt]
~~~

Ein erhaltener Vorschlag ist noch keine angewandte Änderung. Eine positive Schreibantwort ersetzt keine fachliche Kontrolle. Bei einem Konflikt, einer teilweise abgearbeiteten Löschliste oder einer unbestätigten Anlage lesen Sie vor der nächsten Aktion den Serverzustand erneut. Ein lokales Layout kann keine Serveränderung rückgängig machen.

## Wiederanlauf und Abnahme

| Frage | Zuerst prüfen | Grenze |
| --- | --- | --- |
| Fehlen nur Fenster oder Notizen? | Arbeitsverzeichnis, `layout.json` und die beiden Notizdateien | Profile und Entwürfe haben getrennte Lebenszyklen. |
| Fehlt eine Quelle? | Profil, Konto, effektive Rechte und Serveredition | Eine unvollständige Liste beweist kein fehlendes Objekt. |
| Gibt es eine Zustellstörung? | Empfängerstatus und Zeit der letzten Messung | Ein nicht lesbares Ziel lässt das Ergebnis offen. |
| Schweigt das Monitoring? | Prozess, Herzschlag, Wartung und ausstehende Benachrichtigungen | Der Ausfall des Messpunkts kann selbst die Alarmierung beeinträchtigen. |

Die verlinkten Tests verwenden einen lokalen Arbeitsplatz, kontrollierte Uhren und Protokollgegenstellen. Der Offline-Lauf mit JDK 25 bestand alle 87 Standardtests. Die zusätzlichen `Controlled*IT`-Verfahren im [technischen Leitfaden](../README.md) sind getrennte Abnahmen. Für echte Schreib- und Mailversuche ist ein ausdrücklich vorgesehenes isoliertes System erforderlich. Die Tests dieses Durchlaufs haben keine operative Stalwart-Installation geändert.
