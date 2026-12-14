import java.nio.file.*;
import java.io.*;
import java.util.*;
import com.coevolution.migrator.*;

import com.coevolution.analyzer.diff.EcoreDiff;
import com.coevolution.analyzer.diff.comparator.MetamodelComparator;
import com.coevolution.analyzer.diff.diff.DiffCategorizer;
import com.coevolution.analyzer.features.PredictionFeatures;

class XmiCases {
    public static void main(String[] args) throws Exception {
        Path root = Path.of(args[0]);
        Path repo = Path.of(args[1]);
        run(root, "hospital", repo.resolve("data/domains/hospital/metamodels"), "hospital_", List.of(
            "ADD CLASS Category", "ADD ATTRIBUTE Order::status", "ADD ATTRIBUTE Category::code",
            "ADD ATTRIBUTE Category::title", "ADD REFERENCE Product::category"));
        run(root, "rename", root.resolve("rename"), "", List.of("RENAME ATTRIBUTE Patient::nom -> Patient::nomClient"));
        run(root, "remove", repo.resolve("data/synthetic/remove_attribute/metamodels"), "remove_attribute_", List.of(
            "DELETE ATTRIBUTE Flight::oldField", "DELETE ATTRIBUTE Flight::legacyCode"));
        run(root, "type", repo.resolve("data/synthetic/change_type/metamodels"), "change_type_", List.of(
            "CHANGE ATTRIBUTE Sensor::value | type: EString -> EDouble",
            "CHANGE ATTRIBUTE Sensor::active | type: EString -> EBoolean"));
        run(root, "bounds", repo.resolve("data/synthetic/change_multiplicity/metamodels"), "change_multiplicity_", List.of(
            "CHANGE REFERENCE Project::members | multiplicity: [0,1] -> [1,-1]"));
        for (String group : List.of("pull_up", "push_down", "move_to_child", "reference_target", "superclass", "identity", "join", "missing_rule", "nested", "nested_package")) {
            runStructuralCase(root, group);
        }
    }

    private static void runStructuralCase(Path root, String group) throws Exception {
        Path folder = root.resolve(group);
        var comparator = new MetamodelComparator();
        var before = comparator.snapshot(EcoreDiff.load(folder.resolve("v1.ecore").toFile()));
        var after = comparator.snapshot(EcoreDiff.load(folder.resolve("v2.ecore").toFile()));
        var deltas = new DiffCategorizer().categorize(before, after);
        List<String> actions = new ArrayList<>();
        for (var delta : deltas) {
            actions.add(delta.getKind() + " " + delta.getElementType() + " "
                    + delta.getElement() + " | " + delta.getDetails());
        }
        var features = PredictionFeatures.extract(before, after, deltas);
        if (group.equals("superclass") && features.get("nb_supertype_changes") != 1) {
            throw new IllegalStateException("A superclass replacement must count as one change");
        }
        if (group.equals("reference_target") && (!actions.stream().anyMatch(action -> action.contains("target: Person -> Worker"))
                || features.get("nb_multiplicity_changes") != 1)) {
            throw new IllegalStateException("Reference target or cardinality not detected");
        }

        if (group.equals("nested")) {
            if (before.classes.size() != 2 || features.get("nsuri_changed") != 1
                    || actions.stream().noneMatch(a -> a.contains("outer.deep.Item::firstname -> outer.deep.Item::firstName"))) {
                throw new IllegalStateException("Nested class qualification or namespace change missing");
            }
        }
        var plan = new TransformationGenerator(folder.resolve("atl").toString())
                .generatePlan(folder.resolve("v1.ecore").toString(), folder.resolve("v2.ecore").toString(),
                        "MIXED", 1, actions);
        var ecore = new ATLTransformationRunner(folder.resolve("ecore-output").toString()).run(plan);
        var validation = new MigrationValidator().validate(ecore);
        if (!validation.isValid()) throw new IllegalStateException(group + ": " + validation.getErrors());
        System.out.println("ECORE PASS: " + group);
        run(root, group, folder, "", actions);
    }

    static void run(Path root, String group, Path schema, String prefix, List<String> actions) throws Exception {
        Path folder = root.resolve(group);
        File v1 = schema.resolve(prefix + "v1.ecore").toFile();
        File v2 = schema.resolve(prefix + "v2.ecore").toFile();
        var plan = new TransformationGenerator(folder.resolve("atl").toString())
                .generatePlan(v1.getAbsolutePath(), v2.getAbsolutePath(), "MIXED", 1, actions);
        var runner = new XmiTransformationRunnerDynamic(folder.resolve("output").toString(), v1, v2);
        var input = folder.resolve("input").toFile();
        runner.setDataDir(input.getAbsolutePath());
        var files = new XmiMigrationLoader().findXmiFiles(input);
        var result = runner.run(plan, files);
        var validation = new XmiConformanceValidator().validateAll(folder.resolve("output").toFile(), v2);
        new XmiReportExporter(folder.toString()).exportJson(result, validation);
    }
}
