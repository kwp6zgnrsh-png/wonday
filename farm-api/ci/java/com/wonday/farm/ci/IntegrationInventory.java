package com.wonday.farm.ci;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;
import org.junit.platform.engine.discovery.DiscoverySelectors;
import org.junit.platform.engine.support.descriptor.ClassSource;
import org.junit.platform.launcher.TagFilter;
import org.junit.platform.launcher.core.LauncherDiscoveryRequestBuilder;
import org.junit.platform.launcher.core.LauncherFactory;

/** JUnit 태그 기반 발견만 수행한다. execute(), Spring 컨텍스트, DB를 호출하지 않는다. */
public final class IntegrationInventory {
    private IntegrationInventory() { }

    public static void main(String[] args) throws Exception {
        Path output = Path.of(args[0]);
        Set<Path> roots = Arrays.stream(args).skip(1).map(Path::of).collect(Collectors.toSet());
        var request = LauncherDiscoveryRequestBuilder.request()
            .selectors(DiscoverySelectors.selectClasspathRoots(roots))
            .filters(TagFilter.includeTags("integration"), TagFilter.excludeTags("known-defect"))
            .build();
        var plan = LauncherFactory.create().discover(request);
        Set<String> owners = new TreeSet<>();
        for (var root : plan.getRoots()) {
            for (var descriptor : plan.getDescendants(root)) {
                descriptor.getSource().ifPresent(source -> {
                    String classname = source instanceof ClassSource c ? c.getClassName() : null;
                    if (classname != null) owners.add(classname.split("\\$", 2)[0]);
                });
            }
        }
        if (owners.isEmpty()) throw new IllegalStateException("No integration tests discovered");
        Files.createDirectories(output.getParent());
        String json = owners.stream().map(name -> "\"" + name + "\"").collect(Collectors.joining(",\n", "[\n", "\n]\n"));
        Files.writeString(output, json, StandardCharsets.UTF_8);
    }
}
