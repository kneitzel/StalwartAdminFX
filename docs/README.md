# StalwartAdminFX · Produkthandbuch

[Benutzerhandbuch](USER_GUIDE.md) · [Betrieb und Fehlerbehebung](OPERATIONS.md) · [Entwicklung](DEVELOPMENT.md) · [Spezifikation](SPECIFICATION.md) · [Prüfbewertung](VERIFICATION.md)

[Installation](../README.md#bauen-und-starten) · [Serverprofile](../README.md#serverprofile-und-anmeldung) · [Prüfprofile](../README.md#prüfläufe-und-verlauf) · [Runner](../README.md#zeitgesteuerte-prüfungen-ohne-desktop)

**Entwicklungsstand 0.1.0-SNAPSHOT · Basis 61c4d15 · 19. Dezember 2026.** Der Arbeitsplatz verbindet Verzeichnisverwaltung und Diagnose. Die Funktionen hängen von Profil, Identität, Rechten, Edition und für Registry-Schreibzugriffe vom geprüften Serverschema ab. Für Stalwart 1.2.1 ist der [Schema-Prüfstand](../src/test/resources/stalwart-1.2.1/README.md) dokumentiert.

## Einsteigen nach Anlass

- **Eine Nachricht fehlt.** [Empfänger in der Queue suchen](USER_GUIDE.md#einen-empfänger-in-der-zustellqueue-untersuchen), die [passenden Ereignisse einblenden](USER_GUIDE.md#queue-ereignisse-und-messwerte-korrelieren) und die [Empfängerdomain prüfen](USER_GUIDE.md#adressen-inhaber-und-beziehungen-finden). Halten Sie Queue-ID, Profil, Knoten und Zeitfenster fest. Eine [Zustellprobe](USER_GUIDE.md#annahme-und-tatsächliche-zustellung-trennen) erzeugt eine andere Nachricht.
- **Eine neue Domain einrichten.** Nach der [bestätigten Anlage](USER_GUIDE.md#änderungen-einzeln-vergleichen-und-bestätigen) die [Vorgaben mit veröffentlichtem DNS vergleichen](USER_GUIDE.md#dns-sollwerte-und-zertifikate-vergleichen). Ein Wechsel der [Standarddomain](USER_GUIDE.md#standarddomain-wechseln) ist eine eigene Entscheidung.
- **Der Dienst meldet einen Ausfall.** Zuerst [Messpunkt und Herzschlag](USER_GUIDE.md#prüfungen-ohne-desktop-betreiben), dann die [letzte erfolgreiche Phase](USER_GUIDE.md#messungen-ausführen-und-verlauf-lesen) und den [Einzelbefund](USER_GUIDE.md#dns-listener-und-protokollstufen-unterscheiden) prüfen. So lassen sich fehlende Messungen und bestätigte Störungen unterscheiden.

## Funktionsverzeichnis

| Aufgabe | Regeln | Umsetzung | Betrieb | Nachweise |
| --- | --- | --- | --- | --- |
| [Arbeitsplatz und Notizen wiederherstellen](USER_GUIDE.md#arbeitsplatz-und-notizen-wiederherstellen) | [DESK-01 – DESK-02](SPECIFICATION.md#arbeitsplatz) | [Code](DEVELOPMENT.md#arbeitsplatz-und-notizen-wiederherstellen) | [Betrieb](OPERATIONS.md#arbeitsplatz-und-notizen-wiederherstellen) | [Tests](VERIFICATION.md#arbeitsplatz-und-notizen-wiederherstellen) |
| [Serverprofil und Identität prüfen](USER_GUIDE.md#serverprofil-und-identität-prüfen) | [AUTH-01 – AUTH-02](SPECIFICATION.md#anmeldung) | [Code](DEVELOPMENT.md#serverprofil-und-identität-prüfen) | [Betrieb](OPERATIONS.md#serverprofil-und-identität-prüfen) | [Tests](VERIFICATION.md#serverprofil-und-identität-prüfen) |
| [Adressen, Inhaber und Beziehungen finden](USER_GUIDE.md#adressen-inhaber-und-beziehungen-finden) | [DIR-01 – DIR-02](SPECIFICATION.md#verzeichnis) | [Code](DEVELOPMENT.md#adressen-inhaber-und-beziehungen-finden) | [Betrieb](OPERATIONS.md#adressen-inhaber-und-beziehungen-finden) | [Tests](VERIFICATION.md#adressen-inhaber-und-beziehungen-finden) |
| [Änderungen einzeln vergleichen und bestätigen](USER_GUIDE.md#änderungen-einzeln-vergleichen-und-bestätigen) | [EDIT-01 – EDIT-02](SPECIFICATION.md#bearbeitung) | [Code](DEVELOPMENT.md#änderungen-einzeln-vergleichen-und-bestätigen) | [Betrieb](OPERATIONS.md#änderungen-einzeln-vergleichen-und-bestätigen) | [Tests](VERIFICATION.md#änderungen-einzeln-vergleichen-und-bestätigen) |
| [Standarddomain wechseln](USER_GUIDE.md#standarddomain-wechseln) | [DEFAULT-01 – DEFAULT-02](SPECIFICATION.md#standard) | [Code](DEVELOPMENT.md#standarddomain-wechseln) | [Betrieb](OPERATIONS.md#standarddomain-wechseln) | [Tests](VERIFICATION.md#standarddomain-wechseln) |
| [Eine Domain-Löschung beurteilen](USER_GUIDE.md#eine-domain-löschung-beurteilen) | [DELETE-01 – DELETE-02](SPECIFICATION.md#loeschung) | [Code](DEVELOPMENT.md#eine-domain-löschung-beurteilen) | [Betrieb](OPERATIONS.md#eine-domain-löschung-beurteilen) | [Tests](VERIFICATION.md#eine-domain-löschung-beurteilen) |
| [DNS-Sollwerte und Zertifikate vergleichen](USER_GUIDE.md#dns-sollwerte-und-zertifikate-vergleichen) | [ZONE-01 – ZONE-02](SPECIFICATION.md#einrichtung) | [Code](DEVELOPMENT.md#dns-sollwerte-und-zertifikate-vergleichen) | [Betrieb](OPERATIONS.md#dns-sollwerte-und-zertifikate-vergleichen) | [Tests](VERIFICATION.md#dns-sollwerte-und-zertifikate-vergleichen) |
| [Einen Empfänger in der Zustellqueue untersuchen](USER_GUIDE.md#einen-empfänger-in-der-zustellqueue-untersuchen) | [QUEUE-01 – QUEUE-02](SPECIFICATION.md#queue) | [Code](DEVELOPMENT.md#einen-empfänger-in-der-zustellqueue-untersuchen) | [Betrieb](OPERATIONS.md#einen-empfänger-in-der-zustellqueue-untersuchen) | [Tests](VERIFICATION.md#einen-empfänger-in-der-zustellqueue-untersuchen) |
| [Queue-Ereignisse und Messwerte korrelieren](USER_GUIDE.md#queue-ereignisse-und-messwerte-korrelieren) | [OBS-01 – OBS-02](SPECIFICATION.md#telemetrie) | [Code](DEVELOPMENT.md#queue-ereignisse-und-messwerte-korrelieren) | [Betrieb](OPERATIONS.md#queue-ereignisse-und-messwerte-korrelieren) | [Tests](VERIFICATION.md#queue-ereignisse-und-messwerte-korrelieren) |
| [Messungen ausführen und Verlauf lesen](USER_GUIDE.md#messungen-ausführen-und-verlauf-lesen) | [CHECK-01 – CHECK-02](SPECIFICATION.md#pruefungen) | [Code](DEVELOPMENT.md#messungen-ausführen-und-verlauf-lesen) | [Betrieb](OPERATIONS.md#messungen-ausführen-und-verlauf-lesen) | [Tests](VERIFICATION.md#messungen-ausführen-und-verlauf-lesen) |
| [DNS, Listener und Protokollstufen unterscheiden](USER_GUIDE.md#dns-listener-und-protokollstufen-unterscheiden) | [WIRE-01 – WIRE-02](SPECIFICATION.md#protokoll) | [Code](DEVELOPMENT.md#dns-listener-und-protokollstufen-unterscheiden) | [Betrieb](OPERATIONS.md#dns-listener-und-protokollstufen-unterscheiden) | [Tests](VERIFICATION.md#dns-listener-und-protokollstufen-unterscheiden) |
| [Annahme und tatsächliche Zustellung trennen](USER_GUIDE.md#annahme-und-tatsächliche-zustellung-trennen) | [MAIL-01 – MAIL-02](SPECIFICATION.md#post) | [Code](DEVELOPMENT.md#annahme-und-tatsächliche-zustellung-trennen) | [Betrieb](OPERATIONS.md#annahme-und-tatsächliche-zustellung-trennen) | [Tests](VERIFICATION.md#annahme-und-tatsächliche-zustellung-trennen) |
| [Prüfungen ohne Desktop betreiben](USER_GUIDE.md#prüfungen-ohne-desktop-betreiben) | [RUN-01 – RUN-02](SPECIFICATION.md#runner) | [Code](DEVELOPMENT.md#prüfungen-ohne-desktop-betreiben) | [Betrieb](OPERATIONS.md#prüfungen-ohne-desktop-betreiben) | [Tests](VERIFICATION.md#prüfungen-ohne-desktop-betreiben) |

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
