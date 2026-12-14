package com.coevolution.migrator;

import org.eclipse.emf.common.util.Diagnostic;
import org.eclipse.emf.common.util.URI;
import org.eclipse.emf.ecore.EObject;
import org.eclipse.emf.ecore.EPackage;
import org.eclipse.emf.ecore.EReference;
import org.eclipse.emf.ecore.resource.Resource;
import org.eclipse.emf.ecore.resource.impl.ResourceSetImpl;
import org.eclipse.emf.ecore.util.Diagnostician;
import org.eclipse.emf.ecore.util.EcoreUtil;
import org.eclipse.emf.ecore.xmi.impl.EcoreResourceFactoryImpl;
import org.eclipse.emf.ecore.xmi.impl.XMIResourceFactoryImpl;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public class XmiConformanceValidator {

    public ValidationReport validateAll(File xmiOutputDir, File ecoreFile) {
        ValidationReport report = new ValidationReport();
        File[] files = xmiOutputDir.listFiles(f ->
                f.isFile() && f.getName().toLowerCase(Locale.ROOT).endsWith(".xmi"));
        if (files == null) return report;

        for (File file : files) {
            FileValidation validation = validateFile(file, ecoreFile);
            report.total++;
            if (validation.valid) report.valid++;
            else report.invalid++;
            report.fileReports.add(validation);
        }
        return report;
    }

    public FileValidation validateFile(File file, File ecoreFile) {
        List<String> errors = new ArrayList<>();
        try {
            var resources = new ResourceSetImpl();
            var factories = resources.getResourceFactoryRegistry().getExtensionToFactoryMap();
            factories.put("ecore", new EcoreResourceFactoryImpl());
            factories.put("xmi", new XMIResourceFactoryImpl());
            Resource schema = resources.getResource(URI.createFileURI(ecoreFile.getAbsolutePath()), true);
            for (EObject root : schema.getContents()) {
                if (root instanceof EPackage) registerPackage(resources, (EPackage) root);
            }

            Resource model = resources.getResource(URI.createFileURI(file.getAbsolutePath()), true);
            if (model.getContents().isEmpty()) errors.add("Model has no root objects");
            EcoreUtil.resolveAll(model);
            model.getErrors().forEach(error -> errors.add(error.getMessage()));
            for (EObject root : model.getContents()) {
                EPackage pkg = root.eClass().getEPackage();
                if (pkg.eResource() != schema) {
                    errors.add("Root type is outside the selected metamodel: " + root.eClass().getName());
                }
                Diagnostic diagnostic = Diagnostician.INSTANCE.validate(root);
                if (diagnostic.getSeverity() >= Diagnostic.ERROR) {
                    diagnostic.getChildren().stream()
                            .filter(child -> child.getSeverity() >= Diagnostic.ERROR)
                            .forEach(child -> errors.add(child.getMessage()));
                    if (diagnostic.getChildren().isEmpty()) errors.add(diagnostic.getMessage());
                }
            }
            var objects = model.getAllContents();
            while (objects.hasNext()) validateReferenceTargets(objects.next(), errors);
        } catch (RuntimeException ex) {
            errors.add("Cannot load model: " + ex.getMessage());
        }
        return new FileValidation(file.getName(), errors.isEmpty(), errors);
    }

    private void validateReferenceTargets(EObject owner, List<String> errors) {
        for (EReference reference : owner.eClass().getEAllReferences()) {
            if (!owner.eIsSet(reference)) continue;
            Object value = owner.eGet(reference, true);
            if (reference.isMany()) {
                for (Object target : (List<?>) value) validateTarget(owner, reference, target, errors);
            } else if (value != null) {
                validateTarget(owner, reference, value, errors);
            }
        }
    }

    private void validateTarget(EObject owner, EReference reference, Object value, List<String> errors) {
        if (!(value instanceof EObject)) {
            errors.add("Invalid reference target at " + owner.eClass().getName() + "::" + reference.getName());
            return;
        }
        EObject target = (EObject) value;
        String name = owner.eClass().getName() + "::" + reference.getName();
        if (target.eIsProxy()) {
            errors.add("Unresolved target at " + name);
        } else if (!reference.getEReferenceType().isSuperTypeOf(target.eClass())) {
            errors.add("Incompatible target at " + name + ": expected "
                    + reference.getEReferenceType().getName() + ", got " + target.eClass().getName());
        }
    }

    private void registerPackage(ResourceSetImpl resources, EPackage pkg) {
        resources.getPackageRegistry().put(pkg.getNsURI(), pkg);
        for (EPackage child : pkg.getESubpackages()) registerPackage(resources, child);
    }

    public static class ValidationReport {
        public int total = 0, valid = 0, invalid = 0;
        public final List<FileValidation> fileReports = new ArrayList<>();
    }

    public static class FileValidation {
        public final String fileName;
        public final boolean valid;
        public final List<String> errors;
        public FileValidation(String f, boolean v, List<String> e) {
            fileName=f; valid=v; errors=e;
        }
    }
}

