package com.coevolution.cli.commands;

import com.coevolution.predictor.FlaskApiClient;
import java.io.File;
import com.coevolution.analyzer.diff.EcoreDiff;
import com.coevolution.analyzer.diff.comparator.MetamodelComparator;
import com.coevolution.analyzer.diff.diff.DiffCategorizer;
import com.coevolution.analyzer.diff.diff.LevenshteinDetector;
import com.coevolution.analyzer.features.PredictionFeatures;
import com.coevolution.predictor.PredictionService.PredictionResult;

import java.util.LinkedHashMap;
import java.util.Map;

public class DiffCommand {

    private final FlaskApiClient client;

    public DiffCommand(String apiUrl) {
        this.client = new FlaskApiClient(apiUrl);
    }

    public void execute(String[] args) {
        String v1Path = null, v2Path = null;

        for (int i = 1; i < args.length - 1; i++) {
            switch (args[i].toLowerCase()) {
                case "--v1": v1Path = args[i + 1]; i++; break;
                case "--v2": v2Path = args[i + 1]; i++; break;
            }
        }

        if (v1Path == null || v2Path == null) {
            System.err.println("[ERROR] Usage: diff --v1 <file1.ecore> --v2 <file2.ecore>");
            System.exit(1);
        }

        File f1 = new File(v1Path);
        File f2 = new File(v2Path);

        if (!f1.exists()) {
            System.err.println("[ERROR] File not found: " + v1Path); System.exit(1); }
        if (!f2.exists()) {
            System.err.println("[ERROR] File not found: " + v2Path); System.exit(1); }

        System.out.println("[diff] Comparing metamodels ...");
        System.out.println("  v1 : " + f1.getAbsolutePath());
        System.out.println("  v2 : " + f2.getAbsolutePath());

        
        try {
            var comparator = new MetamodelComparator();
            var source = comparator.snapshot(EcoreDiff.load(f1));
            var target = comparator.snapshot(EcoreDiff.load(f2));
            var deltas = new DiffCategorizer().categorize(source, target);
            deltas = new LevenshteinDetector().detectAttributeRenames(deltas, source, target, 0.80);

            if (deltas.isEmpty()) {
                System.out.println("Prediction : NO_CHANGE");
                return;
            }
            Map<String, Object> features = new LinkedHashMap<>(PredictionFeatures.extract(source, target, deltas));
            var result = PredictionResult.fromMap(client.postPredict(features));
            if (result.isError()) {
                System.err.println("[ERROR] " + result.getError());
                System.exit(1);
            }
            System.out.printf("Prediction : %s%n", result.getPrediction());
            System.out.printf("Confidence : %.2f%%%n", result.getConfidencePct());
            System.out.printf("Deltas     : %d%n", deltas.size());
        } catch (Exception ex) {
            System.err.println("[ERROR] Analysis failed: " + ex.getMessage());
            System.exit(1);
        }
    }
}
