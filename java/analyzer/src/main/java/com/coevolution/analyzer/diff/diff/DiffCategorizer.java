package com.coevolution.analyzer.diff.diff;

import com.coevolution.core.EcoreNames;
import com.coevolution.analyzer.diff.comparator.MetamodelComparator;
import com.coevolution.analyzer.diff.model.DiffDelta;
import org.eclipse.emf.ecore.*;
import java.util.*;

public class DiffCategorizer {

    private static final double RENAME_THRESHOLD = 0.50;
    private static final double LEV_MIN_THRESHOLD = 0.40;

    public List<DiffDelta> categorize(MetamodelComparator.Snapshot s1,
                                      MetamodelComparator.Snapshot s2) {
        List<DiffDelta> deltas = new ArrayList<>();

        for (String path : s2.packages.keySet()) {
            if (!path.isEmpty() && !s1.packages.containsKey(path)) {
                deltas.add(new DiffDelta(DiffDelta.Kind.ADD, DiffDelta.ElementType.PACKAGE,
                        path.substring(0, path.length() - 1), "EPackage added"));
            }
        }
        for (String path : s1.packages.keySet()) {
            if (!path.isEmpty() && !s2.packages.containsKey(path)) {
                deltas.add(new DiffDelta(DiffDelta.Kind.DELETE, DiffDelta.ElementType.PACKAGE,
                        path.substring(0, path.length() - 1), "EPackage removed"));
            }
        }
        for (String name : s2.classes.keySet())
            if (!s1.classes.containsKey(name))
                deltas.add(new DiffDelta(DiffDelta.Kind.ADD,
                        DiffDelta.ElementType.CLASS, name, "EClass added"));
        for (String name : s1.classes.keySet())
            if (!s2.classes.containsKey(name))
                deltas.add(new DiffDelta(DiffDelta.Kind.DELETE,
                        DiffDelta.ElementType.CLASS, name, "EClass removed"));

        List<String> rawAdded   = new ArrayList<>();
        List<String> rawDeleted = new ArrayList<>();
        for (String key : s2.features.keySet())
            if (!s1.features.containsKey(key)) rawAdded.add(key);
        for (String key : s1.features.keySet())
            if (!s2.features.containsKey(key)) rawDeleted.add(key);

        Set<String> matchedAdded   = new LinkedHashSet<>();
        Set<String> matchedDeleted = new LinkedHashSet<>();

        // Accept a rename only when both ends select each other uniquely.
        Map<String, Map<String, Double>> scores = new LinkedHashMap<>();
        Map<String, Map<String, Double>> reverse = new LinkedHashMap<>();
        for (String added : rawAdded) {
            if (!(s2.features.get(added) instanceof EAttribute)) continue;
            EAttribute target = (EAttribute) s2.features.get(added);
            for (String deleted : rawDeleted) {
                if (!(s1.features.get(deleted) instanceof EAttribute)) continue;
                EAttribute source = (EAttribute) s1.features.get(deleted);
                if (!classOf(added).equals(classOf(deleted))
                        || source.isMany() != target.isMany()
                        || source.getEType() == null || target.getEType() == null
                        || !Objects.equals(source.getEType().getName(), target.getEType().getName())) continue;
                double score = nameOf(added).equalsIgnoreCase(nameOf(deleted)) ? 1.0
                        : combinedScore(nameOf(deleted), nameOf(added), source, target);
                if (score < RENAME_THRESHOLD) continue;
                scores.computeIfAbsent(added, k -> new LinkedHashMap<>()).put(deleted, score);
                reverse.computeIfAbsent(deleted, k -> new LinkedHashMap<>()).put(added, score);
            }
        }
        for (var entry : scores.entrySet()) {
            String added = entry.getKey();
            String deleted = uniqueBest(entry.getValue());
            if (deleted == null || !added.equals(uniqueBest(reverse.get(deleted)))) continue;
            deltas.add(new DiffDelta(DiffDelta.Kind.RENAME, DiffDelta.ElementType.ATTRIBUTE,
                    deleted + " -> " + added, "Attribute renamed"));
            matchedAdded.add(added);
            matchedDeleted.add(deleted);
        }

        for (String key : rawAdded) {
            if (matchedAdded.contains(key)) continue;
            EStructuralFeature f = s2.features.get(key);
            DiffDelta.ElementType t = f instanceof EReference
                    ? DiffDelta.ElementType.REFERENCE : DiffDelta.ElementType.ATTRIBUTE;
            deltas.add(new DiffDelta(DiffDelta.Kind.ADD, t, key, "Feature added"));
        }
        for (String key : rawDeleted) {
            if (matchedDeleted.contains(key)) continue;
            EStructuralFeature f = s1.features.get(key);
            DiffDelta.ElementType t = f instanceof EReference
                    ? DiffDelta.ElementType.REFERENCE : DiffDelta.ElementType.ATTRIBUTE;
            deltas.add(new DiffDelta(DiffDelta.Kind.DELETE, t, key, "Feature removed"));
        }

        for (var entry : s1.packages.entrySet()) {
            var target = s2.packages.get(entry.getKey());
            var source = entry.getValue();
            if (target != null && !Objects.equals(source.getNsURI(), target.getNsURI())) {
                String name = entry.getKey().isEmpty() ? target.getName()
                        : entry.getKey().substring(0, entry.getKey().length() - 1);
                deltas.add(new DiffDelta(DiffDelta.Kind.CHANGE, DiffDelta.ElementType.PACKAGE,
                        name, "nsURI: " + source.getNsURI() + " -> " + target.getNsURI()));
            }
        }
        for (var entry : s1.classes.entrySet()) {
            EClass before = entry.getValue();
            EClass after = s2.classes.get(entry.getKey());
            if (after == null) continue;
            if (before.isAbstract() != after.isAbstract()) {
                deltas.add(new DiffDelta(DiffDelta.Kind.CHANGE, DiffDelta.ElementType.CLASS,
                        entry.getKey(), "abstract: " + before.isAbstract() + " -> " + after.isAbstract()));
            }
            var oldParents = before.getESuperTypes().stream().map(EcoreNames::classifier).collect(java.util.stream.Collectors.toList());
            var newParents = after.getESuperTypes().stream().map(EcoreNames::classifier).collect(java.util.stream.Collectors.toList());
            if (!oldParents.equals(newParents)) {
                deltas.add(new DiffDelta(DiffDelta.Kind.CHANGE, DiffDelta.ElementType.CLASS,
                        entry.getKey(), "supertypes: " + oldParents + " -> " + newParents));
            }
        }

        for (var entry : s1.features.entrySet()) {
            String key = entry.getKey();
            EStructuralFeature before = entry.getValue();
            EStructuralFeature after = s2.features.get(key);
            if (before instanceof EAttribute && after instanceof EAttribute) {
                String from = before.getEType() == null ? null : EcoreNames.classifier(before.getEType());
                String to = after.getEType() == null ? null : EcoreNames.classifier(after.getEType());
                if (from != null && to != null && !from.equals(to)) {
                    deltas.add(new DiffDelta(DiffDelta.Kind.CHANGE, DiffDelta.ElementType.ATTRIBUTE,
                            key, "type: " + from + " -> " + to));
                }
            } else if (before instanceof EReference && after instanceof EReference) {
                EClass oldTarget = ((EReference) before).getEReferenceType();
                EClass newTarget = ((EReference) after).getEReferenceType();
                if (oldTarget != null && newTarget != null && !EcoreNames.classifier(oldTarget).equals(EcoreNames.classifier(newTarget))) {
                    deltas.add(new DiffDelta(DiffDelta.Kind.CHANGE, DiffDelta.ElementType.REFERENCE,
                            key, "target: " + EcoreNames.classifier(oldTarget) + " -> " + EcoreNames.classifier(newTarget)));
                }
                boolean oldContainment = ((EReference) before).isContainment();
                boolean newContainment = ((EReference) after).isContainment();
                if (oldContainment != newContainment) {
                    deltas.add(new DiffDelta(DiffDelta.Kind.CHANGE, DiffDelta.ElementType.REFERENCE,
                            key, "containment: " + oldContainment + " -> " + newContainment));
                }
                if (before.getLowerBound() != after.getLowerBound()
                        || before.getUpperBound() != after.getUpperBound()) {
                    String detail = String.format("multiplicity: [%d,%d] -> [%d,%d]",
                            before.getLowerBound(), before.getUpperBound(),
                            after.getLowerBound(), after.getUpperBound());
                    deltas.add(new DiffDelta(DiffDelta.Kind.CHANGE, DiffDelta.ElementType.REFERENCE,
                            key, detail));
                }
            }
        }

        return deltas;
    }


    private static String uniqueBest(Map<String, Double> candidates) {
        double best = Collections.max(candidates.values());
        String winner = null;
        for (var entry : candidates.entrySet()) {
            if (entry.getValue() != best) continue;
            if (winner != null) return null;
            winner = entry.getKey();
        }
        return winner;
    }

    private double combinedScore(String nameA, String nameB,
            EAttribute fa, EAttribute fb) {
        if (nameA == null || nameB == null) return 0.0;

        String a = nameA.toLowerCase(Locale.ROOT), b = nameB.toLowerCase(Locale.ROOT);

        if (a.contains(b) || b.contains(a)) return 0.0;

        double levScore = similarity(nameA, nameB);

        if (levScore < LEV_MIN_THRESHOLD) return 0.0;

        double typeScore = 0.0;
        EClassifier tA = fa.getEType();
        EClassifier tB = fb.getEType();
        if (tA != null && tB != null && tA.getName() != null
                && tA.getName().equals(tB.getName())) {
            typeScore = 1.0;
        }

        return levScore * 0.60 + typeScore * 0.40;
    }

    private String classOf(String key) {
        if (key == null) return "";
        return key.contains("::") ? key.substring(0, key.lastIndexOf("::")).trim() : "";
    }

    private String nameOf(String key) {
        if (key == null) return "";
        return key.contains("::") ? key.substring(key.lastIndexOf("::") + 2).trim() : key.trim();
    }

    private double similarity(String a, String b) {
        if (a == null || b == null) return 0.0;
        a = a.toLowerCase(Locale.ROOT); b = b.toLowerCase(Locale.ROOT);
        if (a.equals(b)) return 1.0;
        int maxLen = Math.max(a.length(), b.length());
        if (maxLen == 0) return 1.0;
        return 1.0 - (double) levenshtein(a, b) / maxLen;
    }

    private int levenshtein(String a, String b) {
        int[] dp = new int[b.length() + 1];
        for (int j = 0; j <= b.length(); j++) dp[j] = j;
        for (int i = 1; i <= a.length(); i++) {
            int prev = dp[0]; dp[0] = i;
            for (int j = 1; j <= b.length(); j++) {
                int temp = dp[j];
                dp[j] = a.charAt(i - 1) == b.charAt(j - 1)
                        ? prev
                        : 1 + Math.min(prev, Math.min(dp[j], dp[j - 1]));
                prev = temp;
            }
        }
        return dp[b.length()];
    }
}

