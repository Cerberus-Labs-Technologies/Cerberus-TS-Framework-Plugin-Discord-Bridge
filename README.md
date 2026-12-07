# Cerberus TS · Plugin Template

Ein startfertiges **Kotlin/JVM-Plugin** für [Cerberus TS](https://github.com/Cerberus-Labs-Technologies/Cerberus-TS-Framework) von **Cerberus Labs**. Aufbau und Syntax orientieren sich an Paper: `JavaPlugin`, `plugin.yml`, Commands, Listener und `config.yml`. Die API stammt aus `labs.cerberus.ts`; Minecraft-/Bukkit-Plugins sind nicht binärkompatibel.

[**Eigenes Projekt aus der Vorlage erstellen**](https://github.com/new?template_name=Cerberus-TS-Framework-Plugin-Template&template_owner=Cerberus-Labs-Technologies)

## In wenigen Schritten zum Plugin

1. **Use this template → Create a new repository** wählen und das eigene Repository klonen.
2. **JDK 21** installieren. Das Projekt als Gradle-Projekt öffnen, beispielsweise in IntelliJ IDEA.
3. Plugin-Name, Version und Paket wie unten beschrieben anpassen.
4. Bauen:

   ```sh
   ./gradlew build
   ```

   Unter Windows:

   ```powershell
   .\gradlew.bat build
   ```

5. `build/libs/example-plugin-1.0.0.jar` im Cerberus-Webinterface unter **Plugins → Plugin hinzufügen** auswählen. **Nach dem Upload direkt aktivieren** aktiviert lassen und **Hochladen & aktivieren** wählen. Die Plugin-Verwaltung benötigt den aktuellen Framework-Stand mit Unterstützung für direkte Aktivierung.

Das Template benötigt zum Bauen weder einen TeamSpeak-Server noch dessen Zugangsdaten. Die benötigte Compile-only-API wird öffentlich heruntergeladen; ein Framework-Checkout, Node.js, npm und GitHub-Tokens sind nicht erforderlich. Beim ersten Build werden Gradle und die Build-Abhängigkeiten geladen.

## Was ist enthalten?

```text
src/main/kotlin/labs/cerberus/plugins/example/
├── ExamplePlugin.kt                 # Lebenszyklus und Registrierung
├── command/GreetingCommand.kt       # !example [Name], Alias !ex
├── listener/ConnectionListener.kt   # Bot- und Verbindungsstatus
├── listener/ClientListener.kt       # Join, Quit, Move, Gruppen
├── listener/ChannelListener.kt      # Channels und Serveränderungen
└── web/ExampleController.kt         # Geschützte Plugin-API
src/main/resources/
├── plugin.yml                      # Wird beim Build mit Metadaten gefüllt
├── config.yml                      # Default-Konfiguration
└── web/                            # Optionale Webinterface-Seite
src/test/kotlin/                    # Command- und JAR-Paketprüfungen
```

- `!example` begrüßt den Absender mit dessen Namen.
- `!ex "Kotlin Welt"` verwendet den angegebenen Namen; Anführungszeichen verarbeitet das Framework.
- `!example-reload` lädt die Konfiguration neu. Dafür ist das **Framework-Recht** `exampleplugin.reload` nötig; die lokale Bot-Konsole kann den Befehl ebenfalls verwenden. Ein TeamSpeak-Serveradmin erhält Framework-Rechte nicht automatisch. Siehe [Rechte und Befehle](https://github.com/Cerberus-Labs-Technologies/Cerberus-TS-Framework/blob/main/docs/plugins.md).
- Die Seite **Beispiel-Plugin** zeigt Name, Version und Konfiguration. Ihre API liegt automatisch unter `/api/plugins/<plugin-id>/status` und erfordert einen passenden GET-Bearer-Token. Der Webinterface-Host stellt dem Plugin den Token zur Verfügung; keinen eigenen Token in JavaScript hinterlegen.
- Ein optionales Scheduler-Beispiel kann mit `heartbeat.enabled: true` in `config.yml` aktiviert werden. Es schreibt alle 30 Sekunden einen Logeintrag.

Die Web-Seite ist optional. Ohne aktiviertes Framework-Webinterface laufen Commands und Listener trotzdem. Zum Entfernen des Web-Beispiels den entsprechenden Registrierungsblock, das Paket `web` und die Web-Ressourcen entfernen; anschließend die Paketprüfungen entsprechend anpassen.

## TeamSpeak-Events verwenden

Die Vorlage registriert Client-, Channel- und Verbindungs-Listener in `onEnable()`. Alle Registrierungen werden beim Deaktivieren entfernt und bei erneuter Aktivierung neu angelegt.

```kotlin
@EventHandler
fun onJoin(event: ClientJoinEvent) {
    if (!event.client.isQueryClient) {
        event.server.privateMessage(event.clientId, "Hallo ${event.client.nickname}!")
    }
}
```

Die enthaltenen Listener protokollieren Änderungen, ohne selbst Channels, Gruppen oder Clients zu verändern. Weitere Events umfassen Kick/Ban, Textnachrichten, Channel-Edit/Move/Delete und Serveränderungen. Die [Event-Dokumentation](https://github.com/Cerberus-Labs-Technologies/Cerberus-TS-Framework/blob/main/docs/events.md) beschreibt alle Typen und ihre Grenzen.

Nickname-/Away-/Mute- und Gruppenänderungen liefert ServerQuery nicht vollständig als Push-Events. Dafür im **Framework**, nicht in der Plugin-Konfiguration, optional `events.poll.interval.ms=5000` setzen oder `CERBERUS_EVENTS_POLL_INTERVAL_MS=5000` verwenden und den Bot neu starten. Solche Events tragen `source == EventSource.OBSERVATION` und keinen erfundenen Verursacher. Der erste Snapshot erzeugt keine Änderungen. Schnelle Änderungen zwischen Abfragen können unbemerkt bleiben.

Bei Quit/Move kann `event.client` unbekannt sein; dann `clientId` verwenden. Ein fehlendes `fromChannelId`, `reasonId` oder `invoker` bleibt null. Snapshots niemals zur Autorisierung wiederverwendeter Online-IDs benutzen; dafür aktuelle Serverdaten abfragen. Native TeamSpeak-Events sind bereits eingetreten und können nicht abgebrochen werden.

## Eigenes Plugin benennen

In `gradle.properties`:

```properties
pluginName=mein-plugin
pluginGroup=de.meinteam.plugins
pluginVersion=1.0.0
pluginMainClass=de.meinteam.plugins.MeinPlugin
```

Danach:

1. Paket und Hauptklasse in `src/main/kotlin` umbenennen und Imports anpassen. `pluginMainClass` muss auf die tatsächlich kompilierte Klasse zeigen.
2. In `settings.gradle.kts` den Projektnamen ändern.
3. In `src/main/resources/plugin.yml` Autor, Beschreibung, Commands, Aliase und Permissions anpassen. `name`, `version` und `main` werden aus den Gradle-Eigenschaften eingefügt.
4. Bei geänderten Command-Namen die Registrierungen in `onEnable()`, Tests und Hinweise der Beispiel-Webseite anpassen.
5. `./gradlew clean build` ausführen. Der JAR-Dateiname ergibt sich automatisch aus Plugin-Name und Version.

Der Plugin-Name ist zugleich seine ID und sein Konfigurationsverzeichnis. Er muss mit einem Kleinbuchstaben beginnen; danach sind Kleinbuchstaben, Ziffern, Punkt, Unterstrich und Bindestrich erlaubt. Ein später geänderter Name wird als anderes Plugin behandelt.

## Konfiguration und Lebenszyklus

`saveDefaultConfig()` legt die gebündelte `config.yml` einmalig unter `data/plugins/<plugin-id>/config.yml` an. Vorhandene Betreiberwerte bleiben erhalten. Das Beispiel liest den Begrüßungstext bei jeder Befehlsausführung, sodass `reloadConfig()` sofort wirkt.

```yaml
greeting: 'Hallo {name}!'
heartbeat:
  enabled: false
```

- Initialisierung und Registrierungen gehören in `onEnable()`; im Konstruktor noch keine Framework-Dienste verwenden.
- Bei direkter Aktivierung erstellt Cerberus eine neue Plugin-Instanz und ruft `onLoad()` und `onEnable()` auf.
- Beim Deaktivieren läuft `onDisable()`. Framework-Commands, Listener, Tasks und Web-Registrierungen werden automatisch entfernt.
- Eigene Executor, Sockets oder andere Ressourcen über `own(AutoCloseable)` zuordnen oder in `onDisable()` schließen. Eigene Threads müssen ihren Abbruch unterstützen.
- `onDisable()` kann auch nach einer teilweise fehlgeschlagenen Initialisierung aufgerufen werden.
- Plugin-Daten bleiben beim Löschen der JAR-Datei erhalten. Für Updates das alte Plugin im Webinterface löschen und das neue JAR hochladen.
- Harte Abhängigkeiten mit `depend`, optionale Reihenfolge beim Start mit `softdepend` bzw. `loadbefore` in `plugin.yml` deklarieren. Harte Abhängigkeiten müssen vor direkter Aktivierung aktiv sein.

Details: [Plugin-API und Lebenszyklus](https://github.com/Cerberus-Labs-Technologies/Cerberus-TS-Framework/blob/main/docs/plugins.md), [Webinterface-Erweiterungen](https://github.com/Cerberus-Labs-Technologies/Cerberus-TS-Framework/blob/main/docs/web.md).

## API-Version und Abhängigkeiten

Die Vorlage verwendet den festen Snapshot **`2.0.0-6be3006`**, passend zu Framework-Commit **`6be3006`**, API **2.0** und JDK **21**:

Die neuen Event-Listener benötigen einen Framework-Build ab diesem Commit. Das Framework vor dem Upload des Plugins entsprechend aktualisieren.

[API-Snapshot und Prüfsummen](https://github.com/Cerberus-Labs-Technologies/Cerberus-TS-Framework/releases/tag/api-2.0.0-6be3006)

Gradle bezieht das API-JAR über ein auf genau dieses Modul beschränktes Ivy-Repository aus den öffentlichen GitHub-Releases. `gradle/verification-metadata.xml` prüft SHA-256-Hashes der Abhängigkeiten; der Wrapper prüft zusätzlich seinen Gradle-Download. API-Quellen stehen für die IDE ebenfalls bereit. Es wird kein veränderlicher `main`-/`latest`-Stand eingebunden.

Die API ist **compile-only**: Das Plugin-JAR enthält weder Framework-Klassen noch Kotlin-Laufzeit oder JUnit. Cerberus stellt diese Framework-/Kotlin-Klassen bereit. Zusätzliche eigene Laufzeitbibliotheken bei Bedarf gezielt schattieren und deren Lizenzen berücksichtigen; nicht das Framework oder Kotlin in das Plugin einbetten.

Für ein API-Update `cerberusApiVersion` auf einen tatsächlich veröffentlichten kompatiblen Snapshot setzen, dessen Prüfsummen prüfen und anschließend die Gradle-Verifikationsmetadaten aktualisieren. Änderungen an diesen Metadaten überprüfen, statt Prüfungen abzuschalten. Derselbe Ablauf gilt bei Updates der Build-/Test-Abhängigkeiten:

```sh
./gradlew --write-verification-metadata sha256 clean build verifyIdeSources
./gradlew clean build verifyIdeSources
```

## IntelliJ und Quellcode-Downloads

Das Projekt als Gradle-Projekt mit **JDK 21** importieren. Die Prüfsummendatei enthält auch die Quellen der Kotlin-/JetBrains- und Testbibliotheken, die IntelliJ zusätzlich zum normalen Build herunterlädt. `verifyIdeSources` lädt die Quellen der tatsächlich ausgewählten Compile-/Test-Abhängigkeiten und prüft sie mit denselben Regeln:

```sh
./gradlew verifyIdeSources
```

Unter Windows `.\gradlew.bat verifyIdeSources` verwenden. Danach in IntelliJ **Reload All Gradle Projects** ausführen, falls noch ein Importfehler angezeigt wird.

Wurde das Plugin aus einer älteren Template-Version erstellt, die neuen Einträge aus [`gradle/verification-metadata.xml`](gradle/verification-metadata.xml) übernehmen. Bei unveränderten Abhängigkeitsversionen kann die Datei vollständig ersetzt werden. Eigene bereits geprüfte Bibliotheken und deren Einträge beibehalten. Die Metadaten werden beim Erstellen eines Repositorys aus einer Vorlage nicht nachträglich synchronisiert.

Bei neuen oder aktualisierten Abhängigkeiten Quellen und Build gemeinsam prüfen und die geänderten SHA-256-Einträge kontrollieren; der Aktualisierungsbefehl steht oben. Die Prüfung muss nicht deaktiviert werden. Der Quellen-Check ist separat vom normalen Build, wird aber auf beiden CI-Systemen ausgeführt. Eigene Bibliotheken ohne veröffentlichtes Quellen-JAR können nicht mit diesem Check aufgelöst werden und müssen gegebenenfalls gezielt von der Quellen-Auswahl ausgenommen werden.

## Tests und GitHub Actions

```sh
./gradlew test
```

Die Tests prüfen Absendernamen mit Sonderzeichen, Namen mit Leerzeichen, ungültige Argumente, wirksame Konfigurationsänderungen sowie die tatsächlich gebaute JAR-Datei. Fehlende Hauptklassen, unersetzte Metadaten, fehlende Ressourcen und versehentlich eingebettete Framework-/Testklassen werden erkannt. Die Tests benötigen keine Serververbindung.

Der Workflow **Build plugin** baut und testet auf Linux und Windows und prüft dort zusätzlich die IDE-Quellen. Unter **Actions → Build plugin → erfolgreicher Lauf → Artifacts** das Paket `plugin-Linux` oder `plugin-Windows` herunterladen und die enthaltene `.jar` im Webinterface hochladen. Das Artifact-ZIP selbst ist kein Plugin. Beide Builds erzeugen ein JVM-Plugin für JDK 21. Actions sind auf konkrete Commits gepinnt.

Die Integration mit Upload, direkter Aktivierung, Plugin-Webseite und Lebenszyklus wurde zusätzlich geprüft: [Prüfprotokoll](docs/validation.md).

## Lizenz

MIT · Cerberus Labs. Weitere Hinweise: [NOTICE](NOTICE).
