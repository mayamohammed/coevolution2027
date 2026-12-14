package com.coevolution.predictor;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

public class PredictionService {

    private final FlaskApiClient client;

    
    public PredictionService(String apiBaseUrl) {
        this.client = new FlaskApiClient(apiBaseUrl);
    }

    public PredictionService() {
        this("http://localhost:5000");
    }

    
    public PredictionResult predict(FeatureVector features) {
        if (features == null) {
            throw new IllegalArgumentException("FeatureVector must not be null");
        }
        Map<String, Object> payload = features.toMap();
        Map<String, Object> response = client.postPredict(payload);
        return PredictionResult.fromMap(response);
    }

    
    public List<PredictionResult> predictBatch(List<FeatureVector> featureList) {
        if (featureList == null || featureList.isEmpty()) {
            throw new IllegalArgumentException("Feature list must not be null or empty");
        }
        List<Map<String, Object>> items = new java.util.ArrayList<>();
        for (FeatureVector fv : featureList) {
            items.add(fv.toMap());
        }
        return client.postPredictBatch(items);
    }

    
    public boolean isApiHealthy() {
        return client.checkHealth();
    }

    
    public Map<String, Object> getModelInfo() {
        return client.getModelInfo();
    }

    
    public static class FeatureVector {
        private int nbAddedClasses;
        private int nbRemovedClasses;
        private int nbAddedAttributes;
        private int nbRemovedAttributes;
        private int nbTypeChanges;
        private int nbAddedReferences;
        private int nbRemovedReferences;
        private int nbMultiplicityChanges;
        private int nbContainmentChanges;
        private int nbAbstractChanges;
        private int nbSupertypeChanges;
        private int nsUriChanged;

        private Integer classesV1, classesV2, attributesV1, attributesV2, referencesV1, referencesV2;

        public void setClassesV1(int value) { classesV1 = value; }
        public void setClassesV2(int value) { classesV2 = value; }
        public void setAttributesV1(int value) { attributesV1 = value; }
        public void setAttributesV2(int value) { attributesV2 = value; }
        public void setReferencesV1(int value) { referencesV1 = value; }
        public void setReferencesV2(int value) { referencesV2 = value; }

        private void addCounts(Map<String, Object> map, String name, Integer before, Integer after,
                               int added, int removed) {
            int delta = added - removed;
            int start = before != null ? before : after != null ? after - delta : removed;
            int end = after != null ? after : start + delta;
            if (start < 0 || end < 0) {
                throw new IllegalArgumentException("Inconsistent " + name + " counts");
            }
            map.put("nb_" + name + "_v1", start);
            map.put("nb_" + name + "_v2", end);
            map.put("delta_" + name, end - start);
        }

        public FeatureVector() {}

        public Map<String, Object> toMap() {
            Map<String, Object> map = new HashMap<>();
            map.put("nb_added_classes",       nbAddedClasses);
            map.put("nb_removed_classes",     nbRemovedClasses);
            map.put("nb_added_attributes",    nbAddedAttributes);
            map.put("nb_removed_attributes",  nbRemovedAttributes);
            map.put("nb_type_changes",        nbTypeChanges);
            map.put("nb_added_references",    nbAddedReferences);
            map.put("nb_removed_references",  nbRemovedReferences);
            map.put("nb_multiplicity_changes",nbMultiplicityChanges);
            map.put("nb_containment_changes", nbContainmentChanges);
            map.put("nb_abstract_changes",    nbAbstractChanges);
            map.put("nb_supertype_changes",   nbSupertypeChanges);
            map.put("nsuri_changed",          nsUriChanged);
            addCounts(map, "classes", classesV1, classesV2, nbAddedClasses, nbRemovedClasses);
            addCounts(map, "attributes", attributesV1, attributesV2, nbAddedAttributes, nbRemovedAttributes);
            addCounts(map, "references", referencesV1, referencesV2, nbAddedReferences, nbRemovedReferences);
            return map;
        }

        @Override
        public String toString() {
            return "FeatureVector{addedClasses=" + nbAddedClasses
                + ", removedClasses=" + nbRemovedClasses
                + ", addedAttrs=" + nbAddedAttributes
                + ", removedAttrs=" + nbRemovedAttributes
                + ", typeChanges=" + nbTypeChanges + "}";
        }

        
        public int getNbAddedClasses()        { return nbAddedClasses; }
        public void setNbAddedClasses(int v)  { this.nbAddedClasses = v; }
        public int getNbRemovedClasses()      { return nbRemovedClasses; }
        public void setNbRemovedClasses(int v){ this.nbRemovedClasses = v; }
        public int getNbAddedAttributes()     { return nbAddedAttributes; }
        public void setNbAddedAttributes(int v){ this.nbAddedAttributes = v; }
        public int getNbRemovedAttributes()   { return nbRemovedAttributes; }
        public void setNbRemovedAttributes(int v){ this.nbRemovedAttributes = v; }
        public int getNbTypeChanges()         { return nbTypeChanges; }
        public void setNbTypeChanges(int v)   { this.nbTypeChanges = v; }
        public int getNbAddedReferences()     { return nbAddedReferences; }
        public void setNbAddedReferences(int v){ this.nbAddedReferences = v; }
        public int getNbRemovedReferences()   { return nbRemovedReferences; }
        public void setNbRemovedReferences(int v){ this.nbRemovedReferences = v; }
        public int getNbMultiplicityChanges() { return nbMultiplicityChanges; }
        public void setNbMultiplicityChanges(int v){ this.nbMultiplicityChanges = v; }
        public int getNbContainmentChanges()  { return nbContainmentChanges; }
        public void setNbContainmentChanges(int v){ this.nbContainmentChanges = v; }
        public int getNbAbstractChanges()     { return nbAbstractChanges; }
        public void setNbAbstractChanges(int v){ this.nbAbstractChanges = v; }
        public int getNbSupertypeChanges()    { return nbSupertypeChanges; }
        public void setNbSupertypeChanges(int v){ this.nbSupertypeChanges = v; }
        public int getNsUriChanged()          { return nsUriChanged; }
        public void setNsUriChanged(int v)    { this.nsUriChanged = v; }
    }

    
    public static class PredictionResult {
        private String prediction;
        private double confidence;
        private double confidencePct;
        private String error;
        private Map<String, Double> probabilities;

        public PredictionResult() {}

        @SuppressWarnings("unchecked")
        public static PredictionResult fromMap(Map<String, Object> map) {
            PredictionResult r = new PredictionResult();
            if (map.containsKey("error")) {
                r.error = String.valueOf(map.get("error"));
                return r;
            }
            r.prediction     = String.valueOf(map.getOrDefault("prediction", "UNKNOWN"));
            Object conf      = map.getOrDefault("confidence", 0.0);
            r.confidence     = conf instanceof Number ? ((Number) conf).doubleValue() : 0.0;
            r.confidencePct  = r.confidence * 100.0;
            if (map.containsKey("probabilities")) {
                Object p = map.get("probabilities");
                if (p instanceof Map) {
                    r.probabilities = new HashMap<>();
                    ((Map<?, ?>) p).forEach((k, v) -> {
                        if (v instanceof Number) {
                            r.probabilities.put(String.valueOf(k),
                                ((Number) v).doubleValue());
                        }
                    });
                }
            }
            if (r.probabilities == null && map.get("top3") instanceof List) {
                r.probabilities = new HashMap<>();
                for (Object entry : (List<?>) map.get("top3")) {
                    if (!(entry instanceof Map)) continue;
                    Map<?, ?> probability = (Map<?, ?>) entry;
                    if (probability.get("label") != null && probability.get("confidence") instanceof Number) {
                        r.probabilities.put(probability.get("label").toString(),
                                ((Number) probability.get("confidence")).doubleValue());
                    }
                }
            }
            return r;
        }

        public boolean isError()             { return error != null; }
        public String  getPrediction()       { return prediction; }
        public double  getConfidence()       { return confidence; }
        public double  getConfidencePct()    { return confidencePct; }
        public String  getError()            { return error; }
        public Map<String, Double> getProbabilities() { return probabilities; }

        @Override
        public String toString() {
            if (isError()) return "PredictionResult{error=" + error + "}";
            return String.format(
                "PredictionResult{prediction=%s, confidence=%.2f%%}",
                prediction, confidencePct);
        }
    }
}

