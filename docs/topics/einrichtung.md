# DNS-Sollwerte und Zertifikate vergleichen

[Produkthandbuch](../README.md) · [Eine Domain-Löschung beurteilen](loeschung.md) · [Einen Empfänger in der Zustellqueue untersuchen](queue.md)

## Bedienung
<!-- doc: id=einrichtung.use kind=task audience=user -->
<!-- relates: ZONE-01 ZONE-02 -->

Öffnen Sie im Domaineditor **Domain-Einrichtung**. Vergleichen Sie Sollwert, Resolver, Messzeit und Antwort. Wiederholen Sie nach einer DNS-Änderung den einzelnen Schritt. Wenn Stalwart neue Vorgaben hat, wählen Sie **Sollwerte und Registry neu lesen**.

Für den Zertifikatsschritt einen impliziten TLS-Dienst mit Port und Referenznamen wählen. Eine Ziel-IP steuert die Verbindung. Der Name bleibt die Grundlage für SNI und Identitätsvergleich.

## Functional specification

| ID | Ausgangslage und Handlung | Ergebnis |
| --- | --- | --- |
| ZONE-01 | Ein DKIM-Name zeigt auf einen CNAME statt auf den erwarteten TXT-Eintrag | Der Verweis wird als eigene Abweichung erkannt. |
| ZONE-02 | Eine zweite widersprechende Richtlinie ist veröffentlicht | Die zusätzliche Policy verhindert die Übereinstimmung. Unabhängige TXT-Inhalte dürfen koexistieren. |

## Umsetzung
<!-- doc: id=einrichtung.design kind=implementation audience=developer -->
<!-- relates: ZONE-01 ZONE-02 -->

Die Sollwerte kommen aus `x:Domain.dnsZoneFile`. DomainZoneAudit wertet unter anderem MX und zusammengesetzte TXT-Inhalte aus. DKIM- und ACME-Informationen sind getrennte Registry-Lesungen. Der Assistent kontrolliert die Veröffentlichung am gewählten Messpunkt.

[DomainSetupWindow.java](../../src/main/java/de/neitzel/stalwartadminfx/DomainSetupWindow.java) · [DnsCheck.java](../../src/main/java/de/neitzel/stalwartadminfx/checks/protocol/DnsCheck.java) · [ListenerCheck.java](../../src/main/java/de/neitzel/stalwartadminfx/checks/protocol/ListenerCheck.java)

## Betrieb
<!-- doc: id=einrichtung.run kind=troubleshooting audience=operator -->
<!-- relates: ZONE-01 ZONE-02 -->

Vergleichen Sie bei widersprüchlichen Ergebnissen dieselbe Vorgabe über die vorgesehenen Resolver. Ein fehlender Record, eine andere Antwort und ein Messfehler benötigen unterschiedliche Maßnahmen. Bei fehlendem Task-Recht bleiben andere Schritte aussagefähig.

## Verification by rule

| Regel | Code | Nachweis und Grenzen |
| --- | --- | --- |
| ZONE-01 | [DomainZoneAudit.java](../../src/main/java/de/neitzel/stalwartadminfx/DomainZoneAudit.java) | [DomainZoneAuditTest.java](../../src/test/java/de/neitzel/stalwartadminfx/DomainZoneAuditTest.java#L99) · Der Test trennt CNAME und fehlenden TXT. |
| ZONE-02 | [DomainZoneAudit.java](../../src/main/java/de/neitzel/stalwartadminfx/DomainZoneAudit.java#L168) | [DomainZoneAuditTest.java](../../src/test/java/de/neitzel/stalwartadminfx/DomainZoneAuditTest.java#L76) · Die Prüfung unterscheidet unabhängige Texte und widersprechende Policies. |

[Produkthandbuch](../README.md)
