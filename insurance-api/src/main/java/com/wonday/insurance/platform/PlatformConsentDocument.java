package com.wonday.insurance.platform;

import java.io.IOException;
import org.springframework.core.io.ClassPathResource;
import tools.jackson.databind.ObjectMapper;

/** A published linking document is bound to its own version, never relabelled from a draft. */
record PlatformConsentDocument(String version, String status, String title, String text) {
    private static final String VERSION = "farm-platform-v1";
    private static final PlatformConsentDocument DOCUMENT = load();

    static PlatformConsentDocument forVersion(String requiredVersion) {
        return VERSION.equals(requiredVersion) ? DOCUMENT : null;
    }

    private static PlatformConsentDocument load() {
        try (var source = new ClassPathResource("platform-consent/" + VERSION + ".json").getInputStream()) {
            var document = new ObjectMapper().readValue(source, PlatformConsentDocument.class);
            if (!VERSION.equals(document.version()) || !"FINAL".equals(document.status())
                    || document.title() == null || document.title().isBlank()
                    || document.text() == null || document.text().isBlank()) {
                throw new IllegalStateException("Published platform consent document is invalid");
            }
            return document;
        } catch (IOException error) {
            throw new IllegalStateException("Published platform consent document could not be loaded", error);
        }
    }
}
