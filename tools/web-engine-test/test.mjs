/*
 * Structural self-test for the in-browser injection engine. Builds a sample
 * plugin jar, runs the JS injector against the real emitted assets
 * (docs/engine/pluginpulse-core.jar + wrapper-template.class), and asserts the
 * output is wired the same way the Java reference engine wires it.
 *
 *   node test.mjs
 */
import { readFileSync } from 'node:fs';
import { fileURLToPath } from 'node:url';
import { dirname, resolve } from 'node:path';
import { createRequire } from 'node:module';

const require = createRequire(import.meta.url);
const JSZip = require('jszip');
globalThis.JSZip = JSZip;

const here = dirname(fileURLToPath(import.meta.url));
const engine = resolve(here, '../../docs/engine');
const CP = require(resolve(engine, 'constant-pool.js'));
const PPI = require(resolve(engine, 'injector.js'));

let failures = 0;
function ok(cond, msg) {
  if (cond) { console.log('  ok  - ' + msg); }
  else { console.error('  FAIL- ' + msg); failures++; }
}

function utf8Strings(classBytes) {
  const parsed = CP.parseClass(classBytes);
  const dec = new TextDecoder('latin1');
  return parsed.entries.filter((e) => e.tag === 1).map((e) => dec.decode(e.data));
}

async function buildSampleJar(main) {
  const zip = new JSZip();
  zip.file('plugin.yml', 'name: Sample\nversion: "1.0.0"\nmain: ' + main + '\napi-version: "1.20"\n');
  // A resource so we can confirm unrelated entries survive.
  zip.file('config.yml', 'hello: world\n');
  return zip.generateAsync({ type: 'uint8array' });
}

async function main() {
  const coreJar = new Uint8Array(readFileSync(resolve(engine, 'pluginpulse-core.jar')));
  const wrapperTemplate = new Uint8Array(readFileSync(resolve(engine, 'wrapper-template.class')));
  const assets = { coreJar, wrapperTemplate };

  const jar = await buildSampleJar('com.example.demo.DemoPlugin');
  const opts = {
    modrinth: 'demo-slug', permission: 'demo.admin', commandRoot: '/demo',
    mode: 'notify', contact: 'me@example.com', checkIntervalHours: 6,
    holdNewUpdatesHours: 18, hotReload: true,
    github: 'me/private-plugin', githubToken: '${GITHUB_TOKEN}',
  };
  const out = await PPI.injectJar(jar, opts, assets);
  const zip = await JSZip.loadAsync(out);
  const names = Object.keys(zip.files);

  const pkg = 'com/example/demo';
  ok(names.includes(pkg + '/DemoPlugin__Pulse.class'), 'wrapper class present at ' + pkg + '/DemoPlugin__Pulse.class');
  ok(names.includes(pkg + '/pluginpulse/PluginPulse.class'), 'core relocated under target package');
  ok(!names.some((n) => n.startsWith('io/github/darkstarworks/pluginpulse/')), 'no core class left at the original path');
  ok(names.includes('config.yml'), 'unrelated resources preserved');
  ok(names.includes('pluginpulse.yml'), 'pluginpulse.yml added');

  const desc = await zip.file('plugin.yml').async('string');
  ok(/main:\s*com\.example\.demo\.DemoPlugin__Pulse/.test(desc), 'main: re-pointed to the wrapper');

  const pulseYml = await zip.file('pluginpulse.yml').async('string');
  ok(pulseYml.includes('modrinth: demo-slug'), 'pluginpulse.yml carries the source');
  ok(pulseYml.includes('command-root: /demo'), 'pluginpulse.yml carries command-root');
  ok(pulseYml.includes('hold-new-updates: true') && pulseYml.includes('hold-new-updates-hours: 18'),
    'pluginpulse.yml carries the settle-in wait');
  // Quoted, or snakeyaml reads ${...} as an alias and the private repo breaks.
  ok(pulseYml.includes('github-token: "${GITHUB_TOKEN}"'), 'pluginpulse.yml quotes the github token');
  ok(pulseYml.includes('hot-reload: true'), 'pluginpulse.yml carries hot-reload');
  // hot-reload only does anything if the module rode along in the payload and
  // was relocated with the rest: ReloadEngines looks for it beside itself.
  ok(names.includes(pkg + '/pluginpulse/hotreload/HotReloadEngine.class'),
    'hot-reload module relocated into the target package');

  // Wrapper Utf8 constants fully substituted (no placeholders left).
  const wrapper = await zip.file(pkg + '/DemoPlugin__Pulse.class').async('uint8array');
  const ws = utf8Strings(wrapper);
  ok(ws.some((s) => s === pkg + '/DemoPlugin__Pulse'), 'wrapper this_class substituted');
  ok(ws.some((s) => s === pkg + '/DemoPlugin'), 'wrapper superclass = target main');
  ok(ws.some((s) => s === pkg + '/pluginpulse/PluginPulse'), 'wrapper references relocated PluginPulse');
  ok(!ws.some((s) => s.includes('PP__MAIN__PLACEHOLDER') || s.includes('PP__PULSE__PLACEHOLDER')),
    'no placeholder tokens remain in the wrapper');

  // Relocated core class carries no reference to the old package.
  const pp = await zip.file(pkg + '/pluginpulse/PluginPulse.class').async('uint8array');
  const ps = utf8Strings(pp);
  ok(!ps.some((s) => s.includes('io/github/darkstarworks/pluginpulse') || s.includes('io.github.darkstarworks.pluginpulse')),
    'relocated PluginPulse has no old-package references');

  // Same for the hot-reload module: it reaches back into core types, so a missed
  // rewrite there would only surface as a NoClassDefFoundError mid-reload.
  const hre = await zip.file(pkg + '/pluginpulse/hotreload/HotReloadEngine.class').async('uint8array');
  ok(!utf8Strings(hre).some((s) => s.includes('io/github/darkstarworks/pluginpulse') || s.includes('io.github.darkstarworks.pluginpulse')),
    'relocated hot-reload engine has no old-package references');
  ok(ps.some((s) => s.includes(pkg + '/pluginpulse')), 'relocated PluginPulse references the new package');

  // isFinal detection sanity: a non-final wrapper reads as non-final.
  ok(!CP.isFinal(wrapper), 'generated wrapper is not final');

  // definalize: a final class (as Kotlin emits every plugin main) is cleared so
  // the wrapper can subclass it, and the constant pool is left untouched.
  const forced = CP.parseClass(wrapperTemplate);
  forced.tail[1] |= 0x10; // force ACC_FINAL on
  const finalBytes = CP.serializeClass(forced);
  ok(CP.isFinal(finalBytes), 'test fixture reads as final before definalize');
  const cleared = CP.definalize(finalBytes, ['onEnable', 'onDisable']);
  ok(!CP.isFinal(cleared), 'definalize clears the class final flag');
  ok(CP.parseClass(cleared).entries.length === forced.entries.length,
    'definalize leaves the constant pool unchanged');

  // Jenkins source: yaml carries the job URL, artifact regex, and, because
  // Jenkins publishes no checksums: require-hash: false in download/notify modes.
  const jJar = await buildSampleJar('com.example.demo.DemoPlugin');
  const jOut = await PPI.injectJar(jJar, {
    jenkins: 'https://ci.athion.net/job/FastAsyncWorldEdit/', jenkinsArtifact: 'Paper',
    mode: 'download', contact: 'me@example.com',
  }, assets);
  const jYml = await (await JSZip.loadAsync(jOut)).file('pluginpulse.yml').async('string');
  ok(jYml.includes('jenkins: https://ci.athion.net/job/FastAsyncWorldEdit/'), 'pluginpulse.yml carries jenkins job URL');
  ok(jYml.includes('jenkins-artifact: "Paper"'), 'pluginpulse.yml carries jenkins-artifact regex');
  ok(jYml.includes('require-hash: false'), 'download mode with Jenkins emits require-hash: false');
  ok(!pulseYml.includes('require-hash'), 'non-Jenkins config does not touch require-hash');
  ok(!jYml.includes('hold-new-updates'), 'settle-in wait is left out when the box is unticked');

  // Jenkins with default notify mode must also emit require-hash: false (clickable Download button).
  const jnYml = PPI.buildPulseYaml({ jenkins: 'https://ci.example.org/job/X/', mode: 'notify' });
  ok(jnYml.includes('require-hash: false'), 'notify mode with Jenkins emits require-hash: false');
  const jcYml = PPI.buildPulseYaml({ jenkins: 'https://ci.example.org/job/X/', mode: 'check-only' });
  ok(!jcYml.includes('require-hash'), 'check-only mode with Jenkins leaves require-hash alone');

  // Re-injecting (upgrade: true) must NOT double-wrap into __Pulse__Pulse.
  const wrappedZip = new JSZip();
  wrappedZip.file('plugin.yml', 'name: Sample\nversion: "1.0.0"\nmain: com.example.demo.DemoPlugin\n');
  wrappedZip.file(pkg + '/DemoPlugin.class', wrapperTemplate);
  const firstOut = await PPI.injectJar(await wrappedZip.generateAsync({ type: 'uint8array' }), opts, assets);
  const secondOut = await PPI.injectJar(firstOut, { ...opts, upgrade: true }, assets);
  const secondZip = await JSZip.loadAsync(secondOut);
  const secondDesc = await secondZip.file('plugin.yml').async('string');
  ok(secondDesc.includes('main: com.example.demo.DemoPlugin__Pulse') && !secondDesc.includes('__Pulse__Pulse'),
    'upgrade re-injection does not double-wrap main:');
  ok(!Object.keys(secondZip.files).some((n) => n.endsWith('__Pulse__Pulse.class')),
    'upgrade re-injection does not emit __Pulse__Pulse.class');

  // Dual paper-plugin.yml + plugin.yml rewrites both, leaves indented main: alone.
  const dualZip = new JSZip();
  dualZip.file('paper-plugin.yml', 'name: Dual\nversion: "1.0"\nmain: com.example.demo.DualMain\n');
  dualZip.file('plugin.yml',
    'name: Dual\nversion: "1.0"\nmain: com.example.demo.DualMain\ncommands:\n  foo:\n    main: untouched\n');
  const dualOut = await PPI.injectJar(await dualZip.generateAsync({ type: 'uint8array' }), opts, assets);
  const dualRes = await JSZip.loadAsync(dualOut);
  const dualPaper = await dualRes.file('paper-plugin.yml').async('string');
  const dualLegacy = await dualRes.file('plugin.yml').async('string');
  ok(dualPaper.includes('main: com.example.demo.DualMain__Pulse'), 'dual paper-plugin.yml rewritten');
  ok(dualLegacy.includes('main: com.example.demo.DualMain__Pulse') && dualLegacy.includes('    main: untouched'),
    'dual plugin.yml rewritten and indented main: preserved');

  // YAML escaping prevents newline injection.
  const escYml = PPI.buildPulseYaml({ modrinth: 'x', contact: 'a"\ninjected: true' });
  ok(!escYml.includes('\ninjected: true') && escYml.includes('\\"\\ninjected: true'),
    'buildPulseYaml escapes quotes and newlines');

  // YAML 1.1 literals and numbers are quoted so SnakeYAML keeps them as strings.
  const y11 = PPI.buildPulseYaml({ modrinth: 'no', mode: 'off', track: '1.20' });
  ok(y11.includes('mode: "off"'), 'buildPulseYaml quotes mode: "off"');
  ok(y11.includes('track: "1.20"'), 'buildPulseYaml quotes track: "1.20"');
  ok(y11.includes('modrinth: "no"'), 'buildPulseYaml quotes modrinth: "no"');

  // Default-package main class detection and upgrade.
  const rootZip = new JSZip();
  rootZip.file('plugin.yml', 'name: Root\nversion: "1.0"\nmain: RootPlugin\n');
  rootZip.file('RootPlugin.class', wrapperTemplate);
  const rootFirst = await PPI.injectJar(await rootZip.generateAsync({ type: 'uint8array' }), opts, assets);
  const rootInfo = await PPI.inspectJar(rootFirst);
  ok(rootInfo.alreadyInjected === true, 'default-package RootPlugin detected as alreadyInjected');
  const rootSecond = await PPI.injectJar(rootFirst, { ...opts, upgrade: true }, assets);
  const rootSecondDesc = await (await JSZip.loadAsync(rootSecond)).file('plugin.yml').async('string');
  ok(rootSecondDesc.includes('main: RootPlugin__Pulse') && !rootSecondDesc.includes('__Pulse__Pulse'),
    'default-package RootPlugin upgrades cleanly without double-wrap');

  // Signed jar with mixed line endings trims MANIFEST.MF at the earliest blank line.
  const sigZip = new JSZip();
  sigZip.file('plugin.yml', 'name: Sig\nversion: "1.0"\nmain: com.example.sig.SigPlugin\n');
  sigZip.file('META-INF/MANIFEST.MF', 'Manifest-Version: 1.0\n\nName: Foo.class\r\n\r\nSHA-256-Digest: xyz=\r\n');
  sigZip.file('META-INF/TEST.SF', 'Signature-Version: 1.0\n');
  sigZip.file('META-INF/TEST.RSA', new Uint8Array([1, 2, 3]));
  const sigOut = await PPI.injectJar(await sigZip.generateAsync({ type: 'uint8array' }), opts, assets);
  const sigRes = await JSZip.loadAsync(sigOut);
  const sigManifest = await sigRes.file('META-INF/MANIFEST.MF').async('string');
  ok(!sigRes.file('META-INF/TEST.SF') && !sigRes.file('META-INF/TEST.RSA'), 'signature files stripped');
  ok(sigManifest.includes('Manifest-Version: 1.0') && !sigManifest.includes('Name: Foo.class'),
    'mixed-line-ending MANIFEST.MF trimmed at earliest blank line');

  await velocityCases(assets);

  console.log(failures === 0 ? '\nALL PASSED' : '\n' + failures + ' FAILED');
  process.exit(failures === 0 ? 0 : 1);
}

/**
 * Velocity: the main class gets the hook in place, velocity-plugin.json is left
 * alone, and the proxy library rides along. Uses the injector test fixture as a
 * real compiled main class, so run the Java tests first. Pass an output path to
 * keep the generated jar for a JVM load check.
 */
async function velocityCases(assets) {
  const fixture = resolve(here, '../../pluginpulse-inject/build/classes/java/test/'
    + 'io/github/darkstarworks/pluginpulse/inject/fixture/SampleVelocityPlugin.class');
  const mainInternal = 'io/github/darkstarworks/pluginpulse/inject/fixture/SampleVelocityPlugin';
  const json = '{"id":"sample","name":"Sample","version":"1.0.0","main":"' + mainInternal.replace(/\//g, '.') + '"}';
  const zip = new JSZip();
  zip.file(mainInternal + '.class', readFileSync(fixture));
  zip.file('velocity-plugin.json', json);
  const jar = await zip.generateAsync({ type: 'uint8array' });
  const velAssets = { ...assets, velocityJar: new Uint8Array(readFileSync(resolve(engine, 'pluginpulse-velocity.jar'))) };

  const info = await PPI.inspectJar(jar);
  ok(info.platforms === 'Velocity', 'preview reports a Velocity plugin');
  ok(info.name === 'Sample' && info.version === '1.0.0', 'preview reads name and version from velocity-plugin.json');

  const out = await PPI.injectJar(jar, { modrinth: 'demo-slug', mode: 'notify', contact: 'me@example.com' }, velAssets);
  const outZip = await JSZip.loadAsync(out);
  const names = Object.keys(outZip.files);
  const reloc = 'io/github/darkstarworks/pluginpulse/inject/fixture/pluginpulse';
  ok(await outZip.file('velocity-plugin.json').async('string') === json, 'velocity-plugin.json left as it was');
  ok(names.includes(reloc + '/velocity/VelocityPulse.class'), 'Velocity library relocated under the target package');
  ok(!names.includes(reloc + '/PluginPulse.class'), 'no Paper library in a Velocity-only jar');
  ok(!names.some((n) => n.endsWith('__Pulse.class')), 'no wrapper class for Velocity');

  const hooked = await outZip.file(mainInternal + '.class').async('uint8array');
  const hs = utf8Strings(hooked);
  ok(hs.includes('pluginpulse$proxy') && hs.includes('pluginpulse$init'), 'main class gains the field and handler');
  ok(hs.includes(reloc + '/velocity/VelocityPulse'), 'handler calls the relocated VelocityPulse');
  ok(hs.includes('Lcom/google/inject/Inject;') && hs.includes('Lcom/velocitypowered/api/event/Subscribe;'),
    'field and handler carry @Inject and @Subscribe');
  const again = CP.addVelocityHook(hooked, reloc);
  ok(again.length === hooked.length, 're-injecting does not add the hook twice');

  const keep = process.argv[2];
  if (keep) {
    (await import('node:fs')).writeFileSync(keep, out);
    console.log('  kept Velocity output at ' + keep);
  }
}

main().catch((e) => { console.error(e); process.exit(1); });
