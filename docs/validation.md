# Template-Prüfung

Geprüft am 30. November 2026 gegen Cerberus TS `6be3006` (API 2.0), JDK 21.

- Eigenständiger Build mit `./gradlew clean build` und aktiver SHA-256-Abhängigkeitsprüfung: sechs JUnit-Tests erfolgreich. Kein Framework-Checkout und keine TeamSpeak-Zugangsdaten nötig.
- Das gebaute JAR wurde im echten Framework-Webinterface hochgeladen und ohne Neustart aktiviert. Die lokale Testinstanz verwendet einen simulierten TeamSpeak-Query-Server und greift auf keinen produktiven Server zu.
- Plugin-API mit Token zugänglich, ohne Token gesperrt; ein Lesetoken kann das Plugin nicht deaktivieren.
- Eigene Plugin-Seite mit tatsächlichen API-Daten; geprüft bei 1440, 768, 390 und 320 Pixel Breite. Keine Browserfehler.
- Konsolenbefehle: `example` → `Hallo CONSOLE!`, `ex "Kotlin Welt"` → `Hallo Kotlin Welt!`, ungültige Argumente → Usage.
- Betreiber-Konfiguration geändert, `example-reload` ausgeführt, danach `example Cerberus` → `Willkommen Cerberus.`.
- Deaktivierung entfernt API und Navigation. Erneute Aktivierung stellt beides wieder her und erhält die Betreiber-Konfiguration. Löschen entfernt das Plugin, erhält aber sein Datenverzeichnis.

Die elf Browserprüfungen sind in [integration-validation.json](integration-validation.json) festgehalten. Die wiederholbaren Command-/Paketprüfungen liegen unter `src/test/kotlin`; die Browserprüfung nutzt das separate lokale Test-Harness des Frameworks. Der GitHub-Workflow führt die eigenständigen Builds zusätzlich auf Linux und Windows aus.

Nach dem Update auf API `2.0.0-6be3006` erneut gebaut und über das Webinterface geladen: alle sechs Tests und elf Browserprüfungen erfolgreich. Zusätzlich im isolierten Harness ein `ClientJoinEvent` veröffentlicht: der neue Template-Listener protokolliert den Beitritt; nach dem Löschen reagiert er nicht mehr. Die echte Zuordnung vom Query-Datenstrom zu den typisierten Events prüft der Framework-Test `TeamSpeakEventsTest`.

Nach dem IntelliJ-Quellenfehler zusätzlich `./gradlew clean build verifyIdeSources` mit aktiver Prüfsummenprüfung ausgeführt: sechs Tests erfolgreich und Quellen-JARs für 14 ausgewählte Abhängigkeiten geprüft. 13 fehlende Quellen-Prüfsummen ergänzt; bestehende Einträge unverändert. Der Quellen-Check ist in beiden CI-Builds (Linux und Windows) enthalten.
