export async function mount(root, api) {
  const abort = new AbortController();
  root.innerHTML = `
    <section class="example-status" aria-labelledby="example-status-title">
      <h2 id="example-status-title">Beispiel-Plugin</h2>
      <p>Diese Seite wird vom Plugin bereitgestellt.</p>
      <dl><dt>Name</dt><dd data-name></dd><dt>Version</dt><dd data-version></dd>
        <dt>Status</dt><dd data-status></dd><dt>Begrüßung</dt><dd data-greeting></dd></dl>
      <p>Teste im TeamSpeak-Chat <code>!example</code> oder <code>!example &quot;Dein Name&quot;</code>.</p>
    </section>`;
  // The host scopes this path to the plugin and supplies the user's access token.
  const status = await api.request('/status', { signal: abort.signal });
  for (const [selector, value] of [['[data-name]', status.name], ['[data-version]', status.version],
    ['[data-status]', status.enabled ? 'Aktiv' : 'Deaktiviert'], ['[data-greeting]', status.greeting]]) {
    root.querySelector(selector).textContent = value ?? '';
  }
  return () => { abort.abort(); root.replaceChildren(); };
}
