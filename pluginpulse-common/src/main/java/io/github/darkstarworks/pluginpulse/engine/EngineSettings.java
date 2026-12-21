package io.github.darkstarworks.pluginpulse.engine;

import io.github.darkstarworks.pluginpulse.UpdateMode;
import io.github.darkstarworks.pluginpulse.i18n.MessageResolver;
import io.github.darkstarworks.pluginpulse.source.HttpSupport;
import io.github.darkstarworks.pluginpulse.source.UpdateSource;

import java.time.Duration;
import java.util.List;

/** Everything a platform builder collects for an {@link UpdateEngine}. */
public record EngineSettings(
        String pluginName,
        String currentVersion,
        List<UpdateSource> sources,
        UpdateMode mode,
        Duration checkInterval,
        Duration minimumReleaseAge,
        String permission,
        String commandRoot,
        String track,
        String changelogUrl,
        String userAgentContact,
        boolean requireHash,
        int backupRetention,
        String serverVersion,
        HttpSupport.SharedClient sharedClient,
        MessageResolver messages,
        String applyCommand) {

    public EngineSettings {
        sources = List.copyOf(sources);
        if (sources.isEmpty()) {
            throw new IllegalStateException("At least one update source is required");
        }
    }

    public EngineSettings(
            String pluginName,
            String currentVersion,
            List<UpdateSource> sources,
            UpdateMode mode,
            Duration checkInterval,
            Duration minimumReleaseAge,
            String permission,
            String commandRoot,
            String track,
            String changelogUrl,
            String userAgentContact,
            boolean requireHash,
            int backupRetention,
            String serverVersion) {
        this(pluginName, currentVersion, sources, mode, checkInterval, minimumReleaseAge,
                permission, commandRoot, track, changelogUrl, userAgentContact, requireHash,
                backupRetention, serverVersion, null, null, null);
    }

    public EngineSettings(
            String pluginName,
            String currentVersion,
            List<UpdateSource> sources,
            UpdateMode mode,
            Duration checkInterval,
            Duration minimumReleaseAge,
            String permission,
            String commandRoot,
            String track,
            String changelogUrl,
            String userAgentContact,
            boolean requireHash,
            int backupRetention,
            String serverVersion,
            HttpSupport.SharedClient sharedClient) {
        this(pluginName, currentVersion, sources, mode, checkInterval, minimumReleaseAge,
                permission, commandRoot, track, changelogUrl, userAgentContact, requireHash,
                backupRetention, serverVersion, sharedClient, null, null);
    }

    public EngineSettings(
            String pluginName,
            String currentVersion,
            List<UpdateSource> sources,
            UpdateMode mode,
            Duration checkInterval,
            Duration minimumReleaseAge,
            String permission,
            String commandRoot,
            String track,
            String changelogUrl,
            String userAgentContact,
            boolean requireHash,
            int backupRetention,
            String serverVersion,
            HttpSupport.SharedClient sharedClient,
            MessageResolver messages) {
        this(pluginName, currentVersion, sources, mode, checkInterval, minimumReleaseAge,
                permission, commandRoot, track, changelogUrl, userAgentContact, requireHash,
                backupRetention, serverVersion, sharedClient, messages, null);
    }
}
