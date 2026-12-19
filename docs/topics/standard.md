# Standarddomain wechseln

[Produkthandbuch](../README.md) · [Änderungen einzeln vergleichen und bestätigen](bearbeitung.md) · [Eine Domain-Löschung beurteilen](loeschung.md)

## Bedienung
<!-- doc: id=standard.use kind=task audience=user -->
<!-- relates: DEFAULT-01 DEFAULT-02 -->

Öffnen Sie **Servereinstellungen**. Lesen Sie die jetzige Standarddomain und wählen Sie eine aktivierte Zieldomain. Prüfen Sie den angezeigten Wechsel. Bestätigen Sie den Vorschlag. Lesen Sie die Einstellung bei der Kontrolle erneut.

## Functional specification

| ID | Ausgangslage und Handlung | Ergebnis |
| --- | --- | --- |
| DEFAULT-01 | Eine andere Sitzung hat bereits die Einstellung geändert | Der Vorschlag bleibt bei einem Konflikt erhalten. Es erfolgt kein Patch. |
| DEFAULT-02 | Die Schreibantwort ist unbekannt | Eine erfolgreiche Rücklesung kann die Übereinstimmung nachträglich feststellen. |

## Umsetzung
<!-- doc: id=standard.design kind=implementation audience=developer -->
<!-- relates: DEFAULT-01 DEFAULT-02 -->

DefaultDomainChange prüft den alten Wert und unmittelbar vor der Änderung die Berechtigung und das aktive Ziel. Die Rücklesung unterscheidet bestätigte Änderung, nachträglich festgestellte Übereinstimmung, abweichenden Stand und unbekannten Ausgang.

[DefaultDomainEditor.java](../../src/main/java/de/neitzel/stalwartadminfx/DefaultDomainEditor.java) · [DefaultDomainBackend.java](../../src/main/java/de/neitzel/stalwartadminfx/DefaultDomainBackend.java)

## Betrieb
<!-- doc: id=standard.run kind=troubleshooting audience=operator -->
<!-- relates: DEFAULT-01 DEFAULT-02 -->

Nach einem Verbindungsabbruch zuerst den aktuellen Wert lesen. Bei geändertem Ausgangswert den Vorschlag neu bewerten. Eine anschließende Domain-Löschung separat vorbereiten.

## Verification by rule

| Regel | Code | Nachweis und Grenzen |
| --- | --- | --- |
| DEFAULT-01 | [DefaultDomainChange.java](../../src/main/java/de/neitzel/stalwartadminfx/DefaultDomainChange.java#L76) | [DefaultDomainChangeTest.java](../../src/test/java/de/neitzel/stalwartadminfx/DefaultDomainChangeTest.java#L92) · Der Test erfasst den Konflikt vor dem Schreiben. |
| DEFAULT-02 | [DefaultDomainChange.java](../../src/main/java/de/neitzel/stalwartadminfx/DefaultDomainChange.java#L90) | [DefaultDomainChangeTest.java](../../src/test/java/de/neitzel/stalwartadminfx/DefaultDomainChangeTest.java#L108) · Die Prüfung trennt Bestätigung und Abgleich nach einer verlorenen Antwort. |

[Produkthandbuch](../README.md)
