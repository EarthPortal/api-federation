package org.semantics.apigateway.artefacts.recommender;

import org.semantics.apigateway.artefacts.metadata.ArtefactsService;
import org.semantics.apigateway.model.CommonRequestParams;
import org.semantics.apigateway.model.RDFResource;
import org.semantics.apigateway.model.responses.AggregatedApiResponse;
import org.semantics.apigateway.model.responses.ApiResponse;
import org.semantics.apigateway.model.user.User;
import org.semantics.apigateway.service.AbstractEndpointService;
import org.semantics.apigateway.service.ApiAccessor;
import org.semantics.apigateway.service.JsonLdTransform;
import org.semantics.apigateway.service.ResponseTransformerService;
import org.semantics.apigateway.service.UrlConfig;
import org.semantics.apigateway.service.configuration.ConfigurationLoader;
import org.semantics.apigateway.util.OntoPortalUtil;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.cache.CacheManager;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;


@Service
public class RecommenderService extends AbstractEndpointService {

    private static final Logger logger = LoggerFactory.getLogger(RecommenderService.class);
    private final OntoPortalUtil ontoPortalUtil;
    private final ArtefactsService artefactsService;

    public RecommenderService(ConfigurationLoader configurationLoader, CacheManager cacheManager, JsonLdTransform jsonLdTransform, ResponseTransformerService responseTransformerService, OntoPortalUtil ontoPortalUtil, ArtefactsService artefactsService) {
        super(configurationLoader, cacheManager, jsonLdTransform, responseTransformerService, RDFResource.class);
        this.ontoPortalUtil = ontoPortalUtil;
        this.artefactsService = artefactsService;
    }

    public Object performRecommendation(String database, String input, InputType inputType, OutputType outputType, String ontologies, Integer maxElementsSet, Double coverageWeight, Double acceptanceWeight, Double detailWeight, Double specializationWeight, User currentUser) {
        if (coverageWeight + acceptanceWeight + detailWeight + specializationWeight <= 0) {
            throw new IllegalArgumentException("the sum of the weights must be greater than 0");
        }
        boolean allPortals = database == null || database.isBlank();
        OntoPortalUtil.PortalScope portalScope = ontoPortalUtil.onlyOntoPortal(database, "recommender");
        database = portalScope.database();
        String label = allPortals ? portalsLabel(null) : portalsLabel(database);
        OntologyIndex index = buildOntologyIndex(database, currentUser, false);
        Set<String> scope = scopePortals(database);
        Set<String> requested = parseAcronyms(ontologies);
        Set<String> unknown = new LinkedHashSet<>(requested);
        unknown.removeAll(index.canonicalByAcronym.keySet());
        String unknownMessage = "unknown ontologies in " + label + ": " + String.join(", ", unknown);
        if (!unknown.isEmpty() && unknown.size() == requested.size() && index.catalogueErrors.isEmpty()) {
            throw new IllegalArgumentException(unknownMessage);
        }
        try {
            Map<String, ApiResponse> responses = callPortals(database, input, inputType, outputType, ontologies, maxElementsSet,
                    coverageWeight, acceptanceWeight, detailWeight, specializationWeight, scope, index);
            if (hasStaleOntologyList(responses)) {
                logger.warn("A portal does not know some ontologies of the cached list (404 non-existent acronyms), reloading the list and retrying once");
                index = buildOntologyIndex(database, currentUser, true);
                responses = callPortals(database, input, inputType, outputType, ontologies, maxElementsSet,
                        coverageWeight, acceptanceWeight, detailWeight, specializationWeight, scope, index);
            }
            List<Object> all = new ArrayList<>();
            List<Map<String, Object>> errors = new ArrayList<>(index.catalogueErrors);
            portalScope.problems().forEach(problem -> errors.add(Map.of("message", problem)));
            if (!unknown.isEmpty()) {
                errors.add(Map.of("message", unknownMessage));
            }
            Set<String> answered = new LinkedHashSet<>();
            Set<String> failed = new LinkedHashSet<>();
            for (ApiResponse response : responses.values()) {
                if (response == null) continue;
                if (response.getErrorMessage() != null) {
                    addError(errors, portalError(response, scope));
                    String portal = portalNameOf(response.getUrl(), scope);
                    if (portal != null) failed.add(portal);
                    continue;
                }
                String portal = portalNameOf(response.getUrl(), scope);
                if (portal != null) answered.add(portal);
                if (response.getResponseBody() == null) continue;
                Object collection = response.getResponseBody().get("collection");
                if (collection instanceof List) {
                    all.addAll((List<?>) collection);
                }
            }
            List<Object> results = outputType == OutputType.sets
                    ? withSourcePortal(all, scope)
                    : withFoundIn(all, index);
            sortByScore(results);
            Map<String, Object> body = buildResponse(results, scope, failed, errors);
            if (!errors.isEmpty() && answered.isEmpty()) {
                return ResponseEntity.status(HttpStatus.BAD_GATEWAY).body(body);
            }
            return body;
        } catch (Exception e) {
            logger.error(e.getMessage(), e);
            return null;
        }
    }

    private Map<String, ApiResponse> callPortals(String database, String input, InputType inputType, OutputType outputType, String ontologies, Integer maxElementsSet, Double coverageWeight, Double acceptanceWeight, Double detailWeight, Double specializationWeight, Set<String> scope, OntologyIndex index) throws Exception {
        ApiAccessor accessor = initAccessor(database, "recommender", null);
        accessor = restrictToScope(accessor, scope);
        accessor = applyParam(accessor, "input_type", inputType.getCode());
        accessor = applyParam(accessor, "output_type", outputType.getCode());
        if (outputType == OutputType.sets) {
            accessor = applyParam(accessor, "max_elements_set", String.valueOf(maxElementsSet));
        }
        accessor = applyParam(accessor, "wc", String.valueOf(coverageWeight));
        accessor = applyParam(accessor, "wa", String.valueOf(acceptanceWeight));
        accessor = applyParam(accessor, "wd", String.valueOf(detailWeight));
        accessor = applyParam(accessor, "ws", String.valueOf(specializationWeight));
        if (outputType == OutputType.ontologies) {
            accessor = routeToCanonical(accessor, ontologies, index);
        } else if (!parseAcronyms(ontologies).isEmpty()) {
            accessor = routeOntologies(accessor, ontologies, index);
        }
        return accessor.post("input", input).get();
    }

    private boolean hasStaleOntologyList(Map<String, ApiResponse> responses) {
        return responses.values().stream().anyMatch(r -> r != null && r.getStatusCode() == 404
                && r.getErrorMessage() != null && r.getErrorMessage().contains("non-existent acronyms"));
    }

    @SuppressWarnings("unchecked")
    private OntologyIndex buildOntologyIndex(String database, User currentUser, boolean refresh) {
        OntologyIndex index = new OntologyIndex();
        AggregatedApiResponse artefacts = artefactsService.getDeduplicatedArtefacts(database, new CommonRequestParams(), currentUser, refresh);
        if (artefacts == null || artefacts.getCollection() == null) {
            index.catalogueErrors.add(catalogueError(database, 0, "no answer"));
            return index;
        }
        if (artefacts.getOriginalResponses() != null) {
            for (ApiResponse response : artefacts.getOriginalResponses()) {
                if (response == null || response.getErrorMessage() == null) continue;
                Map<String, Object> error = portalError(response, ontoPortalUtil.getOntoPortalPortals());
                addError(index.catalogueErrors, catalogueError(error.get("portal"), response.getStatusCode(), response.getErrorMessage()));
            }
        }

        for (Map<String, Object> item : artefacts.getCollection()) {
            String acronym = acronymOf(item);
            Object canonical = item.get("source_name");
            if (acronym == null || canonical == null) continue;
            String key = acronym.toUpperCase();
            index.canonicalByAcronym.put(key, canonical.toString());

            Set<String> hosts = new LinkedHashSet<>();
            hosts.add(canonical.toString().toLowerCase());
            Object foundIn = item.get("found_in");
            if (foundIn != null) index.foundInByAcronym.put(key, foundIn);
            if (foundIn instanceof List) {
                for (Object entry : (List<?>) foundIn) {
                    if (!(entry instanceof Map)) continue;
                    Object sourceName = ((Map<String, Object>) entry).get("source_name");
                    if (sourceName != null) hosts.add(sourceName.toString().toLowerCase());
                }
            }
            index.hostsByAcronym.put(key, hosts);
        }
        logger.info("Recommender ontology index built: {} ontologies", index.canonicalByAcronym.size());
        return index;
    }

    private String acronymOf(Map<String, Object> item) {
        Object shortForm = item.get("short_form");
        if (shortForm != null && !shortForm.toString().isEmpty()) return shortForm.toString();
        Object sourceUrl = item.get("source_url");
        if (sourceUrl == null) sourceUrl = item.get("sourceUrl");
        if (sourceUrl == null) return null;
        String url = sourceUrl.toString();
        int idx = url.lastIndexOf('/');
        return idx >= 0 ? url.substring(idx + 1) : url;
    }

    @SuppressWarnings("unchecked")
    private List<Object> withFoundIn(List<Object> recommendations, OntologyIndex index) {
        List<Object> result = new ArrayList<>();
        for (Object obj : recommendations) {
            if (!(obj instanceof Map)) continue;
            Map<String, Object> item = new LinkedHashMap<>((Map<String, Object>) obj);
            item.remove("found_in");
            String acronym = recommendationAcronym(item);
            Object foundIn = acronym == null ? null : index.foundInByAcronym.get(acronym.toUpperCase());
            if (foundIn instanceof List) item.put("found_in", toPortalLinks((List<?>) foundIn));
            result.add(item);
        }
        return result;
    }

    @SuppressWarnings("unchecked")
    private List<Object> toPortalLinks(List<?> foundIn) {
        List<Object> result = new ArrayList<>();
        for (Object obj : foundIn) {
            if (!(obj instanceof Map)) continue;
            Map<String, Object> entry = (Map<String, Object>) obj;
            Map<String, Object> link = new LinkedHashMap<>();
            link.put("portal", entry.get("source_name"));
            link.put("ui_link", entry.get("source_url"));
            result.add(link);
        }
        return result;
    }

    @SuppressWarnings("unchecked")
    private List<Object> withSourcePortal(List<Object> sets, Set<String> portals) {
        List<Object> result = new ArrayList<>();
        for (Object obj : sets) {
            if (!(obj instanceof Map)) continue;
            Map<String, Object> set = new LinkedHashMap<>((Map<String, Object>) obj);
            set.put("portal", portalNameOf(ontologyUrl(set), portals));
            result.add(set);
        }
        return result;
    }

    private void sortByScore(List<Object> recommendations) {
        recommendations.sort((a, b) -> Double.compare(scoreOf(b), scoreOf(a)));
    }

    @SuppressWarnings("unchecked")
    private double scoreOf(Object obj) {
        if (!(obj instanceof Map)) return 0;
        Object score = ((Map<String, Object>) obj).get("evaluationScore");
        if (score == null) return 0;
        try {
            return Double.parseDouble(score.toString());
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    private Map<String, Object> buildResponse(List<Object> collection, Set<String> portals, Set<String> failed, List<Map<String, Object>> errors) {
        Map<String, Object> response = new LinkedHashMap<>();
        response.put("totalCount", collection.size());
        Map<String, Integer> counts = countByPortal(collection, portals);
        counts.keySet().retainAll(portals);
        counts.keySet().removeAll(failed);
        response.put("countByPortal", counts);
        if (!errors.isEmpty()) response.put("errors", errors);
        response.put("collection", collection);
        return response;
    }

    private Map<String, Object> portalError(ApiResponse response, Set<String> portals) {
        String portal = portalNameOf(response.getUrl(), portals);
        Map<String, Object> error = new LinkedHashMap<>();
        error.put("portal", portal != null ? portal : response.getUrl());
        error.put("status", response.getStatusCode() == 0 ? null : response.getStatusCode()); // null = no HTTP answer
        error.put("message", response.getErrorMessage());
        return error;
    }

    private Map<String, Object> catalogueError(Object portal, int status, String portalMessage) {
        Map<String, Object> error = new LinkedHashMap<>();
        error.put("portal", portal);
        error.put("status", status == 0 ? null : status);
        error.put("message", "ontology catalogue not available: " + portalMessage);
        return error;
    }

    private void addError(List<Map<String, Object>> errors, Map<String, Object> error) {
        boolean known = errors.stream().anyMatch(e -> Objects.equals(e.get("portal"), error.get("portal")));
        if (!known) errors.add(error);
    }

    @SuppressWarnings("unchecked")
    private Map<String, Integer> countByPortal(List<Object> collection, Set<String> portals) {
        Map<String, Integer> counts = new LinkedHashMap<>();
        for (Object obj : collection) {
            if (!(obj instanceof Map)) continue;
            Map<String, Object> item = (Map<String, Object>) obj;
            Object foundIn = item.get("found_in");
            if (foundIn instanceof List && !((List<?>) foundIn).isEmpty()) {
                for (Object entry : (List<?>) foundIn) {
                    if (!(entry instanceof Map)) continue;
                    Object portal = ((Map<String, Object>) entry).get("portal");
                    if (portal != null) counts.merge(portal.toString().toLowerCase(), 1, Integer::sum);
                }
            } else {
                String portal = portalNameOf(ontologyUrl(item), portals);
                if (portal != null) counts.merge(portal, 1, Integer::sum);
            }
        }
        return counts;
    }

    private String recommendationAcronym(Map<String, Object> item) {
        Map<String, Object> ontology = firstOntology(item);
        if (ontology == null) return null;
        Object acronym = ontology.get("acronym");
        if (acronym != null && !acronym.toString().isEmpty()) return acronym.toString();
        String url = ontologyUrl(item);
        if (url == null) return null;
        int idx = url.lastIndexOf('/');
        return idx >= 0 ? url.substring(idx + 1) : url;
    }

    @SuppressWarnings("unchecked")
    private String ontologyUrl(Map<String, Object> item) {
        Map<String, Object> ontology = firstOntology(item);
        if (ontology == null) return null;
        Object id = ontology.get("@id");
        if (id == null) {
            Map<String, Object> links = (Map<String, Object>) ontology.get("links");
            if (links != null) id = links.get("ui");
        }
        return id == null ? null : id.toString();
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> firstOntology(Map<String, Object> item) {
        Object ontologies = item.get("ontologies");
        if (!(ontologies instanceof List)) return null;
        List<?> list = (List<?>) ontologies;
        if (list.isEmpty()) return null;
        Object first = list.get(0);
        return first instanceof Map ? (Map<String, Object>) first : null;
    }

    private Set<String> scopePortals(String database) {
        Set<String> all = ontoPortalUtil.getOntoPortalPortals();
        if (database == null || database.isBlank()) return all;
        Set<String> scope = new LinkedHashSet<>();
        for (String token : database.split(",")) {
            String t = token.trim().toLowerCase();
            if (t.isEmpty()) continue;
            for (String portal : all) {
                if (t.equals(portal)) scope.add(portal);
            }
        }
        return scope.isEmpty() ? all : scope;
    }

    private ApiAccessor restrictToScope(ApiAccessor accessor, Set<String> scope) {
        Map<String, UrlConfig> kept = new LinkedHashMap<>();
        accessor.getUrls().forEach((url, cfg) -> {
            if (portalNameOf(url, scope) != null) kept.put(url, cfg);
        });
        if (!kept.isEmpty()) accessor.setUrls(kept);
        return accessor;
    }

    private Set<String> parseAcronyms(String ontologies) {
        Set<String> acronyms = new LinkedHashSet<>();
        if (ontologies == null || ontologies.isBlank()) return acronyms;
        for (String a : ontologies.split(",")) {
            String t = a.trim().toUpperCase();
            if (!t.isEmpty()) acronyms.add(t);
        }
        return acronyms;
    }

    private String portalsLabel(String database) {
        Set<String> names = new LinkedHashSet<>();
        if (database != null) {
            for (String d : database.split(",")) {
                String t = d.trim().toLowerCase();
                if (!t.isEmpty()) names.add(t);
            }
        }
        return names.isEmpty() ? "all portals" : String.join(", ", names);
    }

    private ApiAccessor routeToCanonical(ApiAccessor accessor, String ontologies, OntologyIndex index) {
        Set<String> requested = parseAcronyms(ontologies);
        if (requested.isEmpty()) requested.addAll(index.canonicalByAcronym.keySet());

        Set<String> portals = ontoPortalUtil.getOntoPortalPortals();
        Map<String, UrlConfig> updated = new LinkedHashMap<>();
        accessor.getUrls().forEach((url, cfg) -> {
            String portalName = portalNameOf(url, portals);
            if (portalName == null) {
                updated.put(url, cfg);
                return;
            }
            List<String> forPortal = new ArrayList<>();
            for (String acronym : requested) {
                String canon = index.canonicalByAcronym.get(acronym);
                if (canon != null && canon.equalsIgnoreCase(portalName)) forPortal.add(acronym);
            }
            if (forPortal.isEmpty()) return;
            String sep = url.contains("?") ? "&" : "?";
            updated.put(url + sep + "ontologies=" + String.join(",", forPortal), cfg);
        });
        accessor.setUrls(updated);
        return accessor;
    }

    private ApiAccessor routeOntologies(ApiAccessor accessor, String ontologies, OntologyIndex index) {
        Set<String> requested = parseAcronyms(ontologies);

        Set<String> portals = ontoPortalUtil.getOntoPortalPortals();
        Map<String, UrlConfig> updated = new LinkedHashMap<>();
        accessor.getUrls().forEach((url, cfg) -> {
            String portalName = portalNameOf(url, portals);
            if (portalName == null) {
                updated.put(url, cfg);
                return;
            }
            List<String> forPortal = new ArrayList<>();
            for (String acronym : requested) {
                Set<String> hosts = index.hostsByAcronym.get(acronym);
                if (hosts != null && hosts.contains(portalName)) forPortal.add(acronym);
            }
            if (forPortal.isEmpty()) return;
            String sep = url.contains("?") ? "&" : "?";
            updated.put(url + sep + "ontologies=" + String.join(",", forPortal), cfg);
        });
        accessor.setUrls(updated);
        return accessor;
    }

    private String portalNameOf(String url, Set<String> portals) {
        if (url == null) return null;
        String lower = url.toLowerCase();
        for (String portal : portals) {
            if (lower.contains(portal)) return portal;
        }
        return null;
    }

    private ApiAccessor applyParam(ApiAccessor accessor, String name, String value) {
        if (value == null || value.isEmpty() || value.equalsIgnoreCase("none")) {
            return accessor;
        }
        Map<String, UrlConfig> updated = new LinkedHashMap<>();
        accessor.getUrls().forEach((url, cfg) -> {
            String sep = url.contains("?") ? "&" : "?";
            updated.put(url + sep + name + "=" + value, cfg);
        });
        accessor.setUrls(updated);
        return accessor;
    }

    private static class OntologyIndex {
        final Map<String, String> canonicalByAcronym = new HashMap<>();
        final Map<String, Set<String>> hostsByAcronym = new HashMap<>();
        final Map<String, Object> foundInByAcronym = new HashMap<>();
        final List<Map<String, Object>> catalogueErrors = new ArrayList<>();
    }
}
