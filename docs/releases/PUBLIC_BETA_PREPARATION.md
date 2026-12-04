# Vorbereitung der öffentlichen Beta

Dieses Dokument hält den ursprünglichen Stand fest. Aktuelle Paketnamen und
die Mod-ID stehen in der [Release-Anleitung](RELEASE_CI.md).

Ursprüngliches Vorbereitungspaket vom 5. November 2026, ergänzt am 6. November.
Der Nutzer hat inzwischen die öffentliche `1.0.0-beta.1` freigegeben und den
vollständigen Survival-Test in die öffentliche Beta-Phase verlegt. Der aktuelle
[Veröffentlichungsstand](BETA_1_0_0_PUBLICATION.md) ersetzt frühere Freigabesperren
und Versionsplatzhalter dieses Dokuments. Der Nutzer
hat **Titan Relics** mit dem Untertitel *Colossal ruins of a forgotten age*
gewählt. Die erste öffentliche Beta verwendet `1.0.0-beta.1`.

Der Nutzer hat das Repository in **Auda29/Titan-Relics** umbenannt und öffentlich
freigegeben. Die anschließende anonyme GitHub-Abfrage bestätigt `private: false`
und den weiterhin vorhandenen Alpha-5.0.5-Prerelease mit vier passenden JARs
und `SHA256SUMS.txt`. Spieleranleitung und Issue-Tracker sind öffentlich
zugänglich; zum Einreichen einer Fehlermeldung ist ein GitHub-Konto nötig.
Die aktiven Links und das lokale Git-Remote verwenden die neue Repository-URL.
Die frühere private Sichtbarkeit und HTTP-404-Beobachtung im ursprünglichen
[Prüfbericht](../testing/PUBLIC_BETA_PREPARATION_20261105.md) sind historisch.
Die öffentliche Repository-Freigabe veröffentlicht noch keinen Beta-Release.

## Gemeldete Plattformprojekte

Der Nutzer hat [Modrinth](https://modrinth.com/project/titan-relics) und die
[CurseForge-Vorschau](https://www.curseforge.com/minecraft/mc-mods/titan-relics/preview)
als Projektadressen mitgeteilt. Beim anonymen Abruf meldet Modrinth "Project not
found", CurseForge zeigt eine 404-Seite. Ohne die angemeldete Autorensitzung
sind tatsächliche Anlage, Eigentümer, gespeicherte Felder und Moderationsstatus
nicht unabhängig geprüft. Keine Ablehnung oder Löschung wird daraus abgeleitet.
Die vorhandenen Seitenentwürfe bleiben der Sollstand zum Abgleich im Dashboard.
Die Links sind noch keine verifizierten öffentlichen Beta-Downloadziele.

Nachtrag 6. November: Beide Tokens und Projekt-IDs sind eingerichtet. Nach
Nutzerauftrag ist Modrinth nun mit Beschreibung, MIT, Credits, Kategorien, Links
und dem Koloss-Icon aus der eigenen Shader-Aufnahme konfiguriert. Die drei
V3-Shaderbilder dienen auf Nutzerwunsch als vorläufige Galerie, die Flussansicht
als Titelbild. Der API-Rückvergleich
bestätigt die Werte und weiterhin `draft` mit null Versionen. Die frühere
unbekannte Lizenz ist korrigiert. CurseForge hat einen vorbereiteten Seitenentwurf
und ein nutzbares Icon; die dokumentierte Autoren-API kann die Projektseite nicht
allgemein bearbeiten. Der Dashboard-Abgleich bleibt dort nötig.

Die Source-Kandidatenversion `0.1.0-beta.1`, Anzeigenamen und Release-Notizen sind
vorbereitet. Das neue [Uploadwerkzeug und der manuelle Workflow](../technical/PLATFORM_PUBLICATION.md)
planen standardmäßig nur und benötigen für Uploads eine explizite Freigabe des
genauen Tags. Offene Survival-Marker in den Notizen verhindern den Upload.
Es wurde kein Beta-Tag angelegt und nichts hochgeladen oder zur Prüfung eingereicht.

## Vorbereitete Unterlagen

- [README](../../README.md), [Installation und Support](../players/INSTALLATION.md),
  [kurze Spieleranleitung](../players/PLAYER_GUIDE.md) und
  [GitHub-Fehlerformular](../../.github/ISSUE_TEMPLATE/bug_report.yml).
- [Modrinth-Projektseite und Einstellungen](MODRINTH_DRAFT.md).
- [CurseForge-Projektseite und Einstellungen](CURSEFORGE_DRAFT.md).
- [Release-Notizen als Vorlage](BETA_RELEASE_TEMPLATE.md).
- [Namensvorschläge und Kollisionsprüfung](../project/NAMING.md).
- [Öffentliche Credits mit den ursprünglichen Inspirationsquellen](../../CREDITS.md).
- [Prüfung des gesamten Vorbereitungspakets](../testing/PUBLIC_BETA_PREPARATION_20261105.md).

Die öffentlichen Texte sind Englisch, entsprechend dem bisherigen README und
den Plattformvorgaben. Der Dokumentationsindex verlinkt die Spielerunterlagen.
Das frühere README bleibt als [historische Momentaufnahme](../project/README_HISTORY_20261105.md)
erhalten. Alte Profile-READMEs sind weiter historische Build-Dokumentation;
die neue Installationstabelle ist der Einstieg für Spieler.

## Gemeinsame Dateizuordnung

`VERSION` ist in dieser Tabelle ein Platzhalter für die später ausdrücklich
gewählte Version, kein vorhandener Download. Jede Zeile ist eine eigene
Plattform-Datei beziehungsweise Modrinth-Version mit genau einem Spiel-/Loaderziel.

| Dateiname | Minecraft | Loader | Java | Pflichtabhängigkeiten |
|---|---|---|---|---|
| `relics-VERSION+mc1.21.1.jar` | 1.21.1 | Fabric | 21 | Fabric API 0.116.17+1.21.1; Lithostitched 1.8.0 Fabric 21.1 |
| `relics-VERSION+mc26.2.jar` | 26.2 | Fabric | 25 | Fabric API 0.161.0+26.2; Lithostitched 1.8.0 Fabric 26.2 |
| `relics-VERSION+mc1.21.1-neoforge.jar` | 1.21.1 | NeoForge | 21 | Lithostitched 1.8.0 NeoForge 21.1 |
| `relics-VERSION+mc26.2-neoforge.jar` | 26.2 | NeoForge | 25 | Lithostitched 1.8.0 NeoForge 26.2 |

Die Loader-Baselines stehen in der [Installationstabelle](../players/INSTALLATION.md).
Auf beiden Seiten Client und Server angeben. Mod Menu nur als optional für
Fabric behandeln. DH, Voxy, Shader, Seasons und Terrainmods sind keine
Pflichtabhängigkeiten. Kein Fabric-API-Eintrag auf NeoForge-Dateien.
Keine Quilt-/Forge- oder zusätzlichen Spielversions-Tags aus Ähnlichkeit ableiten.

## Bilder und Herkunft

Vier Originalbilder wurden für diese Vorbereitung erneut angesehen. Sie sind
1280 × 720 große Clientaufnahmen der aktuellen 26.2-Modelle. Für eine technische
Vorschau eignen sie sich mit den unten angegebenen Bildunterschriften.
Keines ist als natürlich entdeckte Survival-Szene freigegeben.

| Original | Vorgeschlagene englische Bildunterschrift | Auswahl |
|---|---|---|
| [Großer Koloss](../testing/images/beta-renderer-20261104/fabric-26.2/01-colossus-whole-model-front-operator-marker-replacements.png) | Large Colossus, placed in a renderer test scene. | Modellvorschau; sichtbare Chunkgrenzen, kein Titelbild |
| [Obelisk](../testing/images/beta-renderer-20261104/fabric-26.2/06-obelisk-whole-model-front-operator-marker-replacements.png) | Weathered Obelisk, placed for model inspection. | Modellvorschau; sichtbarer Testausschnitt |
| [Weltenbaum](../testing/images/beta-renderer-20261104/fabric-26.2/14-world-tree-whole-model-front-operator-marker-replacements.png) | World Tree and exposed roots in a renderer test scene. | Technischer Anhang; freigelegter Boden eignet sich nicht als Werbeaufnahme |
| [Turmruine](../testing/images/beta-renderer-20261104/fabric-26.2/18-ruined-tower-whole-model-front-operator-marker-replacements.png) | Ruined Tower exterior, placed for model inspection. | Beste der vier Außenansichten für eine gekennzeichnete Vorschau |

Auf Nutzerwunsch werden vorerst die drei vorhandenen Shader-Aufnahmen vom
1. Oktober 2026 verwendet. Die Flussansicht ist das Titelbild und die Grundlage
des zugeschnittenen Koloss-Icons. Das README und beide Plattformbeschreibungen
enthalten die Flussansicht mit dem Hinweis auf den älteren Modellstand.
Modrinth hat außerdem alle drei Originale in der Galerie, mit der Flussansicht
als ausgewähltem Bild. Für CurseForge sind dieselben Dateien und Bildunterschriften
zum Dashboard-Upload vorbereitet. Quellen und Zuschnitt stehen in den
[Branding-Unterlagen](../../assets/branding/README.md).

Vor der endgültigen Projektseite Titelaufnahme und wenige Außenansichten in
natürlich generierten Standorten des finalen Kandidaten aufnehmen. Keine
Innenraum-/Belohnungsübersicht als Titelbild verwenden. Das alte
[V3-Shaderalbum](../../relics/colossus/demo/README.md) ist historische Kunst und
kein Beleg der heutigen Modelle. Bilddateien nicht heimlich als neu ausgeben.

Ein 400 × 400 großes Koloss-Icon aus der Flussaufnahme ist vorbereitet und
ersetzt das frühere Obelisk-Symbol. Der Nutzer liefert später weitere Bilder;
dann auch das vorläufige Icon auf den aktuellen Modellstand bringen.
Die reproduzierbare Blender-/Voxel-Pipeline ist in
[BLENDER_WORKFLOW.md](../technical/BLENDER_WORKFLOW.md) dokumentiert. Das allein
beweist weder menschliche Urheberschaft aller Quellen noch Plattformzulässigkeit.

## Modrinth-Regeln vor einer Einreichung klären

Die am 5. November gelesenen [Modrinth-Regeln](https://modrinth.com/legal/rules),
Stand der Seite 13. August 2026, verlangen eine KI-Kennzeichnung auch bei
KI-gestützten Seitenbeschreibungen. Diese Entwürfe wurden mit Codex erstellt;
dieser Kennzeichnungsfall liegt hier konkret vor. Die Regeln schließen zudem
überwiegend KI-erstellte Projekte und KI-erstellte oder daraus abgeleitete
Seitenbilder aus. Eine Kennzeichnung allein hebt diese Ausschlüsse nicht auf.

Die Herkunft des Produktionscodes, der Strukturentwürfe, Generatorskripte und
Itemgrafiken muss vor einer Einreichung nachvollziehbar erfasst und anhand der
Regeln beurteilt werden. Ein Screenshot ist keine automatische Ausnahme für
die Herkunft der dargestellten Assets. Der Umfang dieser Herkunftsprüfung ist
mit den vorliegenden Dateien nicht abschließend belegt. Daher keine Zusage,
dass Modrinth diesen Stand akzeptiert. Falls die Einordnung unklar bleibt,
vor einer Einreichung beim Plattform-Support klären. Es wurde niemand kontaktiert.

Die Prüfung ist eine konkrete offene Plattformbedingung. Sie ist kein Anlass,
KI-Beteiligung zu verschweigen oder das Projekt durch bloße Umbenennung anders
einzureichen. Die [CurseForge-Moderationsregeln](https://support.curseforge.com/support/solutions/articles/9000197279-moderation-policies),
Stand 22. Oktober 2026, verlangen eigene klare Inhalts-/Versionsangaben und
eine sichtbare Kennzeichnung potenziell irreführender KI-veränderter
Vorschaubilder. Sie sind gesondert zu prüfen; eine automatische Übertragung
der Modrinth-Regeln wird nicht behauptet. Hier wurden keine neuen Bilder generiert.

## Entscheidungen zur Freigabe

Festgelegte Entscheidungen und noch offene Freigabepunkte:

- Der Name und Untertitel sind gewählt. Der Nutzer hat für beide Plattformen
  Projektlinks mit `titan-relics` gemeldet. Projektinhaber, gespeicherte Angaben
  und öffentliche Erreichbarkeit nach Freigabe noch bestätigen; die Linkmeldung
  ersetzt keine allgemeine Namenskollisionsprüfung.
- Der Nutzer hat MIT als Projektlizenz festgelegt. Die [Lizenzdatei](../../LICENSE)
  und Produktionsmetadaten sind angepasst. Eigene Projektbeiträge werden im
  Umfang der vorhandenen Rechte unter MIT angeboten; fremde Referenzwerke
  werden nicht mitlizenziert. Bereits veröffentlichte JARs bleiben unverändert.
- Bei der Rechte-/Herkunftsprüfung die dokumentierten visuellen Vorlagen von
  The Archive In Between und Josh White berücksichtigen. Die Credits nennen
  diese Quellen; eine Erlaubnis oder Freigabe der Urheber ist damit nicht belegt.
  Eine eigene Lizenz darf keine Rechte an deren Werken versprechen.
- Modpack-Nutzung, Änderungen und Weiterverteilung sind unter MIT erlaubt,
  einschließlich kommerzieller Nutzung, mit Erhalt des Copyright-/Lizenzhinweises.
  Eine Einzelanfrage ist nicht nötig. Plattform-Verteilungseinstellungen sind vor
  dem Upload passend zu setzen. Modrinth behandelt Modpack-Berechtigungen nach den
  [veröffentlichten Berechtigungsregeln](https://support.modrinth.com/en/articles/8797527-obtaining-modpack-permissions).
- Plattformzulässigkeit/Herkunft, finales Icon und natürliche Titelbilder.
- Ergebnis des vollständigen Survival-Tests, letzte Fixes, Versionsnummer und
  ausdrückliche öffentliche Beta-Freigabe.

## Ablauf nach den Entscheidungen

1. Gewählte Angaben in beiden Seitenentwürfen, README, Metadaten und
   Release-Notizen konsistent einsetzen. Den internen Mod-ID-/Save-Namensraum
   `relics` erhalten; ein Anzeigename verlangt keine Datenmigration.
2. Die endgültige Quellrevision und alle vier Kandidaten mit SHA-256 binden.
   Bei Code-/Assetänderungen die betroffenen Prüfungen erneut durchführen;
   bisherige November-Belege gelten nur für ihre dort genannten Artefakte.
3. Die [bestehende Release-CI](RELEASE_CI.md) kann mit manuellem Dispatch
   bauen/testen, ohne zu veröffentlichen. Ein Tag-Push löst dagegen die
   GitHub-Veröffentlichung aus und gehört erst hinter die ausdrückliche Freigabe.
4. Die gemeldeten Projekte im Autorendashboard bestätigen und anhand der
   Entwürfe vervollständigen; nach Plattformprüfung je vier
   korrekte Dateien mit Release-Typ **Beta** vorbereiten. Aktuelle Spielversionstags
   und passende Abhängigkeitsdateien in jedem Portal prüfen. Falls ein Ziel fehlt,
   nicht ersatzweise eine andere Spielversion markieren.
5. Vor der tatsächlichen Freigabe Name/Lizenz/Modpack-Regeln, öffentliche
   Dokumentationslinks, Dateimetadaten und Sichtbarkeit prüfen. Keine
   Test-/Source-JARs oder Abhängigkeiten als Spielerdateien hochladen.
6. Nach Veröffentlichung alle vier JARs von jeder genutzten Plattform wieder
   herunterladen, SHA-256 gegen das freigegebene Bundle vergleichen und
   Spiel-/Loaderzuordnung, Abhängigkeiten und Downloadverfügbarkeit protokollieren.
   Erst dann Beta-Downloadlinks in README und Index einsetzen.

Die Upload-Automation ist implementiert, aber nicht zur Veröffentlichung ausgeführt.
Die Projekte wurden vom Nutzer angelegt; Modrinth wurde anschließend per API
konfiguriert. Zugangsdaten bleiben außerhalb des Repositorys beziehungsweise in
GitHub Secrets.
Die endgültige Downloadprüfung kann erst an
den tatsächlich veröffentlichten Dateien stattfinden und bleibt Roadmap-Punkt 6.
