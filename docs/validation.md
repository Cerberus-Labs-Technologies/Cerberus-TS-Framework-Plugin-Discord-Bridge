# Validierung — Discord-TeamSpeak-Sprachbrücke

Stand: 7. Dezember 2026. Plattform: macOS arm64, JDK 21, Kotlin 2.4.21, Gradle 9.9.2.

## Ergebnis

**22 automatisierte Tests bestanden, keine Fehler, keine übersprungenen Tests im lokalen Lauf.** Vollständiger Build einschließlich `verifyIdeSources` bestanden. Für neue Abhängigkeiten wurden SHA-256-Prüfsummen und Gradle-Abhängigkeitslocks gespeichert; der abschließende Build erfolgt mit normaler strikter Verifikation.

```sh
./gradlew clean build verifyIdeSources --console=plain --no-daemon
```

Die GitHub-Workflowdatei führt denselben Build unter Linux und Windows aus. Die Ergebnisse pro Commit stehen unter [GitHub Actions](https://github.com/Cerberus-Labs-Technologies/Cerberus-TS-Framework-Plugin-Discord-Bridge/actions/workflows/build.yml).

### Korrektur der CI-Abhängigkeitsprüfung

Der erste [CI-Lauf nach der Implementierung](https://github.com/Cerberus-Labs-Technologies/Cerberus-TS-Framework-Plugin-Discord-Bridge/actions/runs/47798949222) scheiterte auf Linux und Windows vor der Kompilierung an einem fehlenden Prüfeintrag für `jackson-base-2.23.0.pom`. Ein vollständig separater lokaler Gradle-Cache deckte außerdem `hibernate-platform-7.4.17.Final.pom` und `junit-bom-5.13.4.module` auf. Die drei Dateien wurden erneut direkt von Maven Central geladen, jeweils gegen die dort veröffentlichte SHA-256-Datei und die heruntergeladene Gradle-Datei geprüft und gezielt in `verification-metadata.xml` ergänzt. Keine Versionen oder Sicherheitsprüfungen wurden geändert.

Anschließend bestand der vollständige Build einschließlich aller 22 Tests und 62 IDE-Quellartefakte mit einem zweiten, zuvor vollständig leeren Gradle-Cache und strikter Verifikation. Ein erfolgreicher Lauf mit bereits gefülltem Cache genügt für diese Prüfung nicht. Für die Wiederholung einen bislang unbenutzten absoluten Pfad angeben:

```sh
./gradlew --gradle-user-home /pfad/zu/neuem/gradle-cache --project-cache-dir /pfad/zu/neuem/projekt-cache clean build verifyIdeSources --no-daemon --no-watch-fs --console=plain
```

Die drei Metadaten-Dateien ändern die ausgelieferte Plugin-JAR nicht. Echte Discord-/TeamSpeak-Verbindungen bleiben von den Offline-/CI-Prüfungen getrennt.

## Automatisiert geprüft

- **Audio, 9 Tests:** echte Concentus-Opus-Encoding-/Decoding-Aufrufe; beide Richtungen mit Fake-Netzwerkendpunkten; zusätzliche Frequenzprüfung gegen vertauschte oder vermischte Richtungen; mehrere gleichzeitige Sprecher mit separatem Decoderzustand; Gain/Clipping; eigener TS-Client und eigener Discord-User werden verworfen; Stummschalten; alter Ton wird verworfen; begrenzte Eingangs-/Ausgangspuffer; überfüllter TS-Ausgang wird geleert; Discord-RTP-Duplikate, späte Pakete und Sequenzüberlauf; 40-ms-Mono-Opus wird als zwei 20-ms-Stereo-Frames verarbeitet; ungültige Pakete; getrennte Verbindungen leeren Audiopuffer.
- **Lifecycle/Dateien, 9 Tests:** standardmäßig keine Verbindung; Ziele und Secrets persistieren getrennt; POSIX-Secretrechte `0600`; Symlinks werden abgewiesen; Connect/Stop/Reconnect/Close; Backoff nach temporären Fehlern; Ende bei terminalem Fehler; Stop während laufendem Aufbau ohne späteren falschen „Verbunden“-Status; Lautstärke live änderbar, Verbindungsziele und Secrets erst getrennt; fehlerhafte Eingaben ersetzen keine gespeicherten Werte; fehlender Voice-Provider meldet Fehler und lässt sich später erneut versuchen.
- **Web/Packaging, 3 Tests:** echter lokaler HTTP-Server mit produktiven Controller- und Auth-Klassen; unautorisierte Anfragen und Schreibanfragen mit Lesetoken werden abgewiesen; JSON-Validierung; Konfiguration gespeichert; Secrets nur als Vorhanden-Booleans gelesen; kein Roh-Secret in Leseantworten; Connect/Stop-API; Routenentfernung. Tatsächliche Plugin-JAR über den Framework-PluginManager aktivieren, deaktivieren und erneut aktivieren; Web-Assets werden registriert/entfernt, ohne Voice-Verbindung. JDA und Linux-Natives in der JAR, keine Framework-/Kotlin-/SLF4J-Klassen oder Secret-Dateien.
- **Native DAVE, 1 Test:** tatsächlich geladene JNI-Bibliothek auf macOS arm64; unterstützte Protokollversion ≥ 1; echte MLS-Session initialisiert und nichtleeres Key-Package erzeugt; JNI-Media-Aufruf im ausdrücklich aktivierten Passthrough-Testmodus; Handles geschlossen. Der Passthrough-Modus existiert nur im Test, der produktive JDA-Pfad konfiguriert DAVE und setzt diesen Modus nicht selbst.

Der DAVE-Test bestätigt native Ladbarkeit und JNI-Aufrufe. Er prüft **keinen Discord-MLS-Gruppenhandshake**, keine Gruppenwechsel im echten Call und keine Entschlüsselung realer Teilnehmer.

## Browserprüfung

Im Codex-Browser gegen `./gradlew uiFixture`, ausschließlich Loopback `127.0.0.1:28766`, echte Bridge-Web-API, Fake-Voice-Transporte:

- Guild-ID geändert, gespeichert, Seite neu geladen: Wert blieb erhalten.
- Verbinden: Status wechselte von „Verbindung wird aufgebaut“ auf „Verbunden“; Zielfelder wurden gesperrt.
- Lautstärke während der Testverbindung geändert und gespeichert: erfolgreich.
- Trennen: Status „Getrennt“, Zielfelder wieder bearbeitbar.
- Desktop- und 390-px-Smartphone-Darstellung visuell geprüft; kein horizontaler Überlauf.
- Keine Browser-Warnungen oder -Fehler im geprüften Ablauf.

Ein vorangegangener Versuch mit externem Playwright scheiterte am nicht installierten Chromium. Die erfolgreiche Browserprüfung wurde anschließend mit dem vorhandenen Codex-Browser durchgeführt. Der Testserver wurde danach beendet.

## Repository- und Protokollprüfung

- Zielrepository: Initialcommit `bc17d1b`, zuvor nur Plugin-Template, keine lokalen Änderungen beim Klonen.
- Template-HEAD bei Prüfung: `14e9ef301d9bc15cbeb00a0167bf75ca10d51d43`.
- Framework-Remote-HEAD bei Prüfung: `fe7a50c72dbf287b692913acd5f23211cc4da53e`; lokaler sauberer Checkout: `4cd7a15`. Keine Änderungen an diesem Checkout, kein Neustart, keine Pelikan- oder produktiven Voice-Verbindungen.
- Öffentlicher `Ts3jVoiceProvider` am geprüften Remote-Commit ist identisch mit der lokalen Fassung. Empfang: `OPUS_VOICE`/`OPUS_MUSIC` über `onOpus`, mit Client-ID; Versand: 20-ms-Opus, Queue/Mikrofon durch Framework. TS5/TS6-Lizenz-Handshake und AEAD im vorhandenen Provider. Kein ServerQuery-Audio.
- Aktuelle [Discord-Voice-Dokumentation](https://docs.discord.com/developers/topics/voice-connections) samt DAVE-Pflicht geprüft. [JDA 6.7.0](https://github.com/discord-jda/JDA/releases/tag/v6.7.0) berücksichtigt zusätzlich die seit November 2026 relevante Channel-Obfuscation. [libdave-jvm](https://github.com/KyokoBot/libdave-jvm) bietet Java-21-kompatibles JNI; Maven-Metadaten lieferten `181fdecfa` als neuestes veröffentlichtes Adapter-Artefakt, daher genau dieses festgelegt.
- JDA-Quellcode für `AudioReceiveHandler`, `OpusPacket` und `AudioConnection` geprüft: DAVE-Entschlüsselung erfolgt vor dem Encoded-Audio-Callback; dieser benötigt keinen JDA-PCM-Decoder. Eigene Decoder/Mixer nutzen Concentus. Kein zusätzlicher nativer UDP-Sender, der den Empfang stören könnte.

## Noch offen: Live-Abnahme

Es wurde keine echte Discord-/TS-Verbindung aufgebaut und kein Gespräch mitgehört oder aufgezeichnet. Benötigt werden Bot-Token als Secret-Datei, Guild-/Voice-Channel-ID, TS-Testchannel und Freigabe für diese Testverbindung. Keine Secrets im Chat bereitstellen.

| Live-Prüfung | Status |
| --- | --- |
| Bot-Login, Guild-/Channel-Zugriff, Permissions | Offen |
| Discord-DAVE-Handshake, Audioempfang/-versand, Sprecherbeitritt/-austritt | Offen |
| TS3-Client-Login, Opus-Empfang/-versand | Offen |
| TS6-Client-Login, Opus-Empfang/-versand | Offen |
| Gleichzeitige Sprecher auf beiden Seiten, subjektive Hörqualität | Offen |
| Gemessene Ende-zu-Ende-Latenz und längerer Lasttest | Offen |
| Reales Netzwerkproblem, Reconnect, Rechteentzug, Kick | Offen |
| Stop/Disable im Zielcontainer, Ressourcenfreigabe | Offen |
| Linux amd64/arm64 bzw. tatsächliches Pelikan-Image | Offen |

Die Offline-Tests ersetzen diese Prüfungen nicht. Die Implementierung ist baubar und für die gezielte Live-Abnahme vorbereitet.
