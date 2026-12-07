export async function mount(root, api) {
  const abort = new AbortController();
  let disposed = false, timer, editing = false;
  root.innerHTML = `
    <section class="discord-bridge" aria-labelledby="bridge-title">
      <header><span class="bridge-eyebrow">CERBERUS · VOICE</span><h2 id="bridge-title">Discord ↔ TeamSpeak</h2>
      <p>Teilnehmer beider Sprachkanäle live miteinander verbinden.</p></header>
      <div class="bridge-state"><strong data-state role="status">Status wird geladen …</strong><span data-detail></span></div>
      <p class="bridge-message" data-message role="alert"></p>
      <p data-warnings role="status"></p>
      <form data-settings>
        <fieldset><legend>Discord</legend><div class="bridge-grid">
          <label>Server-ID (Guild)<input name="guildId" inputmode="numeric" autocomplete="off" required></label>
          <label>Sprachkanal-ID<input name="discordChannelId" inputmode="numeric" autocomplete="off" required></label>
        </div><p>Entwicklermodus in Discord aktivieren, dann per Rechtsklick die Server- und Kanal-ID kopieren.</p></fieldset>
        <fieldset><legend>TeamSpeak</legend><div class="bridge-grid">
          <label>Host<input name="tsHost" required maxlength="253"></label>
          <label>Voice-Port<input name="tsPort" type="number" min="1" max="65535" required></label>
          <label>Channel-ID<input name="tsChannelId" type="number" min="1" required list="bridge-channels"></label>
          <datalist id="bridge-channels"></datalist>
          <label>Bot-Nickname<input name="nickname" minlength="3" maxlength="30" required></label>
        </div><p>Die Vorschläge stammen vom Framework-TeamSpeak-Server. Bei einem anderen Host die dortige Channel-ID eingeben.</p></fieldset>
        <fieldset><legend>Lautstärke</legend><div class="bridge-grid">
          <label>TeamSpeak → Discord <output data-discord-volume></output><input name="toDiscordVolume" type="range" min="0" max="200" step="5"></label>
          <label>Discord → TeamSpeak <output data-ts-volume></output><input name="toTeamSpeakVolume" type="range" min="0" max="200" step="5"></label>
        </div><p>0 % schaltet die jeweilige Richtung stumm. Die Lautstärke lässt sich während des Betriebs speichern.</p></fieldset>
        <label class="bridge-check"><input name="speakerNames" type="checkbox"> Sprecher im Botnamen des jeweils anderen Sprachkanals anzeigen</label>
        <p>Zum Beispiel „TS: Kelvin“ in Discord und „Discord: Alex“ in TeamSpeak. Bei gleichzeitig Sprechenden werden Namen zusammengefasst. Namenswechsel können einige Sekunden verzögert erscheinen. Discord benötigt „Nickname ändern“.</p>
        <label class="bridge-check"><input name="autoConnect" type="checkbox"> Nach dem Aktivieren des Plugins automatisch verbinden</label>
        <button type="submit">Einstellungen speichern</button>
      </form>
      <details><summary>Zugangsdaten setzen</summary><p data-secrets></p>
        <p>Leere Felder bleiben unverändert. Zugangsdaten werden nur zum Server übertragen und anschließend aus dem Formular entfernt. Nur über HTTPS oder einen lokalen Tunnel verwenden.</p>
        <form data-secret-form class="bridge-grid">
          <label>Discord-Bot-Token<input name="discordToken" type="password" autocomplete="new-password"></label>
          <label>TeamSpeak-Serverpasswort<input name="tsServerPassword" type="password" autocomplete="new-password"></label>
          <label>TeamSpeak-Channelpasswort<input name="tsChannelPassword" type="password" autocomplete="new-password"></label>
          <button type="submit">Zugangsdaten speichern</button>
        </form>
      </details>
      <div class="bridge-actions"><button type="button" data-connect>Verbinden</button><button type="button" data-disconnect>Trennen</button></div>
      <p>Die Brücke überträgt Gespräche in beide ausgewählten Kanäle. Die Teilnehmer sollten wissen, dass der andere Kanal mithört. Keine Aufzeichnung.</p>
      <p data-counters class="bridge-counters"></p>
    </section>`;
  const form = root.querySelector('[data-settings]');
  const message = root.querySelector('[data-message]');
  const request = (path, options = {}) => api.request(path, { ...options, ...(options.body ? { body: JSON.stringify(options.body), headers: { 'Content-Type': 'application/json' } } : {}), signal: abort.signal });
  const tell = text => { if (!disposed) message.textContent = text; };
  const labels = { STOPPED: 'Getrennt', CONNECTING: 'Verbindung wird aufgebaut', CONNECTED: 'Verbunden', RETRYING: 'Wiederverbindung wartet', ERROR: 'Verbindung angehalten' };
  const errors = {
    VOICE_PROVIDER_UNAVAILABLE: 'TeamSpeak-Voice-Provider fehlt. ts3j im Framework aktivieren.',
    CONFIGURATION_REQUIRED: 'Konfiguration oder Token fehlt.', DISCORD_TOKEN_MISSING: 'Discord-Bot-Token fehlt.',
    DAVE_NATIVE_UNAVAILABLE: 'DAVE konnte nicht geladen werden. Plattform und native Bibliotheken prüfen.',
    DISCORD_LOGIN_FAILED: 'Discord-Anmeldung fehlgeschlagen. Bot-Token prüfen.',
    DISCORD_GATEWAY_CLOSED: 'Discord-Gateway geschlossen. Token und Intents prüfen.',
    DISCORD_GUILD_NOT_FOUND: 'Discord-Server nicht gefunden. Ist der Bot eingeladen?',
    DISCORD_VOICE_CHANNEL_NOT_FOUND: 'Discord-Sprachkanal nicht gefunden. Kanal-ID und Sichtbarkeit prüfen.',
    DISCORD_PERMISSIONS_MISSING: 'Discord-Rechte fehlen: Kanal ansehen, Verbinden und Sprechen.',
    DISCORD_VOICE_REFUSED: 'Discord hat die Voice-Verbindung abgelehnt.',
    DISCORD_CONNECTION_TIMEOUT: 'Discord-Verbindungsaufbau hat zu lange gedauert. Netzwerk und UDP prüfen.',
    VOICE_DISCONNECTED_BY_SERVER: 'Verbindung vom Server beendet. Rechte und Channel prüfen, danach manuell verbinden.',
    VOICE_CONNECTION_LOST: 'Voice-Verbindung unterbrochen.',
    BRIDGE_CONNECTION_FAILED: 'Verbindungsaufbau fehlgeschlagen. TS-Host, Port, Passwörter, Rechte und Netzwerk prüfen.'
  };
  function volumes() {
    root.querySelector('[data-discord-volume]').textContent = `${form.elements.toDiscordVolume.value} %`;
    root.querySelector('[data-ts-volume]').textContent = `${form.elements.toTeamSpeakVolume.value} %`;
  }
  form.addEventListener('input', () => { editing = true; volumes(); }, { signal: abort.signal });
  async function loadSettings() {
    const data = await request('/settings');
    if (disposed) return;
    for (const [key, value] of Object.entries(data.settings)) {
      const field = form.elements.namedItem(key);
      if (field) { if (field.type === 'checkbox') field.checked = value; else field.value = value; }
    }
    const s = data.secrets;
    root.querySelector('[data-secrets]').textContent = `Gespeichert: Discord-Token ${s.DISCORD ? 'ja' : 'nein'} · Serverpasswort ${s.TS_SERVER ? 'ja' : 'nein'} · Channelpasswort ${s.TS_CHANNEL ? 'ja' : 'nein'}`;
    volumes(); editing = false;
  }
  async function status() {
    const data = await request('/status');
    if (disposed) return;
    root.querySelector('[data-state]').textContent = labels[data.state] || data.state;
    root.querySelector('[data-detail]').textContent = (errors[data.error] || data.error || '') + (data.retryInSeconds ? ` Neuer Versuch in ${data.retryInSeconds} s.` : '');
    const warningLabels = {
      FRAMEWORK_SPEAKER_NAMES_UNAVAILABLE: 'Für TeamSpeak-Sprechernamen und die Anzeige im TS-Botnamen das Framework mit Sprecher-API aktualisieren.',
      DISCORD_NICKNAME_PERMISSION_MISSING: 'Für die Sprecheranzeige in Discord fehlt dem Bot „Nickname ändern“.',
      TS_NICKNAME_UPDATE_FAILED: 'TeamSpeak hat den Namenswechsel abgelehnt. Botrechte und Flood-Limits prüfen.',
      DISCORD_NICKNAME_UPDATE_FAILED: 'Discord-Namenswechsel fehlgeschlagen. Rechte prüfen; neuer Versuch folgt.'
    };
    root.querySelector('[data-warnings]').textContent = (data.warnings || []).map(code => warningLabels[code] || code).join(' ');
    root.querySelector('[data-connect]').disabled = data.desired;
    root.querySelector('[data-disconnect]').disabled = !data.desired;
    for (const key of ['guildId', 'discordChannelId', 'tsHost', 'tsPort', 'tsChannelId', 'nickname']) form.elements[key].disabled = data.desired;
    for (const field of root.querySelector('[data-secret-form]').elements) field.disabled = data.desired;
    const c = data.counters;
    root.querySelector('[data-counters]').textContent = c ? `Audio-Pakete: TS empfangen ${c.teamSpeakReceived} · Discord empfangen ${c.discordReceived} · an Discord ${c.toDiscord} · an TS ${c.toTeamSpeak} · verworfen ${c.dropped} · ungültig ${c.invalid}` : '';
  }
  async function action(fn) {
    try { await fn(); await status(); } catch (e) { if (!disposed && e.name !== 'AbortError') tell(e.message || 'Anfrage fehlgeschlagen.'); }
  }
  form.addEventListener('submit', event => { event.preventDefault(); action(async () => {
    const body = {};
    for (const field of form.elements) if (field.name) body[field.name] = field.type === 'checkbox' ? field.checked : ['number', 'range'].includes(field.type) ? Number(field.value) : field.value;
    await request('/settings', { method: 'PUT', body }); editing = false; tell('Einstellungen gespeichert.');
  }); }, { signal: abort.signal });
  root.querySelector('[data-secret-form]').addEventListener('submit', event => { event.preventDefault(); action(async () => {
    const secretForm = event.target;
    const body = Object.fromEntries([...secretForm.elements].filter(f => f.name && f.value).map(f => [f.name, f.value]));
    try { await request('/secrets', { method: 'POST', body }); tell('Zugangsdaten gespeichert.'); }
    finally { secretForm.reset(); }
    await loadSettings();
  }); }, { signal: abort.signal });
  root.querySelector('[data-connect]').addEventListener('click', () => action(async () => {
    if (editing) { tell('Bitte zuerst die geänderten Einstellungen speichern.'); return; }
    await request('/connect', { method: 'POST' }); tell('Verbindungsaufbau gestartet.');
  }), { signal: abort.signal });
  root.querySelector('[data-disconnect]').addEventListener('click', () => action(async () => { await request('/disconnect', { method: 'POST' }); tell('Brücke getrennt.'); }), { signal: abort.signal });
  await action(async () => {
    await loadSettings();
    const channels = await request('/channels');
    if (!disposed) for (const channel of channels) {
      const option = document.createElement('option'); option.value = channel.id; option.label = channel.name;
      root.querySelector('#bridge-channels').append(option);
    }
  });
  const poll = async () => { await action(() => status()); if (!disposed) timer = setTimeout(poll, 2000); };
  timer = setTimeout(poll, 2000);
  return () => { disposed = true; clearTimeout(timer); abort.abort(); root.replaceChildren(); };
}
