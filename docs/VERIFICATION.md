# StalwartAdminFX · Prüfbewertung

[Offene Prüfungen](#remaining-checks)

[Benutzerhandbuch](USER_GUIDE.md) · [Betrieb und Fehlerbehebung](OPERATIONS.md) · [Entwicklung](DEVELOPMENT.md) · [Spezifikation](SPECIFICATION.md) · [Übersicht](README.md)

Die Kennungen verbinden das erwartete Verhalten mit den zugehörigen Prüfungen.

## Inhalt

[Bewertungen](#assessments) · [Nachweise je Regel](#verification-by-rule)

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

## Assessments

Stand der fachlichen Bewertung vom Dezember 2026. **Complete** bezeichnet den im angegebenen Umfang belegten Fall. **Partial** kennzeichnet eine offene Teilprüfung. Die Tabellen am Ende zeigen die Zuordnung zu Code und Prüfschritten.

### Arbeitsplatz

**Arbeitsplatz und Notizen wiederherstellen** · [Regeln](SPECIFICATION.md#arbeitsplatz) · [Code und Tests](#arbeitsplatz-und-notizen-wiederherstellen)

| Fall | Status | Ergebnis | Beleg | Offen |
| --- | --- | --- | --- | --- |
| DESK-01/A | Complete | Der Entwurf bleibt editierbar und ungespeichert. | [WorkspaceTest.java](../src/test/java/de/neitzel/stalwartadminfx/WorkspaceTest.java#L143) | — |
| DESK-02/A | Complete | Das Beenden darf eine neue Anordnung schreiben. | [WorkspaceTest.java](../src/test/java/de/neitzel/stalwartadminfx/WorkspaceTest.java#L272) | — |

### Anmeldung

**Serverprofil und Identität prüfen** · [Regeln](SPECIFICATION.md#anmeldung) · [Code und Tests](#serverprofil-und-identität-prüfen)

| Fall | Status | Ergebnis | Beleg | Offen |
| --- | --- | --- | --- | --- |
| AUTH-01/A | Complete | Die frühere Antwort bestückt auch bei gleicher Konto-ID nicht die neue Sitzung. | [ProfileSessionsTest.java](../src/test/java/de/neitzel/stalwartadminfx/ProfileSessionsTest.java#L328) | — |
| AUTH-02/A | Complete | Die nächste Erneuerung verwendet den rotierten Wert. | [ProfileSessionsTest.java](../src/test/java/de/neitzel/stalwartadminfx/ProfileSessionsTest.java#L149) | — |

### Verzeichnis

**Adressen, Inhaber und Beziehungen finden** · [Regeln](SPECIFICATION.md#verzeichnis) · [Code und Tests](#adressen-inhaber-und-beziehungen-finden)

| Fall | Status | Ergebnis | Beleg | Offen |
| --- | --- | --- | --- | --- |
| DIR-01/A | Complete | Bestätigte Datensätze bleiben sichtbar. | [DirectoryWorkspaceTest.java](../src/test/java/de/neitzel/stalwartadminfx/DirectoryWorkspaceTest.java#L360) | — |
| DIR-02/A | Complete | Der passende Inhaber öffnet sich in einem eigenen Detailkontext. | [DirectoryWorkspaceTest.java](../src/test/java/de/neitzel/stalwartadminfx/DirectoryWorkspaceTest.java#L130) | — |

### Bearbeitung

**Änderungen einzeln vergleichen und bestätigen** · [Regeln](SPECIFICATION.md#bearbeitung) · [Code und Tests](#änderungen-einzeln-vergleichen-und-bestätigen)

| Fall | Status | Ergebnis | Beleg | Offen |
| --- | --- | --- | --- | --- |
| EDIT-01/A | Complete | Die betroffene Zeile erhält einen Konflikt. Erst eine neue Bestätigung kann schreiben. | [DirectoryPlanTest.java](../src/test/java/de/neitzel/stalwartadminfx/DirectoryPlanTest.java#L69) | — |
| EDIT-02/A | Complete | Die Anlage bleibt ohne bestätigte ID ungeklärt und wird nicht automatisch wiederholt. | [DirectoryPlanTest.java](../src/test/java/de/neitzel/stalwartadminfx/DirectoryPlanTest.java#L121) | — |

### Standard

**Standarddomain wechseln** · [Regeln](SPECIFICATION.md#standard) · [Code und Tests](#standarddomain-wechseln)

| Fall | Status | Ergebnis | Beleg | Offen |
| --- | --- | --- | --- | --- |
| DEFAULT-01/A | Complete | Der Vorschlag bleibt bei einem Konflikt erhalten. Es erfolgt kein Patch. | [DefaultDomainChangeTest.java](../src/test/java/de/neitzel/stalwartadminfx/DefaultDomainChangeTest.java#L92) | — |
| DEFAULT-02/A | Complete | Eine erfolgreiche Rücklesung kann die Übereinstimmung nachträglich feststellen. | [DefaultDomainChangeTest.java](../src/test/java/de/neitzel/stalwartadminfx/DefaultDomainChangeTest.java#L108) | — |

### Loeschung

**Eine Domain-Löschung beurteilen** · [Regeln](SPECIFICATION.md#loeschung) · [Code und Tests](#eine-domain-löschung-beurteilen)

| Fall | Status | Ergebnis | Beleg | Offen |
| --- | --- | --- | --- | --- |
| DELETE-01/A | Complete | Ausgewählte Beziehungen werden gelöst, fremde Inhaber bleiben und die Domain kommt zuletzt. | [DomainDeletionTest.java](../src/test/java/de/neitzel/stalwartadminfx/DomainDeletionTest.java#L179) | — |
| DELETE-02/A | Complete | Der ausstehende Schritt kann unklar bleiben. Die Domain wird nicht nachträglich entfernt. | [DomainDeletionTest.java](../src/test/java/de/neitzel/stalwartadminfx/DomainDeletionTest.java#L383) | — |

### Einrichtung

**DNS-Sollwerte und Zertifikate vergleichen** · [Regeln](SPECIFICATION.md#einrichtung) · [Code und Tests](#dns-sollwerte-und-zertifikate-vergleichen)

| Fall | Status | Ergebnis | Beleg | Offen |
| --- | --- | --- | --- | --- |
| ZONE-01/A | Complete | Der Verweis wird als eigene Abweichung erkannt. | [DomainZoneAuditTest.java](../src/test/java/de/neitzel/stalwartadminfx/DomainZoneAuditTest.java#L99) | — |
| ZONE-02/A | Complete | Die zusätzliche Policy verhindert die Übereinstimmung. Unabhängige TXT-Inhalte dürfen koexistieren. | [DomainZoneAuditTest.java](../src/test/java/de/neitzel/stalwartadminfx/DomainZoneAuditTest.java#L76) | — |

### Queue

**Einen Empfänger in der Zustellqueue untersuchen** · [Regeln](SPECIFICATION.md#queue) · [Code und Tests](#einen-empfänger-in-der-zustellqueue-untersuchen)

| Fall | Status | Ergebnis | Beleg | Offen |
| --- | --- | --- | --- | --- |
| QUEUE-01/A | Complete | Der Detailabruf beschränkt sich auf die Nachrichten der sichtbaren Seite. | [QueueWorkspaceTest.java](../src/test/java/de/neitzel/stalwartadminfx/QueueWorkspaceTest.java#L368) | — |
| QUEUE-02/A | Complete | Die Antwort wird nur diesem Empfänger zugeordnet. | [QueueWorkspaceTest.java](../src/test/java/de/neitzel/stalwartadminfx/QueueWorkspaceTest.java#L206) | — |

### Telemetrie

**Queue-Ereignisse und Messwerte korrelieren** · [Regeln](SPECIFICATION.md#telemetrie) · [Code und Tests](#queue-ereignisse-und-messwerte-korrelieren)

| Fall | Status | Ergebnis | Beleg | Offen |
| --- | --- | --- | --- | --- |
| OBS-01/A | Complete | Die bisherige Verbindung endet. Die Ansicht zeigt die Unterbrechung. | [TelemetryWorkspaceTest.java](../src/test/java/de/neitzel/stalwartadminfx/TelemetryWorkspaceTest.java#L538) | — |
| OBS-02/A | Complete | Die Rate erhält eine neue Basis. Der Abruf ersetzt keine fehlende Messzeit. | [TelemetryRowsTest.java](../src/test/java/de/neitzel/stalwartadminfx/TelemetryRowsTest.java#L22) | — |

### Pruefungen

**Messungen ausführen und Verlauf lesen** · [Regeln](SPECIFICATION.md#pruefungen) · [Code und Tests](#messungen-ausführen-und-verlauf-lesen)

| Fall | Status | Ergebnis | Beleg | Offen |
| --- | --- | --- | --- | --- |
| CHECK-01/A | Complete | Der Verlauf markiert den Abbruch und behält die letzte bestätigte Phase. | [CheckEngineTest.java](../src/test/java/de/neitzel/stalwartadminfx/checks/CheckEngineTest.java#L93) | — |
| CHECK-02/A | Complete | Die Speicherung kann ohne erneute Probe nachgeholt werden. | [CheckEngineTest.java](../src/test/java/de/neitzel/stalwartadminfx/checks/CheckEngineTest.java#L137) | — |

### Protokoll

**DNS, Listener und Protokollstufen unterscheiden** · [Regeln](SPECIFICATION.md#protokoll) · [Code und Tests](#dns-listener-und-protokollstufen-unterscheiden)

| Fall | Status | Ergebnis | Beleg | Offen |
| --- | --- | --- | --- | --- |
| WIRE-01/A | Complete | Die Verbindungsstufe und der Fehler der Begrüßung bleiben unterscheidbar. | [ProtocolChecksTest.java](../src/test/java/de/neitzel/stalwartadminfx/checks/protocol/ProtocolChecksTest.java#L27) | — |
| WIRE-02/A | Complete | Die Gegenstelle erhält keine Anmeldung. | [ProtocolWireTest.java](../src/test/java/de/neitzel/stalwartadminfx/checks/protocol/ProtocolWireTest.java#L72) | — |

### Post

**Annahme und tatsächliche Zustellung trennen** · [Regeln](SPECIFICATION.md#post) · [Code und Tests](#annahme-und-tatsächliche-zustellung-trennen)

| Fall | Status | Ergebnis | Beleg | Offen |
| --- | --- | --- | --- | --- |
| MAIL-01/A | Complete | Es bleibt bei einem Versand ohne automatische Bereinigung oder erneuten Versuch. | [MailDeliveryTest.java](../src/test/java/de/neitzel/stalwartadminfx/checks/mail/MailDeliveryTest.java#L25) | — |
| MAIL-02/A | Complete | Der Lauf meldet fehlende Messbarkeit. Eine nachgewiesene späte Zustellung erhält eine Warnung. | [MailDeliveryTest.java](../src/test/java/de/neitzel/stalwartadminfx/checks/mail/MailDeliveryTest.java#L58) | — |

### Runner

**Prüfungen ohne Desktop betreiben** · [Regeln](SPECIFICATION.md#runner) · [Code und Tests](#prüfungen-ohne-desktop-betreiben)

| Fall | Status | Ergebnis | Beleg | Offen |
| --- | --- | --- | --- | --- |
| RUN-01/A | Complete | Eine zweite Prüfung desselben Ziels läuft nicht parallel an. | [RunnerTest.java](../src/test/java/de/neitzel/stalwartadminfx/RunnerTest.java#L155) | — |
| RUN-02/A | Partial | Eine ausstehende Benachrichtigung kann nach Neustart über einen getrennten Kanal zugestellt werden. | [RunnerNotificationTest.java](../src/test/java/de/neitzel/stalwartadminfx/RunnerNotificationTest.java) | Das freigegebene Zeitfenster und ein separates Ziel ohne Alarmierung im betriebenen Alarmsystem fehlen. |

## Verification by rule

### Arbeitsplatz und Notizen wiederherstellen

| Regel | Code | Nachweis und Grenzen |
| --- | --- | --- |
| DESK-01 | [Workspace.java](../src/main/java/de/neitzel/stalwartadminfx/Workspace.java#L422) | [WorkspaceTest.java](../src/test/java/de/neitzel/stalwartadminfx/WorkspaceTest.java#L143) · Die Prüfung kontrolliert Feldidentität, Änderungsanzeige und fehlende Datei. |
| DESK-02 | [Workspace.java](../src/main/java/de/neitzel/stalwartadminfx/Workspace.java#L260) | [WorkspaceTest.java](../src/test/java/de/neitzel/stalwartadminfx/WorkspaceTest.java#L272) · Der Test belegt den ausdrücklich freigegebenen Ersatz. |

### Serverprofil und Identität prüfen

| Regel | Code | Nachweis und Grenzen |
| --- | --- | --- |
| AUTH-01 | [ProfileSessions.java](../src/main/java/de/neitzel/stalwartadminfx/ProfileSessions.java#L370) | [ProfileSessionsTest.java](../src/test/java/de/neitzel/stalwartadminfx/ProfileSessionsTest.java#L328) · Der Test verzögert die Antwort und prüft das aktuelle Konto samt Rechten. |
| AUTH-02 | [ProfileSessions.java](../src/main/java/de/neitzel/stalwartadminfx/ProfileSessions.java#L330) | [ProfileSessionsTest.java](../src/test/java/de/neitzel/stalwartadminfx/ProfileSessionsTest.java#L149) · Die lokale Gegenstelle prüft den gesendeten Wert und den ursprünglichen Verifier. |

### Adressen, Inhaber und Beziehungen finden

| Regel | Code | Nachweis und Grenzen |
| --- | --- | --- |
| DIR-01 | [DirectoryLoad.java](../src/main/java/de/neitzel/stalwartadminfx/DirectoryLoad.java#L76) | [DirectoryWorkspaceTest.java](../src/test/java/de/neitzel/stalwartadminfx/DirectoryWorkspaceTest.java#L360) · Der Test blockiert die folgende Quelle und prüft die verbleibende Sicht. |
| DIR-02 | [DirectoryIndex.java](../src/main/java/de/neitzel/stalwartadminfx/DirectoryIndex.java#L282) | [DirectoryWorkspaceTest.java](../src/test/java/de/neitzel/stalwartadminfx/DirectoryWorkspaceTest.java#L130) · Aliasnavigation und getrennte Tabs sind geprüft. |

### Änderungen einzeln vergleichen und bestätigen

| Regel | Code | Nachweis und Grenzen |
| --- | --- | --- |
| EDIT-01 | [DirectoryPlan.java](../src/main/java/de/neitzel/stalwartadminfx/DirectoryPlan.java#L167) | [DirectoryPlanTest.java](../src/test/java/de/neitzel/stalwartadminfx/DirectoryPlanTest.java#L69) · Der Test zählt Schreibzugriffe vor und nach dem neuen Vergleich. |
| EDIT-02 | [DirectoryPlan.java](../src/main/java/de/neitzel/stalwartadminfx/DirectoryPlan.java#L262) | [DirectoryPlanTest.java](../src/test/java/de/neitzel/stalwartadminfx/DirectoryPlanTest.java#L121) · Der Test prüft den Status, die fehlende ID und genau einen Versuch. |

### Standarddomain wechseln

| Regel | Code | Nachweis und Grenzen |
| --- | --- | --- |
| DEFAULT-01 | [DefaultDomainChange.java](../src/main/java/de/neitzel/stalwartadminfx/DefaultDomainChange.java#L76) | [DefaultDomainChangeTest.java](../src/test/java/de/neitzel/stalwartadminfx/DefaultDomainChangeTest.java#L92) · Der Test erfasst den Konflikt vor dem Schreiben. |
| DEFAULT-02 | [DefaultDomainChange.java](../src/main/java/de/neitzel/stalwartadminfx/DefaultDomainChange.java#L90) | [DefaultDomainChangeTest.java](../src/test/java/de/neitzel/stalwartadminfx/DefaultDomainChangeTest.java#L108) · Die Prüfung trennt Bestätigung und Abgleich nach einer verlorenen Antwort. |

### Eine Domain-Löschung beurteilen

| Regel | Code | Nachweis und Grenzen |
| --- | --- | --- |
| DELETE-01 | [DomainDeletion.java](../src/main/java/de/neitzel/stalwartadminfx/DomainDeletion.java#L362) | [DomainDeletionTest.java](../src/test/java/de/neitzel/stalwartadminfx/DomainDeletionTest.java#L179) · Der Test vergleicht Reihenfolge, Inhaber und die entfernten Mitgliedschaften. |
| DELETE-02 | [DomainDeletion.java](../src/main/java/de/neitzel/stalwartadminfx/DomainDeletion.java#L198) | [DomainDeletionTest.java](../src/test/java/de/neitzel/stalwartadminfx/DomainDeletionTest.java#L383) · Der Test unterbricht einen laufenden Zugriff und prüft die verbliebene Domain. |

### DNS-Sollwerte und Zertifikate vergleichen

| Regel | Code | Nachweis und Grenzen |
| --- | --- | --- |
| ZONE-01 | [DomainZoneAudit.java](../src/main/java/de/neitzel/stalwartadminfx/DomainZoneAudit.java) | [DomainZoneAuditTest.java](../src/test/java/de/neitzel/stalwartadminfx/DomainZoneAuditTest.java#L99) · Der Test trennt CNAME und fehlenden TXT. |
| ZONE-02 | [DomainZoneAudit.java](../src/main/java/de/neitzel/stalwartadminfx/DomainZoneAudit.java#L168) | [DomainZoneAuditTest.java](../src/test/java/de/neitzel/stalwartadminfx/DomainZoneAuditTest.java#L76) · Die Prüfung unterscheidet unabhängige Texte und widersprechende Policies. |

### Einen Empfänger in der Zustellqueue untersuchen

| Regel | Code | Nachweis und Grenzen |
| --- | --- | --- |
| QUEUE-01 | [QueuePanel.java](../src/main/java/de/neitzel/stalwartadminfx/QueuePanel.java#L548) | [QueueWorkspaceTest.java](../src/test/java/de/neitzel/stalwartadminfx/QueueWorkspaceTest.java#L368) · Der Test zählt 25 und danach einen weiteren Datensatz. |
| QUEUE-02 | [QueuePanel.java](../src/main/java/de/neitzel/stalwartadminfx/QueuePanel.java#L282) | [QueueWorkspaceTest.java](../src/test/java/de/neitzel/stalwartadminfx/QueueWorkspaceTest.java#L206) · Zwei Empfänger behalten getrennte Meldungen. |

### Queue-Ereignisse und Messwerte korrelieren

| Regel | Code | Nachweis und Grenzen |
| --- | --- | --- |
| OBS-01 | [TelemetryPanel.java](../src/main/java/de/neitzel/stalwartadminfx/TelemetryPanel.java) | [TelemetryWorkspaceTest.java](../src/test/java/de/neitzel/stalwartadminfx/TelemetryWorkspaceTest.java#L538) · Die HTTP-Fixture beobachtet das Schließen und erneute Abonnieren. |
| OBS-02 | [TelemetryRows.java](../src/main/java/de/neitzel/stalwartadminfx/TelemetryRows.java#L66) | [TelemetryRowsTest.java](../src/test/java/de/neitzel/stalwartadminfx/TelemetryRowsTest.java#L22) · Die Auswertung prüft Rate und beide Zeitangaben. |

### Messungen ausführen und Verlauf lesen

| Regel | Code | Nachweis und Grenzen |
| --- | --- | --- |
| CHECK-01 | [CheckHistory.java](../src/main/java/de/neitzel/stalwartadminfx/checks/CheckHistory.java#L145) | [CheckEngineTest.java](../src/test/java/de/neitzel/stalwartadminfx/checks/CheckEngineTest.java#L93) · Neustart und profilspezifische Aufbewahrung werden zusammen geprüft. |
| CHECK-02 | [CheckEngine.java](../src/main/java/de/neitzel/stalwartadminfx/checks/CheckEngine.java#L162) | [CheckEngineTest.java](../src/test/java/de/neitzel/stalwartadminfx/checks/CheckEngineTest.java#L137) · Der Test zählt die Ausführung der Probe beim erneuten Schreiben. |

### DNS, Listener und Protokollstufen unterscheiden

| Regel | Code | Nachweis und Grenzen |
| --- | --- | --- |
| WIRE-01 | [ProtocolChecks.java](../src/main/java/de/neitzel/stalwartadminfx/checks/protocol/ProtocolChecks.java#L47) | [ProtocolChecksTest.java](../src/test/java/de/neitzel/stalwartadminfx/checks/protocol/ProtocolChecksTest.java#L27) · Die letzte Stufe enthält den Fehler der Begrüßung. |
| WIRE-02 | [ListenerCheck.java](../src/main/java/de/neitzel/stalwartadminfx/checks/protocol/ListenerCheck.java) | [ProtocolWireTest.java](../src/test/java/de/neitzel/stalwartadminfx/checks/protocol/ProtocolWireTest.java#L72) · Die lokale Gegenstelle kontrolliert die übertragenen Protokollschritte. |

### Annahme und tatsächliche Zustellung trennen

| Regel | Code | Nachweis und Grenzen |
| --- | --- | --- |
| MAIL-01 | [DeliveryExchange.java](../src/main/java/de/neitzel/stalwartadminfx/checks/mail/DeliveryExchange.java#L188) | [MailDeliveryTest.java](../src/test/java/de/neitzel/stalwartadminfx/checks/mail/MailDeliveryTest.java#L25) · Der Test zählt Sendungen und prüft die ausgebliebene Bereinigung. |
| MAIL-02 | [MailChecks.java](../src/main/java/de/neitzel/stalwartadminfx/checks/mail/MailChecks.java#L228) | [MailDeliveryTest.java](../src/test/java/de/neitzel/stalwartadminfx/checks/mail/MailDeliveryTest.java#L58) · Der Test vergleicht die getrennten Befunde für späte, fehlende und nicht beobachtbare Nachrichten. |

### Prüfungen ohne Desktop betreiben

| Regel | Code | Nachweis und Grenzen |
| --- | --- | --- |
| RUN-01 | [ScheduledRunner.java](../src/main/java/de/neitzel/stalwartadminfx/ScheduledRunner.java#L108) | [RunnerTest.java](../src/test/java/de/neitzel/stalwartadminfx/RunnerTest.java#L155) · Die Prüfung blockiert ein Ziel über den nächsten Termin hinaus. |
| RUN-02 | [ScheduledRunner.java](../src/main/java/de/neitzel/stalwartadminfx/ScheduledRunner.java#L218) | **Teilweise** · [RunnerNotificationTest](../src/test/java/de/neitzel/stalwartadminfx/RunnerNotificationTest.java) (8e20ed3, macOS ARM64, OpenJDK 25.0.5.1) · Der lokale HTTPS-Empfänger meldete 503, nach dem Neustart 204 für dieselbe Ereignis-ID und denselben Idempotenzschlüssel. In 35 weiteren simulierten Sekunden blieb es bei zwei Anfragen. Das freigegebene Zeitfenster und ein separates Ziel ohne Alarmierung im betriebenen Alarmsystem fehlen. |

## Remaining checks

| Outcome | Kind | Functional | Environment | Evidence | Steps | Acceptance | Automation | Release |
| --- | --- | --- | --- | --- | --- | --- | --- | --- |
| RUN-02/A | EXTERNAL_INTEGRATION | Complete | Abgetrennter Testempfänger am betriebenen Alarmkanal | Lokaler HTTPS-Test mit 503 und 204 nach Neustart | [Alarmzustellung nach Neustart](OPERATIONS.md#alarmzustellung-nach-neustart) | Identität und Schlüssel bleiben gleich, Empfang bestätigt, Folgezyklus ohne Wiederholung | assisted | review |
