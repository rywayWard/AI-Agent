package com.ry.ryaiagent.tool;

import com.ry.ryaiagent.tools.ToolRegistration;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertFalse;

class ToolRegistrationTest {
    @Test
    void sharedToolsDoNotGrantHostTerminalExecution() {
        Set<String> tools = Arrays.stream(new ToolRegistration().allTools())
                .map(tool -> tool.getToolDefinition().name())
                .collect(Collectors.toSet());
        assertFalse(tools.isEmpty());
        assertFalse(tools.contains("executeTerminalCommand"));
    }
}
