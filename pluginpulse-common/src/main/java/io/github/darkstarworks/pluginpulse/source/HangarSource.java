package io.github.darkstarworks.pluginpulse.source;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.github.darkstarworks.pluginpulse.UpdateInfo;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.Map;

/**
 * Hangar (hangar.papermc.io). Verified endpoints:
 * <ul>
 *   <li>{@code GET /api/v1/projects/{slug}/latestrelease}: plain-text version</li>
 *   <li>{@code GET /api/v1/projects/{slug}/versions/{name}}: JSON with
 *       {@code downloads.{PLATFORM}.fileInfo.{name,sizeBytes,sha256Hash}} and
 *       {@code downloadUrl}; {@code description} is the changelog</li>
 * </ul>
 */
public final class HangarSource implements UpdateSource {

    private static final String API = "https://hangar.papermc.io/api/v1";

    private final String projectSlug;
    private final String configuredOwner;
    private final String platform; // PAPER, VELOCITY, WATERFALL

    public HangarSource(String projectSlug) {
        this(projectSlug, "PAPER");
    }

    public HangarSource(String projectSlug, String platform) {
        String trimmed = projectSlug == null ? "" : projectSlug.trim();
        while (trimmed.endsWith("/")) trimmed = trimmed.substring(0, trimmed.length() - 1);
        int slash = trimmed.lastIndexOf('/');
        if (slash >= 0) {
            String owner = trimmed.substring(0, slash).trim();
            int prevSlash = owner.lastIndexOf('/');
            this.configuredOwner = prevSlash >= 0 ? owner.substring(prevSlash + 1).trim() : (owner.isEmpty() ? null : owner);
            this.projectSlug = trimmed.substring(slash + 1).trim();
        } else {
            this.configuredOwner = null;
            this.projectSlug = trimmed;
        }
        this.platform = platform.toUpperCase(Locale.ROOT);
    }

    @Override
    public UpdateInfo fetchLatest(SourceContext ctx) throws Exception {
        String encodedSlug = URLEncoder.encode(projectSlug, StandardCharsets.UTF_8).replace("+", "%20");
        // Newest release on the default channel with a file for this platform,
        // built for this server's Minecraft version when that is known. A proxy
        // has no Minecraft version, but still needs the filter: the plain latest
        // release can be one that ships no Velocity file.
        if (ctx.serverVersion() != null) {
            String list = ctx.http().get(API + "/projects/" + encodedSlug + "/versions?limit=1&offset=0"
                    + "&channel=Release&platform=" + platform
                    + "&platformVersion=" + URLEncoder.encode(ctx.serverVersion(), StandardCharsets.UTF_8));
            JsonElement resultEl = JsonParser.parseString(list).getAsJsonObject().get("result");
            JsonArray result = resultEl != null && resultEl.isJsonArray() ? resultEl.getAsJsonArray() : null;
            if (result != null && !result.isEmpty()) {
                return parse(result.get(0).getAsJsonObject(), platform, projectSlug, configuredOwner);
            }
        }
        // Try the newest Release for this platform even if the exact Minecraft version wasn't listed.
        String list = ctx.http().get(API + "/projects/" + encodedSlug + "/versions?limit=1&offset=0"
                + "&channel=Release&platform=" + platform);
        JsonElement resultEl = JsonParser.parseString(list).getAsJsonObject().get("result");
        JsonArray result = resultEl != null && resultEl.isJsonArray() ? resultEl.getAsJsonArray() : null;
        if (result != null && !result.isEmpty()) {
            return parse(result.get(0).getAsJsonObject(), platform, projectSlug, configuredOwner);
        }
        String latest = ctx.http().get(API + "/projects/" + encodedSlug + "/latestrelease").trim();
        String json = ctx.http().get(API + "/projects/" + encodedSlug + "/versions/"
                + URLEncoder.encode(latest, StandardCharsets.UTF_8).replace("+", "%20"));
        return parse(JsonParser.parseString(json).getAsJsonObject(), platform, projectSlug, configuredOwner);
    }

    static UpdateInfo parse(String json, String platform, String projectSlug) {
        return parse(JsonParser.parseString(json).getAsJsonObject(), platform, projectSlug, null);
    }

    static UpdateInfo parse(JsonObject v, String platform, String projectSlug) {
        return parse(v, platform, projectSlug, null);
    }

    static UpdateInfo parse(JsonObject v, String platform, String projectSlug, String configuredOwner) {
        String version = v.get("name").getAsString();
        String changelog = v.has("description") && !v.get("description").isJsonNull()
                ? v.get("description").getAsString() : "";
        String owner = null;
        if (v.has("namespace") && v.get("namespace").isJsonObject()) {
            JsonObject ns = v.getAsJsonObject("namespace");
            if (ns.has("owner") && !ns.get("owner").isJsonNull()) {
                owner = ns.get("owner").getAsString();
            }
        }
        if (owner == null) owner = configuredOwner;
        if (owner == null && v.has("author") && !v.get("author").isJsonNull()) {
            owner = v.get("author").getAsString();
        }

        String downloadUrl = null;
        String externalPageFallback = null;
        String fileName = null;
        long size = -1;
        Map<String, String> hashes = Map.of();
        JsonElement downloadsEl = v.get("downloads");
        JsonObject downloads = downloadsEl != null && downloadsEl.isJsonObject() ? downloadsEl.getAsJsonObject() : null;
        if (downloads != null && downloads.has(platform) && downloads.get(platform).isJsonObject()) {
            JsonObject dl = downloads.getAsJsonObject(platform);
            if (dl.has("downloadUrl") && !dl.get("downloadUrl").isJsonNull()) {
                downloadUrl = dl.get("downloadUrl").getAsString();
            } else if (dl.has("externalUrl") && !dl.get("externalUrl").isJsonNull()) {
                String ext = dl.get("externalUrl").getAsString();
                if (looksLikeJarUrl(ext)) {
                    downloadUrl = ext;
                } else {
                    externalPageFallback = ext;
                }
            }
            JsonElement fileInfoEl = dl.get("fileInfo");
            JsonObject fileInfo = fileInfoEl != null && fileInfoEl.isJsonObject() ? fileInfoEl.getAsJsonObject() : null;
            if (fileInfo != null) {
                if (fileInfo.has("name") && !fileInfo.get("name").isJsonNull()) {
                    fileName = fileInfo.get("name").getAsString();
                }
                if (fileInfo.has("sizeBytes") && !fileInfo.get("sizeBytes").isJsonNull()) {
                    size = fileInfo.get("sizeBytes").getAsLong();
                }
                if (fileInfo.has("sha256Hash") && !fileInfo.get("sha256Hash").isJsonNull()) {
                    hashes = Map.of("sha256", fileInfo.get("sha256Hash").getAsString());
                }
            }
        }
        String pageUrl = owner != null
                ? "https://hangar.papermc.io/" + owner + "/" + projectSlug
                : (externalPageFallback != null ? externalPageFallback
                : "https://hangar.papermc.io/projects/" + projectSlug);
        return new UpdateInfo(version, changelog, downloadUrl, fileName, hashes, size, true, pageUrl,
                PublishTime.from(v, "createdAt"));
    }

    private static boolean looksLikeJarUrl(String url) {
        int q = url.indexOf('?');
        String path = q >= 0 ? url.substring(0, q) : url;
        int hash = path.indexOf('#');
        if (hash >= 0) path = path.substring(0, hash);
        return path.toLowerCase(Locale.ROOT).endsWith(".jar");
    }

    @Override
    public String cacheKey() {
        return "hangar:" + projectSlug + ":" + platform;
    }

    @Override
    public String name() {
        return "hangar";
    }
}
