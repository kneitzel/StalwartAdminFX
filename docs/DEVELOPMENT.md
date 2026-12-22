# StalwartAdminFX · Entwicklung

[Benutzerhandbuch](USER_GUIDE.md) · [Betrieb und Fehlerbehebung](OPERATIONS.md) · [Spezifikation](SPECIFICATION.md) · [Prüfbewertung](VERIFICATION.md) · [Übersicht](README.md)

Die Kapitel führen vom fachlichen Ablauf zu den zuständigen Komponenten. Die Prüfbewertung ordnet den Regeln die Tests zu.

## Inhalt

1. [Arbeitsplatz und Notizen wiederherstellen](#arbeitsplatz-und-notizen-wiederherstellen)
2. [Serverprofil und Identität prüfen](#serverprofil-und-identität-prüfen)
3. [Adressen, Inhaber und Beziehungen finden](#adressen-inhaber-und-beziehungen-finden)
4. [Änderungen einzeln vergleichen und bestätigen](#änderungen-einzeln-vergleichen-und-bestätigen)
5. [Standarddomain wechseln](#standarddomain-wechseln)
6. [Eine Domain-Löschung beurteilen](#eine-domain-löschung-beurteilen)
7. [DNS-Sollwerte und Zertifikate vergleichen](#dns-sollwerte-und-zertifikate-vergleichen)
8. [Einen Empfänger in der Zustellqueue untersuchen](#einen-empfänger-in-der-zustellqueue-untersuchen)
9. [Queue-Ereignisse und Messwerte korrelieren](#queue-ereignisse-und-messwerte-korrelieren)
10. [Messungen ausführen und Verlauf lesen](#messungen-ausführen-und-verlauf-lesen)
11. [DNS, Listener und Protokollstufen unterscheiden](#dns-listener-und-protokollstufen-unterscheiden)
12. [Annahme und tatsächliche Zustellung trennen](#annahme-und-tatsächliche-zustellung-trennen)
13. [Prüfungen ohne Desktop betreiben](#prüfungen-ohne-desktop-betreiben)

## Arbeitsplatz und Notizen wiederherstellen
<!-- doc: id=arbeitsplatz.design kind=implementation audience=developer -->
<!-- relates: DESK-01 DESK-02 -->

Workspace koordiniert Docking, Editoren, Sitzungen und Schließen. WorkspaceFiles trennt Layout und Textdateien. Ein Layout beschreibt die Ansicht. Eine Notiz ändert keinen Servereintrag.

[StalwartAdminApp.java](../src/main/java/de/neitzel/stalwartadminfx/StalwartAdminApp.java) · [Main.java](../src/main/java/de/neitzel/stalwartadminfx/Main.java) · [WorkspaceJson.java](../src/main/java/de/neitzel/stalwartadminfx/WorkspaceJson.java) · [Draft.java](../src/main/java/de/neitzel/stalwartadminfx/Draft.java)

## Serverprofil und Identität prüfen
<!-- doc: id=anmeldung.design kind=implementation audience=developer -->
<!-- relates: AUTH-01 AUTH-02 -->

ProfileSessions ordnet asynchrone Antworten der aktiven Sitzung zu. Der Browser-Callback gehört zu einem Anmeldeversuch. Profilmetadaten stehen in `profiles.json`. Der Betriebssystem-Schlüsselbund wird nur bei ausdrücklicher Auswahl verwendet.

[ProfileEditor.java](../src/main/java/de/neitzel/stalwartadminfx/ProfileEditor.java) · [BrowserLogin.java](../src/main/java/de/neitzel/stalwartadminfx/BrowserLogin.java) · [CredentialVault.java](../src/main/java/de/neitzel/stalwartadminfx/CredentialVault.java) · [ServerProfiles.java](../src/main/java/de/neitzel/stalwartadminfx/ServerProfiles.java) · [ProfileNavigation.java](../src/main/java/de/neitzel/stalwartadminfx/ProfileNavigation.java)

## Adressen, Inhaber und Beziehungen finden
<!-- doc: id=verzeichnis.design kind=implementation audience=developer -->
<!-- relates: DIR-01 DIR-02 -->

DirectoryLoad liest die erlaubten Quellen schrittweise. DirectoryIndex ordnet IDs, Namen und Adressen einem Leselauf zu. Das Detail zeigt Beziehungen im Kontext des jeweiligen Profils. Mehrere Editoren können gleichzeitig bestehen.

[DirectoryBrowser.java](../src/main/java/de/neitzel/stalwartadminfx/DirectoryBrowser.java) · [DirectoryDetails.java](../src/main/java/de/neitzel/stalwartadminfx/DirectoryDetails.java) · [DirectoryLocation.java](../src/main/java/de/neitzel/stalwartadminfx/DirectoryLocation.java) · [DirectoryWorkspace.java](../src/main/java/de/neitzel/stalwartadminfx/DirectoryWorkspace.java)

## Änderungen einzeln vergleichen und bestätigen
<!-- doc: id=bearbeitung.design kind=implementation audience=developer -->
<!-- relates: EDIT-01 EDIT-02 -->

DirectoryPlan verwaltet pro Änderung Ausgangswert, Vorschlag und beobachteten Zustand. Der Gateway liest das Zielfeld vor dem Patch und danach den Inhaber. Zwischen beiden Aufrufen kann ein weiterer Autor schreiben. Eine Gruppe von Zeilen ist keine Transaktion.

[DirectoryEditDialog.java](../src/main/java/de/neitzel/stalwartadminfx/DirectoryEditDialog.java) · [DirectoryEditGateway.java](../src/main/java/de/neitzel/stalwartadminfx/DirectoryEditGateway.java)

## Standarddomain wechseln
<!-- doc: id=standard.design kind=implementation audience=developer -->
<!-- relates: DEFAULT-01 DEFAULT-02 -->

DefaultDomainChange prüft den alten Wert und unmittelbar vor der Änderung die Berechtigung und das aktive Ziel. Die Rücklesung unterscheidet bestätigte Änderung, nachträglich festgestellte Übereinstimmung, abweichenden Stand und unbekannten Ausgang.

[DefaultDomainEditor.java](../src/main/java/de/neitzel/stalwartadminfx/DefaultDomainEditor.java) · [DefaultDomainBackend.java](../src/main/java/de/neitzel/stalwartadminfx/DefaultDomainBackend.java)

## Eine Domain-Löschung beurteilen
<!-- doc: id=loeschung.design kind=implementation audience=developer -->
<!-- relates: DELETE-01 DELETE-02 -->

Der Plan trennt Beziehungen, eigene Objekte und Blockierer. Der Ablauf bindet die Schritte an Profil, Identität und Domain. Die erneute Projektion bzw. der verfügbare Collection-State begrenzt das Zeitfenster für konkurrierende Änderungen. Die einzelnen Aufrufe bleiben getrennt.

[DeletionPlan.java](../src/main/java/de/neitzel/stalwartadminfx/DeletionPlan.java) · [DeletionWindows.java](../src/main/java/de/neitzel/stalwartadminfx/DeletionWindows.java) · [DeletionRegistry.java](../src/main/java/de/neitzel/stalwartadminfx/DeletionRegistry.java)

## DNS-Sollwerte und Zertifikate vergleichen
<!-- doc: id=einrichtung.design kind=implementation audience=developer -->
<!-- relates: ZONE-01 ZONE-02 -->

Die Sollwerte kommen aus `x:Domain.dnsZoneFile`. DomainZoneAudit wertet unter anderem MX und zusammengesetzte TXT-Inhalte aus. DKIM- und ACME-Informationen sind getrennte Registry-Lesungen. Der Assistent kontrolliert die Veröffentlichung am gewählten Messpunkt.

[DomainSetupWindow.java](../src/main/java/de/neitzel/stalwartadminfx/DomainSetupWindow.java) · [DnsCheck.java](../src/main/java/de/neitzel/stalwartadminfx/checks/protocol/DnsCheck.java) · [ListenerCheck.java](../src/main/java/de/neitzel/stalwartadminfx/checks/protocol/ListenerCheck.java)

## Einen Empfänger in der Zustellqueue untersuchen
<!-- doc: id=queue.design kind=implementation audience=developer -->
<!-- relates: QUEUE-01 QUEUE-02 -->

QueuePanel trennt die Abfrage der IDs vom Abruf der aktuellen Seite. Der Nachrichteneditor ist an Profil und Nachricht gebunden. Die Domain eines einzelnen Empfängers ist ein anderer Filter als die Ereignissuche nach Queue-ID.

[QueueLocation.java](../src/main/java/de/neitzel/stalwartadminfx/QueueLocation.java) · [QueueDocument.java](../src/main/java/de/neitzel/stalwartadminfx/QueueDocument.java) · [QueuePanel.java](../src/main/java/de/neitzel/stalwartadminfx/QueuePanel.java)

## Queue-Ereignisse und Messwerte korrelieren
<!-- doc: id=telemetrie.design kind=implementation audience=developer -->
<!-- relates: OBS-01 OBS-02 -->

Die Ansicht trennt Logs, Traces, Metriken und Live-Quellen. TelemetryInbox begrenzt die Übergabe an JavaFX. Der Verlauf im Fenster enthält höchstens 500 Zeilen. Ein externer Verlauf öffnet nur auf Anforderung.

[TelemetryPanel.java](../src/main/java/de/neitzel/stalwartadminfx/TelemetryPanel.java) · [TelemetryDocument.java](../src/main/java/de/neitzel/stalwartadminfx/TelemetryDocument.java) · [TelemetryGrid.java](../src/main/java/de/neitzel/stalwartadminfx/TelemetryGrid.java) · [TelemetryRows.java](../src/main/java/de/neitzel/stalwartadminfx/TelemetryRows.java)

## Messungen ausführen und Verlauf lesen
<!-- doc: id=pruefungen.design kind=implementation audience=developer -->
<!-- relates: CHECK-01 CHECK-02 -->

CheckEngine verwaltet unabhängige Ausführungen. CheckHistory schreibt technische Ergebnisse nach `checks/history.json`. Die Aufbewahrung gilt pro Profil, standardmäßig 30 Tage mit einem Bereich von 1 bis 3650 Tagen. Verkürzen kann bereits abgeschlossene Läufe sofort entfernen.

[OperationsView.java](../src/main/java/de/neitzel/stalwartadminfx/OperationsView.java) · [CheckPlan.java](../src/main/java/de/neitzel/stalwartadminfx/checks/CheckPlan.java) · [CheckRun.java](../src/main/java/de/neitzel/stalwartadminfx/checks/CheckRun.java) · [CheckSession.java](../src/main/java/de/neitzel/stalwartadminfx/CheckSession.java)

## DNS, Listener und Protokollstufen unterscheiden
<!-- doc: id=protokoll.design kind=implementation audience=developer -->
<!-- relates: WIRE-01 WIRE-02 -->

Die nicht geheimen Zielwerte stehen in `protocol-targets.json`. Der Plan setzt je nach Ziel Netzwerk-, Protokoll- und Zertifikatsstufen zusammen. Geschützte Messungen verwenden die passende Sitzungsidentität.

[ProtocolEditor.java](../src/main/java/de/neitzel/stalwartadminfx/ProtocolEditor.java) · [ProtocolTarget.java](../src/main/java/de/neitzel/stalwartadminfx/checks/protocol/ProtocolTarget.java) · [ProtocolTargets.java](../src/main/java/de/neitzel/stalwartadminfx/checks/protocol/ProtocolTargets.java) · [SessionProtocolChecks.java](../src/main/java/de/neitzel/stalwartadminfx/SessionProtocolChecks.java)

## Annahme und tatsächliche Zustellung trennen
<!-- doc: id=post.design kind=implementation audience=developer -->
<!-- relates: MAIL-01 MAIL-02 -->

DeliveryExchange führt Protokollzugriffe aus. MailChecks unterscheidet Eingang, verspäteten Eingang, Rückläufer und fehlende Beobachtbarkeit. Die Korrelation benötigt eine eindeutige Probe. Eine ähnlich betitelte Mail genügt nicht.

[MailEditor.java](../src/main/java/de/neitzel/stalwartadminfx/MailEditor.java) · [MailTarget.java](../src/main/java/de/neitzel/stalwartadminfx/checks/mail/MailTarget.java) · [MailTargets.java](../src/main/java/de/neitzel/stalwartadminfx/checks/mail/MailTargets.java) · [MailTransports.java](../src/main/java/de/neitzel/stalwartadminfx/checks/mail/MailTransports.java) · [Inbox.java](../src/main/java/de/neitzel/stalwartadminfx/checks/mail/Inbox.java)

## Prüfungen ohne Desktop betreiben
<!-- doc: id=runner.design kind=implementation audience=developer -->
<!-- relates: RUN-01 RUN-02 -->

ScheduledRunner reserviert Termine vor der Ausführung. Ein exklusiver Schreiber führt den Verlauf unter `runner/checks`. Wartungsfenster schließen den Beginn ein und das Ende aus. Benachrichtigungen und Prometheus-Export haben eigene Zustände.

[RunnerMain.java](../src/main/java/de/neitzel/stalwartadminfx/RunnerMain.java) · [RunnerConfig.java](../src/main/java/de/neitzel/stalwartadminfx/RunnerConfig.java) · [RunnerLedger.java](../src/main/java/de/neitzel/stalwartadminfx/RunnerLedger.java) · [RunnerExport.java](../src/main/java/de/neitzel/stalwartadminfx/RunnerExport.java) · [RunnerTargets.java](../src/main/java/de/neitzel/stalwartadminfx/RunnerTargets.java)
