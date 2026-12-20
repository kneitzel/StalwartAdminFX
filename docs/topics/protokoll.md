# DNS, Listener und Protokollstufen unterscheiden

[Produkthandbuch](../README.md) · [Messungen ausführen und Verlauf lesen](pruefungen.md) · [Annahme und tatsächliche Zustellung trennen](post.md)

## Bedienung
<!-- doc: id=protokoll.use kind=task audience=user -->
<!-- relates: WIRE-01 WIRE-02 -->

Fügen Sie unter **Betrieb** ein Prüfziel hinzu. Geben Sie einen aussagekräftigen Namen und den vorgesehenen Messpunkt an. Prüfen Sie bei DNS die Resolverauswahl, bei TLS den Referenznamen und bei SMTP die erwartete Begrüßung.

Bei einem offenen Port und falscher Protokollantwort kontrollieren Sie zunächst Dienst und Portzuordnung. Eine erfolgreiche Verbindung allein bestätigt keine funktionierende Anwendung.

## Functional specification

| ID | Ausgangslage und Handlung | Ergebnis |
| --- | --- | --- |
| WIRE-01 | TCP verbindet sich mit einer Gegenstelle mit falscher SMTP-Begrüßung | Die Verbindungsstufe und der Fehler der Begrüßung bleiben unterscheidbar. |
| WIRE-02 | Das erwartete STARTTLS-Angebot fehlt | Die Gegenstelle erhält keine Anmeldung. |

## Umsetzung
<!-- doc: id=protokoll.design kind=implementation audience=developer -->
<!-- relates: WIRE-01 WIRE-02 -->

Die nicht geheimen Zielwerte stehen in `protocol-targets.json`. Der Plan setzt je nach Ziel Netzwerk-, Protokoll- und Zertifikatsstufen zusammen. Geschützte Messungen verwenden die passende Sitzungsidentität.

[ProtocolEditor.java](../../src/main/java/de/neitzel/stalwartadminfx/ProtocolEditor.java) · [ProtocolTarget.java](../../src/main/java/de/neitzel/stalwartadminfx/checks/protocol/ProtocolTarget.java) · [ProtocolTargets.java](../../src/main/java/de/neitzel/stalwartadminfx/checks/protocol/ProtocolTargets.java) · [SessionProtocolChecks.java](../../src/main/java/de/neitzel/stalwartadminfx/SessionProtocolChecks.java)

## Betrieb
<!-- doc: id=protokoll.run kind=troubleshooting audience=operator -->
<!-- relates: WIRE-01 WIRE-02 -->

Bei einer Abweichung dieselbe Stufe am selben Messpunkt wiederholen. Zertifikatsname, Gültigkeit, TLS-Modus und gemeldeten Gesundheitszustand getrennt prüfen. Die [Zieltypen](../../README.md#dns-listener-und-serverzustand-prüfen) enthalten die Voraussetzungen.

## Verification by rule

| Regel | Code | Nachweis und Grenzen |
| --- | --- | --- |
| WIRE-01 | [ProtocolChecks.java](../../src/main/java/de/neitzel/stalwartadminfx/checks/protocol/ProtocolChecks.java#L47) | [ProtocolChecksTest.java](../../src/test/java/de/neitzel/stalwartadminfx/checks/protocol/ProtocolChecksTest.java#L27) · Die letzte Stufe enthält den Fehler der Begrüßung. |
| WIRE-02 | [ListenerCheck.java](../../src/main/java/de/neitzel/stalwartadminfx/checks/protocol/ListenerCheck.java) | [ProtocolWireTest.java](../../src/test/java/de/neitzel/stalwartadminfx/checks/protocol/ProtocolWireTest.java#L72) · Die lokale Gegenstelle kontrolliert die übertragenen Protokollschritte. |

[Produkthandbuch](../README.md)
