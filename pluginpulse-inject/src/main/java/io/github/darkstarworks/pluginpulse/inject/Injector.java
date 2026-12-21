package io.github.darkstarworks.pluginpulse.inject;

import me.lucko.jarrelocator.JarRelocator;
import me.lucko.jarrelocator.Relocation;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.regex.MatchResult;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

/**
 * Wires PluginPulse into a compiled plugin jar without its source:
 * relocate the library under the target's own package, add a wrapper subclass
 * (or instrument a final main in place) and re-point {@code main:}, add the
 * Velocity hook when the jar is a Velocity plugin, and drop in a
 * {@code pluginpulse.yml}. The reference engine the in-browser JS is golden-tested against.
 */
public final class Injector {

    private static final Pattern MAIN_LINE = Pattern.compile("(?m)^(main:\\s*).*$");
    private static final String CORE_PACKAGE = "io.github.darkstarworks.pluginpulse";
    private static final String BUKKIT_PAYLOAD = "/payload/pluginpulse-core.jar.payload";
    private static final String VELOCITY_PAYLOAD = "/payload/pluginpulse-velocity.jar.payload";

    /** What an injection did: surfaced by the CLI. */
    public record Result(Strategy strategy, String main, String wrapperOrMain,
                         String relocatedPackage, boolean strippedSignature, String velocityMain) {
    }

    public Injector() {
    }

    public JarInspector.Inspection inspect(Path input) throws IOException {
        return JarInspector.inspect(input);
    }

    public Result inject(Path input, Path output, InjectOptions options) throws IOException {
        if (!options.hasSource()) {
            throw new IllegalArgumentException("At least one of --modrinth/--github/--hangar is required.");
        }
        JarInspector.Inspection insp = JarInspector.inspect(input);
        if (insp.alreadyInjected() && !options.upgrade()) {
            throw new IllegalStateException("Jar already contains PluginPulse; pass --upgrade to re-inject.");
        }
        Descriptor primary = insp.primary();
        String baseMain;
        try (ZipFile zip = new ZipFile(input.toFile())) {
            baseMain = insp.descriptor() != null
                    ? JarInspector.effectiveMain(zip, primary.main())
                    : primary.main();
        }
        String mainInternal = baseMain.replace('.', '/');
        int slash = mainInternal.lastIndexOf('/');
        String pkgInternal = slash >= 0 ? mainInternal.substring(0, slash) : "";
        String relocatedBaseInternal = pkgInternal.isEmpty() ? "pluginpulse" : pkgInternal + "/pluginpulse";
        String relocatedPackage = relocatedBaseInternal.replace('/', '.');
        String oldRelocPrefix = insp.alreadyInjected() ? relocatedBaseInternal + "/" : null;

        List<Path> payloads = new ArrayList<>();
        try {
            if (insp.descriptor() != null) payloads.add(relocatePayload(BUKKIT_PAYLOAD, relocatedPackage));
            if (insp.velocity() != null) payloads.add(relocatePayload(VELOCITY_PAYLOAD, relocatedPackage));

            // Entries written in place of the input's own.
            Map<String, byte[]> replaced = new LinkedHashMap<>();
            String wrapperOrMain = baseMain;
            if (insp.descriptor() != null) {
                wrapperOrMain = wireBukkit(input, insp, baseMain, relocatedBaseInternal, replaced);
            }
            Descriptor v = insp.velocity();
            if (v != null) {
                String entry = v.main().replace('.', '/') + ".class";
                byte[] bytes = replaced.get(entry);
                if (bytes == null) {
                    try (ZipFile zip = new ZipFile(input.toFile())) {
                        bytes = JarInspector.readClass(zip, v.main());
                    }
                }
                if (bytes == null) {
                    throw new IOException("Velocity main class " + v.main() + " is missing from the jar.");
                }
                try {
                    replaced.put(entry, VelocityHook.addHook(bytes, relocatedBaseInternal));
                } catch (RuntimeException e) {
                    throw new IOException("Cannot add the Velocity hook to " + v.main()
                            + " (likely an unsupported class-file version). " + e.getMessage(), e);
                }
            }
            replaced.put("pluginpulse.yml", PulseYaml.build(options).getBytes(StandardCharsets.UTF_8));

            Set<String> written = new HashSet<>();
            Path absOutput = output.toAbsolutePath();
            Path tmpOut = Files.createTempFile(absOutput.getParent(), "pp-inject-", ".tmp");
            try {
                try (ZipOutputStream out = new ZipOutputStream(Files.newOutputStream(tmpOut))) {
                    copyInput(input, out, replaced.keySet(), oldRelocPrefix, insp.signed(), written);
                    for (Path payload : payloads) addCoreClasses(payload, out, written);
                    for (Map.Entry<String, byte[]> e : replaced.entrySet()) put(out, e.getKey(), e.getValue(), written);
                }
                try {
                    Files.move(tmpOut, absOutput,
                            java.nio.file.StandardCopyOption.REPLACE_EXISTING,
                            java.nio.file.StandardCopyOption.ATOMIC_MOVE);
                } catch (IOException atomicFailed) {
                    Files.move(tmpOut, absOutput, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                }
            } finally {
                Files.deleteIfExists(tmpOut);
            }
            return new Result(insp.strategy(), baseMain, wrapperOrMain, relocatedPackage, insp.signed(),
                    v != null ? v.main() : null);
        } finally {
            for (Path payload : payloads) Files.deleteIfExists(payload);
        }
    }

    // ==== Strategies ====

    /** Add the Bukkit wiring to {@code replaced}; returns the class the descriptor now points at. */
    private String wireBukkit(Path input, JarInspector.Inspection insp, String baseMain,
                              String relocatedBaseInternal, Map<String, byte[]> replaced) throws IOException {
        Descriptor d = insp.descriptor();
        Descriptor secondary = insp.secondaryDescriptor();
        if (insp.strategy() == Strategy.WRAPPER) {
            String wrapperFqn = WrapperGenerator.wrapperName(baseMain);
            String mainEntry = baseMain.replace('.', '/') + ".class";
            try (ZipFile zip = new ZipFile(input.toFile())) {
                byte[] mainBytes = JarInspector.readClass(zip, baseMain);
                if (mainBytes != null) {
                    byte[] cleared = clearFinalMethods(mainBytes, Set.of("onEnable", "onDisable"));
                    if (cleared != mainBytes) {
                        replaced.put(mainEntry, cleared);
                    }
                }
            }
            replaced.put(wrapperFqn.replace('.', '/') + ".class",
                    WrapperGenerator.generate(baseMain, relocatedBaseInternal));
            replaced.put(d.entry(), rewriteMain(d.rawText(), wrapperFqn).getBytes(StandardCharsets.UTF_8));
            if (secondary != null && (secondary.main().equals(d.main()) || secondary.main().equals(baseMain))) {
                replaced.put(secondary.entry(), rewriteMain(secondary.rawText(), wrapperFqn).getBytes(StandardCharsets.UTF_8));
            }
            return wrapperFqn;
        }
        String mainEntry = baseMain.replace('.', '/') + ".class";
        byte[] mainBytes;
        try (ZipFile zip = new ZipFile(input.toFile())) {
            mainBytes = JarInspector.readClass(zip, baseMain);
        }
        if (mainBytes == null) {
            throw new IOException("Final main class " + baseMain + " could not be read for instrumentation.");
        }
        try {
            // main: is unchanged for INSTRUMENT: the descriptor is copied verbatim.
            replaced.put(mainEntry, Instrumenter.instrument(mainBytes, relocatedBaseInternal));
        } catch (RuntimeException e) {
            throw new IOException("Cannot instrument final main " + baseMain
                    + " (likely an unsupported class-file version); no wrapper fallback is possible "
                    + "for a final class. " + e.getMessage(), e);
        }
        return baseMain;
    }

    /** Clear ACC_FINAL on the named methods (version-agnostic constant-pool walk). */
    private static byte[] clearFinalMethods(byte[] classBytes, Set<String> methodNames) {
        java.nio.ByteBuffer b = java.nio.ByteBuffer.wrap(classBytes);
        if (b.getInt(0) != 0xCAFEBABE) return classBytes;
        int count = b.getShort(8) & 0xFFFF;
        String[] utf8 = new String[count];
        int p = 10;
        for (int i = 1; i < count; i++) {
            int tag = classBytes[p++] & 0xFF;
            if (tag == 1) {
                int len = b.getShort(p) & 0xFFFF;
                utf8[i] = new String(classBytes, p + 2, len, StandardCharsets.UTF_8);
                p += 2 + len;
                continue;
            }
            p += switch (tag) {
                case 7, 8, 16, 19, 20 -> 2;
                case 15 -> 3;
                case 3, 4, 9, 10, 11, 12, 17, 18 -> 4;
                case 5, 6 -> 8;
                default -> throw new IllegalArgumentException("Unknown constant pool tag " + tag);
            };
            if (tag == 5 || tag == 6) i++;
        }
        p += 6; // access, this, super
        p += 2 + (b.getShort(p) & 0xFFFF) * 2; // interfaces
        int fieldCount = b.getShort(p) & 0xFFFF;
        p += 2;
        for (int i = 0; i < fieldCount; i++) {
            int attrs = b.getShort(p + 6) & 0xFFFF;
            p += 8;
            for (int a = 0; a < attrs; a++) p += 6 + b.getInt(p + 2);
        }
        int methodCount = b.getShort(p) & 0xFFFF;
        p += 2;
        byte[] out = null;
        java.nio.ByteBuffer ob = null;
        for (int i = 0; i < methodCount; i++) {
            int access = b.getShort(p) & 0xFFFF;
            int nameIdx = b.getShort(p + 2) & 0xFFFF;
            if ((access & ClassAccess.ACC_FINAL) != 0 && nameIdx > 0 && nameIdx < utf8.length
                    && methodNames.contains(utf8[nameIdx])) {
                if (out == null) {
                    out = classBytes.clone();
                    ob = java.nio.ByteBuffer.wrap(out);
                }
                ob.putShort(p, (short) (access & ~ClassAccess.ACC_FINAL));
            }
            int attrs = b.getShort(p + 6) & 0xFFFF;
            p += 8;
            for (int a = 0; a < attrs; a++) p += 6 + b.getInt(p + 2);
        }
        return out != null ? out : classBytes;
    }

    // ==== Zip plumbing ====

    /** Copy every input entry except {@code skip} and {@code oldRelocPrefix}; when signed, drop signatures. */
    private void copyInput(Path input, ZipOutputStream out, Set<String> skip, String oldRelocPrefix,
                           boolean signed, Set<String> written)
            throws IOException {
        try (ZipInputStream in = new ZipInputStream(Files.newInputStream(input))) {
            ZipEntry entry;
            while ((entry = in.getNextEntry()) != null) {
                String name = entry.getName();
                if (entry.isDirectory() || skip.contains(name) || written.contains(name)) continue;
                if (oldRelocPrefix != null && name.startsWith(oldRelocPrefix)) continue;
                if (signed && isSignatureFile(name)) continue;
                byte[] data = in.readAllBytes();
                if (signed && name.equalsIgnoreCase("META-INF/MANIFEST.MF")) {
                    data = mainManifestSection(data);
                }
                writeEntry(out, name, data);
                written.add(name);
            }
        }
    }

    /** Add relocated core classes/resources, skipping META-INF and module-info. */
    private void addCoreClasses(Path relocatedCore, ZipOutputStream out, Set<String> written) throws IOException {
        try (ZipInputStream in = new ZipInputStream(Files.newInputStream(relocatedCore))) {
            ZipEntry entry;
            while ((entry = in.getNextEntry()) != null) {
                String name = entry.getName();
                if (entry.isDirectory()) continue;
                if (name.startsWith("META-INF/") || name.equals("module-info.class")) continue;
                byte[] data = in.readAllBytes();
                put(out, name, data, written);
            }
        }
    }

    private void put(ZipOutputStream out, String name, byte[] data, Set<String> written) throws IOException {
        if (!written.add(name)) return;
        writeEntry(out, name, data);
    }

    private void writeEntry(ZipOutputStream out, String name, byte[] data) throws IOException {
        ZipEntry e = new ZipEntry(name);
        out.putNextEntry(e);
        out.write(data);
        out.closeEntry();
    }

    // ==== Relocation ====

    private Path relocatePayload(String resource, String relocatedPackage) throws IOException {
        Path payload = extractPayload(resource);
        Path relocated = Files.createTempFile("pp-core-reloc", ".jar");
        try {
            List<Relocation> rules = List.of(new Relocation(CORE_PACKAGE, relocatedPackage));
            new JarRelocator(payload.toFile(), relocated.toFile(), rules).run();
        } finally {
            Files.deleteIfExists(payload);
        }
        return relocated;
    }

    /** A bundled library jar, extracted to a temp file for jar-relocator. */
    private Path extractPayload(String resource) throws IOException {
        Path tmp = Files.createTempFile("pp-core", ".jar");
        try (InputStream in = Injector.class.getResourceAsStream(resource)) {
            if (in == null) {
                throw new IOException("Bundled payload " + resource + " missing from the tool jar.");
            }
            Files.copy(in, tmp, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        }
        return tmp;
    }

    // ==== Text helpers ====

    static String rewriteMain(String descriptorText, String newMain) {
        Function<MatchResult, String> repl = mr -> Matcher.quoteReplacement(mr.group(1) + newMain);
        return MAIN_LINE.matcher(descriptorText).replaceFirst(repl);
    }

    private static boolean isSignatureFile(String name) {
        String u = name.toUpperCase(java.util.Locale.ROOT);
        return u.startsWith("META-INF/") && (u.endsWith(".SF") || u.endsWith(".RSA")
                || u.endsWith(".EC") || u.endsWith(".DSA"));
    }

    /** Keep only the main manifest section (up to the first blank line) so signed-jar digests don't linger. */
    private static byte[] mainManifestSection(byte[] manifest) {
        String text = new String(manifest, StandardCharsets.UTF_8);
        int crlf = text.indexOf("\r\n\r\n");
        int lf = text.indexOf("\n\n");
        int blank;
        if (crlf >= 0 && lf >= 0) {
            blank = Math.min(crlf, lf);
        } else {
            blank = crlf >= 0 ? crlf : lf;
        }
        String head = blank < 0 ? text : text.substring(0, blank) + "\n";
        return head.getBytes(StandardCharsets.UTF_8);
    }
}
