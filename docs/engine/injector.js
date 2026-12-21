/*
 * injector.js: in-browser WRAPPER-strategy injector. Does all class rewriting
 * through the constant-pool editor, so it needs no bytecode library and is
 * class-version agnostic. A final main class (the default for Kotlin plugins) is
 * de-finalized first so the wrapper can subclass it, clearing final only permits
 * subclassing, which is safe for a plugin main class. (The CLI, pluginpulse-inject,
 * instead instruments final mains in place; either produces a working updater.)
 *
 * injectJar(jarBytes, opts, assets) -> Promise<Uint8Array>
 *   opts   : { modrinth, github, githubToken, hangar, jenkins, jenkinsArtifact,
 *              permission, commandRoot, mode, contact, track,
 *              checkIntervalHours, holdNewUpdatesHours, hotReload, upgrade }
 *   assets : { coreJar: Uint8Array, wrapperTemplate: Uint8Array, velocityJar: Uint8Array }
 *
 * A Velocity plugin (velocity-plugin.json) gets the Velocity library and two
 * members added to its main class instead of a wrapper; a jar that ships both
 * a Bukkit and a Velocity main gets both.
 *
 * Requires JSZip (global) and PPClass (constant-pool.js).
 */
(function (root) {
  'use strict';

  const CP = root.PPClass || (typeof require !== 'undefined' ? require('./constant-pool.js') : null);
  const CORE_INTERNAL = 'io/github/darkstarworks/pluginpulse';
  const CORE_DOTTED = 'io.github.darkstarworks.pluginpulse';
  const MAIN_PLACEHOLDER = 'PP__MAIN__PLACEHOLDER';
  const PULSE_PLACEHOLDER = 'PP__PULSE__PLACEHOLDER';

  function getJSZip() {
    if (root.JSZip) return root.JSZip;
    if (typeof require !== 'undefined') return require('jszip');
    throw new Error('JSZip not available');
  }

  const dec = new TextDecoder('utf-8');
  const enc = new TextEncoder();

  /** Strip inline YAML comments and surrounding quotes from a scalar value. */
  function cleanYamlScalar(raw) {
    let s = String(raw).trim();
    if (s.startsWith("'") && s.length >= 2) {
      const end = s.indexOf("'", 1);
      if (end > 0) return s.slice(1, end);
    } else if (s.startsWith('"') && s.length >= 2) {
      const end = s.indexOf('"', 1);
      if (end > 0) return s.slice(1, end);
    }
    const hc = s.indexOf(' #');
    if (hc >= 0) s = s.slice(0, hc).trim();
    const tc = s.indexOf('\t#');
    if (tc >= 0) s = s.slice(0, tc).trim();
    return s.replace(/^['"]|['"]$/g, '');
  }

  /** Find all Bukkit descriptors (paper-plugin.yml preferred first). */
  async function readDescriptors(zip) {
    const found = [];
    for (const entry of ['paper-plugin.yml', 'plugin.yml']) {
      const file = zip.file(entry);
      if (!file) continue;
      const text = dec.decode(await file.async('uint8array'));
      // Top-level only: never match indented "main:" keys inside commands or nested blocks.
      const m = text.match(/^main:\s*(.+?)\s*$/m);
      if (m) {
        const main = cleanYamlScalar(m[1]);
        found.push({ entry, text, main });
      }
    }
    return found;
  }

  /** Find the primary descriptor (paper-plugin.yml preferred) and its main class. */
  async function readDescriptor(zip) {
    const list = await readDescriptors(zip);
    return list.length > 0 ? list[0] : null;
  }

  /** Recover the original main class name when upgrading an already-wrapped jar. */
  function effectiveMain(zip, main) {
    if (main && main.endsWith('__Pulse')) {
      const original = main.slice(0, -'__Pulse'.length);
      if (zip.file(original.replace(/\./g, '/') + '.class')) return original;
    }
    return main;
  }

  /** The Velocity descriptor and its main class, or null. */
  async function readVelocityDescriptor(zip) {
    const file = zip.file('velocity-plugin.json');
    if (!file) return null;
    const text = dec.decode(await file.async('uint8array'));
    let json = null;
    try {
      json = JSON.parse(text);
    } catch (e) {
      json = null;
    }
    const pick = (key) => {
      if (json && typeof json[key] === 'string') return json[key];
      const m = text.match(new RegExp('"' + key + '"\\s*:\\s*"([^"]*)"'));
      return m ? m[1] : null;
    };
    const main = pick('main');
    if (!main) return null;
    const authors = json && Array.isArray(json.authors) ? json.authors.filter((a) => typeof a === 'string') : [];
    return { entry: 'velocity-plugin.json', text, main, name: pick('name') || pick('id'), version: pick('version'), authors };
  }

  const NO_DESCRIPTOR = 'No plugin.yml, paper-plugin.yml or velocity-plugin.json with a main class.';

  function hasPluginPulse(zip) {
    return Object.keys(zip.files).some((p) =>
      p === 'pluginpulse/PluginPulse.class'
      || p.endsWith('/pluginpulse/PluginPulse.class')
      || p === 'pluginpulse/velocity/VelocityPulse.class'
      || p.endsWith('/pluginpulse/velocity/VelocityPulse.class')
      || p === CORE_INTERNAL + '/PluginPulse.class'
      || p === CORE_INTERNAL + '/velocity/VelocityPulse.class');
  }

  const YAML_LITERALS = new Set([
    'true', 'false', 'yes', 'no', 'on', 'off', 'y', 'n',
    'null', '~', '.nan', '.inf', '+.inf', '-.inf',
  ]);
  const YAML_NUMBER = /^[+-]?(?:0[xX][0-9a-fA-F_]+|0[oO][0-7_]+|0[bB][01_]+|[0-9][0-9_]*(?:\.[0-9_]*)?(?:[eE][+-]?[0-9]+)?|\.[0-9_]+(?:[eE][+-]?[0-9]+)?|[0-9]+(?::[0-5]?[0-9])+(?:\.[0-9_]*)?)$/;

  function yamlQuote(value) {
    return '"' + String(value)
      .replace(/\\/g, '\\\\')
      .replace(/"/g, '\\"')
      .replace(/\r/g, '\\r')
      .replace(/\n/g, '\\n')
      .replace(/\t/g, '\\t')
      .replace(/[\x00-\x08\x0b\x0c\x0e-\x1f\x7f]/g, '') + '"';
  }

  function yamlScalar(value) {
    const s = String(value).trim().replace(/[\r\n\t\x00-\x1f\x7f]/g, '');
    if (!s
      || !/^[A-Za-z0-9._/+\-:]+$/.test(s)
      || s.startsWith('-') || s.startsWith(':')
      || s.endsWith(':')
      || s === '---' || s === '...'
      || YAML_LITERALS.has(s.toLowerCase())
      || YAML_NUMBER.test(s)) {
      return yamlQuote(s);
    }
    return s;
  }

  function buildPulseYaml(o) {
    const lines = ['# Generated by the PluginPulse web tool.'];
    if (o.modrinth) lines.push('modrinth: ' + yamlScalar(o.modrinth));
    if (o.github) lines.push('github: ' + yamlScalar(o.github));
    // Quoted: a ${ENV_VAR} reference must not be read as a YAML alias/anchor.
    if (o.githubToken) lines.push('github-token: ' + yamlQuote(o.githubToken));
    if (o.hangar) lines.push('hangar: ' + yamlScalar(o.hangar));
    const effectiveMode = o.mode || 'notify';
    if (o.jenkins) {
      lines.push('jenkins: ' + yamlScalar(o.jenkins));
      if (o.jenkinsArtifact) lines.push('jenkins-artifact: ' + yamlQuote(o.jenkinsArtifact));
      if (effectiveMode !== 'check-only' && effectiveMode !== 'off') {
        // Jenkins publishes no checksums; without this, staging would refuse
        // every CI artifact (including when an admin clicks the button in notify mode).
        lines.push('require-hash: false');
      }
    }
    // Explicit check order (primary first). Only meaningful with 2+ sources.
    if (o.sourceOrder && o.sourceOrder.length > 1) {
      lines.push('source-order: [' + o.sourceOrder.map(yamlScalar).join(', ') + ']');
    }
    if (o.permission) lines.push('permission: ' + yamlScalar(o.permission));
    if (o.commandRoot) lines.push('command-root: ' + yamlScalar(o.commandRoot));
    if (o.contact) lines.push('user-agent-contact: ' + yamlQuote(o.contact));
    lines.push('mode: ' + yamlScalar(effectiveMode));
    if (o.checkIntervalHours) lines.push('check-interval-hours: ' + o.checkIntervalHours);
    // Settle-in wait: only written when asked for, so the library default (off) stands otherwise.
    if (o.holdNewUpdatesHours) {
      lines.push('hold-new-updates: true');
      lines.push('hold-new-updates-hours: ' + o.holdNewUpdatesHours);
    }
    if (o.track) lines.push('track: ' + yamlScalar(o.track));
    // The hot-reload module travels in the payload, so this key is honoured in a
    // browser-injected jar; the engine still refuses at runtime when unsafe.
    if (o.hotReload) lines.push('hot-reload: true');
    return lines.join('\n') + '\n';
  }

  function mainManifestSection(manifestBytes) {
    const text = dec.decode(manifestBytes);
    const crlf = text.indexOf('\r\n\r\n');
    const lf = text.indexOf('\n\n');
    let blank;
    if (crlf >= 0 && lf >= 0) {
      blank = Math.min(crlf, lf);
    } else {
      blank = crlf >= 0 ? crlf : lf;
    }
    const head = blank < 0 ? text : text.slice(0, blank) + '\n';
    return enc.encode(head);
  }

  function isSignatureEntry(name) {
    const u = name.toUpperCase();
    return u.startsWith('META-INF/') &&
      (u.endsWith('.SF') || u.endsWith('.RSA') || u.endsWith('.EC') || u.endsWith('.DSA'));
  }

  /** Pull human-readable metadata out of a plugin.yml / paper-plugin.yml body. */
  function parseMeta(text) {
    const scalar = (key) => {
      const m = text.match(new RegExp('^\\s*' + key + ':\\s*(.+?)\\s*$', 'm'));
      return m ? m[1].trim().replace(/^['"]|['"]$/g, '') : null;
    };
    const authors = [];
    const single = scalar('author');
    if (single) authors.push(single);
    const inline = text.match(/^\s*authors:\s*\[(.+?)\]\s*$/m);
    if (inline) {
      inline[1].split(',').forEach((a) => {
        const v = a.trim().replace(/^['"]|['"]$/g, '');
        if (v) authors.push(v);
      });
    } else {
      const block = text.match(/^\s*authors:\s*\n((?:[ \t]*-[ \t]*.+\n?)+)/m);
      if (block) {
        block[1].split('\n').forEach((line) => {
          const mm = line.match(/^[ \t]*-[ \t]*(.+?)\s*$/);
          if (mm) authors.push(mm[1].replace(/^['"]|['"]$/g, ''));
        });
      }
    }
    return {
      name: scalar('name'),
      version: scalar('version'),
      authors: [...new Set(authors.filter(Boolean))],
    };
  }

  /** Inspect without modifying, powers the "Preview jar" button. */
  async function inspectJar(jarBytes) {
    const JSZip = getJSZip();
    const zip = await JSZip.loadAsync(jarBytes);
    const desc = await readDescriptor(zip);
    const vel = await readVelocityDescriptor(zip);
    if (!desc && !vel) throw new Error(NO_DESCRIPTOR);
    let finalMain = false;
    let meta = vel ? { name: vel.name, version: vel.version, authors: vel.authors } : null;
    if (desc) {
      const mainEntry = zip.file(effectiveMain(zip, desc.main).replace(/\./g, '/') + '.class');
      if (mainEntry) finalMain = CP.isFinal(await mainEntry.async('uint8array'));
      meta = parseMeta(desc.text);
    }
    const platforms = [desc ? 'Paper/Spigot' : null, vel ? 'Velocity' : null].filter(Boolean).join(' and ');
    return {
      descriptor: [desc && desc.entry, vel && vel.entry].filter(Boolean).join(' + '),
      main: desc ? desc.main : vel.main,
      velocityMain: vel ? vel.main : null,
      platforms,
      name: meta.name,
      version: meta.version,
      authors: meta.authors,
      finalMain,
      alreadyInjected: hasPluginPulse(zip),
      strategy: !desc ? 'VELOCITY (adds two members to the main class)'
        : (finalMain ? 'WRAPPER (clears the class final flag)' : 'WRAPPER') + (vel ? ' + VELOCITY' : ''),
    };
  }

  /** Copy the library jar into the target zip, relocated under relocInternal. */
  async function addRelocated(zip, libJar, relocInternal, relocDotted) {
    const JSZip = getJSZip();
    const libZip = await JSZip.loadAsync(libJar);
    for (const path of Object.keys(libZip.files)) {
      const f = libZip.files[path];
      if (f.dir) continue;
      if (path.startsWith('META-INF/') || path === 'module-info.class') continue;
      let data = await f.async('uint8array');
      let newPath = path;
      if (path.startsWith(CORE_INTERNAL + '/')) {
        newPath = relocInternal + '/' + path.slice(CORE_INTERNAL.length + 1);
      }
      if (path.endsWith('.class')) {
        data = CP.editClassUtf8(data, [
          [CORE_INTERNAL, relocInternal],
          [CORE_DOTTED, relocDotted],
        ]);
      }
      zip.file(newPath, data);
    }
  }

  async function injectJar(jarBytes, opts, assets) {
    const JSZip = getJSZip();
    const zip = await JSZip.loadAsync(jarBytes);

    const descs = await readDescriptors(zip);
    const desc = descs.length > 0 ? descs[0] : null;
    const vel = await readVelocityDescriptor(zip);
    if (!desc && !vel) throw new Error(NO_DESCRIPTOR);
    if (!opts.modrinth && !opts.github && !opts.hangar && !opts.jenkins) {
      throw new Error('Provide at least one update source (Modrinth, GitHub, Hangar, or Jenkins).');
    }
    const alreadyInjected = hasPluginPulse(zip);
    if (alreadyInjected && !opts.upgrade) {
      throw new Error('This jar already contains PluginPulse. Enable "re-inject" to proceed.');
    }

    const baseMain = desc ? effectiveMain(zip, desc.main) : vel.main;
    const mainInternal = baseMain.replace(/\./g, '/');
    const slash = mainInternal.lastIndexOf('/');
    const pkgInternal = slash >= 0 ? mainInternal.slice(0, slash) : '';
    const relocInternal = pkgInternal ? pkgInternal + '/pluginpulse' : 'pluginpulse';
    const relocDotted = relocInternal.replace(/\//g, '.');

    if (alreadyInjected) {
      for (const path of Object.keys(zip.files)) {
        if (path.startsWith(relocInternal + '/')) zip.remove(path);
      }
    }

    if (desc) {
      const mainPath = mainInternal + '.class';
      const mainEntry = zip.file(mainPath);
      if (mainEntry) {
        // Kotlin compiles every class as final by default, which would stop the
        // wrapper from subclassing the main. Clear ACC_FINAL on the class (and on
        // the two lifecycle methods the wrapper overrides, for the rare method-final
        // plugin). Removing final only permits subclassing, safe for a main class.
        const mainBytes = await mainEntry.async('uint8array');
        zip.file(mainPath, CP.definalize(mainBytes, ['onEnable', 'onDisable']));
      }

      // 1. Relocate the core into the target's package.
      await addRelocated(zip, assets.coreJar, relocInternal, relocDotted);

      // 2. Instantiate the wrapper from the template.
      const wrapperBytes = CP.editClassUtf8(assets.wrapperTemplate, [
        [MAIN_PLACEHOLDER, mainInternal],
        [PULSE_PLACEHOLDER, relocInternal],
      ]);
      zip.file(mainInternal + '__Pulse.class', wrapperBytes);

      // 3. Re-point main: to the wrapper in every matching descriptor (text edit preserves comments).
      for (const d of descs) {
        if (d.main === desc.main || d.main === baseMain) {
          const newText = d.text.replace(/^(main:\s*).*$/m, (_, p1) => p1 + baseMain + '__Pulse');
          zip.file(d.entry, enc.encode(newText));
        }
      }
    }

    if (vel) {
      // Velocity: the library for proxies, and the hook on the main class.
      // velocity-plugin.json stays as it is.
      await addRelocated(zip, assets.velocityJar, relocInternal, relocDotted);
      const velPath = vel.main.replace(/\./g, '/') + '.class';
      const velEntry = zip.file(velPath);
      if (!velEntry) throw new Error('The Velocity main class ' + vel.main + ' is missing from the jar.');
      zip.file(velPath, CP.addVelocityHook(await velEntry.async('uint8array'), relocInternal));
    }

    // 4. Add pluginpulse.yml.
    zip.file('pluginpulse.yml', enc.encode(buildPulseYaml(opts)));

    // 5. Drop any signature (adding classes voids it anyway) and trim the manifest.
    let hadSignature = false;
    for (const path of Object.keys(zip.files)) {
      if (isSignatureEntry(path)) {
        hadSignature = true;
        zip.remove(path);
      }
    }
    if (hadSignature) {
      for (const path of Object.keys(zip.files)) {
        if (path.toUpperCase() === 'META-INF/MANIFEST.MF') {
          const data = await zip.file(path).async('uint8array');
          zip.file(path, mainManifestSection(data));
          break;
        }
      }
    }

    return zip.generateAsync({ type: 'uint8array', compression: 'DEFLATE' });
  }

  const api = { injectJar, inspectJar, readDescriptor, buildPulseYaml };
  if (typeof module !== 'undefined' && module.exports) module.exports = api;
  root.PPInjector = api;
})(typeof window !== 'undefined' ? window : globalThis);
