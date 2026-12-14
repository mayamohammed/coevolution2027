package com.coevolution.core;

import org.eclipse.emf.ecore.EClassifier;
import org.eclipse.emf.ecore.EPackage;

public final class EcoreNames {
    private EcoreNames() {}

    public static String packagePath(EPackage pkg) {
        if (pkg == null || pkg.getESuperPackage() == null) return "";
        return packagePath(pkg.getESuperPackage()) + pkg.getName() + ".";
    }

    public static String classifier(EClassifier classifier) {
        return packagePath(classifier.getEPackage()) + classifier.getName();
    }
}
