package com.coevolution.migrator;

import com.coevolution.core.EcoreNames;
import com.coevolution.migrator.TransformationGenerator.MigrationPlan;
import java.io.File;
import java.util.HashMap;
import java.util.Map;
import org.eclipse.emf.ecore.EClass;
import org.eclipse.emf.ecore.EObject;
import org.eclipse.emf.ecore.EPackage;
import org.eclipse.emf.ecore.EStructuralFeature;
import org.eclipse.emf.ecore.util.EcoreUtil;

final class NestedEcoreMigration {
    private NestedEcoreMigration() {}

    static boolean run(MigrationPlan plan, File destination) throws Exception {
        if (plan.getTargetModel() == null || plan.getTargetModel().isBlank()) return false;
        var before = new EcoreModelIndex(new File(plan.getSourceModel()));
        var target = new EcoreModelIndex(new File(plan.getTargetModel()));
        if (before.getRootPackage().getESubpackages().isEmpty()
                && target.getRootPackage().getESubpackages().isEmpty()) return false;

        var sourceResource = before.getRootPackage().eResource();
        var targetResource = target.getRootPackage().eResource();
        Map<String, EPackage> packages = new HashMap<>();
        indexPackages(before.getRootPackage(), packages);
        Map<String, EPackage> targets = new HashMap<>();
        indexPackages(target.getRootPackage(), targets);
        var copier = new EcoreUtil.Copier(false, true) {
            @Override
            public EObject get(Object object) {
                EObject copy = super.get(object);
                if (copy != null || !(object instanceof EObject)) return copy;
                EObject model = (EObject) object;
                return model.eResource() == targetResource
                        ? sourceResource.getEObject(targetResource.getURIFragment(model)) : null;
            }
        };

        for (String action : plan.getActions()) {
            String[] words = action.split(" \\|", 2)[0].trim().split("\\s+", 3);
            if (words.length != 3) continue;
            String kind = words[0];
            String element = words[1];
            String key = words[2];
            if ("PACKAGE".equals(element)) {
                String path = "CHANGE".equals(kind) && key.equals(target.getRootPackage().getName()) ? "" : key + ".";
                var oldPackage = packages.get(path);
                var newPackage = targets.get(path);
                if ("DELETE".equals(kind) && oldPackage != null) EcoreUtil.remove(oldPackage);
                if ("ADD".equals(kind) && oldPackage == null && newPackage != null) {
                    var owner = packages.get(EcoreNames.packagePath(newPackage.getESuperPackage()));
                    if (owner != null) {
                        var copy = (EPackage) copier.copy(newPackage);
                        owner.getESubpackages().add(copy);
                        indexPackages(copy, packages);
                    }
                }
                if ("CHANGE".equals(kind) && oldPackage != null && newPackage != null) {
                    oldPackage.setNsURI(newPackage.getNsURI());
                }
            } else if ("CLASS".equals(element)) {
                EClass oldClass = before.getEClass(key);
                EClass newClass = target.getEClass(key);
                if ("DELETE".equals(kind) && oldClass != null) EcoreUtil.remove(oldClass);
                if ("ADD".equals(kind) && newClass != null && !copier.containsKey(newClass)) {
                    EPackage owner = packages.get(EcoreNames.packagePath(newClass.getEPackage()));
                    if (owner != null) owner.getEClassifiers().add((EClass) copier.copy(newClass));
                }
                if ("CHANGE".equals(kind) && oldClass != null && newClass != null) {
                    oldClass.setAbstract(newClass.isAbstract());
                }
            } else if ("ATTRIBUTE".equals(element) || "REFERENCE".equals(element)) {
                String[] rename = key.split("\\s*->\\s*", 2);
                EStructuralFeature oldFeature = feature(before, rename[0]);
                if ("RENAME".equals(kind) && oldFeature != null && rename.length == 2) {
                    EStructuralFeature newFeature = feature(target, rename[1]);
                    if (newFeature != null) oldFeature.setName(newFeature.getName());
                } else if ("DELETE".equals(kind) && oldFeature != null) {
                    EcoreUtil.remove(oldFeature);
                } else if ("ADD".equals(kind) || "CHANGE".equals(kind)) {
                    EStructuralFeature newFeature = feature(target, key);
                    if (newFeature == null) continue;
                    EClass owner = before.getEClass(EcoreNames.classifier(newFeature.getEContainingClass()));
                    if (owner != null && (oldFeature == null || !copier.containsKey(newFeature))) {
                        if (oldFeature != null) EcoreUtil.remove(oldFeature);
                        owner.getEStructuralFeatures().add((EStructuralFeature) copier.copy(newFeature));
                    }
                }
            }
        }
        copier.copyReferences();
        for (String action : plan.getActions()) {
            if (!action.startsWith("CHANGE CLASS ") || !action.contains(" | supertypes:")) continue;
            String key = action.substring("CHANGE CLASS ".length(), action.indexOf(" |"));
            var from = before.getEClass(key);
            var to = target.getEClass(key);
            if (from == null || to == null) continue;
            from.getESuperTypes().clear();
            for (EClass parent : to.getESuperTypes()) {
                var mapped = copier.get(parent);
                if (mapped instanceof EClass) from.getESuperTypes().add((EClass) mapped);
                else if (parent.eResource() != targetResource) from.getESuperTypes().add(parent);
            }
        }
        sourceResource.setURI(org.eclipse.emf.common.util.URI.createFileURI(destination.getAbsolutePath()));
        sourceResource.save(Map.of());
        return true;
    }

    private static EStructuralFeature feature(EcoreModelIndex index, String key) {
        String[] parts = key.split("::", 2);
        EClass type = index.getEClass(parts[0]);
        if (type == null || parts.length != 2) return null;
        return type.getEStructuralFeatures().stream().filter(f -> parts[1].equals(f.getName())).findFirst().orElse(null);
    }

    private static void indexPackages(EPackage pkg, Map<String, EPackage> packages) {
        packages.put(EcoreNames.packagePath(pkg), pkg);
        for (EPackage child : pkg.getESubpackages()) indexPackages(child, packages);
    }
}
