package com.coevolution.gui;

import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.beans.binding.Bindings;
import javafx.scene.Group;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Label;
import javafx.scene.control.SplitPane;
import javafx.scene.control.TextArea;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.Pane;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.scene.shape.CubicCurve;
import javafx.scene.shape.Polygon;
import javafx.scene.transform.Scale;
import javafx.stage.Stage;
import javafx.stage.Window;
import org.eclipse.emf.ecore.EClass;
import org.eclipse.emf.ecore.EPackage;
import org.eclipse.emf.ecore.EReference;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.LinkedHashMap;
import java.util.Map;

final class MetamodelViews {
    private static final int CARD_WIDTH = 200;
    private static final int COLUMN_STEP = 252;
    private static final int COLUMNS = 2;
    private static final int MARGIN = 26;
    private static final Color INHERITANCE = Color.web("#8750c7");
    private static final Color REFERENCE = Color.web("#167a82");

    private MetamodelViews() {}

    static void showCode(Window owner, File source, File target) throws IOException {
        show(owner, "Code Ecore", panel("V1", source.getName(), code(source)),
                panel("V2", target.getName(), code(target)));
    }

    static void showGraph(Window owner, File source, EPackage sourcePackage,
                          File target, EPackage targetPackage) {
        show(owner, "Vue graphique Ecore",
                panel("V1", source.getName(), graph(sourcePackage)),
                panel("V2", target.getName(), graph(targetPackage)));
    }

    private static TextArea code(File file) throws IOException {
        String xml = Files.readString(file.toPath());
        var text = new TextArea(xml.startsWith("\uFEFF") ? xml.substring(1) : xml);
        text.setEditable(false);
        text.setWrapText(false);
        text.getStyleClass().add("code-editor");
        return text;
    }

    private static VBox panel(String version, String filename, Node content) {
        Label heading = new Label(version + " · " + filename);
        heading.getStyleClass().add("panel-title");
        VBox box = new VBox(10, heading, content);
        box.setPadding(new Insets(14));
        VBox.setVgrow(content, javafx.scene.layout.Priority.ALWAYS);
        return box;
    }

    private static void show(Window owner, String title, Node source, Node target) {
        var split = new SplitPane(source, target);
        split.setDividerPositions(0.5);
        var stage = new Stage();
        stage.initOwner(owner);
        stage.setTitle(title);
        Scene scene = new Scene(split, 1160, 700);
        scene.getStylesheets().add(MetamodelViews.class.getResource("style.css").toExternalForm());
        stage.setScene(scene);
        stage.setMinWidth(720);
        stage.setMinHeight(460);
        stage.show();
    }

    private static VBox graph(EPackage metamodel) {
        var canvas = new Pane();
        canvas.getStyleClass().add("graph-canvas");
        Map<EClass, Box> positions = new LinkedHashMap<>();
        collectClasses(metamodel, positions);
        if (positions.isEmpty()) canvas.getChildren().add(new Label("Aucune classe Ecore"));

        int column = 0, maxRowHeight = 0;
        int rowY = MARGIN;
        int bottom = MARGIN;
        for (var entry : positions.entrySet()) {
            var box = entry.getValue();
            box.x = MARGIN + column * COLUMN_STEP;
            box.y = rowY;
            box.card.resizeRelocate(box.x, box.y, CARD_WIDTH, box.height);
            maxRowHeight = Math.max(maxRowHeight, box.height);
            bottom = Math.max(bottom, box.y + box.height);
            if (++column == COLUMNS) {
                column = 0;
                rowY += maxRowHeight + 76;
                maxRowHeight = 0;
            }
        }
        int usedColumns = Math.max(1, Math.min(COLUMNS, positions.size()));
        double width = MARGIN * 2 + (usedColumns - 1) * COLUMN_STEP + CARD_WIDTH;
        double height = bottom + MARGIN;
        canvas.setMinSize(width, height);
        canvas.setPrefSize(width, height);

        for (var entry : positions.entrySet()) {
            EClass type = entry.getKey();
            Box from = entry.getValue();
            for (EClass parent : type.getESuperTypes()) {
                addEdge(canvas, from, positions.get(parent), INHERITANCE, "Héritage · " + parent.getName(), true);
            }
            for (EReference ref : type.getEReferences()) {
                addEdge(canvas, from, positions.get(ref.getEReferenceType()), REFERENCE, referenceLabel(ref), false);
            }
        }
        positions.values().forEach(box -> canvas.getChildren().add(box.card));

        Label legend = new Label("Violet — héritage     ·     Vert — référence     ·     [min..max] — multiplicité");
        legend.setWrapText(true);
        canvas.resize(width, height);
        var scale = new Scale(1, 1);
        canvas.getTransforms().add(scale);
        var viewport = new StackPane(new Group(canvas));
        viewport.setMinSize(0, 0);
        viewport.setAlignment(Pos.TOP_CENTER);
        viewport.getStyleClass().addAll("graph-canvas", "graph-viewport");
        var fit = Bindings.createDoubleBinding(
                () -> Math.max(0, Math.min(1, Math.min(viewport.getWidth() / width,
                        viewport.getHeight() / height))),
                viewport.widthProperty(), viewport.heightProperty());
        scale.xProperty().bind(fit);
        scale.yProperty().bind(fit);

        legend.setMinHeight(javafx.scene.layout.Region.USE_PREF_SIZE);
        var view = new VBox(8, legend, viewport);
        VBox.setVgrow(viewport, javafx.scene.layout.Priority.ALWAYS);
        return view;
    }

    private static void collectClasses(EPackage pkg, Map<EClass, Box> positions) {
        for (var classifier : pkg.getEClassifiers()) {
            if (classifier instanceof EClass) {
                EClass type = (EClass) classifier;
                positions.put(type, new Box(type));
            }
        }
        for (EPackage child : pkg.getESubpackages()) collectClasses(child, positions);
    }

    private static String referenceLabel(EReference ref) {
        String maximum = ref.getUpperBound() < 0 ? "*" : String.valueOf(ref.getUpperBound());
        EClass target = ref.getEReferenceType();
        return ref.getName() + " → " + (target == null ? "?" : target.getName())
                + " [" + ref.getLowerBound() + ".." + maximum + "]"
                + (ref.isContainment() ? " ◆" : "");
    }

    private static void addEdge(Pane pane, Box from, Box to, Color color, String text, boolean inheritance) {
        if (to == null) return;
        double startX = from.x + CARD_WIDTH / 2.0;
        double finishX = to.x + CARD_WIDTH / 2.0;
        boolean sameRow = from.y == to.y;
        double startY = from.y < to.y ? from.y + from.height : from.y;
        double finishY = sameRow || from.y < to.y ? to.y : to.y + to.height;
        double bend = sameRow ? from.y - 19 : (startY + finishY) / 2;
        if (from == to) {
            startX -= 32;
            finishX += 32;
        }
        var edge = new CubicCurve(startX, startY, startX, bend, finishX, bend, finishX, finishY);
        edge.getStyleClass().add(inheritance ? "ecore-inheritance-edge" : "ecore-reference-edge");
        edge.setFill(null);
        edge.setStroke(color);
        edge.setStrokeWidth(2);
        if (inheritance) edge.getStrokeDashArray().setAll(5.0, 3.0);
        Tooltip.install(edge, new Tooltip(text));
        int sign = finishY < bend ? 1 : -1;
        var point = new Polygon(finishX, finishY, finishX - 5, finishY + sign * 9,
                finishX + 5, finishY + sign * 9);
        point.setFill(inheritance ? Color.WHITE : color);
        point.setStroke(color);
        pane.getChildren().addAll(edge, point);
    }

    private static final class Box {
        final VBox card;
        final int height;
        int x, y;

        Box(EClass type) {
            var name = new Label(type.getName() + (type.isAbstract() ? "  «abstract»" : ""));
            name.setMaxWidth(Double.MAX_VALUE);
            name.getStyleClass().add("graph-title");
            card = new VBox(3, name);
            card.setAlignment(Pos.TOP_LEFT);
            card.setPadding(new Insets(6));
            card.setManaged(false);
            card.getStyleClass().add("graph-card");
            for (EClass parent : type.getESuperTypes()) card.getChildren().add(new Label("↑ " + parent.getName()));
            for (EReference ref : type.getEReferences()) {
                var label = new Label(referenceLabel(ref));
                label.setMaxWidth(CARD_WIDTH - 16);
                Tooltip.install(label, new Tooltip(referenceLabel(ref)));
                card.getChildren().add(label);
            }
            height = 48 + (card.getChildren().size() - 1) * 20;
        }
    }
}
