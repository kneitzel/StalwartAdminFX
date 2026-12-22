# StalwartAdminFX · Spezifikation

[Benutzerhandbuch](USER_GUIDE.md) · [Betrieb und Fehlerbehebung](OPERATIONS.md) · [Entwicklung](DEVELOPMENT.md) · [Prüfbewertung](VERIFICATION.md) · [Übersicht](README.md)

Die Kennungen verbinden das erwartete Verhalten mit den zugehörigen Prüfungen.

## Inhalt

[Architekturentscheidungen](#architecture-decisions) · [Anforderungen](#functional-specification)

- [Arbeitsplatz und Notizen wiederherstellen](#arbeitsplatz)
- [Serverprofil und Identität prüfen](#anmeldung)
- [Adressen, Inhaber und Beziehungen finden](#verzeichnis)
- [Änderungen einzeln vergleichen und bestätigen](#bearbeitung)
- [Standarddomain wechseln](#standard)
- [Eine Domain-Löschung beurteilen](#loeschung)
- [DNS-Sollwerte und Zertifikate vergleichen](#einrichtung)
- [Einen Empfänger in der Zustellqueue untersuchen](#queue)
- [Queue-Ereignisse und Messwerte korrelieren](#telemetrie)
- [Messungen ausführen und Verlauf lesen](#pruefungen)
- [DNS, Listener und Protokollstufen unterscheiden](#protokoll)
- [Annahme und tatsächliche Zustellung trennen](#post)
- [Prüfungen ohne Desktop betreiben](#runner)

## Architecture decisions

| Entscheidung | Grund | Folge |
| --- | --- | --- |
| Lokaler Entwurf und getrennte Serverbestätigung | Der Serverstand kann sich während der Bearbeitung ändern. | Vor einer einzelnen Änderung werden Ziel und Werte verglichen. |
| Getrennte Diagnosephasen | Ein erreichbarer Dienst belegt keine Zustellung. | DNS, Listener, Protokoll und Empfängersicht liefern jeweils eigene Ergebnisse. |
| Prüfläufe ohne Desktop | Überwachung soll unabhängig von einer geöffneten Oberfläche laufen. | Der Runner verwaltet ausstehende Benachrichtigungen über einen Neustart hinweg. |

## Functional specification

### Arbeitsplatz

**Arbeitsplatz und Notizen wiederherstellen**

Die Administration setzt ihre Arbeit über mehrere Sitzungen fort. Gespeicherte Notizen und ein noch unbestätigter Entwurf müssen dabei unterscheidbar bleiben.

| ID | Ausgangslage und Handlung | Ergebnis |
| --- | --- | --- |
| DESK-01 | Einen ungesicherten Editor verschieben und das Schließen abbrechen | Der Entwurf bleibt editierbar und ungespeichert. |
| DESK-02 | Ein unlesbares Layout vor dem Beenden ausdrücklich zurücksetzen | Das Beenden darf eine neue Anordnung schreiben. |

### Anmeldung

**Serverprofil und Identität prüfen**

Vor einer Abfrage oder Änderung muss erkennbar sein, welcher Server und welche Identität verwendet werden. Ein Profilwechsel verändert diesen Kontext.

| ID | Ausgangslage und Handlung | Ergebnis |
| --- | --- | --- |
| AUTH-01 | Eine alte Anfrage endet nach dem Profilwechsel | Die frühere Antwort bestückt auch bei gleicher Konto-ID nicht die neue Sitzung. |
| AUTH-02 | Ein OAuth-Token wird bei Erneuerung ersetzt | Die nächste Erneuerung verwendet den rotierten Wert. |

### Verzeichnis

**Adressen, Inhaber und Beziehungen finden**

Eine Adresse ist im Zusammenhang mit ihrem Inhaber und den zugehörigen Objekten zu bewerten. Die Suche soll diese Beziehungen sichtbar machen.

| ID | Ausgangslage und Handlung | Ergebnis |
| --- | --- | --- |
| DIR-01 | Während des Ladens einer weiteren Quelle abbrechen | Bestätigte Datensätze bleiben sichtbar. |
| DIR-02 | Einen gespeicherten Empfänger über einen Domainalias auflösen | Der passende Inhaber öffnet sich in einem eigenen Detailkontext. |

### Bearbeitung

**Änderungen einzeln vergleichen und bestätigen**

Vor dem Schreiben vergleicht der Administrator den Entwurf mit dem bekannten Serverstand. Die Bestätigung gilt für die einzeln geprüfte Änderung.

| ID | Ausgangslage und Handlung | Ergebnis |
| --- | --- | --- |
| EDIT-01 | Der Ausgangswert wurde zwischenzeitlich geändert | Die betroffene Zeile erhält einen Konflikt. Erst eine neue Bestätigung kann schreiben. |
| EDIT-02 | Die Antwort auf eine Anlage geht verloren | Die Anlage bleibt ohne bestätigte ID ungeklärt und wird nicht automatisch wiederholt. |

### Standard

**Standarddomain wechseln**

Die Auswahl der Standarddomain ist eine eigene Verwaltungsentscheidung. Ihre Wirkung muss sich am anschließend gelesenen Zustand prüfen lassen.

| ID | Ausgangslage und Handlung | Ergebnis |
| --- | --- | --- |
| DEFAULT-01 | Eine andere Sitzung hat bereits die Einstellung geändert | Der Vorschlag bleibt bei einem Konflikt erhalten. Es erfolgt kein Patch. |
| DEFAULT-02 | Die Schreibantwort ist unbekannt | Eine erfolgreiche Rücklesung kann die Übereinstimmung nachträglich feststellen. |

### Loeschung

**Eine Domain-Löschung beurteilen**

Vor einer Löschung muss der Administrator die betroffene Domain und ihre Abhängigkeiten beurteilen können. Die Prüfung allein darf keine Löschung auslösen.

| ID | Ausgangslage und Handlung | Ergebnis |
| --- | --- | --- |
| DELETE-01 | Eine Domain enthält fremde Beziehungen und eigene Objekte | Ausgewählte Beziehungen werden gelöst, fremde Inhaber bleiben und die Domain kommt zuletzt. |
| DELETE-02 | Die Sitzung endet während eines Schreibzugriffs | Der ausstehende Schritt kann unklar bleiben. Die Domain wird nicht nachträglich entfernt. |

### Einrichtung

**DNS-Sollwerte und Zertifikate vergleichen**

Die Einrichtung erfordert einen Vergleich der Sollwerte mit den veröffentlichten DNS-Daten und den beobachteten Zertifikaten. Abweichungen müssen zuordenbar bleiben.

| ID | Ausgangslage und Handlung | Ergebnis |
| --- | --- | --- |
| ZONE-01 | Ein DKIM-Name zeigt auf einen CNAME statt auf den erwarteten TXT-Eintrag | Der Verweis wird als eigene Abweichung erkannt. |
| ZONE-02 | Eine zweite widersprechende Richtlinie ist veröffentlicht | Die zusätzliche Policy verhindert die Übereinstimmung. Unabhängige TXT-Inhalte dürfen koexistieren. |

### Queue

**Einen Empfänger in der Zustellqueue untersuchen**

Eine Nachricht kann mehrere Empfänger mit unterschiedlichen Zustellzuständen haben. Die Untersuchung soll genau den betroffenen Empfänger nachvollziehbar machen.

| ID | Ausgangslage und Handlung | Ergebnis |
| --- | --- | --- |
| QUEUE-01 | Zur nächsten Seite wechseln | Der Detailabruf beschränkt sich auf die Nachrichten der sichtbaren Seite. |
| QUEUE-02 | Ein Empfänger hat einen temporären Fehler | Die Antwort wird nur diesem Empfänger zugeordnet. |

### Telemetrie

**Queue-Ereignisse und Messwerte korrelieren**

Bei einer Störung verbindet die Administration Ereignisse und Messwerte über Zeitraum, Knoten und Queue-Bezug. Fehlende Daten müssen als solche erkennbar bleiben.

| ID | Ausgangslage und Handlung | Ergebnis |
| --- | --- | --- |
| OBS-01 | Das Abonnement wird pausiert und neu geöffnet | Die bisherige Verbindung endet. Die Ansicht zeigt die Unterbrechung. |
| OBS-02 | Ein Zähler beginnt nach einem Neustart von vorn | Die Rate erhält eine neue Basis. Der Abruf ersetzt keine fehlende Messzeit. |

### Pruefungen

**Messungen ausführen und Verlauf lesen**

Wiederholte Prüfungen liefern Beobachtungen zu einem Ziel. Der Verlauf soll einzelne Messungen und deren Aussagegrenzen erkennbar machen.

| ID | Ausgangslage und Handlung | Ergebnis |
| --- | --- | --- |
| CHECK-01 | Ein Lauf ist beim Neustart unvollständig | Der Verlauf markiert den Abbruch und behält die letzte bestätigte Phase. |
| CHECK-02 | Das Schreiben des Abschlusses scheitert vorübergehend | Die Speicherung kann ohne erneute Probe nachgeholt werden. |

### Protokoll

**DNS, Listener und Protokollstufen unterscheiden**

Eine Diagnose muss Namensauflösung, erreichbaren Dienst und die Schritte des Protokolls auseinanderhalten. So lässt sich der Fehler einer bestimmten Phase zuordnen.

| ID | Ausgangslage und Handlung | Ergebnis |
| --- | --- | --- |
| WIRE-01 | TCP verbindet sich mit einer Gegenstelle mit falscher SMTP-Begrüßung | Die Verbindungsstufe und der Fehler der Begrüßung bleiben unterscheidbar. |
| WIRE-02 | Das erwartete STARTTLS-Angebot fehlt | Die Gegenstelle erhält keine Anmeldung. |

### Post

**Annahme und tatsächliche Zustellung trennen**

Eine erfolgreiche Annahme der Testnachricht belegt nur einen Teil des Zustellwegs. Der Eingang beim Empfänger muss gesondert beurteilt werden.

| ID | Ausgangslage und Handlung | Ergebnis |
| --- | --- | --- |
| MAIL-01 | Die letzte Bestätigung des Versands geht verloren | Es bleibt bei einem Versand ohne automatische Bereinigung oder erneuten Versuch. |
| MAIL-02 | Das Empfängerkonto ist nicht lesbar | Der Lauf meldet fehlende Messbarkeit. Eine nachgewiesene späte Zustellung erhält eine Warnung. |

### Runner

**Prüfungen ohne Desktop betreiben**

Unbeaufsichtigte Prüfungen laufen ohne Desktop. Ausstehende Benachrichtigungen müssen auch nach einem Neustart nachvollziehbar bleiben.

| ID | Ausgangslage und Handlung | Ergebnis |
| --- | --- | --- |
| RUN-01 | Die vorherige Prüfung dauert länger als das Intervall | Eine zweite Prüfung desselben Ziels läuft nicht parallel an. |
| RUN-02 | Ein Alarmweg wird nach einem Ausfall erneut verfügbar | Eine ausstehende Benachrichtigung kann nach Neustart über einen getrennten Kanal zugestellt werden. |
