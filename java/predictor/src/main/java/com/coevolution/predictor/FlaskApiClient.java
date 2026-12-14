package com.coevolution.predictor;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public class FlaskApiClient {
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final TypeReference<Map<String, Object>> OBJECT = new TypeReference<>() {};


    private final String baseUrl;
    private final int    timeoutMs;

    public FlaskApiClient(String baseUrl) {
        this.baseUrl   = baseUrl.replaceAll("/$", "");
        this.timeoutMs = 10_000;
    }

    public FlaskApiClient(String baseUrl, int timeoutMs) {
        this.baseUrl   = baseUrl.replaceAll("/$", "");
        this.timeoutMs = timeoutMs;
    }

    
    public boolean checkHealth() {
        try {
            String response = httpGet("/health");
            return "OK".equalsIgnoreCase(String.valueOf(parseJsonObject(response).get("status")));
        } catch (Exception e) {
            System.err.println("[WARN] Health check failed: " + e.getMessage());
            return false;
        }
    }

    
    public Map<String, Object> getModelInfo() {
        try {
            String json = httpGet("/model/info");
            return parseJsonObject(json);
        } catch (Exception e) {
            Map<String, Object> err = new HashMap<>();
            err.put("error", e.getMessage());
            return err;
        }
    }

    
    public Map<String, Object> postPredict(Map<String, Object> features) {
        try {
            String body     = toJson(features);
            String response = httpPost("/predict", body);
            return parseJsonObject(response);
        } catch (Exception e) {
            Map<String, Object> err = new HashMap<>();
            err.put("error", "HTTP error: " + e.getMessage());
            return err;
        }
    }

    
    public List<PredictionService.PredictionResult> postPredictBatch(
            List<Map<String, Object>> items) {
        List<PredictionService.PredictionResult> results = new ArrayList<>();
        try {
            String response = httpPost("/predict/batch", toJson(Map.of("pairs", items)));
            Map<String, Object> resp = parseJsonObject(response);

            Object rawList = resp.get("results");
            if (rawList instanceof List) {
                for (Object item : (List<?>) rawList) {
                    if (item instanceof Map) {
                        @SuppressWarnings("unchecked")
                        Map<String, Object> m = (Map<String, Object>) item;
                        results.add(PredictionService.PredictionResult.fromMap(m));
                    }
                }
            }
        } catch (Exception e) {
            System.err.println("[ERROR] Batch prediction failed: " + e.getMessage());
        }
        return results;
    }

    
    private String httpGet(String path) throws Exception {
        URL url = java.net.URI.create(baseUrl + path).toURL();
        HttpURLConnection conn = (HttpURLConnection) url.openConnection();
        conn.setRequestMethod("GET");
        conn.setConnectTimeout(timeoutMs);
        conn.setReadTimeout(timeoutMs);
        conn.setRequestProperty("Accept", "application/json");

        int status = conn.getResponseCode();
        if (status != 200) {
            throw new RuntimeException("GET " + path + " returned HTTP " + status);
        }
        return readResponse(conn);
    }

    
    private String httpPost(String path, String jsonBody) throws Exception {
        URL url = java.net.URI.create(baseUrl + path).toURL();
        HttpURLConnection conn = (HttpURLConnection) url.openConnection();
        conn.setRequestMethod("POST");
        conn.setConnectTimeout(timeoutMs);
        conn.setReadTimeout(timeoutMs);
        conn.setRequestProperty("Content-Type", "application/json");
        conn.setRequestProperty("Accept", "application/json");
        conn.setDoOutput(true);

        try (OutputStream os = conn.getOutputStream()) {
            os.write(jsonBody.getBytes(StandardCharsets.UTF_8));
        }

        int status = conn.getResponseCode();
        if (status != 200 && status != 201 && status != 422) {
            throw new RuntimeException("POST " + path + " returned HTTP " + status);
        }
        return readResponse(conn);
    }

    
    private String readResponse(HttpURLConnection conn) throws Exception {
        StringBuilder sb = new StringBuilder();
        try (BufferedReader br = new BufferedReader(
                new InputStreamReader(conn.getInputStream(),
                                      StandardCharsets.UTF_8))) {
            String line;
            while ((line = br.readLine()) != null) sb.append(line);
        }
        return sb.toString();
    }

    
    static String toJson(Map<String, Object> map) throws JsonProcessingException {
        return JSON.writeValueAsString(map);
    }

    static Map<String, Object> parseJsonObject(String json) throws JsonProcessingException {
        return JSON.readValue(json, OBJECT);
    }

    public String getBaseUrl() { return baseUrl; }
}

