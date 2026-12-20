# Eine Domain-Löschung beurteilen

[Produkthandbuch](../README.md) · [Standarddomain wechseln](standard.md) · [DNS-Sollwerte und Zertifikate vergleichen](einrichtung.md)

## Bedienung
<!-- doc: id=loeschung.use kind=task audience=user -->
<!-- relates: DELETE-01 DELETE-02 -->

Öffnen Sie **Domain-Löschung prüfen**. Lesen Sie für jede Zeile die beabsichtigte Wirkung und die Ziel-ID. Ein Fremdalias oder eine Mitgliedschaft betrifft eine Beziehung. Bei eigenen Objekten kann der gesamte Eintrag entfallen.

Beenden Sie die Prüfung vor dem Ausführen, wenn die Auswirkungen unklar sind. Nach Freigabe müssen die ausgewählten Schritte und die zuletzt angeordnete Domain einzeln kontrolliert werden.

## Functional specification

| ID | Ausgangslage und Handlung | Ergebnis |
| --- | --- | --- |
| DELETE-01 | Eine Domain enthält fremde Beziehungen und eigene Objekte | Ausgewählte Beziehungen werden gelöst, fremde Inhaber bleiben und die Domain kommt zuletzt. |
| DELETE-02 | Die Sitzung endet während eines Schreibzugriffs | Der ausstehende Schritt kann unklar bleiben. Die Domain wird nicht nachträglich entfernt. |

## Umsetzung
<!-- doc: id=loeschung.design kind=implementation audience=developer -->
<!-- relates: DELETE-01 DELETE-02 -->

Der Plan trennt Beziehungen, eigene Objekte und Blockierer. Der Ablauf bindet die Schritte an Profil, Identität und Domain. Die erneute Projektion bzw. der verfügbare Collection-State begrenzt das Zeitfenster für konkurrierende Änderungen. Die einzelnen Aufrufe bleiben getrennt.

[DeletionPlan.java](../../src/main/java/de/neitzel/stalwartadminfx/DeletionPlan.java) · [DeletionWindows.java](../../src/main/java/de/neitzel/stalwartadminfx/DeletionWindows.java) · [DeletionRegistry.java](../../src/main/java/de/neitzel/stalwartadminfx/DeletionRegistry.java)

## Betrieb
<!-- doc: id=loeschung.run kind=troubleshooting audience=operator -->
<!-- relates: DELETE-01 DELETE-02 -->

Bei `objectIsLinked` den aktuellen Stand lesen. Unbekannte Abhängigkeiten klären und erneut auswählen. Ein Abbruch stoppt Folgeaktionen. Er stellt entfernte Objekte nicht wieder her. Nach Sitzungsverlust die Wirkung des letzten Schritts separat feststellen.

## Verification by rule

| Regel | Code | Nachweis und Grenzen |
| --- | --- | --- |
| DELETE-01 | [DomainDeletion.java](../../src/main/java/de/neitzel/stalwartadminfx/DomainDeletion.java#L362) | [DomainDeletionTest.java](../../src/test/java/de/neitzel/stalwartadminfx/DomainDeletionTest.java#L179) · Der Test vergleicht Reihenfolge, Inhaber und die entfernten Mitgliedschaften. |
| DELETE-02 | [DomainDeletion.java](../../src/main/java/de/neitzel/stalwartadminfx/DomainDeletion.java#L198) | [DomainDeletionTest.java](../../src/test/java/de/neitzel/stalwartadminfx/DomainDeletionTest.java#L383) · Der Test unterbricht einen laufenden Zugriff und prüft die verbliebene Domain. |

[Produkthandbuch](../README.md)
