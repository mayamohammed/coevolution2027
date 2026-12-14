package com.coevolution.analyzer.features;

import com.coevolution.analyzer.diff.comparator.MetamodelComparator;
import com.coevolution.analyzer.diff.model.DiffDelta;
import org.eclipse.emf.ecore.EAttribute;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class PredictionFeatures {
    private PredictionFeatures() {}

    public static Map<String, Integer> extract(MetamodelComparator.Snapshot source,
                                                   MetamodelComparator.Snapshot target,
                                                   List<DiffDelta> deltas) {
        Map<String, Integer> f = new LinkedHashMap<>();
        int nbClassV1 = source.classes.size();
        int nbClassV2 = target.classes.size();
        int nbAttrV1 = (int) source.features.values().stream()
                .filter(EAttribute.class::isInstance).count();
        int nbAttrV2 = (int) target.features.values().stream()
                .filter(EAttribute.class::isInstance).count();
        int nbRefV1 = source.features.size() - nbAttrV1;
        int nbRefV2 = target.features.size() - nbAttrV2;

        f.put("nb_classes_v1",    nbClassV1);
        f.put("nb_classes_v2",    nbClassV2);
        f.put("delta_classes",    nbClassV2 - nbClassV1);
        f.put("nb_attributes_v1", nbAttrV1);
        f.put("nb_attributes_v2", nbAttrV2);
        f.put("delta_attributes", nbAttrV2 - nbAttrV1);
        f.put("nb_references_v1", nbRefV1);
        f.put("nb_references_v2", nbRefV2);
        f.put("delta_references", nbRefV2 - nbRefV1);

        f.put("nb_added_classes",        0);
        f.put("nb_removed_classes",      0);
        f.put("nb_added_attributes",     0);
        f.put("nb_removed_attributes",   0);
        f.put("nb_type_changes",         0);
        f.put("nb_added_references",     0);
        f.put("nb_removed_references",   0);
        f.put("nb_multiplicity_changes", 0);
        f.put("nb_containment_changes",  0);
        f.put("nb_abstract_changes",     0);
        f.put("nb_supertype_changes",    0);
        f.put("nsuri_changed",           0);

        for (DiffDelta d : deltas) {
            switch (d.getKind()) {
                case ADD:
                    if (d.getElementType() == DiffDelta.ElementType.CLASS)     inc(f, "nb_added_classes");
                    if (d.getElementType() == DiffDelta.ElementType.ATTRIBUTE) inc(f, "nb_added_attributes");
                    if (d.getElementType() == DiffDelta.ElementType.REFERENCE) inc(f, "nb_added_references");
                    break;
                case DELETE:
                    if (d.getElementType() == DiffDelta.ElementType.CLASS)     inc(f, "nb_removed_classes");
                    if (d.getElementType() == DiffDelta.ElementType.ATTRIBUTE) inc(f, "nb_removed_attributes");
                    if (d.getElementType() == DiffDelta.ElementType.REFERENCE) inc(f, "nb_removed_references");
                    break;
                case CHANGE:
                    if (d.getElementType() == DiffDelta.ElementType.PACKAGE
                            && d.getDetails() != null && d.getDetails().startsWith("nsURI:"))
                        f.put("nsuri_changed", 1);
                    if (d.getElementType() == DiffDelta.ElementType.ATTRIBUTE
                            && d.getDetails() != null && d.getDetails().startsWith("type:"))
                        inc(f, "nb_type_changes");
                    if (d.getElementType() == DiffDelta.ElementType.REFERENCE
                            && d.getDetails() != null && d.getDetails().startsWith("multiplicity:"))
                        inc(f, "nb_multiplicity_changes");
                    if (d.getElementType() == DiffDelta.ElementType.REFERENCE
                            && d.getDetails() != null && d.getDetails().startsWith("containment:"))
                        inc(f, "nb_containment_changes");
                    if (d.getElementType() == DiffDelta.ElementType.CLASS
                            && d.getDetails() != null && d.getDetails().startsWith("abstract:"))
                        inc(f, "nb_abstract_changes");
                    if (d.getElementType() == DiffDelta.ElementType.CLASS
                            && d.getDetails() != null && d.getDetails().startsWith("supertypes:"))
                        inc(f, "nb_supertype_changes");
                    break;
                case RENAME:
                    // The existing model represents renames as an addition and a removal.
                    if (d.getElementType() == DiffDelta.ElementType.ATTRIBUTE) {
                        inc(f, "nb_added_attributes");
                        inc(f, "nb_removed_attributes");
                    }
                    break;
            }
        }
        return f;
    }

    private static void inc(Map<String, Integer> m, String k) {
        m.put(k, m.getOrDefault(k, 0) + 1);
    }
}
