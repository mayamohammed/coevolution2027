import com.coevolution.gui.MainApp;
import com.fasterxml.jackson.databind.ObjectMapper;
import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
import javafx.application.Application;
import javafx.application.Platform;
import javafx.fxml.FXMLLoader;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.TabPane;
import javafx.scene.control.TextArea;
import javafx.scene.control.TreeItem;
import javafx.scene.control.TreeView;
import javafx.stage.Stage;
import javafx.stage.Window;
import javafx.util.Duration;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;

class GuiFlow {
    public static void main(String[] args) {
        Application.launch(Scenario.class, args);
    }

    public static class Scenario extends Application {
        private Path repository;
        private Object controller;
        private Timeline watch;
        private int phase;
        private int ticks;
        private final ObjectMapper json = new ObjectMapper();

        @Override
        public void start(Stage stage) throws Exception {
            repository = Path.of(getParameters().getRaw().get(0));
            var loader = new FXMLLoader(MainApp.class.getResource("/com/coevolution/gui/main-view.fxml"));
            var scene = new Scene(loader.load(), 1100, 750);
            controller = loader.getController();
            stage.setTitle("Regression test — Ecore, AI and XMI");
            stage.setScene(scene);
            stage.show();

            checkViews(scene);
            Path metamodels = repository.resolve("data/domains/hospital/metamodels");
            set("m1File", metamodels.resolve("hospital_v1.ecore").toFile());
            set("m2File", metamodels.resolve("hospital_v2.ecore").toFile());
            button(scene, "Run Analysis").fire();

            watch = new Timeline(new KeyFrame(Duration.millis(200), event -> checkProgress()));
            watch.setCycleCount(Timeline.INDEFINITE);
            watch.play();
        }

        private void checkViews(Scene scene) throws Exception {
            Path fixtures = Path.of(System.getProperty("user.dir")).getParent().resolve("reference_target");
            set("m1File", fixtures.resolve("v1.ecore").toFile());
            set("m2File", fixtures.resolve("v2.ecore").toFile());

            button(scene, "Vue graphique").fire();
            Stage graph = window("Vue graphique Ecore");
            var root = graph.getScene().getRoot();
            require(root.lookupAll(".ecore-inheritance-edge").size() == 2, "Missing inheritance edges");
            require(root.lookupAll(".ecore-reference-edge").size() == 3, "Missing reference edges");
            var split = (javafx.scene.control.SplitPane) root;
            split.resize(720, 420);
            split.applyCss();
            split.layout();
            var viewports = split.lookupAll(".graph-viewport");
            require(viewports.size() == 2, "Missing graph viewports");
            for (var node : viewports) {
                var viewport = (javafx.scene.layout.StackPane) node;
                var drawing = viewport.getChildren().get(0).getBoundsInParent();
                require(drawing.getWidth() > 0 && drawing.getHeight() > 0
                                && drawing.getMaxX() <= viewport.getWidth() + 1
                                && drawing.getMaxY() <= viewport.getHeight() + 1,
                        "Diagram is clipped in the compact window");
            }
            graph.close();

            button(scene, "Voir le code Ecore").fire();
            Stage code = window("Code Ecore");
            var editors = code.getScene().getRoot().lookupAll(".text-area").stream()
                    .map(TextArea.class::cast).toList();
            require(editors.size() == 2 && editors.stream().noneMatch(TextArea::isEditable),
                    "Ecore code must be read-only on both sides");
            require(editors.stream().anyMatch(editor -> editor.getText().contains("eType=\"#//Worker\"")),
                    "Missing target Ecore code");
            code.close();
            System.out.println("GUI PASS: side-by-side Ecore graph and read-only code");
        }

        private static Button button(Scene scene, String text) {
            return scene.getRoot().lookupAll(".button").stream()
                    .filter(Button.class::isInstance).map(Button.class::cast)
                    .filter(button -> button.getText().contains(text))
                    .findFirst().orElseThrow();
        }

        private static Stage window(String title) {
            return Window.getWindows().stream().filter(Stage.class::isInstance).map(Stage.class::cast)
                    .filter(stage -> title.equals(stage.getTitle())).findFirst().orElseThrow();
        }

        private void checkProgress() {
            try {
                require(++ticks <= 250, "Timed out waiting for the UI");
                if (phase == 0) {
                    String prediction = (String) get("lastPredictionJson");
                    if (prediction.isBlank()) return;
                    var result = json.readTree(prediction);
                    require("MIXED".equals(result.path("prediction").asText()), "Unexpected AI prediction");
                    require(result.path("features_received").size() == 21, "Incomplete AI input");
                    phase = 1;
                    var migrate = controller.getClass().getDeclaredMethod("migrateXmiFolder", File.class);
                    migrate.setAccessible(true);
                    File input = repository.resolve("data/transformations/xmi/examples").toFile();
                    migrate.invoke(controller, input);
                    return;
                }

                TreeItem<?> before = ((TreeView<?>) get("xmiSourceTree")).getRoot();
                TreeItem<?> after = ((TreeView<?>) get("xmiTargetTree")).getRoot();
                if (before == null || after == null || !after.getValue().equals("client-simple_v2.xmi")) return;

                require(before.getValue().equals("client-simple.xmi"), "Wrong source preview");
                require(contains(before, "hospital:Customer") && contains(after, "hospital:Customer"),
                        "Missing customer in a preview");
                require(contains(before, "orderNumber = \"O001\"") && contains(after, "orderNumber = \"O001\""),
                        "Order not preserved");
                require(!contains(before, "status =") && contains(after, "status = \"\""),
                        "The target preview does not show the new attribute");
                var tabs = (TabPane) get("migrationDetails");
                require(tabs.getSelectionModel().getSelectedItem() == get("xmiComparisonTab"),
                        "Comparison tab not selected after migration");
                Path report = Path.of((String) get("lastXmiReportJsonPath"));
                var result = json.readTree(Files.readString(report));
                require(result.path("migration").path("success").asInt() == 1
                        && result.path("validation").path("valid").asInt() == 1, "Migration report failed");
                System.out.println("GUI PASS: Ecore → ML → XMI → before/after preview");
                System.out.println("GUI report: " + report);
                watch.stop();
                Platform.exit();
            } catch (Exception exception) {
                exception.printStackTrace();
                System.exit(1);
            }
        }

        private Object get(String name) throws Exception {
            var field = controller.getClass().getDeclaredField(name);
            field.setAccessible(true);
            return field.get(controller);
        }

        private void set(String name, Object value) throws Exception {
            var field = controller.getClass().getDeclaredField(name);
            field.setAccessible(true);
            field.set(controller, value);
        }

        private static boolean contains(TreeItem<?> item, String text) {
            return item.getValue().toString().contains(text)
                    || item.getChildren().stream().anyMatch(child -> contains(child, text));
        }

        private static void require(boolean condition, String message) {
            if (!condition) throw new IllegalStateException(message);
        }
    }
}
