package com.filemate.server.config;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;

/** CLEANUP 候选查询和建议数量边界。 */
@Getter
@Setter
@ConfigurationProperties(prefix = "filemate.cleanup")
public class CleanupProperties {

    private int maxQueryCandidates = 100;
    private int defaultSuggestions = 30;
    private int maxSuggestions = 30;
    private long largeInstallerBytes = 104857600L;
    private long largeArchiveBytes = 524288000L;
}
