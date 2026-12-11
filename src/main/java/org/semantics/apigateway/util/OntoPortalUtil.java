package org.semantics.apigateway.util;

import org.semantics.apigateway.config.DatabaseConfig;
import org.semantics.apigateway.model.BackendType;
import org.semantics.apigateway.service.configuration.ConfigurationLoader;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

@Component
public class OntoPortalUtil {

    private final ConfigurationLoader configurationLoader;

    public OntoPortalUtil(ConfigurationLoader configurationLoader) {
        this.configurationLoader = configurationLoader;
    }

    public boolean isOntoPortalItem(Map<String, Object> item) {
        Object backendType = item.get("backend_type");
        return backendType != null
                && BackendType.ontoportal.toString().equalsIgnoreCase(backendType.toString());
    }

    public Set<String> getOntoPortalPortals() {
        return configurationLoader.getDatabaseConfigs().stream()
                .filter(DatabaseConfig::isOntoPortal)
                .map(DatabaseConfig::getName)
                .filter(Objects::nonNull)
                .map(String::toLowerCase)
                .collect(Collectors.toSet());
    }

    public record PortalScope(String database, Set<String> portals, List<String> problems) {}

    public PortalScope onlyOntoPortal(String database, String endpoint) {
        List<String> portals = configurationLoader.getDatabaseConfigs().stream()
                .filter(DatabaseConfig::isOntoPortal)
                .map(DatabaseConfig::getName)
                .filter(Objects::nonNull)
                .map(String::toLowerCase)
                .toList();
        String possible = ". Possible values: " + String.join(", ", portals);
        List<String> kept = new ArrayList<>();
        Set<String> keptPortals = new LinkedHashSet<>();
        List<String> problems = new ArrayList<>();
        if (database != null) {
            for (String token : database.split(",")) {
                String t = token.trim();
                if (t.isEmpty()) continue;
                boolean ontoPortal = configurationLoader.getDatabaseConfigs().stream()
                        .filter(DatabaseConfig::isOntoPortal)
                        .anyMatch(config -> t.equalsIgnoreCase(config.getName()) || t.equalsIgnoreCase(config.getType()));
                if (ontoPortal) {
                    kept.add(t);
                    if (portals.contains(t.toLowerCase())) keptPortals.add(t.toLowerCase());
                    else keptPortals.addAll(portals);
                    continue;
                }
                boolean otherSource = configurationLoader.getDatabaseConfigs().stream()
                        .anyMatch(config -> t.equalsIgnoreCase(config.getName()) || t.equalsIgnoreCase(config.getType()));
                problems.add((otherSource ? t + " has no " + endpoint : "Database not found: " + t) + possible);
            }
        }
        if (kept.isEmpty() && !problems.isEmpty()) {
            throw new IllegalArgumentException(String.join(" | ", problems));
        }
        if (kept.isEmpty()) return new PortalScope(String.join(",", portals), new LinkedHashSet<>(portals), problems);
        return new PortalScope(String.join(",", kept), keptPortals, problems);
    }
}
