package io.github.darkstarworks.pluginpulse.inject;

import org.yaml.snakeyaml.LoaderOptions;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.constructor.SafeConstructor;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * Reads a plugin jar and reports what the injector needs to decide a strategy:
 * the Bukkit descriptor (Paper preferred over legacy, plus the secondary one if
 * both exist) and the Velocity one, the main class's access flags, whether it's
 * already been injected, and whether the jar is signed. A jar may carry both
 * Bukkit and Velocity descriptors.
 */
final class JarInspector {

    /**
     * Result of inspecting a jar without modifying it.
     *
     * @param descriptor          the primary Bukkit descriptor, or null for a Velocity-only jar
     * @param secondaryDescriptor the legacy plugin.yml when paper-plugin.yml is also present, or null
     * @param velocity            the Velocity descriptor, or null
     * @param strategy            how the Bukkit side is wired, or {@link Strategy#VELOCITY}
     *                            when there is no Bukkit side
     */
    record Inspection(Descriptor descriptor, Descriptor secondaryDescriptor, Descriptor velocity,
                      boolean finalMain, boolean alreadyInjected, boolean signed, Strategy strategy) {

        Inspection(Descriptor descriptor, Descriptor velocity, boolean finalMain,
                   boolean alreadyInjected, boolean signed, Strategy strategy) {
            this(descriptor, null, velocity, finalMain, alreadyInjected, signed, strategy);
        }

        /** The descriptor whose package the library is relocated under. */
        Descriptor primary() {
            return descriptor != null ? descriptor : velocity;
        }
    }

    private JarInspector() {
    }

    private static Yaml safeYaml() {
        return new Yaml(new SafeConstructor(new LoaderOptions()));
    }

    static Inspection inspect(Path jar) throws IOException {
        try (ZipFile zip = new ZipFile(jar.toFile())) {
            Descriptor paper = parse(zip, Descriptor.Kind.PAPER);
            Descriptor legacy = parse(zip, Descriptor.Kind.LEGACY);
            Descriptor descriptor = paper != null ? paper : legacy;
            Descriptor secondary = paper != null ? legacy : null;
            Descriptor velocity = parse(zip, Descriptor.Kind.VELOCITY);
            if (descriptor == null && velocity == null) {
                throw new IOException("No plugin.yml, paper-plugin.yml or velocity-plugin.json with a main class "
                        + "found in " + jar.getFileName());
            }

            boolean alreadyInjected = zip.stream().anyMatch(e -> {
                String n = e.getName();
                return n.equals("pluginpulse/PluginPulse.class")
                        || n.endsWith("/pluginpulse/PluginPulse.class")
                        || n.equals("pluginpulse/velocity/VelocityPulse.class")
                        || n.endsWith("/pluginpulse/velocity/VelocityPulse.class")
                        || n.equals("io/github/darkstarworks/pluginpulse/PluginPulse.class")
                        || n.equals("io/github/darkstarworks/pluginpulse/velocity/VelocityPulse.class");
            });
            boolean signed = zip.stream().anyMatch(e -> {
                String n = e.getName().toUpperCase(java.util.Locale.ROOT);
                return n.startsWith("META-INF/") && (n.endsWith(".SF") || n.endsWith(".RSA")
                        || n.endsWith(".EC") || n.endsWith(".DSA"));
            });

            if (descriptor == null) {
                return new Inspection(null, null, velocity, false, alreadyInjected, signed, Strategy.VELOCITY);
            }
            // If upgrading a previously wrapped jar whose original class still exists, inspect the original.
            String effectiveMain = effectiveMain(zip, descriptor.main());
            byte[] mainBytes = readClass(zip, effectiveMain);
            // If we can't read the main class bytes (missing, or an unsupported
            // version we still can't structurally parse) assume non-final and
            // use WRAPPER: the produced wrapper links to the main by name at
            // runtime regardless of its class version.
            boolean finalMain = mainBytes != null && ClassAccess.isFinal(mainBytes);
            Strategy strategy = finalMain ? Strategy.INSTRUMENT : Strategy.WRAPPER;

            return new Inspection(descriptor, secondary, velocity, finalMain, alreadyInjected, signed, strategy);
        }
    }

    /** Strip {@code __Pulse} when upgrading a jar whose original main class is still present. */
    static String effectiveMain(ZipFile zip, String main) {
        if (main != null && main.endsWith(WrapperGenerator.SUFFIX)) {
            String original = main.substring(0, main.length() - WrapperGenerator.SUFFIX.length());
            if (zip.getEntry(original.replace('.', '/') + ".class") != null) {
                return original;
            }
        }
        return main;
    }

    /** Raw bytes of the named class ({@code a.b.Main}), or null if absent. */
    static byte[] readClass(ZipFile zip, String fqn) throws IOException {
        String entryName = fqn.replace('.', '/') + ".class";
        ZipEntry entry = zip.getEntry(entryName);
        if (entry == null) return null;
        try (var in = zip.getInputStream(entry)) {
            return in.readAllBytes();
        }
    }

    private static Descriptor parse(ZipFile zip, Descriptor.Kind kind) throws IOException {
        ZipEntry entry = zip.getEntry(kind.entry);
        if (entry == null) return null;
        String text;
        try (var in = zip.getInputStream(entry)) {
            text = new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
        Map<String, Object> map = kind == Descriptor.Kind.VELOCITY ? parseJson(text) : safeYaml().load(text);
        if (map == null) return null;
        Object main = map.get("main");
        if (main == null) return null;
        String name = String.valueOf(map.getOrDefault("name", map.getOrDefault("id", "unknown")));
        String version = String.valueOf(map.getOrDefault("version", "unknown"));
        return new Descriptor(kind, kind.entry, name, String.valueOf(main), version, text);
    }

    /**
     * velocity-plugin.json is flat JSON. SnakeYAML reads most of it as YAML,
     * but not tab-indented files, so the string fields are picked out by hand then.
     */
    private static Map<String, Object> parseJson(String text) {
        try {
            Object parsed = safeYaml().load(text);
            if (parsed instanceof Map<?, ?>) {
                @SuppressWarnings("unchecked")
                Map<String, Object> map = (Map<String, Object>) parsed;
                return map;
            }
        } catch (RuntimeException ignored) {
            // fall through to the plain scan
        }
        Map<String, Object> map = new java.util.HashMap<>();
        java.util.regex.Matcher m = java.util.regex.Pattern
                .compile("\"(id|name|version|main)\"\\s*:\\s*\"([^\"]*)\"").matcher(text);
        while (m.find()) map.putIfAbsent(m.group(1), m.group(2));
        return map;
    }
}
