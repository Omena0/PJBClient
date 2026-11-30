package com.pyjavabridge.client.integration;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Aggregates results from all integration test scenarios.
 * Each scenario reports pass/fail plus a detailed message.
 */
public class TestResult {
    private final String name;
    private final boolean passed;
    private final String message;
    private final long durationMs;
    private final Map<String, Object> details = new ConcurrentHashMap<>();

    public TestResult(String name, boolean passed, String message, long durationMs) {
        this.name = name;
        this.passed = passed;
        this.message = message;
        this.durationMs = durationMs;
    }

    public String getName() { return name; }
    public boolean isPassed() { return passed; }
    public String getMessage() { return message; }
    public long getDurationMs() { return durationMs; }
    public Map<String, Object> getDetails() { return details; }

    public void putDetail(String key, Object value) {
        details.put(key, value);
    }

    @Override
    public String toString() {
        return String.format("%-40s %s (%dms) %s",
                name, passed ? "PASS" : "FAIL", durationMs, message);
    }
}

/**
 * Collection of test results with summary statistics.
 */
class TestResultCollection {
    private final List<TestResult> results = new ArrayList<>();

    void add(TestResult result) {
        results.add(result);
    }

    List<TestResult> getResults() {
        return results;
    }

    int getPassedCount() {
        return (int) results.stream().filter(TestResult::isPassed).count();
    }

    int getFailedCount() {
        return results.size() - getPassedCount();
    }

    int getTotalCount() {
        return results.size();
    }

    long getTotalDurationMs() {
        return results.stream().mapToLong(TestResult::getDurationMs).sum();
    }

    boolean allPassed() {
        return getFailedCount() == 0;
    }

    @Override
    public String toString() {
        StringBuilder sb = new StringBuilder();
        sb.append(String.format("Integration Test Results: %d/%d passed%n",
                getPassedCount(), getTotalCount()));
        for (TestResult r : results) {
            sb.append("  ").append(r).append("%n");
        }
        return sb.toString();
    }
}
