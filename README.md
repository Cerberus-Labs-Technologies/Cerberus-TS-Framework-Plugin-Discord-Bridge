# Cerberus Discord ↔ TeamSpeak Voice Bridge

Ein Cerberus-Plugin mit einem Discord-Bot und einem **separaten echten TeamSpeak-Client**. Teilnehmer der beiden konfigurierten Sprachkanäle hören einander. Das Plugin nutzt die vorhandene `VoiceService`-/`ts3j`-API des Frameworks; die Query-Verbindung transportiert keinen Ton.

**Stand 7. Dezember 2026:** Implementierung und lokale Tests sind vorhanden. Ein echter Hörtest mit Discord-DAVE und TS3/TS6 ist noch offen, weil Discord-Bot-Zugang, Testkanäle und Testfreigabe fehlen. Die Prüfung im Browser verwendet ausdrücklich simulierte Voice-Endpunkte. Keine erfolgreiche Live-Validierung wird behauptet.

## Bauen und installieren

Voraussetzungen: JDK 21, Netzwerk für den ersten Gradle-Build, aktuelles [Cerberus TS Framework](https://github.com/Cerberus-Labs-Technologies/Cerberus-TS-Framework) mit `ts3j`-Voice-Provider und Webinterface. Die Compile-only-API ist unveränderlich auf `2.0.0-6be3006` festgelegt. Die verwendeten Methoden sind auch am geprüften Framework-Commit `fe7a50c72dbf287b692913acd5f23211cc4da53e` vorhanden. Audio bleibt mit dieser API kompatibel. Für die Sprecheranzeige in beiden Kanälen ist zusätzlich die unten beschriebene Framework-Erweiterung erforderlich.

```sh
./gradlew clean build verifyIdeSources --console=plain --no-daemon
```

Windows: `gradlew.bat` verwenden. Ergebnis: `build/libs/discord-bridge-1.1.0.jar`.

Die JAR enthält JDA, DAVE und deren private Laufzeitabhängigkeiten. Framework, Kotlin, Jackson, SLF4J und Concentus stellt Cerberus bereit. Unterstützte mitgelieferte DAVE-Natives: Linux glibc x86_64/aarch64, macOS Universal, Windows x86_64. Lokal geprüft wurde macOS arm64; die anderen Plattformen müssen auf dem jeweiligen Zielsystem geprüft werden. Linux x86_64 benötigt mindestens glibc 2.28, Linux aarch64 glibc 2.35. Alpine/musl wird von diesem Paket nicht unterstützt. Kein FFmpeg, Lavalink oder Node.js für den Plugin-Betrieb nötig.

Im Framework-Webinterface **Plugins → Plugin hinzufügen** öffnen, JAR hochladen und aktivieren. Danach die Plugin-Seite **Discord-Sprachbrücke** öffnen. Standardmäßig wird **keine Voice-Verbindung** aufgebaut. Ein produktiver Framework-Neustart ist für Upload/Aktivierung über die vorhandene Plugin-Verwaltung nicht erforderlich.

## Discord-App und IDs

1. Im [Discord Developer Portal](https://discord.com/developers/applications) eine Application erstellen und unter **Bot** einen Bot anlegen bzw. **Reset Token** verwenden. Der angezeigte **Bot-Token** ist das benötigte Secret; weder Client Secret noch Public Key verwenden.
2. Unter **OAuth2 → URL Generator** den Scope `bot` und die Rechte **View Channels**, **Connect**, **Speak**, für die Sprecheranzeige zusätzlich **Change Nickname** (Nickname ändern) auswählen. Das entspricht dem Permissions-Wert `70255616` einschließlich Sprecheranzeige (nur Audio: `3146752`). Den erzeugten Link selbst öffnen und den Bot dem gewünschten Server hinzufügen. Keine Administratorrechte nötig.
3. In den Channel-Overrides sicherstellen, dass der Bot diese drei Rechte auch im Zielchannel hat. Der Channel muss Platz haben und ein normaler Sprachkanal sein; Stage-Kanäle sind nicht unterstützt. Keine privilegierten Intents und kein Message Content Intent nötig; der Code verwendet `GUILD_VOICE_STATES` und sendet keine Chatnachrichten.
4. In Discord **Einstellungen → Erweitert → Entwicklermodus** aktivieren; je nach Client steht der Punkt unter „Entwickler“. Rechtsklick auf das Serversymbol → **Server-ID kopieren**: das ist `guildId`. Rechtsklick auf den **Sprachkanal** → **Kanal-ID kopieren**: das ist `discordChannelId`. Die Application-ID ist keine Guild-ID.
5. Beide IDs in der Plugin-Seite eintragen. Den Token über eine der unten beschriebenen sicheren Möglichkeiten setzen.

Offizielle Anleitung zum Kopieren der IDs: [Discord-Hilfe](https://support.discord.com/hc/de/articles/206346498-Wo-kann-ich-meine-Benutzer-Server-Nachrichten-ID-finden).

Discord erfordert seit März 2026 DAVE für normale Voice-Calls. Eine alte Voice-Library ohne DAVE reicht nicht. Hier werden **JDA 6.7.0** und **libdave-jvm JNI `181fdecfa`** mit `LDJDADaveSessionFactory` eingesetzt. JDA übernimmt Voice-Gateway, Transportverschlüsselung, MLS-Übergänge und DAVE-Ver-/Entschlüsselung; danach verarbeitet die Brücke die entschlüsselten Opus-Frames. Keine unverschlüsselte Ausweichimplementierung.

## TeamSpeak einrichten

- TS-Host und **Voice-/UDP-Port** eintragen, beispielsweise 9987. Nicht den Query- oder Webinterface-Port eintragen. Bei SRV-Adressen den tatsächlich erreichbaren Host/Port verwenden.
- Einen eigenen Testchannel mit **Opus Voice** oder **Opus Music** auswählen. Speex/CELT werden vom Framework-Opus-Empfang nicht an die Brücke geliefert.
- Die numerische Channel-ID eintragen. Für den vom Framework per Query verwalteten Server bietet das Eingabefeld Channel-Vorschläge. Bei einem anderen TS-Server dessen Channel-ID verwenden. Der genaue Channelname genügt, um die ID im Framework zuzuordnen.
- Optional Server- und Channelpasswort hinterlegen. Der Framework-Provider führt das TeamSpeak-Passworthashing aus; Klartextpasswort in der Secret-Datei verwenden.
- Der Bot braucht die Berechtigung, den Channel zu betreten und dort zu sprechen. Channel-Talk-Power, Slots und gegebenenfalls Identitätssicherheitsstufe beachten. Die eigene Identität liegt persistent in `identity.ini` im Plugin-Datenverzeichnis. Nach dem ersten Login kann dieser Identität eine passende TS-Gruppe gegeben werden; keine fremden Musikbot-Identitäten übernehmen.

Der aktuelle `Ts3jVoiceProvider` nutzt den normalen UDP-Client samt TS5/TS6-Lizenz-Handshake und dessen AEAD-Erweiterung. Er liefert `OPUS_VOICE`/`OPUS_MUSIC` über `onOpus` und sendet 20-ms-Stereo-Opus über `sendOpus`. Der öffentliche Voice-Provider am geprüften Framework-HEAD und die lokale Implementierung sind identisch. Dies ist eine Prüfung des Codes und ersetzt keinen Test gegen die konkrete TS3-/TS6-Serverversion.

## Sprecher direkt in den Sprachkanälen sehen

Ab Plugin **1.1.0** ist `speakerNames=true` standardmäßig aktiviert; im Webinterface lässt sich die Anzeige während der Verbindung abschalten.

- In **TeamSpeak** wechselt der eigene Brückenclient beispielsweise zu **Discord: Alex**.
- In **Discord** wechselt der Server-Nickname des eigenen Bots beispielsweise zu **TS: Kelvin**.
- Zwei gleichzeitige Sprecher erscheinen als `TS: Alex / Kelvin`, weitere als `+N`. Lange Namen werden innerhalb der jeweiligen Nickname-Grenze gekürzt. Fehlende sichtbare Namen erscheinen als `#Client-ID`.
- Die normale Voice-Markierung gehört weiterhin zur einen Botverbindung je Seite. Es entstehen keine einzelnen Discord-/TS-Teilnehmer pro entferntem Sprecher. Echte individuelle grüne Ringe erfordern zusätzliche Client-/Bot-Identitäten und sind hier nicht enthalten.

Discord benötigt **Nickname ändern / Change Nickname** auf der Botrolle. **Nicknames verwalten / Manage Nicknames** und Administratorrechte müssen dafür nicht vergeben werden. Dieses Recht ist ein Serverrecht, zusätzlich zu den bisherigen drei Voice-Kanalrechten. Der ursprüngliche Server-Nickname wird vor der Verbindung gemerkt und bei Ruhe, Abschalten bzw. Trennen nach Möglichkeit zurückgesetzt. In TeamSpeak wird der konfigurierte Bot-Nickname wiederhergestellt; der TS-Server muss eigene Namensänderungen erlauben.

Für die beiden TeamSpeak-Funktionen benötigt das Framework die optionale öffentliche Voice-API `supportsSpeakerNames`, `participantNames()` und `setNickname()`. Die [Framework-Erweiterung](https://github.com/Cerberus-Labs-Technologies/Cerberus-TS-Framework/commit/137d69f679eef32210c3001c1bf1c8424d4cffbd) ergänzt sie im TS3J-Provider. Ein älterer Framework-Build funktioniert weiter für Audio; das Webinterface meldet dann `FRAMEWORK_SPEAKER_NAMES_UNAVAILABLE`. In diesem Fall fehlt der TS-Namenswechsel und Discord kann TS-Sprecher nur per ID anzeigen. Plugin-Upload allein aktualisiert das Framework nicht. Das Framework-Update einschließlich eines nötigen Neustarts muss separat in einem passenden Wartungsfenster installiert werden.

Die Erkennung nutzt die Energie tatsächlich dekodierter und weitergeleiteter Opus-Frames. Stille, eigene Pakete, ungültige/veraltete Frames und Richtungen mit 0 % Gain aktivieren keine neuen Sprecher. Nach etwa 1,5 Sekunden ohne hörbares Audio verfällt die Aktivität. Kleine Sprechpausen lassen die Anzeige dadurch ruhig.

Die Namensausgabe arbeitet unabhängig vom Audiotakt: lokale Zusammenfassung höchstens alle zwei Sekunden in TS bzw. fünf Sekunden in Discord, maximal ein laufender Namensauftrag je Ziel. JDA beachtet zusätzlich die vom Discord-Server gelieferten Rate-Limits; das ist keine Zusicherung dieser Änderungsrate. Nicht rechtzeitig ausführbare Discord-Aufträge verfallen nach drei Sekunden, statt später einen alten Sprecher anzuzeigen. Bei Fehlern wartet die Anzeige 30 Sekunden vor einem neuen Versuch. Die Anzeige kann dadurch einige Sekunden oder bei Limits länger verzögert sein. Audio läuft bei Namensfehlern weiter; Warnungen im Webinterface nennen fehlende Rechte bzw. abgelehnte Updates. Die Wiederherstellung beim Trennen wartet höchstens zwei Sekunden und bleibt bei Server-/Netzwerkfehlern best effort.

Sprechernamen werden nur im Arbeitsspeicher verarbeitet und auf dem jeweils anderen Server als Bot-Nickname sichtbar. Audio und Sprecherverläufe werden nicht aufgezeichnet.

## Konfiguration und Secrets

Alle Dateien liegen relativ zum Framework-Arbeitsverzeichnis in:

```text
data/plugins/discord-bridge/
├── bridge.properties          # Ziele, Nickname, Lautstärken, autoConnect, speakerNames
├── discord-token.txt          # nur Bot-Token
├── ts-server-password.txt     # optional
├── ts-channel-password.txt    # optional
└── identity.ini               # private TS-Identität, vom Framework erzeugt
```

**Den Token nicht in den Chat, Git, Startparameter oder Konsolenbefehle kopieren.** Auf dem Zielsystem die Datei `data/plugins/discord-bridge/discord-token.txt` über einen vertrauenswürdigen Editor/Secret-Upload anlegen, ausschließlich den Token eintragen und Dateirechte auf `0600` setzen. Das Verzeichnis gehört dem Framework-Benutzer und erhält unter POSIX `0700`. Der Token wird beim nächsten Verbindungsaufbau gelesen; kein Neustart erforderlich. Bei lokalem Test wäre der entsprechende Pfad unter dem Arbeitsverzeichnis des lokalen Framework-Testprozesses zu verwenden, nicht unter dem Plugin-Quellcode.

Alternativ bietet die Plugin-Seite unter **Zugangsdaten setzen** schreibgeschützte Rückgabesemantik: eingegebene Secrets werden übertragen und die Felder anschließend geleert. Dies nur über HTTPS bzw. einen lokalen SSH-Tunnel verwenden. Ein unverschlüsseltes öffentliches `http://...`-Webinterface eignet sich nicht für die Eingabe von Secrets. Die Pelikan-Panel-URL und der separate Framework-Web-Port sind unterschiedliche Dienste.

GET `/settings` liefert lediglich `secrets.DISCORD`, `secrets.TS_SERVER`, `secrets.TS_CHANNEL` als Booleans. Kein Token, Passwort oder Identitätsschlüssel wird ausgeliefert. Dateien werden mit temporärer Datei und atomarem Austausch geschrieben; Secret-Symlinks werden abgewiesen. Secrets liegen mit restriktiven Dateirechten im Klartext auf dem Server, also Datenträger und Sicherungen entsprechend schützen. Windows: zusätzlich die Dateisystem-ACL auf den Dienstbenutzer beschränken.

Lautstärke pro Richtung: 0–200 %, Standard 100 %. 0 % schaltet die Richtung stumm. Gain-Änderungen können während der Verbindung gespeichert werden. Ziele und Zugangsdaten lassen sich erst nach **Trennen** ändern. **Automatisch verbinden** gilt beim nächsten Aktivieren/Starten des Plugins. **Trennen** beendet sofort den laufenden Versuch oder die aktive Brücke; ein gespeichertes `autoConnect=true` gilt weiterhin beim nächsten Plugin-Start.

## Pelikan-Betrieb

1. Die bestehende Framework-Instanz unverändert weiterbetreiben. Die Plugin-JAR über deren Plugin-Verwaltung hochladen und zunächst mit deaktiviertem Auto-Connect konfigurieren. Musikbots und Spiele werden vom Plugin nicht gesteuert.
2. Das gesamte `data/plugins/discord-bridge/` auf dem persistenten Server-Volume belassen. Container-Neuerstellung und Plugin-Updates müssen dieses Verzeichnis erhalten. Beim Update das Plugin zuerst trennen/deaktivieren, JAR ersetzen und wieder aktivieren. Bei `autoConnect=true` verbindet die Aktivierung erneut.
3. Ein Java-21-Image mit glibc verwenden. Für die nativen DAVE-Bibliotheken muss das temporäre JVM-Verzeichnis beschreibbar sein und das Laden von Shared Libraries erlauben. Bei `DAVE_NATIVE_UNAVAILABLE` Plattform, glibc, Dateirechte und Mount-Optionen prüfen.
4. Ausgehend HTTPS/WSS zu Discord und Discord-Voice-UDP sowie UDP zum TS-Voice-Port erlauben; DNS muss funktionieren. Discord wählt die Voice-Endpunkte dynamisch. Keine zusätzliche öffentliche HTTP-Allocation für dieses Plugin und kein eingehender fester Discord-UDP-Port nötig; der vorhandene NAT-/Firewall-Rückkanal muss Antworten zulassen.
5. Die Framework-Weboberfläche mit dem bestehenden Authentifizierungsverfahren öffnen. Deren kurzlebiger Bearer-Token ist **kein Discord-Bot-Token**. Den vorhandenen `web-token`-Konsolenbefehl nur zur Framework-Anmeldung nutzen. Keine Token in URLs oder Logs schreiben.
6. Nach freigegebenem Hörtest **Verbinden** wählen und den Status beobachten. Das Plugin verbindet genau einen eigenen TS-Client zusätzlich zu den bisherigen Clients. Dafür ausreichende Slots reservieren.

## Audio, Latenz und Wiederverbindung

- Pro Richtung eine eigene Pipeline: Netzwerk-Callback → begrenzte Opus-Warteschlange → separater Decoder je Sprecher → PCM-Summe mit Sättigung/Gain → eigener Stereo-Opus-Encoder → gegenüberliegender Kanal.
- 48 kHz, 16-Bit-PCM intern, 20-ms-Ausgangsframes, 96 kbit/s Stereo. Auch mono sowie variable Opus-Paketdauer bis 120 ms werden auf diese Ausgabe normalisiert.
- Maximal 128 eingehende Pakete und 64 gleichzeitige Decoder pro Richtung; pro Sprecher maximal 120 ms PCM-Puffer. Pakete älter als 160 ms werden verworfen. Discord-Ausgang maximal drei Pakete, Ablauf nach 100 ms; überfüllte Framework-TS-Ausgangspuffer werden geleert. Überholte Scheduler-Aufrufe werden übersprungen, statt Sprachpakete stoßweise nachzusenden.
- Diese Werte begrenzen die lokale Pufferung. Die tatsächliche Ende-zu-Ende-Latenz einschließlich Discord, TeamSpeak und Netzwerk ist noch zu messen. Es gibt keine zugesicherte Millisekundenangabe und keine anspruchsvolle Paketverlustkorrektur. UDP-Verlust/Umordnung kann hörbare Lücken verursachen; späte/duplizierte Discord-RTP-Sequenzen werden verworfen.
- Eigenpakete werden anhand der TS-Client-ID bzw. Discord-Bot-ID vor dem Decoder verworfen. Es gibt keinen Softwarepfad vom Ausgang zurück zum eigenen Eingang. Akustische Rückkopplung über offene Lautsprecher und Schleifen durch zusätzliche fremde Bridges erfordern Headsets bzw. eine passende Kanalstruktur. Je Kanalpaar nur eine Brücke betreiben.
- Bei Transportverlust werden beide Verbindungen geschlossen und nach 2/4/8/16/32/60 Sekunden neu aufgebaut. Kicks oder verlorene Discord-Rechte halten die Brücke an. Ein neuer Versuch ist über **Verbinden** möglich. Disable/Unload beendet Worker, Listener, TS-Socket und JDA/DAVE-Sessions. Die anderen Framework-Bots bleiben unabhängig.
- Status „Verbunden“ bedeutet, dass die beiden Transportverbindungen stehen; es ist kein Nachweis hörbarer Sprache. Die Paket-Zähler zeigen angenommene Eingänge und erzeugte/weitergereichte Ausgänge, keine Empfangsbestätigung der Teilnehmer. Es werden keine Audiodateien gespeichert.

## Web-API

Alle Pfade unter `/api/plugins/discord-bridge`; die vorhandenen Framework-Bearer-/Session-Scopes gelten je Methode und Pfad.

| Methode | Pfad | Inhalt |
| --- | --- | --- |
| GET | `/status` | Zustand, letzter stabiler Fehlercode, Retry-Zeit, Audiozähler, Warncodes |
| GET | `/settings` | Konfiguration plus Secret-vorhanden-Booleans |
| PUT | `/settings` | `BridgeSettings` als JSON; Ziele nur getrennt änderbar |
| GET | `/channels` | Channel-ID/Name des Framework-TS-Servers, falls Query verbunden |
| POST | `/secrets` | Optionale `discordToken`, `tsServerPassword`, `tsChannelPassword` |
| POST | `/connect` | Verbindungsaufbau asynchron starten |
| POST | `/disconnect` | Aufbau/Verbindung und Reconnect beenden |

Bei `/secrets` bedeutet fehlend/`null`: unverändert; `""`: Secret leeren. Die Oberfläche lässt leere Felder unverändert; zum expliziten Löschen die Datei leeren oder die authentifizierte API verwenden. Zugangsdatenänderungen nur im getrennten Zustand. Ungültige Eingaben liefern 400, ein unpassender Zustand 409. Fehler enthalten keine rohen Exceptions oder Zugangsdaten. Ein Lesetoken erhält keine Schreibrechte.

## Validierung und offener Hörtest

Siehe [Validierungsbericht](docs/validation.md). Ein lokaler Browser-Testserver mit Fake-Voice-Endpunkten lässt sich mit `./gradlew uiFixture` auf `127.0.0.1:28766` starten; **dies ist keine echte Voice-Verbindung**. Beenden mit Ctrl+C.

Für die Live-Abnahme benötigt werden: Bot-Token als Secret-Datei, Discord-Guild-ID, Discord-Voice-Channel-ID, TS-Testchannel und ausdrückliche Freigabe für genau diese Testverbindung. Dann mindestens prüfen: jede Richtung einzeln, gleichzeitig mehrere Sprecher, Stummschalten/Gain, Headsets/Echo, Paketverlust und Reconnect, Entfernen der Discord-Rechte, Stop während Aufbau und Plugin-Deaktivierung. TS3 und TS6 getrennt prüfen. Keine laufenden Partien oder produktiven Bots dafür unterbrechen.

Primärquellen: [Discord Voice/DAVE](https://docs.discord.com/developers/topics/voice-connections), [JDA 6.7.0](https://github.com/discord-jda/JDA/releases/tag/v6.7.0), [libdave-jvm](https://github.com/KyokoBot/libdave-jvm), [Framework-Voice-API](https://github.com/Cerberus-Labs-Technologies/Cerberus-TS-Framework/blob/fe7a50c72dbf287b692913acd5f23211cc4da53e/src/main/kotlin/labs/cerberus/ts/voice/VoiceProvider.kt).

## Lizenzen

Plugin-Code MIT. Gebündelte Abhängigkeiten und deren Lizenztexte/Quellhinweise stehen in `NOTICE` und `META-INF/third-party/` in der JAR. Trove-Core ist LGPL 2.1; die unveränderten zugehörigen Quellen sind zusätzlich als Quellen-JAR beigefügt. Die Bridge kann mit einer aus diesen Quellen modifizierten Trove-Version neu gebaut werden; die Builddatei und Verifikations-/Lockdateien dürfen dafür angepasst werden. Das Paket wird nicht signiert und enthält keine technische Sperre für den Austausch der Bibliothek.
