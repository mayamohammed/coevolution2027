package com.coevolution.analyzer.diff.comparator;

import com.coevolution.core.EcoreNames;
import org.eclipse.emf.ecore.*;
import java.util.*;

public class MetamodelComparator {
    public static class Snapshot {
        public final EPackage pkg;
        public final Map<String, EClass> classes = new LinkedHashMap<>();
        public final Map<String, EStructuralFeature> features = new LinkedHashMap<>();
        public final Map<String, EPackage> packages = new LinkedHashMap<>();
        public Snapshot(EPackage pkg) {
            this.pkg = pkg;
            index(pkg);
        }
        private void index(EPackage pkg) {
            packages.put(EcoreNames.packagePath(pkg), pkg);
            for (EClassifier c : pkg.getEClassifiers()) {
                if (c instanceof EClass) {
                    EClass ec = (EClass) c;
                    classes.put(EcoreNames.classifier(ec), ec);
                    for (EStructuralFeature f : ec.getEStructuralFeatures())
                        features.put(EcoreNames.classifier(ec) + "::" + f.getName(), f);
                }
            }
            pkg.getESubpackages().forEach(this::index);
        }
    }
    public Snapshot snapshot(EPackage pkg) { return new Snapshot(pkg); }
}

