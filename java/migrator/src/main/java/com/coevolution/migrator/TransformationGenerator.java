package com.coevolution.migrator;

import java.io.File;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

public class TransformationGenerator {

    private final String transformationsDir;

    private static final Map<String, String> LABEL_TO_ATL = new LinkedHashMap<>();
    static {
        LABEL_TO_ATL.put("ECLASS_ADDED",                    "add_class_migration.atl");
        LABEL_TO_ATL.put("ECLASS_REMOVED",                  "remove_class_migration.atl");
        LABEL_TO_ATL.put("EATTRIBUTE_ADDED",                "add_attribute_migration.atl");
        LABEL_TO_ATL.put("EATTRIBUTE_REMOVED",              "remove_attribute_migration.atl");
        LABEL_TO_ATL.put("EATTRIBUTE_TYPE_CHANGED",         "change_attribute_type_migration.atl");
        LABEL_TO_ATL.put("EREFERENCE_ADDED",                "add_reference_migration.atl");
        LABEL_TO_ATL.put("EREFERENCE_REMOVED",              "remove_reference_migration.atl");
        LABEL_TO_ATL.put("EREFERENCE_MULTIPLICITY_CHANGED", "change_reference_multiplicity_migration.atl");
        LABEL_TO_ATL.put("EREFERENCE_CONTAINMENT_CHANGED",  "change_reference_containment_migration.atl");
        LABEL_TO_ATL.put("ECLASS_ABSTRACT_CHANGED",         "change_class_abstract_migration.atl");
        LABEL_TO_ATL.put("ECLASS_SUPERTYPE_ADDED",          "add_supertype_migration.atl");
        LABEL_TO_ATL.put("MIXED",                           "mixed_changes_migration.atl");
        LABEL_TO_ATL.put("NO_CHANGE",                       "identity_migration.atl");
    }

    public TransformationGenerator(String transformationsDir) {
        this.transformationsDir = transformationsDir;
        new File(transformationsDir).mkdirs();
    }

    public String selectAtlFile(String predictionLabel) {
        String atlFile = LABEL_TO_ATL.getOrDefault(predictionLabel, "mixed_changes_migration.atl");
        return transformationsDir + File.separator + atlFile;
    }

    public String readAtlContent(String atlPath) throws IOException {
        Path p = Paths.get(atlPath);
        if (!Files.exists(p)) throw new FileNotFoundException("ATL not found: " + atlPath);
        return new String(Files.readAllBytes(p), StandardCharsets.UTF_8);
    }

    public MigrationPlan generatePlan(String sourceModelPath,
                                      String targetModelPath,
                                      String predictionLabel,
                                      double confidence,
                                      List<String> deltas) {

        List<String> safeDeltas = (deltas != null) ? deltas : new ArrayList<>();
        DeltaInfo info = parseDeltaInfo(safeDeltas);

        File dir = new File(transformationsDir);
        if (!dir.exists()) dir.mkdirs();

        String v1BaseName = new File(sourceModelPath).getName()
                .replaceAll("_v[0-9]+\\.ecore$", "").replace(".ecore", "");
        String atlDate    = new java.text.SimpleDateFormat("yyyyMMdd").format(new java.util.Date());
        String atlFileName = v1BaseName + "_" + atlDate + ".atl";

        File   atlFile    = new File(dir, atlFileName);
        String moduleName = atlFileName.replace(".atl", "");

        var sourcePackage = loadPackage(sourceModelPath);
        var targetPackage = loadPackage(targetModelPath);
        String h1Alias = sourcePackage.getNsPrefix();
        String h2Alias = targetPackage.getNsPrefix();
        if (h1Alias == null || h1Alias.isBlank()) h1Alias = "H1";
        if (h2Alias == null || h2Alias.isBlank()) h2Alias = "H2";
        String v2NsUri = targetPackage.getNsURI();
        if (v2NsUri == null || v2NsUri.isBlank()) {
            throw new IllegalArgumentException("Target EPackage has no nsURI: " + targetModelPath);
        }

        String atlContent = buildAtl(predictionLabel, moduleName, info,
                                     sourceModelPath, targetModelPath,
                                     v2NsUri, h1Alias, h2Alias);

        System.out.println("=================================");
        System.out.println("[TG] GENERATE PLAN");
        System.out.println("[TG] Dir      = " + dir.getAbsolutePath());
        System.out.println("[TG] ATL file = " + atlFile.getAbsolutePath());
        System.out.println("[TG] Content  = " + atlContent.length() + " chars");
        System.out.println("[TG] V2 nsURI = " + v2NsUri);
        System.out.println("[TG] H1 alias = " + h1Alias);
        System.out.println("[TG] H2 alias = " + h2Alias);
        System.out.println("=================================");

        try {
            String finalContent = atlContent.endsWith("\n") ? atlContent : atlContent + "\n";
            Files.write(atlFile.toPath(),
                    finalContent.getBytes(StandardCharsets.UTF_8),
                    StandardOpenOption.CREATE,
                    StandardOpenOption.TRUNCATE_EXISTING,
                    StandardOpenOption.WRITE);
            System.out.println("[TG] File written: " + atlFile.exists()
                    + " (" + atlFile.length() + " bytes)");
        } catch (IOException ex) {
            throw new java.io.UncheckedIOException("Cannot write ATL file " + atlFile, ex);
        }

        String outputPath = new File(sourceModelPath)
                .getAbsolutePath().replace(".ecore", "_migrated.ecore");

        MigrationPlan plan = new MigrationPlan();
        plan.setSourceModel(sourceModelPath);
        plan.setTargetModel(targetModelPath);
        plan.setOutputModel(outputPath);
        plan.setAtlFile(atlFileName);
        plan.setAtlPath(atlFile.getAbsolutePath());
        plan.setPredictionLabel(predictionLabel);
        plan.setConfidence(confidence);
        plan.setTimestamp(System.currentTimeMillis());
        plan.setV2NsUri(v2NsUri);
        plan.setSourceMetamodelPath(new File(sourceModelPath).getAbsolutePath());
        plan.setTargetMetamodelPath(new File(targetModelPath).getAbsolutePath());
        plan.setSourceAlias(h1Alias);
        plan.setTargetAlias(h2Alias);

        System.out.printf("[TG] Plan: %s -> %s (ATL=%s, nsURI=%s)%n",
                new File(sourceModelPath).getName(),
                new File(outputPath).getName(),
                atlFileName, v2NsUri);

        for (String raw : safeDeltas) {
            String action = raw.trim();
            if (action.startsWith("ADD PACKAGE ") || action.startsWith("DELETE PACKAGE ")) {
                plan.addAction(beforePipe(action));
            }
        }

        for (String removedClass : info.removedClasses)
            plan.addAction("DELETE CLASS " + removedClass);
        for (String removedAttr : info.removedAttrs)
            plan.addAction("DELETE ATTRIBUTE " + removedAttr);
        for (String removedRef : info.removedRefs)
            plan.addAction("DELETE REFERENCE " + removedRef);
        for (String addedClass : info.addedClasses)
            plan.addAction("ADD CLASS " + addedClass);
        for (String addedAttr : info.addedAttrs)
            plan.addAction("ADD ATTRIBUTE " + addedAttr);
        for (String addedRef : info.addedRefs)
            plan.addAction("ADD REFERENCE " + addedRef);
        for (Map.Entry<String, String> e : info.renames.entrySet())
            plan.addAction("RENAME ATTRIBUTE " + e.getKey() + " -> " + e.getValue());

        for (String delta : safeDeltas) {
            String action = delta.trim();
            if (action.startsWith("CHANGE ")) plan.addAction(action);
        }

        System.out.println("[PLAN] actions=" + plan.getActions().size()
                + " v2NsUri=" + plan.getV2NsUri());
        for (String a : plan.getActions())
            System.out.println("  [ACTION] " + a);

        return plan;
    }

    private org.eclipse.emf.ecore.EPackage loadPackage(String path) {
        try {
            return new EcoreModelIndex(new File(path)).getRootPackage();
        } catch (Exception error) {
            throw new IllegalArgumentException("Cannot load EPackage: " + path, error);
        }
    }

    private String buildAtl(String label, String mod, DeltaInfo info,
                             String srcPath, String tgtPath,
                             String v2NsUri, String h1Alias, String h2Alias) {
        StringBuilder sb = new StringBuilder();
        sb.append("-- ============================================================\n");
        sb.append("-- ").append(mod).append(".atl\n");
        sb.append("-- Label  : ").append(label).append("\n");
        sb.append("-- Source : ").append(fname(srcPath)).append("\n");
        sb.append("-- Target : ").append(fname(tgtPath)).append("\n");
        sb.append("-- Deltas : ").append(info.total).append("\n");
        sb.append("--   +classes : ").append(info.addedClasses).append("\n");
        sb.append("--   -classes : ").append(info.removedClasses).append("\n");
        sb.append("--   +attrs   : ").append(info.addedAttrs).append("\n");
        sb.append("--   -attrs   : ").append(info.removedAttrs).append("\n");
        sb.append("--   renames  : ").append(info.renames).append("\n");
        sb.append("--   +refs    : ").append(info.addedRefs).append("\n");
        sb.append("--   -refs    : ").append(info.removedRefs).append("\n");
        sb.append("-- V2 nsURI  : ").append(v2NsUri).append("\n");
        sb.append("-- ============================================================\n");
        sb.append("module ").append(mod).append(";\n");
        sb.append("create OUT : ").append(h2Alias)
          .append(" from IN : ").append(h1Alias).append(";\n\n");

        switch (label) {
            case "ECLASS_ADDED":                    buildAddClass(sb, info, h1Alias, h2Alias);     break;
            case "ECLASS_REMOVED":                  buildRemoveClass(sb, info, h1Alias, h2Alias);  break;
            case "EATTRIBUTE_ADDED":                buildAddAttr(sb, info, h1Alias, h2Alias);      break;
            case "EATTRIBUTE_REMOVED":              buildRemoveAttr(sb, info, h1Alias, h2Alias);   break;
            case "EATTRIBUTE_TYPE_CHANGED":         buildChangeType(sb, info, h1Alias, h2Alias);   break;
            case "EREFERENCE_ADDED":                buildAddRef(sb, info, h1Alias, h2Alias);       break;
            case "EREFERENCE_REMOVED":              buildRemoveRef(sb, info, h1Alias, h2Alias);    break;
            case "EREFERENCE_MULTIPLICITY_CHANGED": buildMultiplicity(sb, info, h1Alias, h2Alias); break;
            case "EREFERENCE_CONTAINMENT_CHANGED":  buildContainment(sb, info, h1Alias, h2Alias);  break;
            case "ECLASS_ABSTRACT_CHANGED":         buildAbstract(sb, info, h1Alias, h2Alias);     break;
            case "ECLASS_SUPERTYPE_ADDED":          buildSupertype(sb, info, h1Alias, h2Alias);    break;
            case "MIXED":                           buildMixed(sb, info, h1Alias, h2Alias);        break;
            default:                                buildIdentity(sb, h1Alias, h2Alias);           break;
        }
        return sb.toString();
    }

    private void buildAddClass(StringBuilder sb, DeltaInfo info, String mm1, String mm2) {
        sb.append("-- Classes added: ").append(info.addedClasses).append("\n\n");
        copyPackage(sb, false, mm1, mm2);
        copyClass(sb, mm1, mm2);
        copyAttr(sb, mm1, mm2);
        copyRef(sb, mm1, mm2);
    }

    private void buildRemoveClass(StringBuilder sb, DeltaInfo info, String mm1, String mm2) {
        sb.append("helper def : classesToRemove : Set(String) = ")
          .append(toSet(info.removedClasses)).append(";\n\n");
        copyPackage(sb, true, mm1, mm2);
        sb.append("rule CopyEClass {\n");
        sb.append("    from s : ").append(mm1).append("!EClass (\n");
        sb.append("        not thisModule.classesToRemove->includes(s.name)\n");
        sb.append("    )\n");
        sb.append("    to   t : ").append(mm2).append("!EClass (\n");
        sb.append("        name                <- s.name,\n");
        sb.append("        abstract            <- s.abstract,\n");
        sb.append("        eSuperTypes         <- s.eSuperTypes\n");
        sb.append("            ->select(st | not thisModule.classesToRemove->includes(st.name)),\n");
        sb.append("        eStructuralFeatures <- s.eStructuralFeatures\n");
        sb.append("    )\n}\n\n");
        copyAttr(sb, mm1, mm2);
        copyRef(sb, mm1, mm2);
    }

    private void buildAddAttr(StringBuilder sb, DeltaInfo info, String mm1, String mm2) {
        sb.append("-- Attributes added: ").append(info.addedAttrs).append("\n\n");
        copyPackage(sb, false, mm1, mm2);
        copyClass(sb, mm1, mm2);
        copyAttr(sb, mm1, mm2);
        copyRef(sb, mm1, mm2);
    }

    private void buildRemoveAttr(StringBuilder sb, DeltaInfo info, String mm1, String mm2) {
        sb.append("helper def : attrsToRemove : Set(String) = ")
          .append(toSet(info.removedAttrs)).append(";\n\n");
        copyPackage(sb, false, mm1, mm2);   // â† AJOUTÃ‰
        sb.append("rule CopyEClass {\n");
        sb.append("    from s : ").append(mm1).append("!EClass\n");
        sb.append("    to   t : ").append(mm2).append("!EClass (\n");
        sb.append("        name        <- s.name,\n");
        sb.append("        abstract    <- s.abstract,\n");
        sb.append("        eSuperTypes <- s.eSuperTypes,\n");
        sb.append("        eStructuralFeatures <- s.eStructuralFeatures\n");
        sb.append("            ->reject(f | f.oclIsKindOf(").append(mm1).append("!EAttribute)\n");
        sb.append("                     and thisModule.attrsToRemove->includes(f.name))\n");
        sb.append("    )\n}\n\n");
        copyAttr(sb, mm1, mm2);
        copyRef(sb, mm1, mm2);
    }

    private void buildChangeType(StringBuilder sb, DeltaInfo info, String mm1, String mm2) {
        sb.append("-- Type changes: ").append(info.typeChanges).append("\n\n");
        copyPackage(sb, false, mm1, mm2);
        copyClass(sb, mm1, mm2);
        copyAttr(sb, mm1, mm2);
        copyRef(sb, mm1, mm2);
    }

    private void buildAddRef(StringBuilder sb, DeltaInfo info, String mm1, String mm2) {
        sb.append("-- References added: ").append(info.addedRefs).append("\n\n");
        copyPackage(sb, false, mm1, mm2);
        copyClass(sb, mm1, mm2);
        copyAttr(sb, mm1, mm2);
        copyRef(sb, mm1, mm2);
    }

    private void buildRemoveRef(StringBuilder sb, DeltaInfo info, String mm1, String mm2) {
        sb.append("helper def : refsToRemove : Set(String) = ")
          .append(toSet(info.removedRefs.stream().map(this::last).collect(java.util.stream.Collectors.toList()))).append(";\n\n");
        copyPackage(sb, false, mm1, mm2);
        sb.append("rule CopyEClass {\n");
        sb.append("    from s : ").append(mm1).append("!EClass\n");
        sb.append("    to   t : ").append(mm2).append("!EClass (\n");
        sb.append("        name        <- s.name,\n");
        sb.append("        abstract    <- s.abstract,\n");
        sb.append("        eSuperTypes <- s.eSuperTypes,\n");
        sb.append("        eStructuralFeatures <- s.eStructuralFeatures\n");
        sb.append("            ->reject(f | f.oclIsKindOf(").append(mm1).append("!EReference)\n");
        sb.append("                     and thisModule.refsToRemove->includes(f.name))\n");
        sb.append("    )\n}\n\n");
        copyAttr(sb, mm1, mm2);
        copyRef(sb, mm1, mm2);
    }

    private void buildMultiplicity(StringBuilder sb, DeltaInfo info, String mm1, String mm2) {
        sb.append("-- Multiplicity changes: ").append(info.multiplicityChanges).append("\n\n");
        copyPackage(sb, false, mm1, mm2);
        copyClass(sb, mm1, mm2);
        copyAttr(sb, mm1, mm2);
        sb.append("rule CopyEReference {\n");
        sb.append("    from s : ").append(mm1).append("!EReference\n");
        sb.append("    to   t : ").append(mm2).append("!EReference (\n");
        sb.append("        name        <- s.name,\n");
        sb.append("        eType       <- s.eType,\n");
        sb.append("        lowerBound  <- s.lowerBound,\n");
        sb.append("        upperBound  <- s.upperBound,\n");
        sb.append("        containment <- s.containment\n");
        sb.append("    )\n}\n");
    }

    private void buildContainment(StringBuilder sb, DeltaInfo info, String mm1, String mm2) {
        sb.append("-- Containment changes: ").append(info.containmentChanges).append("\n\n");
        copyPackage(sb, false, mm1, mm2);
        copyClass(sb, mm1, mm2);
        copyAttr(sb, mm1, mm2);
        sb.append("rule UpdateContainment {\n");
        sb.append("    from s : ").append(mm1).append("!EReference\n");
        sb.append("    to   t : ").append(mm2).append("!EReference (\n");
        sb.append("        name        <- s.name,\n");
        sb.append("        eType       <- s.eType,\n");
        sb.append("        containment <- not s.containment,\n");
        sb.append("        lowerBound  <- s.lowerBound,\n");
        sb.append("        upperBound  <- s.upperBound\n");
        sb.append("    )\n}\n");
    }

    private void buildAbstract(StringBuilder sb, DeltaInfo info, String mm1, String mm2) {
        sb.append("-- Abstract changes: ").append(info.abstractChanges).append("\n\n");
        copyPackage(sb, false, mm1, mm2);
        sb.append("rule UpdateAbstract {\n");
        sb.append("    from s : ").append(mm1).append("!EClass\n");
        sb.append("    to   t : ").append(mm2).append("!EClass (\n");
        sb.append("        name                <- s.name,\n");
        sb.append("        abstract            <- not s.abstract,\n");
        sb.append("        eSuperTypes         <- s.eSuperTypes,\n");
        sb.append("        eStructuralFeatures <- s.eStructuralFeatures\n");
        sb.append("    )\n}\n\n");
        copyAttr(sb, mm1, mm2);
        copyRef(sb, mm1, mm2);
    }

    private void buildSupertype(StringBuilder sb, DeltaInfo info, String mm1, String mm2) {
        sb.append("-- Supertype changes: ").append(info.supertypeChanges).append("\n\n");
        copyPackage(sb, false, mm1, mm2);
        copyClass(sb, mm1, mm2);
        copyAttr(sb, mm1, mm2);
        copyRef(sb, mm1, mm2);
    }

    private void buildMixed(StringBuilder sb, DeltaInfo info, String mm1, String mm2) {
        sb.append("helper def : classesToRemove : Set(String)        = ")
          .append(toSet(info.removedClasses)).append(";\n");
        sb.append("helper def : attrsToRemove   : Set(String)        = ")
          .append(toSet(info.removedAttrs)).append(";\n");
        sb.append("helper def : refsToRemove    : Set(String)        = ")
          .append(toSet(info.removedRefs.stream().map(this::last).collect(java.util.stream.Collectors.toList()))).append(";\n");
        sb.append("helper def : renameMap       : Map(String,String) = ")
          .append(toMap(info.renames)).append(";\n\n");

        sb.append("rule MixedEPackage {\n");
        sb.append("    from s : ").append(mm1).append("!EPackage\n");
        sb.append("    to   t : ").append(mm2).append("!EPackage (\n");
        sb.append("        name         <- s.name,\n");
        sb.append("        nsURI        <- s.nsURI,\n");
        sb.append("        nsPrefix     <- s.nsPrefix,\n");
        sb.append("        eClassifiers <- s.eClassifiers\n");
        sb.append("            ->select(c | not thisModule.classesToRemove->includes(c.name))\n");
        sb.append("    )\n}\n\n");

        sb.append("rule MixedEClass {\n");
        sb.append("    from s : ").append(mm1).append("!EClass (\n");
        sb.append("        not thisModule.classesToRemove->includes(s.name)\n");
        sb.append("    )\n");
        sb.append("    to   t : ").append(mm2).append("!EClass (\n");
        sb.append("        name        <- s.name,\n");
        sb.append("        abstract    <- s.abstract,\n");
        sb.append("        eSuperTypes <- s.eSuperTypes\n");
        sb.append("            ->select(st | not thisModule.classesToRemove->includes(st.name)),\n");
        sb.append("        eStructuralFeatures <- s.eStructuralFeatures\n");
        sb.append("            ->reject(f | (f.oclIsKindOf(").append(mm1).append("!EAttribute)\n");
        sb.append("                          and thisModule.attrsToRemove->includes(f.name))\n");
        sb.append("                      or (f.oclIsKindOf(").append(mm1).append("!EReference)\n");
        sb.append("                          and thisModule.refsToRemove->includes(f.name)))\n");
        sb.append("    )\n}\n\n");

        sb.append("rule MixedEAttribute {\n");
        sb.append("    from s : ").append(mm1).append("!EAttribute (\n");
        sb.append("        not thisModule.attrsToRemove->includes(s.name)\n");
        sb.append("    )\n");
        sb.append("    to   t : ").append(mm2).append("!EAttribute (\n");
        sb.append("        name <- if thisModule.renameMap->includesKey(s.name)\n");
        sb.append("                then thisModule.renameMap->get(s.name)\n");
        sb.append("                else s.name endif,\n");
        sb.append("        eType      <- s.eType,\n");
        sb.append("        lowerBound <- s.lowerBound,\n");
        sb.append("        upperBound <- s.upperBound,\n");
        sb.append("        changeable <- s.changeable,\n");
        sb.append("        derived    <- s.derived\n");
        sb.append("    )\n}\n\n");

        sb.append("rule MixedEReference {\n");
        sb.append("    from s : ").append(mm1).append("!EReference (\n");
        sb.append("        not thisModule.refsToRemove->includes(s.name)\n");
        sb.append("        and not thisModule.classesToRemove->includes(s.eType.name)\n");
        sb.append("    )\n");
        sb.append("    to   t : ").append(mm2).append("!EReference (\n");
        sb.append("        name        <- s.name,\n");
        sb.append("        eType       <- s.eType,\n");
        sb.append("        lowerBound  <- s.lowerBound,\n");
        sb.append("        upperBound  <- s.upperBound,\n");
        sb.append("        containment <- s.containment\n");
        sb.append("    )\n}\n");
    }

    private void buildIdentity(StringBuilder sb, String mm1, String mm2) {
        copyPackage(sb, false, mm1, mm2);
        copyClass(sb, mm1, mm2);
        copyAttr(sb, mm1, mm2);
        copyRef(sb, mm1, mm2);
    }

    private void copyPackage(StringBuilder sb, boolean filtered, String mm1, String mm2) {
        sb.append("rule CopyEPackage {\n");
        sb.append("    from s : ").append(mm1).append("!EPackage\n");
        sb.append("    to   t : ").append(mm2).append("!EPackage (\n");
        sb.append("        name         <- s.name,\n");
        sb.append("        nsURI        <- s.nsURI,\n");
        sb.append("        nsPrefix     <- s.nsPrefix,\n");
        if (filtered) {
            sb.append("        eClassifiers <- s.eClassifiers\n");
            sb.append("            ->select(c | not thisModule.classesToRemove->includes(c.name))\n");
        } else {
            sb.append("        eClassifiers <- s.eClassifiers\n");
        }
        sb.append("    )\n}\n\n");
    }

    private void copyClass(StringBuilder sb, String mm1, String mm2) {
        sb.append("rule CopyEClass {\n");
        sb.append("    from s : ").append(mm1).append("!EClass\n");
        sb.append("    to   t : ").append(mm2).append("!EClass (\n");
        sb.append("        name                <- s.name,\n");
        sb.append("        abstract            <- s.abstract,\n");
        sb.append("        eSuperTypes         <- s.eSuperTypes,\n");
        sb.append("        eStructuralFeatures <- s.eStructuralFeatures\n");
        sb.append("    )\n}\n\n");
    }

    private void copyAttr(StringBuilder sb, String mm1, String mm2) {
        sb.append("rule CopyEAttribute {\n");
        sb.append("    from s : ").append(mm1).append("!EAttribute\n");
        sb.append("    to   t : ").append(mm2).append("!EAttribute (\n");
        sb.append("        name       <- s.name,\n");
        sb.append("        eType      <- s.eType,\n");
        sb.append("        lowerBound <- s.lowerBound,\n");
        sb.append("        upperBound <- s.upperBound,\n");
        sb.append("        changeable <- s.changeable,\n");
        sb.append("        derived    <- s.derived\n");
        sb.append("    )\n}\n\n");
    }

    private void copyRef(StringBuilder sb, String mm1, String mm2) {
        sb.append("rule CopyEReference {\n");
        sb.append("    from s : ").append(mm1).append("!EReference\n");
        sb.append("    to   t : ").append(mm2).append("!EReference (\n");
        sb.append("        name        <- s.name,\n");
        sb.append("        eType       <- s.eType,\n");
        sb.append("        lowerBound  <- s.lowerBound,\n");
        sb.append("        upperBound  <- s.upperBound,\n");
        sb.append("        containment <- s.containment\n");
        sb.append("    )\n}\n");
    }

    private DeltaInfo parseDeltaInfo(List<String> deltas) {
        DeltaInfo info = new DeltaInfo();
        info.total = deltas.size();
        for (String raw : deltas) {
            String d = raw.trim();
            if (d.startsWith("ADD CLASS "))
                info.addedClasses.add(beforePipe(clean(d, "ADD CLASS ")));
            else if (d.startsWith("DELETE CLASS ") || d.startsWith("REMOVE CLASS "))
                info.removedClasses.add(beforePipe(d.startsWith("DELETE CLASS ")
                        ? clean(d, "DELETE CLASS ") : clean(d, "REMOVE CLASS ")));
            else if (d.startsWith("ADD ATTRIBUTE "))
                info.addedAttrs.add(beforePipe(clean(d, "ADD ATTRIBUTE ")));
            else if (d.startsWith("DELETE ATTRIBUTE ") || d.startsWith("REMOVE ATTRIBUTE "))
                info.removedAttrs.add(beforePipe(d.startsWith("DELETE ATTRIBUTE ")
                        ? clean(d, "DELETE ATTRIBUTE ") : clean(d, "REMOVE ATTRIBUTE ")));
            else if (d.startsWith("RENAME ATTRIBUTE ")) {
                String[] p = clean(d, "RENAME ATTRIBUTE ").split("\\s*->\\s*", 2);
                if (p.length == 2) info.renames.put(
                        beforePipe(p[0].trim()), beforePipe(p[1].trim()));
            } else if (d.startsWith("ADD REFERENCE "))
                info.addedRefs.add(beforePipe(clean(d, "ADD REFERENCE ")));
            else if (d.startsWith("DELETE REFERENCE ") || d.startsWith("REMOVE REFERENCE "))
                info.removedRefs.add(beforePipe(d.startsWith("DELETE REFERENCE ")
                        ? clean(d, "DELETE REFERENCE ") : clean(d, "REMOVE REFERENCE ")));
            else if (d.startsWith("CHANGE REFERENCE ")) {
                String det = detail(d);
                String n   = beforePipe(clean(d, "CHANGE REFERENCE "));
                if (det.startsWith("multiplicity"))     info.multiplicityChanges.add(n);
                else if (det.startsWith("containment")) info.containmentChanges.add(n);
            } else if (d.startsWith("CHANGE CLASS ")) {
                String det = detail(d);
                String n   = beforePipe(clean(d, "CHANGE CLASS "));
                if (det.startsWith("abstract"))         info.abstractChanges.add(n);
                else if (det.startsWith("supertypes"))  info.supertypeChanges.add(n);
            } else if (d.startsWith("CHANGE ATTRIBUTE ")) {
                String det = detail(d);
                String n   = beforePipe(clean(d, "CHANGE ATTRIBUTE "));
                if (det.startsWith("type"))             info.typeChanges.add(n);
            }
        }
        return info;
    }

    private String clean(String s, String prefix) {
        return s.startsWith(prefix) ? s.substring(prefix.length()).trim() : s;
    }
    private String last(String s) {
        s = beforePipe(s);
        return s.contains("::") ? s.substring(s.lastIndexOf("::") + 2).trim() : s.trim();
    }
    private String beforePipe(String s) {
        return s.contains("|") ? s.substring(0, s.indexOf('|')).trim() : s.trim();
    }
    private String detail(String s) {
        return s.contains("|") ? s.substring(s.indexOf('|') + 1).trim() : "";
    }
    private String fname(String p) {
        return p != null ? new File(p).getName() : "?";
    }
    private String toSet(List<String> items) {
        if (items == null || items.isEmpty()) return "Set{}";
        return "Set{" + items.stream()
                .map(i -> "'" + last(i) + "'")
                .collect(Collectors.joining(", ")) + "}";
    }
    private String toMap(Map<String, String> m) {
        if (m == null || m.isEmpty()) return "Map{}";
        return "Map{" + m.entrySet().stream()
                .map(e -> "'" + last(e.getKey()) + "' -> '" + last(e.getValue()) + "'")
                .collect(Collectors.joining(", ")) + "}";
    }

    private static class DeltaInfo {
        int total = 0;
        List<String> addedClasses        = new ArrayList<>();
        List<String> removedClasses      = new ArrayList<>();
        List<String> addedAttrs          = new ArrayList<>();
        List<String> removedAttrs        = new ArrayList<>();
        List<String> addedRefs           = new ArrayList<>();
        List<String> removedRefs         = new ArrayList<>();
        List<String> typeChanges         = new ArrayList<>();
        List<String> multiplicityChanges = new ArrayList<>();
        List<String> containmentChanges  = new ArrayList<>();
        List<String> abstractChanges     = new ArrayList<>();
        List<String> supertypeChanges    = new ArrayList<>();
        Map<String, String> renames      = new LinkedHashMap<>();
    }

    public List<String> listAtlFiles() {
        List<String> list = new ArrayList<>();
        File dir = new File(transformationsDir);
        if (dir.exists() && dir.isDirectory()) {
            File[] files = dir.listFiles((d, n) -> n.endsWith(".atl"));
            if (files != null) {
                Arrays.sort(files);
                for (File f : files) list.add(f.getName());
            }
        }
        return list;
    }

    public String getTransformationsDir() { return transformationsDir; }

    public static class MigrationPlan {
        private String sourceModel, targetModel, outputModel;
        private String atlFile, atlPath, predictionLabel;
        private double confidence;
        private long   timestamp;
        private String v2NsUri = "";
        private List<String> actions = new ArrayList<>();
        private String sourceMetamodelPath = "";
        private String targetMetamodelPath = "";
        private String sourceAlias = "H1";
        private String targetAlias = "H2";

        public String getSourceModel()                 { return sourceModel; }
        public void   setSourceModel(String v)         { sourceModel = v; }
        public String getTargetModel()                 { return targetModel; }
        public void   setTargetModel(String v)         { targetModel = v; }
        public String getOutputModel()                 { return outputModel; }
        public void   setOutputModel(String v)         { outputModel = v; }
        public String getAtlFile()                     { return atlFile; }
        public void   setAtlFile(String v)             { atlFile = v; }
        public String getAtlPath()                     { return atlPath; }
        public void   setAtlPath(String v)             { atlPath = v; }
        public String getPredictionLabel()             { return predictionLabel; }
        public void   setPredictionLabel(String v)     { predictionLabel = v; }
        public double getConfidence()                  { return confidence; }
        public void   setConfidence(double v)          { confidence = v; }
        public long   getTimestamp()                   { return timestamp; }
        public void   setTimestamp(long v)             { timestamp = v; }
        public String getV2NsUri()                     { return v2NsUri; }
        public void   setV2NsUri(String v)             { v2NsUri = v; }
        public List<String> getActions()               { return actions; }
        public void   setActions(List<String> v)       { actions = v; }
        public void   addAction(String a)              { actions.add(a); }
        public String getSourceMetamodelPath()         { return sourceMetamodelPath; }
        public void   setSourceMetamodelPath(String v) { sourceMetamodelPath = v; }
        public String getTargetMetamodelPath()         { return targetMetamodelPath; }
        public void   setTargetMetamodelPath(String v) { targetMetamodelPath = v; }
        public String getSourceAlias()                 { return sourceAlias; }
        public void   setSourceAlias(String v)         { sourceAlias = v; }
        public String getTargetAlias()                 { return targetAlias; }
        public void   setTargetAlias(String v)         { targetAlias = v; }

        @Override
        public String toString() {
            return String.format(
                "MigrationPlan{src=%s, atl=%s, label=%s, conf=%.1f%%, deltas=%d, v2ns=%s, h1=%s, h2=%s}",
                sourceModel != null ? new File(sourceModel).getName() : "null",
                atlFile, predictionLabel, confidence * 100,
                actions.size(), v2NsUri, sourceAlias, targetAlias);
        }
    }
}

