package com.itxia.ai;

public record ToolTrace(String toolName, String agentType, boolean success, long latencyMs, String summary) {
}
