package com.mingliang.agent.vo;

import java.util.List;
import java.util.Map;

public record ChatVO(
        String answer,
        List<Map<String, Object>> steps,
        String model,
        int tokens,
        long latencyMs,
        boolean fallback,
        String source,
        List<Map<String, Object>> slots
) {
}
