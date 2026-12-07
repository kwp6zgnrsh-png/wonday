package com.wonday.farm.ci;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.platform.engine.TestExecutionResult;
import org.junit.platform.launcher.TestExecutionListener;
import org.junit.platform.launcher.TestIdentifier;
import org.junit.platform.launcher.TestPlan;

/** CI Test 작업에서만 활성화한다. 완료 파일이 없거나 리스너가 실패하면 Python 감사가 거절한다. */
public final class ExecutionAuditListener implements TestExecutionListener {
    private final Map<String, Map<String, Object>> nodes = new LinkedHashMap<>();
    private final List<String> initialIds = new ArrayList<>();
    private TestPlan plan;
    private Path output;
    private String group;
    private boolean invalid;
    private int registered;

    @Override public synchronized void testPlanExecutionStarted(TestPlan value) {
        String configured = System.getProperty("farm.ci.audit.path");
        if (configured == null) return;
        output = Path.of(configured);
        group = System.getProperty("farm.ci.audit.group", "");
        plan = value;
        for (var root : value.getRoots()) {
            add(root, false);
            value.getDescendants(root).stream().sorted(Comparator.comparing(TestIdentifier::getUniqueId)).forEach(id -> add(id, false));
        }
        initialIds.addAll(nodes.keySet());
        try {
            Files.createDirectories(output.getParent());
            Files.writeString(output, AuditJson.encode(Map.of("schema", 2, "group", group, "complete", false)),
                StandardCharsets.UTF_8, StandardOpenOption.CREATE_NEW);
        } catch (IOException error) { invalid = true; }
    }

    private void add(TestIdentifier id, boolean dynamic) {
        var item = new LinkedHashMap<>(IntegrationInventory.node(plan, id));
        item.put("dynamic", dynamic);
        item.put("started", 0);
        item.put("finished", 0);
        item.put("status", "PENDING");
        item.put("skipped", false);
        if (nodes.putIfAbsent(id.getUniqueId(), item) != null) invalid = true;
    }

    private Map<String, Object> state(TestIdentifier id) {
        var item = nodes.get(id.getUniqueId());
        if (item == null) {
            invalid = true;
            add(id, true);
            item = nodes.get(id.getUniqueId());
        }
        return item;
    }

    @Override public synchronized void dynamicTestRegistered(TestIdentifier id) {
        if (output == null) return;
        registered++;
        add(id, true);
    }
    @Override public synchronized void executionStarted(TestIdentifier id) {
        if (output == null) return;
        var item = state(id);
        item.put("started", (Integer) item.get("started") + 1);
    }
    @Override public synchronized void executionSkipped(TestIdentifier id, String reason) {
        if (output != null) state(id).put("skipped", true);
    }
    @Override public synchronized void executionFinished(TestIdentifier id, TestExecutionResult result) {
        if (output == null) return;
        var item = state(id);
        item.put("finished", (Integer) item.get("finished") + 1);
        item.put("status", result.getStatus().name());
    }
    @Override public synchronized void testPlanExecutionFinished(TestPlan value) {
        if (output == null) return;
        var report = new LinkedHashMap<String, Object>();
        report.put("schema", 2);
        report.put("group", group);
        report.put("complete", !invalid);
        report.put("initialIds", initialIds);
        report.put("dynamicRegisteredCount", registered);
        report.put("testCount", nodes.values().stream().filter(n -> Boolean.TRUE.equals(n.get("test"))).count());
        report.put("nodes", nodes.values());
        try {
            Files.writeString(output, AuditJson.encode(report) + "\n", StandardCharsets.UTF_8);
        } catch (IOException error) {
            // JUnit 리스너 오류가 테스트 성공으로 취급돼도 완료 증빙은 반드시 실패시킨다.
            try { Files.deleteIfExists(output); } catch (IOException suppressed) { error.addSuppressed(suppressed); }
            throw new IllegalStateException("Cannot persist execution audit", error);
        }
    }
}
