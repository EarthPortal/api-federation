package org.semantics.apigateway.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.AllArgsConstructor;
import lombok.Setter;
import org.semantics.apigateway.model.responses.ApiResponse;
import org.slf4j.Logger;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.cache.CacheManager;
import org.springframework.http.*;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.HttpStatusCodeException;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestTemplate;

import java.net.SocketTimeoutException;
import java.net.URI;
import java.net.URL;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ForkJoinPool;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

@Setter
@AllArgsConstructor
@Service
public class ApiAccessor {

    private static final Pattern APIKEY_PARAM = Pattern.compile("(?i)(apikey=)[^&\\s\"]*");
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final Set<Integer> REDIRECT_CODES = Set.of(301, 302, 303, 307, 308);

    private RestTemplate restTemplate;
    private Map<String, UrlConfig> urls;
    private Logger logger;
    private boolean unDecodeUrl;
    private CacheService cacheService;
    private boolean cacheEnabled;
    private PortalHealthRegistry portalHealth;

    @Autowired
    public ApiAccessor(CacheManager cacheManager, PortalHealthRegistry portalHealth) {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        this.cacheService = new CacheService(cacheManager);
        this.portalHealth = portalHealth;
        factory.setConnectTimeout(4000);
        factory.setReadTimeout(30000);
        this.restTemplate = new RestTemplate(factory);
        this.urls = new HashMap<>();
        this.unDecodeUrl = false;
        this.cacheEnabled = true;
    }

    public Map<String, UrlConfig> getUrls() {
        return urls;
    }

    private Map<String, UrlConfig> reachableUrls() {
        if (portalHealth == null) return this.urls;
        Map<String, UrlConfig> reachable = new HashMap<>();
        this.urls.forEach((url, cfg) -> {
            String base = PortalHealthRegistry.baseUrl(url);
            if (portalHealth.isUnreachable(base)) {
                logger.info("Skipping portal in unreachable window: {}", base);
            } else {
                reachable.put(url, cfg);
            }
        });
        return reachable.isEmpty() ? this.urls : reachable;
    }

    private Map<String, ApiResponse> withSkipped(Map<String, ApiResponse> results, Map<String, UrlConfig> targets) {
        Map<String, ApiResponse> out = new HashMap<>(results);
        for (String url : this.urls.keySet()) {
            if (targets.containsKey(url)) continue;
            ApiResponse skipped = new ApiResponse();
            skipped.setUrl(url);
            skipped.setStatusCode(0);
            skipped.setErrorMessage("portal not reachable (skipped after a recent failed call)");
            out.put(url, skipped);
        }
        return out;
    }

    @Async
    public CompletableFuture<Map<String, ApiResponse>> get() {
        return get("");
    }

    @Async
    public CompletableFuture<Map<String, ApiResponse>> get(String... query) {
        Map<String, UrlConfig> targets = reachableUrls();
        ForkJoinPool customThreadPool = new ForkJoinPool(Math.max(targets.size(), 1));

        List<CompletableFuture<Map.Entry<String, ApiResponse>>> futures = targets.entrySet().stream()
                .map(config -> CompletableFuture.supplyAsync(() -> call(config.getKey(), config.getValue(), query), customThreadPool)
                        .thenApply(response -> Map.entry(config.getKey(), response))
                )
                .toList();

        return CompletableFuture.allOf(futures.toArray(new CompletableFuture[0]))
                .thenApply(v -> futures.stream()
                        .collect(Collectors.toMap(
                                future -> future.join().getKey(),
                                future -> future.join().getValue()
                        ))
                )
                .thenApply(results -> withSkipped(results, targets))
                .exceptionally(e -> {
                    logger.error("Error processing results: {}", e.getMessage(), e);
                    return Collections.emptyMap();
                });
    }


    public ApiResponse call(String url, UrlConfig urlConfig, String... query) {
        ApiResponse result = new ApiResponse();
        String fullUrl = url;
        result.setUrl(url);
        try {
            fullUrl = constructUrl(url, urlConfig, query);

            if (cacheService.exists(fullUrl) && cacheEnabled) {
                logger.info("Cached result for request URL: {} and query parameters: {}", url, query);
                return (ApiResponse) cacheService.read(fullUrl);
            }

            if (!cacheEnabled)
                logger.info("Cache is disabled");

            if (url.endsWith("/localData")) {
                logger.info("Local data requested for URL: {}", maskApiKey(fullUrl));
                Map<String, Object> out = new HashMap<>();
                List<Object> collection = new ArrayList<>();
                collection.add(new HashMap<>());
                out.put("collection", collection);
                result.setResponseBody(out);
                return result;
            }

            HttpHeaders headers = new HttpHeaders();
            headers.setAccept(Collections.singletonList(MediaType.ALL));
            if (url.startsWith("https://test.iconclass.org/")) {
                headers.setBearerAuth("foobarbax");
            }
            HttpEntity<String> entity = new HttpEntity<>("body", headers);
            
            logger.info("Accessing URL: {}", maskApiKey(fullUrl));
            
            long startTime = System.currentTimeMillis();

            ResponseEntity<?> response;
            URL uri = new URL(fullUrl);
            if (unDecodeUrl) {
                restTemplate.setInterceptors(Collections.singletonList(new UriDecodingInterceptor()));
            }
            
            response = restTemplate.exchange(uri.toString(), HttpMethod.GET, entity, Object.class);

            long endTime = System.currentTimeMillis();
            long responseTime = endTime - startTime;
            logger.info("URL accessed {} in {}s", maskApiKey(fullUrl), responseTime);
            result.setResponseTime(responseTime);

            result.setStatusCode(response.getStatusCodeValue());

            if (response.getStatusCode().is2xxSuccessful() && response.getBody() != null) {
                logger.debug("Raw API Response: {}", response.getBody());
                if (response.getBody() instanceof List) {
                    Map<String, Object> out = new HashMap<>();
                    out.put("collection", response.getBody());
                    result.setResponseBody(out);
                } else {
                    result.setResponseBody((Map<String, Object>) response.getBody());
                }
                logger.info("Write cache for request URL: {} and query parameters: {}", url, query);
                cacheService.write(fullUrl, result);
                markReachable(url);
                return result;
            } else {
                logger.error("API {} Response Error: Status Code - {}", maskApiKey(fullUrl), response.getStatusCode());
                result.setErrorMessage("unexpected response with status " + response.getStatusCode().value());
                return result;
            }
        } catch (Exception e) {
            logger.error("An error occurred while processing the request {}: {}", maskApiKey(fullUrl), maskApiKey(e.getMessage()));
            if (e instanceof ResourceAccessException) {
                markUnreachable(url);
            }
            recordError(result, e);
            return result;
        }
    }

    /**
     * Calls every portal with POST. The text goes in the form body under the given field name
     * ("text" for the annotator, "input" for the recommender)
     */
    @Async
    public CompletableFuture<Map<String, ApiResponse>> post(String field, String text) {
        Map<String, UrlConfig> targets = reachableUrls();
        ForkJoinPool customThreadPool = new ForkJoinPool(Math.max(targets.size(), 1));

        List<CompletableFuture<Map.Entry<String, ApiResponse>>> futures = targets.entrySet().stream()
                .map(config -> CompletableFuture.supplyAsync(() -> callPost(config.getKey(), config.getValue(), field, text), customThreadPool)
                        .thenApply(response -> Map.entry(config.getKey(), response))
                )
                .toList();

        return CompletableFuture.allOf(futures.toArray(new CompletableFuture[0]))
                .thenApply(v -> futures.stream()
                        .collect(Collectors.toMap(
                                future -> future.join().getKey(),
                                future -> future.join().getValue()
                        ))
                )
                .thenApply(results -> withSkipped(results, targets))
                .exceptionally(e -> {
                    logger.error("Error processing results: {}", e.getMessage(), e);
                    return Collections.emptyMap();
                });
    }

    @SuppressWarnings("unchecked")
    public ApiResponse callPost(String url, UrlConfig urlConfig, String field, String text) {
        ApiResponse result = new ApiResponse();
        result.setUrl(url);
        String endpoint = url;
        try {
            String fullUrl = constructUrl(url, urlConfig, "");
            int q = fullUrl.indexOf('?');
            endpoint = q < 0 ? fullUrl : fullUrl.substring(0, q);

            String bodyText = urlConfig.caseInSensitive() ? text.toUpperCase() : text;
            MultiValueMap<String, String> form = queryToForm(fullUrl);
            form.add(field, bodyText);

            String cacheKey = "POST " + fullUrl + " " + field + "=" + bodyText;
            if (cacheEnabled && cacheService.exists(cacheKey)) {
                logger.info("Cached result for POST {} (text of {} characters)", endpoint, bodyText.length());
                return (ApiResponse) cacheService.read(cacheKey);
            }

            HttpHeaders headers = new HttpHeaders();
            headers.setContentType(MediaType.APPLICATION_FORM_URLENCODED);
            headers.setAccept(Collections.singletonList(MediaType.APPLICATION_JSON));
            HttpEntity<MultiValueMap<String, String>> entity = new HttpEntity<>(form, headers);

            logger.info("POST {} (text of {} characters)", endpoint, bodyText.length());
            long startTime = System.currentTimeMillis();

            ResponseEntity<String> response = restTemplate.exchange(endpoint, HttpMethod.POST, entity, String.class);

            if (REDIRECT_CODES.contains(response.getStatusCode().value())) {
                URI location = response.getHeaders().getLocation();
                URI target = location == null ? null : URI.create(endpoint).resolve(location);
                if (target != null && sameHost(endpoint, target)) {
                    logger.info("POST {} redirected to {}, sending the body again", endpoint, target);
                    endpoint = target.toString();
                    response = restTemplate.exchange(target, HttpMethod.POST, entity, String.class);
                } else {
                    logger.error("POST {} redirected to another host ({}), not followed", endpoint, location);
                }
            }

            long responseTime = System.currentTimeMillis() - startTime;
            logger.info("POST {} answered {} in {}ms", endpoint, response.getStatusCode().value(), responseTime);
            result.setResponseTime(responseTime);
            result.setStatusCode(response.getStatusCode().value());

            if (response.getStatusCode().is2xxSuccessful() && response.getBody() != null) {
                Object body = JSON.readValue(response.getBody(), Object.class);
                if (body instanceof List) {
                    Map<String, Object> out = new HashMap<>();
                    out.put("collection", body);
                    result.setResponseBody(out);
                } else if (body instanceof Map) {
                    result.setResponseBody((Map<String, Object>) body);
                }
                cacheService.write(cacheKey, result);
                markReachable(url);
                return result;
            } else {
                logger.error("POST {} Response Error: Status Code - {}", endpoint, response.getStatusCode());
                result.setErrorMessage("unexpected response with status " + response.getStatusCode().value());
                return result;
            }
        } catch (Exception e) {
            logger.error("An error occurred while processing the POST {}: {}", endpoint, maskApiKey(e.getMessage()));
            if (e instanceof ResourceAccessException access && !isReadTimeout(access)) {
                markUnreachable(url);
            }
            recordError(result, e);
            return result;
        }
    }

    private static boolean isReadTimeout(ResourceAccessException e) {
        Throwable cause = e.getMostSpecificCause();
        return cause instanceof SocketTimeoutException
                && cause.getMessage() != null && cause.getMessage().toLowerCase().contains("read timed out");
    }

    private static void recordError(ApiResponse result, Exception e) {
        if (e instanceof HttpStatusCodeException http) {
            result.setStatusCode(http.getStatusCode().value());
            result.setErrorMessage(portalMessage(http));
        } else if (e instanceof ResourceAccessException access && isReadTimeout(access)) {
            result.setStatusCode(0);
            result.setErrorMessage("portal did not answer in time");
        } else if (e instanceof ResourceAccessException access) {
            result.setStatusCode(0);
            result.setErrorMessage("portal not reachable: " + maskApiKey(access.getMostSpecificCause().getMessage()));
        } else {
            result.setStatusCode(0);
            result.setErrorMessage(maskApiKey(e.getMessage()));
        }
    }

    private static String portalMessage(HttpStatusCodeException http) {
        try {
            Object body = JSON.readValue(http.getResponseBodyAsString(), Object.class);
            if (body instanceof Map<?, ?> map && map.get("errors") instanceof List<?> errors && !errors.isEmpty()) {
                return errors.stream().map(String::valueOf).collect(Collectors.joining("; "));
            }
        } catch (Exception ignored) {
        }
        String text = http.getStatusText();
        return text == null || text.isBlank() ? "portal error " + http.getStatusCode().value() : text;
    }

    private static MultiValueMap<String, String> queryToForm(String fullUrl) {
        MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
        int q = fullUrl.indexOf('?');
        if (q < 0) return form;
        for (String pair : fullUrl.substring(q + 1).split("&")) {
            if (pair.isEmpty()) continue;
            int eq = pair.indexOf('=');
            if (eq < 0) {
                form.add(pair, "");
            } else {
                form.add(pair.substring(0, eq), pair.substring(eq + 1));
            }
        }
        return form;
    }

    private static boolean sameHost(String endpoint, URI target) {
        String host = URI.create(endpoint).getHost();
        return host != null && host.equalsIgnoreCase(target.getHost());
    }

    public static String maskApiKey(String text) {
        return text == null ? null : APIKEY_PARAM.matcher(text).replaceAll("$1***");
    }

    private String constructUrl(String url, UrlConfig config, String... query) {
        String apikey = config.apikey();
        boolean isCaseInSensitive = config.caseInSensitive();
        List<String> queries = new ArrayList<>(List.of(query));

        if(isCaseInSensitive)
            queries.set(0, queries.get(0).toUpperCase());

        queries = queries.stream().filter(x -> !x.isEmpty()).collect(Collectors.toList());
        
        // TODO It is assumed that the last query argument is the pagination offset. This should be handled in a safer way.
        
        if (!queries.isEmpty()) {
            try {
                Integer page = Integer.parseInt(queries.get(queries.size() - 1)) - 1 + config.pagination().getFirst();
                queries = Stream.concat(queries.stream().limit(queries.size() - 1), Stream.of(page.toString())).collect(Collectors.toList());
            } catch (NumberFormatException e) {
                logger.info("Pagination parameter missing for URL {} with query: {}", url, queries);
            }
        }
        
        if (!apikey.isEmpty()) {
            queries.add(apikey);
        }

        if (queries.isEmpty()) {
            return url;
        } else {
            return String.format(url, queries.toArray());
        }

    }

    private void markReachable(String url) {
        if (portalHealth != null) portalHealth.markReachable(PortalHealthRegistry.baseUrl(url));
    }

    private void markUnreachable(String url) {
        if (portalHealth != null) portalHealth.markUnreachable(PortalHealthRegistry.baseUrl(url));
    }
}
