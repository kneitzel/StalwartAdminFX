# StalwartAdminFX · Benutzerhandbuch

[Betrieb und Fehlerbehebung](OPERATIONS.md) · [Entwicklung](DEVELOPMENT.md) · [Spezifikation](SPECIFICATION.md) · [Prüfbewertung](VERIFICATION.md) · [Übersicht](README.md)

Folgen Sie dem Ablauf oder wählen Sie eine einzelne Aufgabe. Die Kapitel nennen jeweils die benötigten Voraussetzungen und das erwartete Ergebnis.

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
<!-- doc: id=arbeitsplatz.use kind=task audience=user -->
<!-- relates: DESK-01 DESK-02 -->

Öffnen Sie Notizen zu Domain und Queue. Teilen Sie am Tabkopf mit **Umschalt+F10** die Gruppe. Ein Stern zeigt ungesicherte Eingaben an. Beim Schließen können Sie speichern, verwerfen oder am Entwurf weiterarbeiten.

Wechseln Sie Sprache oder Farbschema und speichern Sie das Layout. Prüfen Sie beim nächsten Start zuerst das aktive Profil, bevor Sie einen wiederhergestellten Tab verwenden.

## Serverprofil und Identität prüfen
<!-- doc: id=anmeldung.use kind=task audience=user -->
<!-- relates: AUTH-01 AUTH-02 -->

Legen Sie über **Neues Profil** eine eindeutig bezeichnete Umgebung mit dem HTTPS-Ursprung an. Wählen Sie API-Key oder OAuth. Für OAuth die [Clientregistrierung](../README.md#serverprofile-und-anmeldung) prüfen und die Anmeldung im Systembrowser abschließen.

Öffnen Sie **Zugriff prüfen**, bevor Sie einen Server ändern. Kontrollieren Sie Konto und Profil auch bei identischen Domainnamen. Eine gesperrte Ansicht kann auf fehlende Bereichsrechte zurückgehen.

## Adressen, Inhaber und Beziehungen finden
<!-- doc: id=verzeichnis.use kind=task audience=user -->
<!-- relates: DIR-01 DIR-02 -->

Fokussieren Sie die Suche mit Strg+K oder ⌘K. Filtern Sie nach Typ und öffnen Sie einen Treffer mit Eingabe. Vergleichen Sie Profil, Objekt und Inhaber im Inspektor. Über einen eindeutig aufgelösten Pfeil gelangen Sie zum Ziel.

Bei einem Alias zuerst den gespeicherten Empfängertext prüfen. Ein unbekanntes oder mehrdeutiges Ziel bleibt ohne Verknüpfung. Bei **Unvollständig** die angegebene Quelle und die Leserechte prüfen.

## Änderungen einzeln vergleichen und bestätigen
<!-- doc: id=bearbeitung.use kind=task audience=user -->
<!-- relates: EDIT-01 EDIT-02 -->

Wählen Sie **Verzeichnisobjekt anlegen** oder **Verzeichnisobjekt bearbeiten**. Prüfen Sie Inhaber, Feld und Änderung im Vergleich. Wählen Sie **Änderungen bestätigen und anwenden** erst nach Prüfung aller Zeilen.

Nach einem Teilfehler lesen Sie jede Zeile separat. Bereits verifizierte Änderungen bleiben wirksam. Verwenden Sie **Erneut vergleichen (nur lesen)** für die verbleibenden Unterschiede.

## Standarddomain wechseln
<!-- doc: id=standard.use kind=task audience=user -->
<!-- relates: DEFAULT-01 DEFAULT-02 -->

Öffnen Sie **Servereinstellungen**. Lesen Sie die jetzige Standarddomain und wählen Sie eine aktivierte Zieldomain. Prüfen Sie den angezeigten Wechsel. Bestätigen Sie den Vorschlag. Lesen Sie die Einstellung bei der Kontrolle erneut.

## Eine Domain-Löschung beurteilen
<!-- doc: id=loeschung.use kind=task audience=user -->
<!-- relates: DELETE-01 DELETE-02 -->

Öffnen Sie **Domain-Löschung prüfen**. Lesen Sie für jede Zeile die beabsichtigte Wirkung und die Ziel-ID. Ein Fremdalias oder eine Mitgliedschaft betrifft eine Beziehung. Bei eigenen Objekten kann der gesamte Eintrag entfallen.

Beenden Sie die Prüfung vor dem Ausführen, wenn die Auswirkungen unklar sind. Nach Freigabe müssen die ausgewählten Schritte und die zuletzt angeordnete Domain einzeln kontrolliert werden.

## DNS-Sollwerte und Zertifikate vergleichen
<!-- doc: id=einrichtung.use kind=task audience=user -->
<!-- relates: ZONE-01 ZONE-02 -->

Öffnen Sie im Domaineditor **Domain-Einrichtung**. Vergleichen Sie Sollwert, Resolver, Messzeit und Antwort. Wiederholen Sie nach einer DNS-Änderung den einzelnen Schritt. Wenn Stalwart neue Vorgaben hat, wählen Sie **Sollwerte und Registry neu lesen**.

Für den Zertifikatsschritt einen impliziten TLS-Dienst mit Port und Referenznamen wählen. Eine Ziel-IP steuert die Verbindung. Der Name bleibt die Grundlage für SNI und Identitätsvergleich.

## Einen Empfänger in der Zustellqueue untersuchen
<!-- doc: id=queue.use kind=task audience=user -->
<!-- relates: QUEUE-01 QUEUE-02 -->

Öffnen Sie **Warteschlange** und suchen Sie einen Teil der Empfängeradresse. Öffnen Sie die Nachricht über Eingabe. Kontrollieren Sie für jeden Empfänger den letzten Status und die Antwort. Über **Empfängerdomain öffnen** gelangen Sie zum Eintrag oder zur gefilterten Suche.

Prüfen Sie bei einem Fehler die Rechte `sysQueuedMessageQuery` und `sysQueuedMessageGet` getrennt. Das Öffnen einer bekannten ID benötigt nur das Leserecht für das Objekt.

## Queue-Ereignisse und Messwerte korrelieren
<!-- doc: id=telemetrie.use kind=task audience=user -->
<!-- relates: OBS-01 OBS-02 -->

Wählen Sie im Nachrichteneditor **Zugehörige Ereignisse** oder öffnen Sie **Fenster → Passive Betriebsansicht**. Stellen Sie Zeitfenster und Quelle ein. Vergleichen Sie den Knoten mit dem Profilendpunkt. Ein Loadbalancer kann mehrere Knoten verdecken.

Trennen Sie Messzeit und Abrufzeit. Bei angehaltenem Stream markieren Sie die Unterbrechung in Ihrer Auswertung. **Abrufen / neu verbinden** beginnt ein neues Abonnement.

## Messungen ausführen und Verlauf lesen
<!-- doc: id=pruefungen.use kind=task audience=user -->
<!-- relates: CHECK-01 CHECK-02 -->

Wählen Sie im Fenster **Betrieb** das Prüfprofil. Starten Sie eine Prüfung. Lesen Sie im Verlauf den Messpunkt und die letzte erfolgreiche Phase vor dem Fehler. Kontrollieren Sie die Aufbewahrung, bevor Sie sie verkürzen.

Das Standardprofil prüft den Arbeitsplatz. Für ein Serverprotokoll oder eine Zustellung benötigen Sie ein eigenes Ziel. Eine fehlende Messung ist kein Beleg für einen ausgefallenen Server.

## DNS, Listener und Protokollstufen unterscheiden
<!-- doc: id=protokoll.use kind=task audience=user -->
<!-- relates: WIRE-01 WIRE-02 -->

Fügen Sie unter **Betrieb** ein Prüfziel hinzu. Geben Sie einen aussagekräftigen Namen und den vorgesehenen Messpunkt an. Prüfen Sie bei DNS die Resolverauswahl, bei TLS den Referenznamen und bei SMTP die erwartete Begrüßung.

Bei einem offenen Port und falscher Protokollantwort kontrollieren Sie zunächst Dienst und Portzuordnung. Eine erfolgreiche Verbindung allein bestätigt keine funktionierende Anwendung.

## Annahme und tatsächliche Zustellung trennen
<!-- doc: id=post.use kind=task audience=user -->
<!-- relates: MAIL-01 MAIL-02 -->

Legen Sie unter **E-Mail-Zustellprobe** ausschließlich einen freigegebenen Absender und Empfänger an. Verifizieren Sie vor dem Start den Weg und den Messpunkt. Die Probe versendet eine echte Nachricht. Lesen Sie Anmeldung, Annahme und Zielnachweis separat.

Wählen Sie von einem betroffenen Empfänger **Passendes Prüfprofil öffnen** für dessen Domain. Zur Untersuchung einer einzelnen Queue-ID dienen die zugehörigen Ereignisse.

## Prüfungen ohne Desktop betreiben
<!-- doc: id=runner.use kind=task audience=user -->
<!-- relates: RUN-01 RUN-02 -->

Legen Sie die Runner-JAR und `runner-lib` nebeneinander ab. Ordnen Sie in `runner.json` die dauerhafte Ziel-UUID, den Messpunkt und den Zeitplan zu. Beginnen Sie mit einem unkritischen Testziel. Nutzen Sie **once** für einen externen Timer oder **daemon** für Dauerbetrieb.

Prüfen Sie den Herzschlag unabhängig mit **status**. Code 0 bedeutet aktuell, 2 fehlend oder abgelaufen und 1 einen Konfigurations- oder Speicherfehler. Ein aktueller Herzschlag sagt nichts über den Erfolg einzelner Ziele aus.
