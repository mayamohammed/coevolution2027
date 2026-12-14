package com.coevolution.migrator;

import com.coevolution.core.EcoreNames;

import org.eclipse.emf.common.util.URI;
import org.eclipse.emf.ecore.EAttribute;
import org.eclipse.emf.ecore.EClass;
import org.eclipse.emf.ecore.EClassifier;
import org.eclipse.emf.ecore.EPackage;
import org.eclipse.emf.ecore.EStructuralFeature;
import org.eclipse.emf.ecore.resource.Resource;
import org.eclipse.emf.ecore.resource.ResourceSet;
import org.eclipse.emf.ecore.resource.impl.ResourceSetImpl;
import org.eclipse.emf.ecore.xmi.impl.EcoreResourceFactoryImpl;

import java.io.File;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

public class EcoreModelIndex {

    private final EPackage rootPackage;
    private final Map<String, EClass> classesByName = new LinkedHashMap<>();

    public EcoreModelIndex(File ecoreFile) throws Exception {
        Resource.Factory.Registry.INSTANCE
                .getExtensionToFactoryMap()
                .put("ecore", new EcoreResourceFactoryImpl());

        ResourceSet rs = new ResourceSetImpl();
        Resource resource = rs.getResource(URI.createFileURI(ecoreFile.getAbsolutePath()), true);
        resource.load(null);

        if (resource.getContents().isEmpty() || !(resource.getContents().get(0) instanceof EPackage)) {
            throw new IllegalArgumentException("Invalid Ecore file: " + ecoreFile.getAbsolutePath());
        }

        this.rootPackage = (EPackage) resource.getContents().get(0);
        indexPackage(rootPackage);
    }

    private void indexPackage(EPackage pkg) {
        for (EClassifier c : pkg.getEClassifiers()) {
            if (c instanceof EClass) {
                classesByName.put(EcoreNames.classifier(c), (EClass) c);
            }
        }
        for (EPackage sub : pkg.getESubpackages()) {
            indexPackage(sub);
        }
    }

    public EPackage getRootPackage() {
        return rootPackage;
    }

    public String getNsURI() {
        return rootPackage != null ? rootPackage.getNsURI() : null;
    }

    public EClass getEClass(String className) {
        return classesByName.get(className);
    }

    public boolean hasClass(String className) {
        return classesByName.containsKey(className);
    }

    public Collection<EClass> getAllClasses() {
        return classesByName.values();
    }

    public List<EAttribute> getAllAttributes(String className) {
        EClass c = getEClass(className);
        if (c == null) return Collections.emptyList();
        return new ArrayList<>(c.getEAllAttributes());
    }

    public List<String> getAllAttributeNames(String className) {
        List<String> names = new ArrayList<>();
        for (EAttribute a : getAllAttributes(className)) {
            names.add(a.getName());
        }
        return names;
    }

    public boolean hasAttribute(String className, String attrName) {
        EClass c = getEClass(className);
        if (c == null) return false;
        for (EAttribute a : c.getEAllAttributes()) {
            if (a.getName().equals(attrName)) return true;
        }
        return false;
    }

    public String findDeclaringClassOfAttribute(String className, String attrName) {
        EClass c = getEClass(className);
        if (c == null) return null;

        for (EStructuralFeature f : c.getEStructuralFeatures()) {
            if (f instanceof EAttribute && f.getName().equals(attrName)) {
                return c.getName();
            }
        }

        for (EClass sup : c.getEAllSuperTypes()) {
            for (EStructuralFeature f : sup.getEStructuralFeatures()) {
                if (f instanceof EAttribute && f.getName().equals(attrName)) {
                    return sup.getName();
                }
            }
        }
        return null;
    }

    public Set<String> getAllSuperTypeNames(String className) {
        EClass c = getEClass(className);
        if (c == null) return Collections.emptySet();

        Set<String> names = new LinkedHashSet<>();
        for (EClass sup : c.getEAllSuperTypes()) {
            names.add(sup.getName());
        }
        return names;
    }
}

