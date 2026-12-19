# Annahme und tatsächliche Zustellung trennen

[Produkthandbuch](../README.md) · [DNS, Listener und Protokollstufen unterscheiden](protokoll.md) · [Prüfungen ohne Desktop betreiben](runner.md)

## Bedienung
<!-- doc: id=post.use kind=task audience=user -->
<!-- relates: MAIL-01 MAIL-02 -->

Legen Sie unter **E-Mail-Zustellprobe** ausschließlich einen freigegebenen Absender und Empfänger an. Verifizieren Sie vor dem Start den Weg und den Messpunkt. Die Probe versendet eine echte Nachricht. Lesen Sie Anmeldung, Annahme und Zielnachweis separat.

Wählen Sie von einem betroffenen Empfänger **Passendes Prüfprofil öffnen** für dessen Domain. Zur Untersuchung einer einzelnen Queue-ID dienen die zugehörigen Ereignisse.

## Functional specification

| ID | Ausgangslage und Handlung | Ergebnis |
| --- | --- | --- |
| MAIL-01 | Die letzte Bestätigung des Versands geht verloren | Es bleibt bei einem Versand ohne automatische Bereinigung oder erneuten Versuch. |
| MAIL-02 | Das Empfängerkonto ist nicht lesbar | Der Lauf meldet fehlende Messbarkeit. Eine nachgewiesene späte Zustellung erhält eine Warnung. |

## Umsetzung
<!-- doc: id=post.design kind=implementation audience=developer -->
<!-- relates: MAIL-01 MAIL-02 -->

DeliveryExchange führt Protokollzugriffe aus. MailChecks unterscheidet Eingang, verspäteten Eingang, Rückläufer und fehlende Beobachtbarkeit. Die Korrelation benötigt eine eindeutige Probe. Eine ähnlich betitelte Mail genügt nicht.

[MailEditor.java](../../src/main/java/de/neitzel/stalwartadminfx/MailEditor.java) · [MailTarget.java](../../src/main/java/de/neitzel/stalwartadminfx/checks/mail/MailTarget.java) · [MailTargets.java](../../src/main/java/de/neitzel/stalwartadminfx/checks/mail/MailTargets.java) · [MailTransports.java](../../src/main/java/de/neitzel/stalwartadminfx/checks/mail/MailTransports.java) · [Inbox.java](../../src/main/java/de/neitzel/stalwartadminfx/checks/mail/Inbox.java)

## Betrieb
<!-- doc: id=post.run kind=troubleshooting audience=operator -->
<!-- relates: MAIL-01 MAIL-02 -->

Nach verlorener Bestätigung den Zielzustand untersuchen. Vermeiden Sie eine zweite Sendung allein wegen der fehlenden Antwort. Bei nicht lesbarem Ziel zuerst das Prüfkontorecht klären. Nur kontrollierte Postfächer für die [Live-Abnahme](../../README.md#eine-e-mail-zustellung-nachweisen) verwenden.

## Verification by rule

| Regel | Code | Nachweis und Grenzen |
| --- | --- | --- |
| MAIL-01 | [DeliveryExchange.java](../../src/main/java/de/neitzel/stalwartadminfx/checks/mail/DeliveryExchange.java#L188) | [MailDeliveryTest.java](../../src/test/java/de/neitzel/stalwartadminfx/checks/mail/MailDeliveryTest.java#L25) · Der Test zählt Sendungen und prüft die ausgebliebene Bereinigung. |
| MAIL-02 | [MailChecks.java](../../src/main/java/de/neitzel/stalwartadminfx/checks/mail/MailChecks.java#L228) | [MailDeliveryTest.java](../../src/test/java/de/neitzel/stalwartadminfx/checks/mail/MailDeliveryTest.java#L58) · Der Test vergleicht die getrennten Befunde für späte, fehlende und nicht beobachtbare Nachrichten. |

[Produkthandbuch](../README.md)
