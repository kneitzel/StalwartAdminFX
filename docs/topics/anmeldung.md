# Serverprofil und Identität prüfen

[Produkthandbuch](../README.md) · [Arbeitsplatz und Notizen wiederherstellen](arbeitsplatz.md) · [Adressen, Inhaber und Beziehungen finden](verzeichnis.md)

## Bedienung
<!-- doc: id=anmeldung.use kind=task audience=user -->
<!-- relates: AUTH-01 AUTH-02 -->

Legen Sie über **Neues Profil** eine eindeutig bezeichnete Umgebung mit dem HTTPS-Ursprung an. Wählen Sie API-Key oder OAuth. Für OAuth die [Clientregistrierung](../../README.md#serverprofile-und-anmeldung) prüfen und die Anmeldung im Systembrowser abschließen.

Öffnen Sie **Zugriff prüfen**, bevor Sie einen Server ändern. Kontrollieren Sie Konto und Profil auch bei identischen Domainnamen. Eine gesperrte Ansicht kann auf fehlende Bereichsrechte zurückgehen.

## Functional specification

| ID | Ausgangslage und Handlung | Ergebnis |
| --- | --- | --- |
| AUTH-01 | Eine alte Anfrage endet nach dem Profilwechsel | Die frühere Antwort bestückt auch bei gleicher Konto-ID nicht die neue Sitzung. |
| AUTH-02 | Ein OAuth-Token wird bei Erneuerung ersetzt | Die nächste Erneuerung verwendet den rotierten Wert. |

## Umsetzung
<!-- doc: id=anmeldung.design kind=implementation audience=developer -->
<!-- relates: AUTH-01 AUTH-02 -->

ProfileSessions ordnet asynchrone Antworten der aktiven Sitzung zu. Der Browser-Callback gehört zu einem Anmeldeversuch. Profilmetadaten stehen in `profiles.json`. Der Betriebssystem-Schlüsselbund wird nur bei ausdrücklicher Auswahl verwendet.

[ProfileEditor.java](../../src/main/java/de/neitzel/stalwartadminfx/ProfileEditor.java) · [BrowserLogin.java](../../src/main/java/de/neitzel/stalwartadminfx/BrowserLogin.java) · [CredentialVault.java](../../src/main/java/de/neitzel/stalwartadminfx/CredentialVault.java) · [ServerProfiles.java](../../src/main/java/de/neitzel/stalwartadminfx/ServerProfiles.java) · [ProfileNavigation.java](../../src/main/java/de/neitzel/stalwartadminfx/ProfileNavigation.java)

## Betrieb
<!-- doc: id=anmeldung.run kind=troubleshooting audience=operator -->
<!-- relates: AUTH-01 AUTH-02 -->

Nach einem Wechsel alte Tabs erst nach erneuter Rechteprüfung benutzen. Bei fehlender Erneuerung die Gültigkeit und das ausgewählte Anmeldeverfahren prüfen. Keine Token in Notizen oder Diagnoseauszüge übernehmen.

## Verification by rule

| Regel | Code | Nachweis und Grenzen |
| --- | --- | --- |
| AUTH-01 | [ProfileSessions.java](../../src/main/java/de/neitzel/stalwartadminfx/ProfileSessions.java#L370) | [ProfileSessionsTest.java](../../src/test/java/de/neitzel/stalwartadminfx/ProfileSessionsTest.java#L328) · Der Test verzögert die Antwort und prüft das aktuelle Konto samt Rechten. |
| AUTH-02 | [ProfileSessions.java](../../src/main/java/de/neitzel/stalwartadminfx/ProfileSessions.java#L330) | [ProfileSessionsTest.java](../../src/test/java/de/neitzel/stalwartadminfx/ProfileSessionsTest.java#L149) · Die lokale Gegenstelle prüft den gesendeten Wert und den ursprünglichen Verifier. |

[Produkthandbuch](../README.md)
