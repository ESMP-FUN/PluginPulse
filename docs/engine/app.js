/* Browser glue for the PluginPulse web tool. All work happens locally; the jar
 * never leaves the page. Requires jszip.min.js, constant-pool.js, injector.js. */
(function () {
  'use strict';

  let assets = null;
  let selectedFile = null;

  const $ = (id) => document.getElementById(id);

  // Global "plugins future-proofed" tally, hosted on esmp.fun. Purely cosmetic:
  // the page reads it on load and bumps it once per successful Generate. Every
  // call is best-effort, no jar data is ever sent, and any failure just leaves
  // the counter hidden rather than surfacing an error.
  const PULSE_URL = 'https://api.esmp.fun/v2/pulse';
  let pulseCount = null;

  // Counting continues; showing the tally does not. A small number reads worse
  // than no number at all, so the element stays hidden until it's worth showing.
  // Flip SHOW_COUNTER back on then.
  const SHOW_COUNTER = false;

  function renderCounter(n) {
    if (typeof n !== 'number' || !isFinite(n)) return;
    pulseCount = n;
    const el = $('pulseCounter');
    if (!el || !SHOW_COUNTER) return;
    el.textContent = '';
    const strong = document.createElement('strong');
    strong.textContent = n.toLocaleString();
    el.appendChild(strong);
    el.appendChild(document.createTextNode(' plugins future-proofed'));
    el.hidden = false;
  }

  async function loadCounter() {
    try {
      const d = await (await fetch(PULSE_URL, { method: 'GET' })).json();
      if (d && typeof d.count === 'number') renderCounter(d.count);
    } catch (_) { /* counter is optional, stay hidden on failure */ }
  }

  async function bumpCounter() {
    // Reflect the tick immediately, then reconcile with the server's value.
    if (pulseCount != null) renderCounter(pulseCount + 1);
    try {
      const d = await (await fetch(PULSE_URL, { method: 'POST' })).json();
      if (d && typeof d.count === 'number') renderCounter(d.count);
    } catch (_) { /* best-effort */ }
  }

  async function loadAssets() {
    if (assets) return assets;
    const fetchBytes = async (url) => {
      const r = await fetch(url);
      if (!r.ok) {
        throw new Error('Could not load ' + url + ' (HTTP ' + r.status + '). Try refreshing the page.');
      }
      return new Uint8Array(await r.arrayBuffer());
    };
    const [coreJar, wrapperTemplate, velocityJar] = await Promise.all([
      fetchBytes('engine/pluginpulse-core.jar'),
      fetchBytes('engine/wrapper-template.class'),
      fetchBytes('engine/pluginpulse-velocity.jar'),
    ]);
    assets = { coreJar, wrapperTemplate, velocityJar };
    return assets;
  }

  function status(msg, kind) {
    const el = $('status');
    el.textContent = msg;
    el.className = 'status ' + (kind || '');
  }

  /** Plain-English notice. { title, lines:[], kind:'err'|'warn'|'ok', timeout }. */
  function toast({ title, lines, kind, timeout }) {
    const wrap = $('toasts');
    if (!wrap) return;
    const el = document.createElement('div');
    el.className = 'toast ' + (kind || '');
    if (title) {
      const h = document.createElement('strong');
      h.className = 'toast-title';
      h.textContent = title;
      el.appendChild(h);
    }
    (lines || []).forEach((line) => {
      const p = document.createElement('div');
      p.className = 'toast-line';
      p.textContent = line;
      el.appendChild(p);
    });
    const close = document.createElement('button');
    close.className = 'toast-x';
    close.type = 'button';
    close.textContent = '×';
    close.setAttribute('aria-label', 'Dismiss');
    el.appendChild(close);
    wrap.appendChild(el);
    requestAnimationFrame(() => el.classList.add('show'));
    const hide = () => { el.classList.remove('show'); setTimeout(() => el.remove(), 250); };
    const timer = setTimeout(hide, timeout || 10000);
    close.addEventListener('click', () => { clearTimeout(timer); hide(); });
  }

  function normalizeModrinth(val) {
    const s = val.trim();
    const m = s.match(/modrinth\.com\/(?:plugin|mod|project)\/([^/?#]+)/i);
    return m ? m[1] : s;
  }

  function normalizeGitHub(val) {
    const s = val.trim();
    const m = s.match(/github\.com\/([^/?#]+\/[^/?#]+)/i);
    return m ? m[1].replace(/\.git$/i, '') : s;
  }

  function normalizeHangar(val) {
    const s = val.trim();
    const m = s.match(/hangar\.papermc\.io\/([^/?#]+)\/([^/?#]+)/i);
    if (m) return m[1].toLowerCase() === 'projects' ? m[2] : m[1] + '/' + m[2];
    const trimmed = s.replace(/^\/+|\/+$/g, '');
    const parts = trimmed.split('/').filter(Boolean);
    if (parts.length === 2) {
      return parts[0].toLowerCase() === 'projects' ? parts[1] : parts[0] + '/' + parts[1];
    }
    return s;
  }

  function readOptions() {
    const modrinth = normalizeModrinth($('modrinth').value);
    const github = normalizeGitHub($('github').value);
    const hangar = normalizeHangar($('hangar').value);
    const jenkins = $('jenkins').value.trim();
    // Order the filled-in sources by their chosen priority (#1 first). Ties fall
    // back to the on-screen order (modrinth, github, hangar, jenkins).
    const prio = (id) => parseInt($(id + '-priority').value, 10) || 9;
    const sourceOrder = [
      { k: 'modrinth', v: modrinth, p: prio('modrinth'), d: 0 },
      { k: 'github', v: github, p: prio('github'), d: 1 },
      { k: 'hangar', v: hangar, p: prio('hangar'), d: 2 },
      { k: 'jenkins', v: jenkins, p: prio('jenkins'), d: 3 },
    ].filter((s) => s.v).sort((a, b) => a.p - b.p || a.d - b.d).map((s) => s.k);
    return {
      modrinth,
      github,
      hangar,
      jenkins,
      jenkinsArtifact: $('jenkinsArtifact').value.trim(),
      githubToken: $('githubToken').value.trim(),
      sourceOrder: sourceOrder,
      permission: $('permission').value.trim(),
      commandRoot: $('commandRoot').value.trim(),
      mode: $('mode').value,
      contact: $('contact').value.trim(),
      track: $('track').value.trim(),
      checkIntervalHours: $('interval').value ? parseInt($('interval').value, 10) : null,
      // Null unless the settle-in box is ticked; the hours field then falls back
      // to the same 18 the rest of PluginPulse uses.
      holdNewUpdatesHours: $('holdNew').checked
        ? (parseInt($('holdHours').value, 10) || 18)
        : null,
      hotReload: $('hotReload').checked,
      upgrade: $('upgrade').checked,
    };
  }

  function formatSize(bytes) {
    if (bytes < 1024) return bytes + ' bytes';
    if (bytes < 1024 * 1024) return (bytes / 1024).toFixed(0) + ' KB';
    return (bytes / (1024 * 1024)).toFixed(1) + ' MB';
  }

  /** Adopt a chosen/dropped file: swap the drop zone for the selected-file row. */
  function setFile(file) {
    $('previewOut').textContent = '';
    if (!file) return;
    if (!/\.jar$/i.test(file.name)) {
      toast({
        kind: 'err',
        title: 'That file isn\'t a plugin',
        lines: [
          'Plugins are ".jar" files. This one is "' + file.name + '".',
          'Look in your server\'s plugins folder for the file you want to update.',
        ],
      });
      return;
    }
    selectedFile = file;
    $('fileName').textContent = file.name;
    $('fileSize').textContent = formatSize(file.size);
    $('drop').hidden = true;
    $('fileChip').hidden = false;
    status('Ready. Preview it, or fill in the steps below.', '');
  }

  function clearFile() {
    selectedFile = null;
    $('file').value = '';
    $('previewOut').textContent = '';
    $('fileChip').hidden = true;
    $('drop').hidden = false;
    status('', '');
  }

  /** Drag-and-drop onto the zone, with the page-wide default drop suppressed. */
  function setupDropZone() {
    const zone = $('drop');
    const stop = (e) => { e.preventDefault(); e.stopPropagation(); };

    ['dragenter', 'dragover'].forEach((evt) => zone.addEventListener(evt, (e) => {
      stop(e);
      zone.classList.add('dragover');
    }));
    ['dragleave', 'dragend'].forEach((evt) => zone.addEventListener(evt, (e) => {
      stop(e);
      zone.classList.remove('dragover');
    }));
    zone.addEventListener('drop', (e) => {
      stop(e);
      zone.classList.remove('dragover');
      const file = e.dataTransfer && e.dataTransfer.files && e.dataTransfer.files[0];
      if (file) setFile(file);
    });

    // Without this, dropping slightly off-target makes the browser navigate to
    // the jar and the page (plus the user's filled-in fields) is lost.
    ['dragover', 'drop'].forEach((evt) =>
      window.addEventListener(evt, (e) => { e.preventDefault(); }));
  }

  async function fileBytes() {
    return new Uint8Array(await selectedFile.arrayBuffer());
  }

  async function preview() {
    if (!selectedFile) {
      toast({ kind: 'err', title: 'No jar chosen yet', lines: ['Pick a plugin .jar in step 1 first.'] });
      return;
    }
    try {
      status('Reading jar...', '');
      const info = await window.PPInjector.inspectJar(await fileBytes());
      const authors = info.authors && info.authors.length ? info.authors.join(', ') : 'not listed in the jar';
      $('previewOut').textContent =
        'Plugin           : ' + (info.name || '(no name listed inside the jar)') + '\n' +
        'Version          : ' + (info.version || '(not listed)') + '\n' +
        'Author(s)        : ' + authors + '\n' +
        'Runs on          : ' + info.platforms + '\n' +
        'Can be updated   : Yes' +
        (info.finalMain
          ? '\nNote             : this plugin needs a small adjustment first. The tool does it for you'
          : '') +
        (info.alreadyInjected ? '\nAlready has updates: Yes' : '');

      if (info.alreadyInjected) {
        status('This jar already has PluginPulse.', 'warn');
        toast({
          kind: 'warn',
          title: 'This jar already has PluginPulse',
          lines: [
            'To change its update settings, open Advanced settings in step 3, tick "This jar already has '
              + 'PluginPulse: change its settings", then Generate.',
          ],
        });
      } else {
        status('Looks good. Fill in the fields and Generate.', 'ok');
      }
    } catch (err) {
      status('Preview failed.', 'err');
      if (/no plugin\.yml/i.test(err.message)) {
        toast({
          kind: 'err',
          title: 'That doesn\'t look like a Paper, Spigot or Velocity plugin',
          lines: [
            'No plugin.yml, paper-plugin.yml or velocity-plugin.json with a main class was found inside the jar.',
            'Make sure you picked the plugin jar itself, not a library, a source archive, or a mod for a different platform.',
          ],
        });
      } else {
        toast({
          kind: 'err',
          title: 'Couldn\'t read that jar',
          lines: [err.message, 'If it is a valid plugin jar, try re-downloading it. The file may be corrupted.'],
        });
      }
    }
  }

  function download(bytes, name) {
    const blob = new Blob([bytes], { type: 'application/java-archive' });
    const url = URL.createObjectURL(blob);
    const a = document.createElement('a');
    a.href = url;
    a.download = name;
    document.body.appendChild(a);
    a.click();
    a.remove();
    setTimeout(() => URL.revokeObjectURL(url), 1000);
  }

  async function generate() {
    if (!selectedFile) {
      toast({ kind: 'err', title: 'No jar chosen yet', lines: ['Pick a plugin .jar in step 1 first.'] });
      return;
    }
    if (!$('rights').checked) {
      toast({ kind: 'err', title: 'One box left to tick',
        lines: ['Confirm in step 4 that you have the right to modify and redistribute this jar.'] });
      return;
    }
    const opts = readOptions();
    if (!opts.modrinth && !opts.github && !opts.hangar && !opts.jenkins) {
      toast({ kind: 'err', title: 'No update source given',
        lines: ['Fill in at least one of Modrinth, GitHub, Hangar, or Jenkins in step 2 so the plugin knows where to look.'] });
      return;
    }
    if (opts.jenkins && !/^https?:\/\//i.test(opts.jenkins)) {
      toast({ kind: 'err', title: 'Jenkins URL looks wrong',
        lines: ['Use the full job page URL, starting with https://, for example https://ci.athion.net/job/FastAsyncWorldEdit/'] });
      return;
    }
    if (opts.jenkinsArtifact && !opts.jenkins) {
      toast({ kind: 'err', title: 'Jenkins file filter without a Jenkins URL',
        lines: ['The Jenkins file filter box is filled in, but the Jenkins job URL box is empty. '
          + 'Fill in the Jenkins URL, or clear the filter box.'] });
      return;
    }
    if (opts.githubToken && !opts.github) {
      toast({ kind: 'err', title: 'Pass key without a GitHub project',
        lines: ['The pass key box is filled in but the GitHub box is empty. Fill in the GitHub project, '
          + 'or clear the pass key.'] });
      return;
    }
    // A literal key ends up readable inside the jar. That's fine for a jar that
    // stays put, and a bad idea for one being handed out, so say so once and let
    // them decide rather than blocking the download.
    if (opts.githubToken && !/^\$\{[^}]+\}$/.test(opts.githubToken)) {
      toast({ kind: 'warn', timeout: 20000, title: 'Your pass key goes inside this jar',
        lines: [
          'Anyone you give the jar to can read the key out of it and use it on your private project.',
          'Keep this jar on your own server. Or cancel, type ${GITHUB_TOKEN} in that box instead, and '
            + 'put the real key in a setting of that name on the server.',
        ] });
    }
    const btn = $('generate');
    btn.disabled = true;
    try {
      status('Generating...', '');
      const a = await loadAssets();
      const out = await window.PPInjector.injectJar(await fileBytes(), opts, a);
      const base = selectedFile.name.replace(/\.jar$/i, '');
      download(out, base + '-pulse.jar');
      status('Done. You created ' + base + '-pulse.jar.', 'ok');
      toast({ kind: 'ok', title: 'Updated jar downloaded',
        lines: [base + '-pulse.jar is in your downloads.', 'Test it on your own server before sharing it. The tool can\'t confirm the jar boots.'] });
      bumpCounter();
    } catch (err) {
      status('Could not process this jar.', 'err');
      toast({ kind: 'err', title: 'Couldn\'t generate the jar',
        lines: [err.message, 'Try Preview jar first to check the plugin can be processed.'] });
    } finally {
      btn.disabled = false;
    }
  }

  // Keep the four priority dropdowns a distinct 1-4 permutation: picking a
  // number another source already holds swaps that source onto the old value,
  // so two sources can never share a priority.
  function setupPriorities() {
    const selects = ['modrinth-priority', 'github-priority', 'hangar-priority', 'jenkins-priority'].map($);
    const prev = new Map(selects.map((s) => [s, s.value]));
    selects.forEach((sel) => {
      sel.addEventListener('change', () => {
        const clash = selects.find((o) => o !== sel && o.value === sel.value);
        if (clash) clash.value = prev.get(sel);
        selects.forEach((s) => prev.set(s, s.value));
      });
    });
  }

  window.addEventListener('DOMContentLoaded', () => {
    $('file').addEventListener('change', (e) => setFile(e.target.files[0] || null));
    $('clearFile').addEventListener('click', clearFile);
    setupDropZone();
    $('preview').addEventListener('click', preview);
    $('generate').addEventListener('click', generate);
    setupPriorities();
    const syncHoldHours = () => { $('holdHours').disabled = !$('holdNew').checked; };
    $('holdNew').addEventListener('change', syncHoldHours);
    syncHoldHours();
    if (SHOW_COUNTER) loadCounter();
  });
})();
