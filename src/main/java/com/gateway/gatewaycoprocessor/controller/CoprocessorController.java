package com.gateway.gatewaycoprocessor.controller;

import com.gateway.gatewaycoprocessor.service.RedisRateLimiter;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;
import java.util.Set;

@RestController
@RequestMapping("/coprocessor")
public class CoprocessorController {

    private final RedisRateLimiter rateLimiter;

    private static final Map<String, Set<String>> SUBGRAPH_ACCESS = Map.of(
            "products-subgraph",  Set.of("CUSTOMER", "ADMIN"),
            "orders-subgraph",    Set.of("CUSTOMER", "ADMIN"),
            "payments-subgraph",  Set.of("CUSTOMER", "ADMIN"),
            "inventory-subgraph", Set.of("STAFF", "ADMIN"),
            "billing-subgraph",   Set.of("FINANCE", "ADMIN"),
            "analytics-subgraph", Set.of("ADMIN")
    );

    public CoprocessorController(RedisRateLimiter rateLimiter) {
        this.rateLimiter = rateLimiter;
    }

    @PostMapping
    @SuppressWarnings("unchecked")
    public Map<String, Object> handle(@RequestBody Map<String, Object> payload) {
        String stage = (String) payload.get("stage");
        Map<String, Object> context = (Map<String, Object>) payload.get("context");
        Map<String, Object> entries = context != null ? (Map<String, Object>) context.get("entries") : Map.of();
        Map<String, Object> claims = entries != null
                ? (Map<String, Object>) entries.get("apollo::authentication::jwt_claims")
                : null;

        if ("RouterRequest".equals(stage)) {
            String userId = claims != null ? (String) claims.get("sub") : "anonymous";
            if (!rateLimiter.isAllowed(userId)) {
                payload.put("control", Map.of("break", 429));
                payload.put("body", "{\"errors\":[{\"message\":\"Rate limit exceeded\"}]}");
                return payload;
            }
        }

        if ("SubgraphRequest".equals(stage)) {
            String serviceName = (String) payload.get("service_name");
            String role = claims != null ? (String) claims.get("role") : "GUEST";
            Set<String> allowedRoles = SUBGRAPH_ACCESS.getOrDefault(serviceName, Set.of());

            if (!allowedRoles.contains(role)) {
                payload.put("control", Map.of("break", 403));
                payload.put("body", Map.of("errors", List.of(
                        Map.of("message", "Access denied to subgraph: " + serviceName)
                )));
                return payload;
            }
        }

        payload.put("control", "continue");
        return payload;
    }
}