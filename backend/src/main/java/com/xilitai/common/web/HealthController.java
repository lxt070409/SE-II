package com.xilitai.common.web;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.LinkedHashMap;
import java.util.Map;

@RestController
public class HealthController {

    private static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");

    @GetMapping("/health")
    public ApiResponse<Map<String, Object>> health() {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("status", "UP");
        data.put("service", "xilitai-backend");
        data.put("version", "0.1.0");
        data.put("time", OffsetDateTime.now(ZONE).toString());
        return ApiResponse.ok(data);
    }
}
