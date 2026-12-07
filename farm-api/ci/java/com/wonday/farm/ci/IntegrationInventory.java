package com.wonday.farm.ci;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;
import org.junit.platform.engine.discovery.DiscoverySelectors;
import org.junit.platform.engine.support.descriptor.ClassSource;
import org.junit.platform.engine.support.descriptor.MethodSource;
import org.junit.platform.launcher.TagFilter;
import org.junit.platform.launcher.TestIdentifier;
import org.junit.platform.launcher.TestPlan;
import org.junit.platform.launcher.core.LauncherDiscoveryRequestBuilder;
import org.junit.platform.launcher.core.LauncherFactory;

/** 실행 전 발견된 정적 테스트/템플릿 ID를 보존한다. execute()는 호출하지 않는다. */
public final class IntegrationInventory {
    private IntegrationInventory() { }

    static Map<String, Object> node(TestPlan plan, TestIdentifier id) {
        String classname = "";
        TestIdentifier current = id;
        while (current != null) {
            if (current.getSource().orElse(null) instanceof ClassSource source) {
                classname = source.getClassName();
                break;
            }
            current = plan.getParent(current).orElse(null);
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("id", id.getUniqueId());
        result.put("parent", id.getParentId().orElse(""));
        result.put("owner", classname.split("\\$", 2)[0]);
        result.put("classname", classname);
        result.put("name", id.getDisplayName());
        result.put("legacyName", id.getLegacyReportingName());
        result.put("test", id.isTest());
        result.put("container", id.isContainer());
        result.put("requiresChildren", id.isContainer() && id.getSource().orElse(null) instanceof MethodSource);
        return result;
    }

    public static void main(String[] args) throws Exception {
        Path output = Path.of(args[0]);
        Set<Path> roots = Arrays.stream(args).skip(1).map(Path::of).collect(Collectors.toSet());
        Map<String, Object> modes = new LinkedHashMap<>();
        Set<String> owners = new TreeSet<>();
        for (String mode : List.of("unit", "integration")) {
            var request = LauncherDiscoveryRequestBuilder.request()
                .selectors(DiscoverySelectors.selectClasspathRoots(roots))
                .filters(TagFilter.excludeTags("known-defect"), mode.equals("unit")
                    ? TagFilter.excludeTags("integration") : TagFilter.includeTags("integration"))
                .build();
            var plan = LauncherFactory.create().discover(request);
            List<Map<String, Object>> nodes = new ArrayList<>();
            for (var root : plan.getRoots()) for (var descriptor : plan.getDescendants(root)) {
                var item = node(plan, descriptor);
                if (!item.get("owner").equals("")) {
                    nodes.add(item);
                    if (mode.equals("integration")) owners.add((String) item.get("owner"));
                }
            }
            if (nodes.isEmpty()) throw new IllegalStateException("No tests discovered: " + mode);
            nodes.sort(Comparator.comparing(n -> (String) n.get("id")));
            modes.put(mode, nodes);
        }
        Files.createDirectories(output.getParent());
        Files.writeString(output, AuditJson.encode(Map.of("schema", 2, "owners", owners, "nodes", modes)) + "\n", StandardCharsets.UTF_8);
    }
}
