package io.github.darkstarworks.pluginpulse.source;

import io.github.darkstarworks.pluginpulse.UpdateInfo;
import org.junit.jupiter.api.Test;

import java.time.Instant;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SourceParseTest {

    // ==== Modrinth ====

    private static final String MODRINTH_JSON = """
            [
              {
                "id": "abc123",
                "version_number": "1.7.3",
                "date_published": "2026-07-20T10:15:30.123456Z",
                "changelog": "Fixed vault bug",
                "files": [
                  {"url": "https://cdn.modrinth.com/data/x/versions/abc123/plugin-1.7.3.jar",
                   "filename": "plugin-1.7.3.jar", "primary": true, "size": 123456,
                   "hashes": {"sha1": "aa", "sha512": "bb"}},
                  {"url": "https://cdn.modrinth.com/other.jar", "filename": "other.jar",
                   "primary": false, "size": 1, "hashes": {}}
                ]
              },
              {
                "id": "old456",
                "version_number": "1.7.2",
                "changelog": "older",
                "files": [{"url": "u", "filename": "f", "primary": true, "size": 2, "hashes": {}}]
              }
            ]
            """;

    @Test
    void modrinthPicksNewestAndPrimaryFile() {
        UpdateInfo info = ModrinthSource.parse(MODRINTH_JSON, null, "myplugin");
        assertNotNull(info);
        assertEquals("1.7.3", info.version());
        assertEquals("plugin-1.7.3.jar", info.fileName());
        assertEquals("bb", info.hashes().get("sha512"));
        assertEquals(123456, info.sizeBytes());
        assertEquals("Fixed vault bug", info.changelog());
        assertTrue(info.releasePageUrl().contains("myplugin/version/abc123"));
        assertEquals(Instant.parse("2026-07-20T10:15:30.123456Z").toEpochMilli(), info.publishedEpochMs());
    }

    @Test
    void missingPublicationTimeIsUnknownNotZero() {
        // Every source that can't say when a release went out must report -1, so
        // the settle-in hold falls back to "first time this server saw it".
        UpdateInfo info = ModrinthSource.parse(MODRINTH_DUAL_TRACK_JSON, null, "p");
        assertEquals(-1L, info.publishedEpochMs());
    }

    private static final String MODRINTH_DUAL_TRACK_JSON = """
            [
              {"id": "a", "version_number": "1.7.3-mc26", "changelog": "",
               "files": [{"url": "u26", "filename": "p-1.7.3-mc26.jar", "primary": true, "size": 1, "hashes": {}}]},
              {"id": "b", "version_number": "1.7.3", "changelog": "",
               "files": [{"url": "u", "filename": "p-1.7.3.jar", "primary": true, "size": 1, "hashes": {}}]}
            ]
            """;

    @Test
    void modrinthWithoutTrackSkipsSuffixedVersions() {
        UpdateInfo info = ModrinthSource.parse(MODRINTH_DUAL_TRACK_JSON, null, "p");
        assertEquals("1.7.3", info.version());
        assertEquals("p-1.7.3.jar", info.fileName());
    }

    @Test
    void modrinthWithTrackPicksSuffixedVersion() {
        UpdateInfo info = ModrinthSource.parse(MODRINTH_DUAL_TRACK_JSON, "mc26", "p");
        assertEquals("1.7.3-mc26", info.version());
        assertEquals("p-1.7.3-mc26.jar", info.fileName());
    }

    @Test
    void modrinthFallsBackWhenTrackUnpublished() {
        UpdateInfo info = ModrinthSource.parse(MODRINTH_JSON, "mc26", "myplugin");
        assertNotNull(info);
        assertEquals("1.7.3", info.version());
    }

    // ==== GitHub ====

    private static final String GITHUB_JSON = """
            [
              {"draft": false, "prerelease": false, "tag_name": "v1.7.3-mc26",
               "html_url": "https://github.com/o/r/releases/tag/v1.7.3-mc26",
               "body": "mc26 build",
               "assets": [
                 {"name": "plugin-1.7.3-mc26.jar", "size": 111,
                  "browser_download_url": "https://github.com/o/r/releases/download/v1.7.3-mc26/plugin-1.7.3-mc26.jar",
                  "digest": "sha256:deadbeef"}
               ]},
              {"draft": false, "prerelease": false, "tag_name": "v1.7.3",
               "html_url": "https://github.com/o/r/releases/tag/v1.7.3",
               "body": "master build",
               "created_at": "2026-07-19T08:00:00Z", "published_at": "2026-07-20T09:30:00Z",
               "assets": [
                 {"name": "plugin-1.7.3.jar", "size": 222,
                  "browser_download_url": "https://github.com/o/r/releases/download/v1.7.3/plugin-1.7.3.jar"},
                 {"name": "plugin-1.7.3.jar.sha256", "size": 64,
                  "browser_download_url": "https://github.com/o/r/releases/download/v1.7.3/plugin-1.7.3.jar.sha256"},
                 {"name": "plugin-1.7.3-sources.jar", "size": 5,
                  "browser_download_url": "https://github.com/o/r/x-sources.jar"}
               ]},
              {"draft": true, "prerelease": false, "tag_name": "v9.9.9",
               "html_url": "u", "body": "", "assets": []}
            ]
            """;

    @Test
    void githubNoTrackSkipsSuffixedTagsAndDrafts() {
        GitHubReleasesSource.Parsed parsed = GitHubReleasesSource.parse(GITHUB_JSON, null,
                n -> n.endsWith(".jar") && !n.contains("-sources") && !n.contains("-javadoc"));
        assertNotNull(parsed);
        assertEquals("v1.7.3", parsed.info().version());
        assertEquals("plugin-1.7.3.jar", parsed.info().fileName());
        assertTrue(parsed.info().hashes().isEmpty());
        assertNotNull(parsed.sha256SidecarUrl());
        assertTrue(parsed.sha256SidecarUrl().endsWith(".sha256"));
        // published_at wins over the tag's created_at.
        assertEquals(Instant.parse("2026-07-20T09:30:00Z").toEpochMilli(), parsed.info().publishedEpochMs());
    }

    @Test
    void githubTrackMatchesSuffixedTagAndDigest() {
        GitHubReleasesSource.Parsed parsed = GitHubReleasesSource.parse(GITHUB_JSON, "mc26",
                n -> n.endsWith(".jar") && !n.contains("-sources"));
        assertNotNull(parsed);
        assertEquals("v1.7.3-mc26", parsed.info().version());
        assertEquals("deadbeef", parsed.info().hashes().get("sha256"));
        assertNull(parsed.sha256SidecarUrl());
    }

    private static final String GITHUB_MULTI_JSON = """
            [
              {"draft": false, "prerelease": false, "tag_name": "v2.0.0",
               "html_url": "https://github.com/o/r/releases/tag/v2.0.0", "body": "",
               "assets": [
                 {"name": "plugin-paper-2.0.0.jar", "size": 1, "browser_download_url": "https://x/paper.jar"},
                 {"name": "plugin-Velocity-2.0.0.jar", "size": 2, "browser_download_url": "https://x/velocity.jar"}
               ]}
            ]
            """;

    @Test
    void githubPrefersTheVelocityJarWhenAsked() {
        GitHubReleasesSource.Parsed parsed = GitHubReleasesSource.parse(GITHUB_MULTI_JSON, null,
                n -> n.endsWith(".jar"), n -> n.toLowerCase().contains("velocity"));
        assertEquals("plugin-Velocity-2.0.0.jar", parsed.info().fileName());
    }

    @Test
    void githubPreferenceFallsBackToTheFirstJar() {
        GitHubReleasesSource.Parsed parsed = GitHubReleasesSource.parse(GITHUB_MULTI_JSON, null,
                n -> n.endsWith(".jar"), n -> n.contains("waterfall"));
        assertEquals("plugin-paper-2.0.0.jar", parsed.info().fileName());
        assertEquals("plugin-paper-2.0.0.jar", GitHubReleasesSource.parse(GITHUB_MULTI_JSON, null,
                n -> n.endsWith(".jar")).info().fileName());
    }

    // ==== Hangar ====

    private static final String HANGAR_JSON = """
            {
              "name": "5.10.0",
              "createdAt": "2026-07-20T09:30:00.123456Z",
              "description": "release notes here",
              "author": "kennytv",
              "downloads": {
                "PAPER": {
                  "fileInfo": {"name": "ViaVersion-5.10.0.jar", "sizeBytes": 6434343,
                               "sha256Hash": "e5a63f"},
                  "externalUrl": null,
                  "downloadUrl": "https://hangarcdn.papermc.io/plugins/x/PAPER/ViaVersion-5.10.0.jar"
                }
              }
            }
            """;

    @Test
    void hangarParsesPaperDownload() {
        UpdateInfo info = HangarSource.parse(HANGAR_JSON, "PAPER", "ViaVersion");
        assertEquals("5.10.0", info.version());
        assertEquals("ViaVersion-5.10.0.jar", info.fileName());
        assertEquals("e5a63f", info.hashes().get("sha256"));
        assertEquals(6434343, info.sizeBytes());
        assertEquals("https://hangar.papermc.io/kennytv/ViaVersion", info.releasePageUrl());
        assertEquals(Instant.parse("2026-07-20T09:30:00.123456Z").toEpochMilli(), info.publishedEpochMs());
        assertTrue(info.downloadUrl().startsWith("https://hangarcdn.papermc.io/"));
    }

    // ==== Jenkins ====

    // Trimmed real payloads from ci.athion.net (FAWE) and ci.lucko.me (LuckPerms),
    // captured 2026-07-10 from <job>/lastSuccessfulBuild/api/json?tree=...
    private static final String JENKINS_FAWE_JSON = """
            {"_class":"hudson.model.FreeStyleBuild","artifacts":[
              {"fileName":"FastAsyncWorldEdit-Bukkit-2.15.3-SNAPSHOT-1348.jar","relativePath":"artifacts/FastAsyncWorldEdit-Bukkit-2.15.3-SNAPSHOT-1348.jar"},
              {"fileName":"FastAsyncWorldEdit-CLI-2.15.3-SNAPSHOT-1348.jar","relativePath":"artifacts/FastAsyncWorldEdit-CLI-2.15.3-SNAPSHOT-1348.jar"},
              {"fileName":"FastAsyncWorldEdit-Paper-2.15.3-SNAPSHOT-1348.jar","relativePath":"artifacts/FastAsyncWorldEdit-Paper-2.15.3-SNAPSHOT-1348.jar"}],
             "number":1348,"result":"SUCCESS","timestamp":1784937600000,
             "url":"https://ci.athion.net/job/FastAsyncWorldEdit/1348/"}
            """;

    private static final String JENKINS_LUCKPERMS_JSON = """
            {"_class":"hudson.model.FreeStyleBuild","artifacts":[
              {"fileName":"LuckPerms-Bukkit-5.5.59.jar","relativePath":"bukkit/loader/build/libs/LuckPerms-Bukkit-5.5.59.jar"},
              {"fileName":"LuckPerms-Bukkit-Legacy-5.5.59.jar","relativePath":"bukkit-legacy/loader/build/libs/LuckPerms-Bukkit-Legacy-5.5.59.jar"},
              {"fileName":"LuckPerms-Velocity-5.5.59.jar","relativePath":"velocity/build/libs/LuckPerms-Velocity-5.5.59.jar"}],
             "number":1647,"result":"SUCCESS","url":"https://ci.lucko.me/job/LuckPerms/1647/"}
            """;

    @Test
    void jenkinsArtifactRegexPicksPaperJarAndDerivesVersion() {
        UpdateInfo info = JenkinsSource.parse(JENKINS_FAWE_JSON, JenkinsSource.artifactRegex("Paper"));
        assertNotNull(info);
        assertEquals("2.15.3-SNAPSHOT-1348", info.version());
        assertEquals("FastAsyncWorldEdit-Paper-2.15.3-SNAPSHOT-1348.jar", info.fileName());
        assertEquals("https://ci.athion.net/job/FastAsyncWorldEdit/1348/artifact/artifacts/FastAsyncWorldEdit-Paper-2.15.3-SNAPSHOT-1348.jar",
                info.downloadUrl());
        assertTrue(info.hashes().isEmpty());
        assertTrue(info.restartRequired());
        assertEquals("https://ci.athion.net/job/FastAsyncWorldEdit/1348/", info.releasePageUrl());
        // Jenkins reports the build time in epoch milliseconds already.
        assertEquals(1784937600000L, info.publishedEpochMs());
    }

    @Test
    void jenkinsDefaultFilterTakesFirstJar() {
        UpdateInfo info = JenkinsSource.parse(JENKINS_FAWE_JSON, n -> n.toLowerCase().endsWith(".jar"));
        assertEquals("FastAsyncWorldEdit-Bukkit-2.15.3-SNAPSHOT-1348.jar", info.fileName());
    }

    @Test
    void jenkinsRegexIsAnchoredEnoughToExcludeLegacy() {
        UpdateInfo info = JenkinsSource.parse(JENKINS_LUCKPERMS_JSON, JenkinsSource.artifactRegex("Bukkit-\\d"));
        assertNotNull(info);
        assertEquals("5.5.59", info.version());
        assertEquals("LuckPerms-Bukkit-5.5.59.jar", info.fileName());
        assertEquals("https://ci.lucko.me/job/LuckPerms/1647/artifact/bukkit/loader/build/libs/LuckPerms-Bukkit-5.5.59.jar",
                info.downloadUrl());
    }

    @Test
    void jenkinsNoMatchingArtifactReturnsNull() {
        assertNull(JenkinsSource.parse(JENKINS_FAWE_JSON, JenkinsSource.artifactRegex("Velocity")));
    }

    @Test
    void jenkinsNonSuccessBuildRejected() {
        String failing = JENKINS_FAWE_JSON.replace("\"SUCCESS\"", "\"FAILURE\"");
        assertNull(JenkinsSource.parse(failing, JenkinsSource.artifactRegex("Paper")));
    }

    @Test
    void jenkinsRelativePathWithSpacesIsEncoded() {
        String json = """
                {"artifacts":[{"fileName":"My Plugin-1.2.jar","relativePath":"build/libs dir/My Plugin-1.2.jar"}],
                 "number":7,"result":"SUCCESS","url":"https://ci.example.org/job/My%20Plugin/7/"}
                """;
        UpdateInfo info = JenkinsSource.parse(json, name -> true);
        assertEquals("https://ci.example.org/job/My%20Plugin/7/artifact/build/libs%20dir/My%20Plugin-1.2.jar",
                info.downloadUrl());
        assertEquals("1.2", info.version());
    }

    @Test
    void jenkinsHtmlResponseGetsFriendlyError() {
        // ci.citizensnpcs.co (proxy rule) and ci.dmulloy2.net (Cloudflare) answer
        // API calls with HTML; the error should say so, not be a JSON parse trace.
        String html = "<html><head><title>404 Not Found</title></head></html>";
        IllegalStateException e = assertThrows(IllegalStateException.class,
                () -> JenkinsSource.parse(html, name -> true));
        assertTrue(e.getMessage().contains("HTML page"));
        assertTrue(e.getMessage().contains("blocking anonymous API access"));
        // Non-HTML garbage (an empty body, a plain-text error) gets the generic wording.
        IllegalStateException e2 = assertThrows(IllegalStateException.class,
                () -> JenkinsSource.parse("Access denied", name -> true));
        assertTrue(e2.getMessage().contains("isn't JSON"));
    }

    @Test
    void jenkinsVersionFallsBackToBuildNumber() {
        assertEquals("2.15.3-SNAPSHOT-1348",
                JenkinsSource.deriveVersion("FastAsyncWorldEdit-Paper-2.15.3-SNAPSHOT-1348.jar", 1348));
        assertEquals("5.5.59", JenkinsSource.deriveVersion("LuckPerms-Bukkit-5.5.59.jar", 1647));
        assertEquals("42", JenkinsSource.deriveVersion("plugin.jar", 42));
    }

    // ==== BuiltByBit ====

    private static final String BUILTBYBIT_JSON = """
            {
              "data": {
                "version_id": 51234,
                "update_id": 40987,
                "name": "2.4.1",
                "release_date": 1784539800,
                "download_count": 318
              }
            }
            """;

    @Test
    void builtByBitLatestVersion() throws Exception {
        UpdateInfo info = BuiltByBitSource.parse(BUILTBYBIT_JSON, "12345");
        assertEquals("2.4.1", info.version());
        assertNull(info.downloadUrl());
        assertTrue(info.hashes().isEmpty());
        assertEquals("https://builtbybit.com/resources/12345/updates", info.releasePageUrl());
        assertEquals(1784539800_000L, info.publishedEpochMs());
    }

    @Test
    void builtByBitErrorBodyIsReported() {
        Exception e = assertThrows(java.io.IOException.class, () -> BuiltByBitSource.parse(
                "{\"error\":{\"code\":\"ResourceNotFoundError\","
                        + "\"message\":\"No resource found.\"}}", "1"));
        assertTrue(e.getMessage().contains("No resource found."));
    }

    @Test
    void builtByBitAuthHeaderDefaultsToPrivate() {
        assertEquals("Private abc", BuiltByBitSource.authHeader("abc"));
        assertEquals("Shared abc", BuiltByBitSource.authHeader("Shared abc"));
    }

    // ==== Custom JSON ====

    private static final String CUSTOM_JSON = """
            {
              "version": "1.0.4",
              "changelog": "Fixed spawn bug",
              "download": "https://esmp.fun/dl/ws-1.0.4.jar",
              "filename": "ws-1.0.4.jar",
              "sha256": "ABCDEF",
              "size": 999,
              "restart-required": false,
              "published": "2026-07-20T09:30:00Z",
              "page": "https://esmp.fun/plugins",
              "tracks": {
                "mc26": {"version": "1.0.4-mc26", "download": "https://esmp.fun/dl/ws-1.0.4-mc26.jar",
                         "sha256": "123456"}
              }
            }
            """;

    @Test
    void customJsonTopLevel() {
        UpdateInfo info = CustomJsonSource.parse(CUSTOM_JSON, null);
        assertEquals("1.0.4", info.version());
        assertEquals("abcdef", info.hashes().get("sha256"));
        assertEquals(999, info.sizeBytes());
        assertFalse(info.restartRequired());
        assertEquals("https://esmp.fun/plugins", info.releasePageUrl());
        assertEquals(Instant.parse("2026-07-20T09:30:00Z").toEpochMilli(), info.publishedEpochMs());
    }

    @Test
    void publishTimeAcceptsBothIsoAndEpochMillis() {
        long expected = Instant.parse("2026-07-20T09:30:00Z").toEpochMilli();
        assertEquals(expected, PublishTime.parse("2026-07-20T09:30:00Z"));
        assertEquals(expected, PublishTime.parse("2026-07-20T11:30:00+02:00"));
        assertEquals(expected, PublishTime.parse(Long.toString(expected)));
        assertEquals(PublishTime.UNKNOWN, PublishTime.parse("last tuesday"));
        assertEquals(PublishTime.UNKNOWN, PublishTime.parse(""));
        assertEquals(PublishTime.UNKNOWN, PublishTime.parse(null));
    }

    @Test
    void customJsonTrackOverrides() {
        UpdateInfo info = CustomJsonSource.parse(CUSTOM_JSON, "mc26");
        assertEquals("1.0.4-mc26", info.version());
        assertEquals("https://esmp.fun/dl/ws-1.0.4-mc26.jar", info.downloadUrl());
        assertEquals("123456", info.hashes().get("sha256"));
        // Non-overridden fields inherited from the top level.
        assertEquals("Fixed spawn bug", info.changelog());
    }

    @Test
    void githubTrackFallbackNeverPicksAnotherTrack() {
        String onlyOtherTrack = """
                [
                  {"draft": false, "prerelease": false, "tag_name": "v2.0.0-mc26",
                   "html_url": "https://github.com/o/r/releases/tag/v2.0.0-mc26", "body": "",
                   "assets": [{"name": "p-2.0.0-mc26.jar", "size": 1, "browser_download_url": "https://x/a.jar"}]}
                ]
                """;
        assertNull(GitHubReleasesSource.parse(onlyOtherTrack, "mc27", n -> n.endsWith(".jar")));
    }

    @Test
    void githubDefaultPreferenceSkipsOtherPlatformJars() {
        String json = """
                [
                  {"draft": false, "prerelease": false, "tag_name": "v2.0.0",
                   "html_url": "https://github.com/o/r/releases/tag/v2.0.0", "body": "",
                   "assets": [
                     {"name": "plugin-velocity-2.0.0.jar", "size": 1, "browser_download_url": "https://x/v.jar"},
                     {"name": "plugin-2.0.0.jar", "size": 2, "browser_download_url": "https://x/p.jar"}
                   ]}
                ]
                """;
        assertEquals("plugin-2.0.0.jar",
                GitHubReleasesSource.parse(json, null, n -> n.endsWith(".jar")).info().fileName());
    }

    @Test
    void hangarHandlesExternalPageAndOwnerNamespace() {
        String json = """
                {
                  "name": "3.0.0",
                  "namespace": {"owner": "RealTeam", "slug": "MyProj"},
                  "author": "Uploader",
                  "downloads": {
                    "PAPER": {
                      "externalUrl": "https://example.com/plugin-page",
                      "downloadUrl": null
                    }
                  }
                }
                """;
        UpdateInfo info = HangarSource.parse(json, "PAPER", "MyProj");
        assertNull(info.downloadUrl());
        assertEquals("https://hangar.papermc.io/RealTeam/MyProj", info.releasePageUrl());
    }

    @Test
    void jenkinsPinsBuildUrlAndStripsVPrefix() {
        String json = """
                {"artifacts":[{"fileName":"MyPlugin-v1.2.3.jar","relativePath":"MyPlugin-v1.2.3.jar"}],
                 "number":42,"result":"SUCCESS","url":"https://evil.example.com/job/x/42/"}
                """;
        UpdateInfo info = JenkinsSource.parse(json, n -> true, "https://ci.example.org/job/MyPlugin/");
        assertEquals("1.2.3", info.version());
        assertEquals("https://ci.example.org/job/MyPlugin/42/artifact/MyPlugin-v1.2.3.jar", info.downloadUrl());
        JenkinsSource a = new JenkinsSource("https://ci.example.org/job/X/", JenkinsSource.artifactRegex("Paper"), "Paper");
        JenkinsSource b = new JenkinsSource("https://ci.example.org/job/X/", JenkinsSource.artifactRegex("Bukkit"), "Bukkit");
        assertFalse(a.cacheKey().equals(b.cacheKey()));
    }

    @Test
    void builtByBitHtmlResponseGetsFriendlyError() {
        Exception e = assertThrows(java.io.IOException.class,
                () -> BuiltByBitSource.parse("<html>challenge</html>", "1"));
        assertTrue(e.getMessage().contains("HTML page"));
    }

    @Test
    void customJsonGuardsNullFieldsAndHtml() {
        assertThrows(IllegalStateException.class, () -> CustomJsonSource.parse("<html>bad</html>", null));
        UpdateInfo info = CustomJsonSource.parse(
                "{\"version\":\"1.0\",\"size\":null,\"restart-required\":null,\"tracks\":null}", null);
        assertEquals(-1, info.sizeBytes());
        assertTrue(info.restartRequired());
    }

    @Test
    void hangarGuardsNullFileInfoAndDownloads() {
        String json = """
                {
                  "name": "3.1.0",
                  "downloads": {
                    "PAPER": {
                      "fileInfo": null,
                      "externalUrl": "https://example.com/release.jar",
                      "downloadUrl": null
                    }
                  }
                }
                """;
        UpdateInfo info = HangarSource.parse(json, "PAPER", "MyProj");
        assertEquals("3.1.0", info.version());
        assertEquals("https://example.com/release.jar", info.downloadUrl());
        assertNull(info.fileName());
        assertEquals(-1L, info.sizeBytes());
    }

    @Test
    void modrinthGuardsNullSizeHashesAndGameVersions() {
        String json = """
                [
                  {
                    "id": "v1",
                    "version_number": "1.2.3",
                    "game_versions": null,
                    "files": [
                      {"url": "https://cdn.modrinth.com/a.jar", "filename": "a.jar",
                       "primary": true, "size": null, "hashes": null}
                    ]
                  }
                ]
                """;
        UpdateInfo info = ModrinthSource.parse(json, null, "p", "1.21.4");
        assertNotNull(info);
        assertEquals("1.2.3", info.version());
        assertEquals(-1L, info.sizeBytes());
        assertTrue(info.hashes().isEmpty());
    }

    @Test
    void githubGuardsNullAssets() {
        String json = """
                [
                  {"draft": false, "prerelease": false, "tag_name": "v1.0.0",
                   "html_url": "https://github.com/o/r/releases/tag/v1.0.0",
                   "body": "", "assets": null}
                ]
                """;
        GitHubReleasesSource.Parsed parsed = GitHubReleasesSource.parse(json, null, n -> n.endsWith(".jar"));
        assertNotNull(parsed);
        assertNull(parsed.info().downloadUrl());
    }

    @Test
    void jenkinsRejectsTraversalAndAbsoluteRelativePaths() {
        String traversal = """
                {"artifacts":[{"fileName":"secret.jar","relativePath":"../../secret.jar"}],
                 "number":1,"result":"SUCCESS","url":"https://ci.example.org/job/x/1/"}
                """;
        assertThrows(IllegalStateException.class,
                () -> JenkinsSource.parse(traversal, n -> true, "https://ci.example.org/job/x/"));
        String absolute = """
                {"artifacts":[{"fileName":"passwd.jar","relativePath":"/etc/passwd"}],
                 "number":1,"result":"SUCCESS","url":"https://ci.example.org/job/x/1/"}
                """;
        assertThrows(IllegalStateException.class,
                () -> JenkinsSource.parse(absolute, n -> true, "https://ci.example.org/job/x/"));
    }
}
