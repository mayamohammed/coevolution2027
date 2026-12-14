package com.coevolution.gui;

import com.coevolution.analyzer.diff.EcoreDiff;
import com.coevolution.analyzer.features.PredictionFeatures;
import com.coevolution.analyzer.diff.comparator.MetamodelComparator;
import com.coevolution.analyzer.diff.diff.DiffCategorizer;
import com.coevolution.analyzer.diff.diff.LevenshteinDetector;
import com.coevolution.analyzer.diff.model.DiffDelta;
import com.coevolution.migrator.ATLTransformationRunner;
import com.coevolution.migrator.MigrationReportExporter;
import com.coevolution.migrator.MigrationValidator;
import com.coevolution.migrator.TransformationGenerator;
import com.coevolution.migrator.TransformationGenerator.MigrationPlan;
import com.coevolution.migrator.XmiMigrationResult.FileResult;
import javafx.application.Platform;
import javafx.beans.property.SimpleStringProperty;
import javafx.concurrent.Task;
import javafx.event.ActionEvent;
import javafx.fxml.FXML;
import javafx.fxml.Initializable;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.*;
import javafx.stage.DirectoryChooser;
import javafx.stage.FileChooser;
import javafx.stage.Modality;
import javafx.stage.Stage;
import org.eclipse.emf.ecore.EPackage;

import java.io.BufferedReader;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.net.HttpURLConnection;
import java.net.URI;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class MainController implements Initializable {

    private static final String API_URL =
            LocalApi.URL;

    @FXML private Label lblApiStatus;
    @FXML private Label lblStatusBar;
    @FXML private Label lblM1Title;
    @FXML private Label lblM2Title;
    @FXML private TreeView<String> tvM1;
    @FXML private TreeView<String> tvM2;

    private File m1File;
    private File m2File;

    private String lastPredictionJson = "";
    private File lastXmiInputFolder;
    private Map<String, Integer> lastFeatures = new LinkedHashMap<>();
    private DeltaReport lastReport = null;

    private List<String> currentDeltas = new ArrayList<>();

    private String lastOutputEcorePath = null;
    private String lastReportJsonPath  = null;
    private String lastReportCsvPath   = null;
    private String lastAtlFilePath     = null;

    @FXML private TableView<DeltaRow>           tblDeltas;
    @FXML private TableColumn<DeltaRow, String> colDeltaType;
    @FXML private TableColumn<DeltaRow, String> colDeltaElement;
    @FXML private TableColumn<DeltaRow, String> colDeltaDetails;

    @FXML private TextArea taAiSummary;
    @FXML private Label    lblDeltaSize;
    @FXML private Label    lblComplexity;
    @FXML private Label    lblBreaking;

    @FXML private TextArea taMigrationResult;
    @FXML private Button   btnOpenAtlFile;
    @FXML private Button   btnRunMigration;
    @FXML private Label    lblMigStatus;
    @FXML private Label    lblMigValid;
    @FXML private Label    lblMigAtl;

    @FXML private Button btnOpenOutput;
    @FXML private Button btnOpenReportJson;
    @FXML private Button btnOpenReportCsv;
    @FXML private Button btnOpenOutputDir;

    @FXML private Button btnApplyAtlOnFolder;
    @FXML private Button btnOpenXmiV2Folder;

    @FXML private TabPane migrationDetails;
    @FXML private Tab xmiComparisonTab;
    @FXML private ComboBox<String> xmiFiles;
    @FXML private TreeView<String> xmiSourceTree;
    @FXML private TreeView<String> xmiTargetTree;

    private XmiTaskResult comparisonRun;
    private Task<XmiPreview> xmiPreviewTask;

    private String lastXmiV2OutputDirPath = null;
    private String lastXmiReportJsonPath  = null;
    private String lastXmiReportCsvPath   = null;

    @FXML private TabPane           bottomTabPane;
    @FXML private ProgressIndicator piMigration;




    @Override
    public void initialize(URL url, ResourceBundle resourceBundle) {
        initDeltaTable();
        initTrees();
        setStatus("Ready - API: " + API_URL);

        if (taAiSummary != null) {
            taAiSummary.setText("");
            taAiSummary.setPromptText("Run an analysis to view the prediction and open the full report.");
            taAiSummary.setOnMouseClicked(e -> openReportDialog());
        }

        if (taMigrationResult != null) {
            taMigrationResult.setText("");
            taMigrationResult.setPromptText("Lancez une migration pour voir les résultats ici...");
        }

        if (btnRunMigration     != null) btnRunMigration.setDisable(true);
        if (btnOpenAtlFile      != null) btnOpenAtlFile.setDisable(true);
        if (btnApplyAtlOnFolder != null) btnApplyAtlOnFolder.setDisable(true);
        if (btnOpenXmiV2Folder  != null) btnOpenXmiV2Folder.setDisable(true);
    }

    private void initTrees() {
        if (tvM1 != null) { tvM1.setRoot(new TreeItem<>("M1 not loaded")); tvM1.setShowRoot(true); }
        if (tvM2 != null) { tvM2.setRoot(new TreeItem<>("M2 not loaded")); tvM2.setShowRoot(true); }
    }

    private void initDeltaTable() {
        if (tblDeltas == null) return;
        if (colDeltaType    != null) colDeltaType.setCellValueFactory(c -> c.getValue().typeProperty());
        if (colDeltaElement != null) colDeltaElement.setCellValueFactory(c -> c.getValue().elementProperty());
        if (colDeltaDetails != null) colDeltaDetails.setCellValueFactory(c -> c.getValue().detailsProperty());
        tblDeltas.getItems().clear();
        tblDeltas.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
    }




    @FXML
    private void onLoadV1(ActionEvent e) {
        File f = chooseEcore("Charger Méta-modèle Source (V1)");
        if (f == null) return;
        m1File = f;
        if (lblM1Title != null) lblM1Title.setText(f.getName());
        setStatus("Loaded V1: " + f.getAbsolutePath());
        try {
            EcoreInfo info = parseEcore(f);
            if (tvM1 != null) {
                tvM1.setRoot(buildTree("EPackage: " + safe(info.nsURI, "root"), info));
                tvM1.getRoot().setExpanded(true);
            }
        } catch (Exception ex) {
            setStatus("Failed to load V1: " + ex.getMessage());
        }
    }

    @FXML
    private void onLoadV2(ActionEvent e) {
        File f = chooseEcore("Charger Méta-modèle Target (V2)");
        if (f == null) return;
        m2File = f;
        if (lblM2Title != null) lblM2Title.setText(f.getName());
        setStatus("Loaded V2: " + f.getAbsolutePath());
        try {
            EcoreInfo info = parseEcore(f);
            if (tvM2 != null) {
                tvM2.setRoot(buildTree("EPackage: " + safe(info.nsURI, "root"), info));
                tvM2.getRoot().setExpanded(true);
            }
        } catch (Exception ex) {
            setStatus("Failed to load V2: " + ex.getMessage());
        }
    }




    @FXML
    private void onShowMetamodelGraph(ActionEvent event) {
        showMetamodelView(event, true);
    }

    @FXML
    private void onShowMetamodelCode(ActionEvent event) {
        showMetamodelView(event, false);
    }

    private void showMetamodelView(ActionEvent event, boolean graph) {
        if (m1File == null || m2File == null) {
            showErrorAlert("Métamodèles manquants", "Chargez V1 et V2", "Sélectionnez deux fichiers Ecore.");
            return;
        }
        var owner = ((Node) event.getSource()).getScene().getWindow();
        try {
            if (graph) {
                MetamodelViews.showGraph(owner, m1File, EcoreDiff.load(m1File), m2File, EcoreDiff.load(m2File));
            } else {
                MetamodelViews.showCode(owner, m1File, m2File);
            }
        } catch (Exception ex) {
            showErrorAlert("Lecture Ecore", "Impossible d’ouvrir la vue", ex.getMessage());
        }
    }

    @FXML
    private void onConfigureAI(ActionEvent e) {
        boolean apiOnline = httpGet("/health").toLowerCase().contains("ok");
        String content = String.format("API   %s\nStatus   %s\n\nSource V1   %s\nTarget V2   %s\n\n"
                + "GET   /health\nPOST   /predict\nGET   /model/info",
                API_URL, apiOnline ? "Online" : "Offline",
                m1File == null ? "No file loaded" : m1File.getName(),
                m2File == null ? "No file loaded" : m2File.getName());
        showInfoAlert("AI Configuration", "AI Configuration", content);
        setStatus("AI configuration displayed.");
    }




    @FXML
    private void onRunAnalysis(ActionEvent e) {
        onDetectDeltas(e);
    }

    @FXML
    private void onDetectDeltas(ActionEvent e) {
        if (m1File == null || m2File == null) {
            setStatus("Please load V1 and V2 first.");
            showErrorAlert("Erreur", "Fichiers manquants",
                    "Veuillez charger V1 et V2 avant de lancer l'analyse.");
            return;
        }

        if (piMigration != null) piMigration.setVisible(true);
        setStatus("Running analysis (deltas + AI) ...");

        Task<AnalysisResult> task = new Task<>() {
            @Override
            protected AnalysisResult call() throws Exception {
                EPackage v1 = EcoreDiff.load(m1File);
                EPackage v2 = EcoreDiff.load(m2File);

                MetamodelComparator cmp = new MetamodelComparator();
                MetamodelComparator.Snapshot s1 = cmp.snapshot(v1);
                MetamodelComparator.Snapshot s2 = cmp.snapshot(v2);

                List<DiffDelta> deltas = new DiffCategorizer().categorize(s1, s2);
                LevenshteinDetector lev = new LevenshteinDetector();
                deltas = lev.detectAttributeRenames(deltas, s1, s2, 0.80);

                Map<String, Integer> features = PredictionFeatures.extract(s1, s2, deltas);

                String predJson = deltas.isEmpty()
                        ? "{\"prediction\":\"NO_CHANGE\",\"top3\":[]}"
                        : httpPost("/predict", toJson(features));

                DeltaReport report = new DeltaReport();
                report.m1File = m1File.getName();
                report.m2File = m2File.getName();
                report.lines.addAll(deltasToLines(deltas));
                applyFeatureCountersToReport(report, features);

                List<String> deltaTexts = buildMigrationActions(deltas);
                return new AnalysisResult(report, features, predJson, deltaTexts);
            }
        };

        task.setOnSucceeded(ev -> {
            if (piMigration != null) piMigration.setVisible(false);
            AnalysisResult r = task.getValue();
            lastPredictionJson = r.predictionJson;
            lastFeatures       = r.features;
            lastReport         = r.report;
            currentDeltas.clear();
            currentDeltas.addAll(r.deltaTexts);
            fillDeltaTable(r.report);
            String aiText = buildAiText(r.report, r.features, r.predictionJson);
            if (taAiSummary != null) taAiSummary.setText(aiText);
            updateStatsLabels(r.report, r.features);
            if (bottomTabPane != null) bottomTabPane.getSelectionModel().select(1);
            setStatus(extractJson(r.predictionJson, "error").isBlank()
                    ? "Analysis done. " + currentDeltas.size() + " delta(s) detected."
                    : "Structural analysis done. AI prediction unavailable.");
            if (btnRunMigration != null) btnRunMigration.setDisable(currentDeltas.isEmpty());
        });

        task.setOnFailed(ev -> {
            if (piMigration != null) piMigration.setVisible(false);
            String err = task.getException() != null
                    ? task.getException().getMessage() : "Unknown error";
            setStatus("Analysis error: " + err);
            showErrorAlert("Erreur Analyse", "Échec de l'analyse", err);
        });

        new Thread(task, "analysis").start();
    }




    @FXML
    private void onRunMigration(ActionEvent e) {
        if (m1File == null || m2File == null) {
            setStatus("Please load V1 and V2 first.");
            showErrorAlert("Erreur", "Fichiers manquants",
                    "Veuillez charger V1 et V2 avant de lancer la migration.");
            return;
        }
        if (lastPredictionJson == null || lastPredictionJson.isBlank()) {
            setStatus("Please run analysis first (need AI prediction).");
            showErrorAlert("Erreur", "Analyse requise",
                    "Lancez d'abord l'analyse pour obtenir la prédiction IA.");
            return;
        }
        if (currentDeltas.isEmpty()) {
            setStatus("No deltas available — please re-run analysis.");
            showErrorAlert("Erreur", "Aucun delta",
                    "Aucun delta trouvé. Veuillez relancer l'analyse.");
            return;
        }

        if (piMigration != null) piMigration.setVisible(true);
        setStatus("Running Ecore migration simulation (" + currentDeltas.size() + " deltas) ...");
        disableMigrationButtons(true);

        final List<String> deltasSnapshot = new ArrayList<>(currentDeltas);

        Task<MigrationUiResult> task = new Task<>() {
            @Override
            protected MigrationUiResult call() throws Exception {
                String label   = extractJson(lastPredictionJson, "prediction");
                String confStr = predictionConfidencePercent(lastPredictionJson);
                double conf    = 0.0;
                try { conf = Double.parseDouble(confStr) / 100.0; } catch (Exception ignore) {}

                File projectRoot      = detectProjectRoot();
                File transformationsDir = new File(projectRoot, "data/transformations");
                File outDir           = new File(projectRoot, "data/migrations-output");
                File reportsDir       = new File(projectRoot, "data/migration-reports");
                transformationsDir.mkdirs(); outDir.mkdirs(); reportsDir.mkdirs();

                System.out.println("[MIGRATION] projectRoot = " + projectRoot.getAbsolutePath());
                System.out.println("[MIGRATION] label       = " + label);
                System.out.println("[MIGRATION] deltas      = " + deltasSnapshot.size());

                TransformationGenerator tg =
                        new TransformationGenerator(transformationsDir.getAbsolutePath());

                MigrationPlan plan = tg.generatePlan(
                        m1File.getAbsolutePath(),
                        m2File.getAbsolutePath(),
                        label, conf, deltasSnapshot);

                System.out.println("[MIGRATION] ATL = " + plan.getAtlFile()
                        + " | actions = " + plan.getActions().size());

                ATLTransformationRunner runner =
                        new ATLTransformationRunner(outDir.getAbsolutePath());
                ATLTransformationRunner.MigrationResult result = runner.run(plan);

                MigrationValidator validator = new MigrationValidator();
                MigrationValidator.ValidationResult vr = validator.validate(result);

                MigrationReportExporter exporter =
                        new MigrationReportExporter(reportsDir.getAbsolutePath());
                String reportJsonPath = exporter.exportReport(List.of(result), List.of(vr));
                String reportCsvPath  = exporter.exportCsv(List.of(result));

                System.out.println("[MIGRATION] success=" + result.isSuccess()
                        + " | valid=" + vr.isValid());

                MigrationUiResult ui = new MigrationUiResult();
                ui.label              = label;
                ui.confidencePct      = confStr;
                ui.atlPath            = plan.getAtlPath();
                ui.outputEcorePath    = result.getOutputPath();
                ui.success            = result.isSuccess();
                ui.validationValid    = vr.isValid();
                ui.validationErrors   = new ArrayList<>(vr.getErrors());
                ui.validationWarnings = new ArrayList<>(vr.getWarnings());
                ui.reportJsonPath     = reportJsonPath;
                ui.reportCsvPath      = reportCsvPath;
                ui.deltasPreview      = new ArrayList<>(deltasSnapshot);
                return ui;
            }
        };

        task.setOnSucceeded(ev -> {
            if (piMigration != null) piMigration.setVisible(false);
            MigrationUiResult r = task.getValue();

            lastOutputEcorePath = r.outputEcorePath;
            lastReportJsonPath  = r.reportJsonPath;
            lastReportCsvPath   = r.reportCsvPath;
            lastAtlFilePath     = r.atlPath;

            if (btnOpenAtlFile != null)
                btnOpenAtlFile.setDisable(r.atlPath == null || !new File(r.atlPath).exists());

            StringBuilder sb = new StringBuilder();
            sb.append("=== ECORE MIGRATION (JAVA SIMULATION) ===\n\n");
            sb.append("Prediction : ").append(r.label).append("\n");
            sb.append("Confidence : ").append(r.confidencePct.isBlank() ? "---" : r.confidencePct + "%").append("\n");
            sb.append("ATL generated: ").append(fileName(r.atlPath)).append("\n\n");
            sb.append("Output     : ").append(fileName(r.outputEcorePath)).append("\n");
            sb.append("Success    : ").append(r.success).append("\n");
            sb.append("Valid      : ").append(r.validationValid).append("\n\n");

            if (!r.validationErrors.isEmpty()) {
                sb.append("=== Validation Errors ===\n");
                for (String err : r.validationErrors) sb.append("- ").append(err).append("\n");
                sb.append("\n");
            }
            if (!r.validationWarnings.isEmpty()) {
                sb.append("=== Validation Warnings ===\n");
                for (String w : r.validationWarnings) sb.append("- ").append(w).append("\n");
                sb.append("\n");
            }

            sb.append("Report JSON : ").append(fileName(r.reportJsonPath)).append("\n");
            sb.append("Report CSV  : ").append(fileName(r.reportCsvPath)).append("\n\n");

            if (!r.deltasPreview.isEmpty()) {
                sb.append("=== Planned changes (").append(r.deltasPreview.size()).append(") ===\n");
                for (String l : r.deltasPreview) sb.append("- ").append(l).append("\n");
            }

            if (taMigrationResult != null) taMigrationResult.setText(sb.toString());
            migrationDetails.getSelectionModel().selectFirst();
            updateMigrationLabels(r);
            disableMigrationButtons(false);
            setStatus(r.success && r.validationValid ? "Ecore migration succeeded." : "Ecore migration did not pass validation.");
            if (btnApplyAtlOnFolder != null) btnApplyAtlOnFolder.setDisable(false);
            if (bottomTabPane != null) bottomTabPane.getSelectionModel().select(2);
        });

        task.setOnFailed(ev -> {
            if (piMigration != null) piMigration.setVisible(false);
            Throwable ex = task.getException();
            StringWriter sw = new StringWriter();
            if (ex != null) ex.printStackTrace(new PrintWriter(sw));
            String err = sw.toString().isBlank()
                    ? (ex != null ? ex.toString() : "Unknown error") : sw.toString();
            setStatus("Migration error.");
            showErrorAlert("Erreur Migration", "Échec de la migration", err);
            if (taMigrationResult != null) taMigrationResult.setText("[MIGRATION ERROR]\n" + err);
            if (bottomTabPane != null) bottomTabPane.getSelectionModel().select(2);
            disableMigrationButtons(false);
        });

        new Thread(task, "migration").start();
    }




    @FXML
    private void onApplyAtlOnFolder(ActionEvent e) {
        if (m1File == null || m2File == null) {
            setStatus("Chargez V1.ecore et V2.ecore d'abord.");
            showErrorAlert("Erreur", "Fichiers manquants", "Chargez V1.ecore et V2.ecore d'abord.");
            return;
        }
        if (lastPredictionJson == null || lastPredictionJson.isBlank()) {
            setStatus("Analyse requise avant la migration XMI.");
            showErrorAlert("Erreur", "Analyse requise", "Lancez d'abord 'Run Analysis'.");
            return;
        }
        if (currentDeltas == null || currentDeltas.isEmpty()) {
            setStatus("Aucun delta trouvé. Relancez l'analyse.");
            showErrorAlert("Erreur", "Aucun delta", "Aucun delta trouvé. Relancez l'analyse.");
            return;
        }

        DirectoryChooser dc = new DirectoryChooser();
        dc.setTitle("Choisir le dossier contenant les fichiers XMI V1");
        File initialDir = lastXmiInputFolder == null
                ? new File(System.getProperty("user.home")) : lastXmiInputFolder;
        if (initialDir.isDirectory()) dc.setInitialDirectory(initialDir);

        Node trigger = (Node) e.getSource();
        File chosenFolder = dc.showDialog(trigger.getScene().getWindow());
        if (chosenFolder == null) { setStatus("Sélection du dossier XMI annulée."); return; }

        migrateXmiFolder(chosenFolder);
    }

    private void migrateXmiFolder(File chosenFolder) {
        File[] xmiArray = chosenFolder.listFiles(f ->
                f.isFile() && f.getName().toLowerCase().endsWith(".xmi"));

        if (xmiArray == null || xmiArray.length == 0) {
            setStatus("Aucun fichier XMI trouvé dans le dossier sélectionné.");
            showErrorAlert("Erreur", "Aucun XMI trouvé",
                    "Aucun fichier .xmi trouvé dans :\n" + chosenFolder.getAbsolutePath());
            return;
        }

        lastXmiInputFolder = chosenFolder;
        final List<File> xmiList = Arrays.asList(xmiArray);

        if (piMigration != null) piMigration.setVisible(true);
        if (btnApplyAtlOnFolder != null) btnApplyAtlOnFolder.setDisable(true);
        if (btnOpenXmiV2Folder  != null) btnOpenXmiV2Folder.setDisable(true);
        setStatus("Migration de " + xmiList.size() + " fichier(s) XMI V1 → V2...");
        disableMigrationButtons(true);


        Task<XmiTaskResult> task = new Task<>() {
            @Override
            protected XmiTaskResult call() throws Exception {
                File projectRoot = detectProjectRoot();
                File xmiRoot = new File(projectRoot, "data/xmi-v2");
                Files.createDirectories(xmiRoot.toPath());
                File outDir = Files.createTempDirectory(xmiRoot.toPath(), "run-").toFile();
                File reportsDir = new File(projectRoot, "data/migration-reports/" + outDir.getName());
                File transDir    = new File(projectRoot, "data/transformations");
                outDir.mkdirs(); reportsDir.mkdirs(); transDir.mkdirs();

                String label   = extractJson(lastPredictionJson, "prediction");
                String confStr = predictionConfidencePercent(lastPredictionJson);
                double conf    = 0.0;
                try { conf = Double.parseDouble(confStr) / 100.0; } catch (Exception ignore) {}

                com.coevolution.migrator.TransformationGenerator tg =
                        new com.coevolution.migrator.TransformationGenerator(transDir.getAbsolutePath());

                com.coevolution.migrator.TransformationGenerator.MigrationPlan plan =
                        tg.generatePlan(
                                m1File.getAbsolutePath(),
                                m2File.getAbsolutePath(),
                                label, conf,
                                new ArrayList<>(currentDeltas));

                com.coevolution.migrator.XmiTransformationRunnerDynamic runner =
                	    new com.coevolution.migrator.XmiTransformationRunnerDynamic(
                	        outDir.getAbsolutePath(),
                	        m1File,
                	        m2File
                	    );
                	runner.setDataDir(chosenFolder.getAbsolutePath());

                	com.coevolution.migrator.XmiMigrationResult migResult = runner.run(plan, xmiList);
                	

                com.coevolution.migrator.XmiConformanceValidator validator =
                        new com.coevolution.migrator.XmiConformanceValidator();
                com.coevolution.migrator.XmiConformanceValidator.ValidationReport valReport =
                        validator.validateAll(outDir, m2File);

                com.coevolution.migrator.XmiReportExporter exporter =
                        new com.coevolution.migrator.XmiReportExporter(reportsDir.getAbsolutePath());

                XmiTaskResult res = new XmiTaskResult();
                res.reportJsonPath   = exporter.exportJson(migResult, valReport);
                res.reportCsvPath    = exporter.exportCsv(migResult, valReport);
                res.xmiV2OutputDir   = outDir.getAbsolutePath();
                res.migResult        = migResult;
                res.valReport        = valReport;
                res.chosenFolderPath = chosenFolder.getAbsolutePath();
                res.xmiCount         = xmiList.size();
                return res;
            }
        };

        task.setOnSucceeded(ev -> {
            if (piMigration != null) piMigration.setVisible(false);
            if (btnApplyAtlOnFolder != null) btnApplyAtlOnFolder.setDisable(false);
            if (btnOpenXmiV2Folder  != null) btnOpenXmiV2Folder.setDisable(false);
            disableMigrationButtons(false);

            XmiTaskResult res = task.getValue();

            lastXmiReportJsonPath  = res.reportJsonPath;
            lastXmiReportCsvPath   = res.reportCsvPath;
            lastXmiV2OutputDirPath = res.xmiV2OutputDir;

            String summary = String.format(
                    "\n\n=== XMI MIGRATION ===\n" +
                    "Dossier source : %s\n" +
                    "XMI V1         : %d fichiers\n" +
                    "Succès         : %d\n" +
                    "Échecs         : %d\n" +
                    "Durée moy.     : %d ms\n" +
                    "Valides V2     : %d / %d\n" +
                    "Output         : %s\n" +
                    "Rapport JSON   : %s\n" +
                    "Rapport CSV    : %s\n",
                    res.chosenFolderPath,
                    res.xmiCount,
                    res.migResult.success,
                    res.migResult.failed,
                    res.migResult.avgDurationMs,
                    res.valReport.valid,
                    res.valReport.total,
                    res.xmiV2OutputDir,
                    res.reportJsonPath,
                    res.reportCsvPath);

            if (taMigrationResult != null) {
                taMigrationResult.appendText(summary);
                for (var file : res.migResult.fileResults) {
                    if (!file.success) {
                        taMigrationResult.appendText(file.inputFile + ": " + file.errorMessage + "\n");
                    }
                }
            }
            if (bottomTabPane != null) bottomTabPane.getSelectionModel().select(2);
            showXmiComparison(res);
            setStatus(String.format("XMI migration complete: %d succeeded, %d failed.",
                    res.migResult.success, res.migResult.failed));
        });

        task.setOnFailed(ev -> {
            if (piMigration != null) piMigration.setVisible(false);
            if (btnApplyAtlOnFolder != null) btnApplyAtlOnFolder.setDisable(false);
            disableMigrationButtons(false);
            Throwable ex = task.getException();
            String err = ex != null ? ex.getMessage() : "Erreur inconnue";
            setStatus("Erreur de migration XMI : " + err);
            showErrorAlert("Erreur", "Échec de la migration XMI", err);
            if (taMigrationResult != null)
                taMigrationResult.appendText("\n\n=== XMI MIGRATION ===\nERREUR : " + err + "\n");
        });

        Thread th = new Thread(task, "apply-atl-xmi");
        th.setDaemon(true);
        th.start();
    }




    private void showXmiComparison(XmiTaskResult result) {
        comparisonRun = result;
        xmiFiles.getSelectionModel().clearSelection();
        xmiFiles.getItems().setAll(result.migResult.fileResults.stream()
                .map(file -> file.inputFile).toList());
        xmiComparisonTab.setDisable(xmiFiles.getItems().isEmpty());
        if (!xmiFiles.getItems().isEmpty()) {
            xmiFiles.getSelectionModel().selectFirst();
            migrationDetails.getSelectionModel().select(xmiComparisonTab);
        }
    }

    @FXML
    private void onSelectXmiFile() {
        if (xmiPreviewTask != null) xmiPreviewTask.cancel();
        int index = xmiFiles.getSelectionModel().getSelectedIndex();
        XmiTaskResult run = comparisonRun;
        if (run == null || index < 0 || index >= run.migResult.fileResults.size()) return;

        FileResult file = run.migResult.fileResults.get(index);
        xmiSourceTree.setRoot(new TreeItem<>("Loading source XMI…"));
        xmiTargetTree.setRoot(new TreeItem<>(file.success ? "Loading migrated XMI…" : "No migrated file"));
        Task<XmiPreview> task = new Task<>() {
            @Override
            protected XmiPreview call() {
                var source = XmiPreview.readTree(Path.of(run.chosenFolderPath, file.inputFile));
                var target = file.success
                        ? XmiPreview.readTree(Path.of(run.xmiV2OutputDir, file.outputFile))
                        : XmiPreview.rejected(file.errorMessage);
                return new XmiPreview(source, target);
            }
        };
        xmiPreviewTask = task;
        task.setOnSucceeded(event -> {
            if (xmiPreviewTask == task) {
                xmiSourceTree.setRoot(task.getValue().source());
                xmiTargetTree.setRoot(task.getValue().target());
            }
        });
        Thread worker = new Thread(task, "xmi-preview");
        worker.setDaemon(true);
        worker.start();
    }

    @FXML private void onOpenOutputEcore(ActionEvent e) { openFile(lastOutputEcorePath); }
    @FXML private void onOpenReportJson(ActionEvent e)  { openFile(lastReportJsonPath); }
    @FXML private void onOpenReportCsv(ActionEvent e)   { openFile(lastReportCsvPath); }

    @FXML
    private void onOpenAtlFile(ActionEvent e) {
        if (lastAtlFilePath == null || lastAtlFilePath.isBlank()) {
            setStatus("ATL file not available."); return;
        }
        File atlFile = new File(lastAtlFilePath);
        if (!atlFile.exists()) { setStatus("ATL file not found."); return; }
        openFile(atlFile.getPath());
    }

    @FXML
    private void onOpenOutputFolder(ActionEvent e) {
        if (lastOutputEcorePath == null) return;
        openFile(new File(lastOutputEcorePath).getAbsoluteFile().getParent());
    }

    @FXML
    private void onOpenXmiV2Folder(ActionEvent e) {
        File dir = (lastXmiV2OutputDirPath != null && !lastXmiV2OutputDirPath.isBlank())
                ? new File(lastXmiV2OutputDirPath)
                : new File(detectProjectRoot(), "data/xmi-v2");
        if (!dir.exists()) dir.mkdirs();
        openFile(dir.getPath());
    }

    private void openFile(String path) {
        if (path == null || path.isBlank()) { setStatus("Chemin introuvable."); return; }
        File f = new File(path).getAbsoluteFile();
        if (!f.exists()) { setStatus("Fichier introuvable : " + f.getAbsolutePath()); return; }
        Thread opener = new Thread(() -> {
            try {
                java.awt.Desktop.getDesktop().open(f);
                Platform.runLater(() -> setStatus("Opened: " + f.getName()));
            } catch (Exception ex) {
                Platform.runLater(() -> setStatus("Cannot open " + f.getName() + ": " + ex.getMessage()));
            }
        }, "open-migration-file");
        opener.setDaemon(true);
        opener.start();
    }




    private void disableMigrationButtons(boolean disable) {
        if (btnOpenOutput     != null) btnOpenOutput.setDisable(disable);
        if (btnOpenReportJson != null) btnOpenReportJson.setDisable(disable);
        if (btnOpenReportCsv  != null) btnOpenReportCsv.setDisable(disable);
        if (btnOpenOutputDir  != null) btnOpenOutputDir.setDisable(disable);
        if (btnOpenAtlFile    != null) btnOpenAtlFile.setDisable(disable);
    }

    private String fileName(String path) {
        if (path == null) return "---";
        return new File(path).getAbsoluteFile().getName();
    }

    private void openReportDialog() {
        if (taAiSummary == null || taAiSummary.getText().isBlank()) {
            setStatus("Aucun rapport à afficher. Lancez d'abord l'analyse."); return;
        }
        try {
            URL fxmlUrl = getClass().getResource("report_dialog.fxml");
            URL cssUrl  = getClass().getResource("style.css");
            if (fxmlUrl == null) { setStatus("ERREUR : report_dialog.fxml introuvable !"); return; }
            if (cssUrl  == null) { setStatus("ERREUR : style.css introuvable !"); return; }

            javafx.fxml.FXMLLoader loader = new javafx.fxml.FXMLLoader(fxmlUrl);
            Parent root = loader.load();
            ReportDialogController ctrl = loader.getController();
            ctrl.setReport(taAiSummary.getText(),
                    lastPredictionJson != null ? lastPredictionJson : "");

            Scene scene = new Scene(root);
            scene.getStylesheets().add(cssUrl.toExternalForm());

            Stage dialog = new Stage();
            dialog.setTitle("Rapport IA — Metamodel Coevolution Tool");
            dialog.setScene(scene);
            dialog.initModality(Modality.APPLICATION_MODAL);
            dialog.setMinWidth(800);
            dialog.setMinHeight(600);
            dialog.show();
        } catch (Exception ex) {
            setStatus("Erreur ouverture rapport : " + ex.getMessage());
            ex.printStackTrace();
        }
    }

    private void updateStatsLabels(DeltaReport report, Map<String, Integer> features) {
        int total = features.values().stream().mapToInt(Integer::intValue).sum();
        boolean breaking = report.removedClasses > 0
                || report.removedAttributes > 0 || report.removedReferences > 0;
        String complexity = total <= 3 ? "Low" : total <= 8 ? "Medium" : "High";
        if (lblDeltaSize != null) lblDeltaSize.setText(String.valueOf(report.lines.size()));
        if (lblComplexity != null) lblComplexity.setText(complexity);
        if (lblBreaking != null) {
            lblBreaking.setText(breaking ? "Yes" : "No");
            lblBreaking.pseudoClassStateChanged(javafx.css.PseudoClass.getPseudoClass("problem"), breaking);
        }
    }

    private void updateMigrationLabels(MigrationUiResult r) {
        if (lblMigStatus != null) {
            lblMigStatus.setText(r.success ? "Success" : "Failed");
            lblMigStatus.pseudoClassStateChanged(javafx.css.PseudoClass.getPseudoClass("problem"), !r.success);
        }
        if (lblMigValid != null) {
            lblMigValid.setText(r.validationValid ? "Yes" : "No");
            lblMigValid.pseudoClassStateChanged(javafx.css.PseudoClass.getPseudoClass("problem"), !r.validationValid);
        }
        if (lblMigAtl != null) {
            lblMigAtl.setText(fileName(r.atlPath));

        }
    }

    private void fillDeltaTable(DeltaReport report) {
        if (tblDeltas == null) return;
        tblDeltas.getItems().clear();
        for (String line : report.lines) tblDeltas.getItems().add(DeltaRow.fromLine(line));
        if (tblDeltas.getItems().isEmpty())
            tblDeltas.getItems().add(new DeltaRow("INFO", "-", "No deltas detected."));
    }

    private TreeItem<String> buildTree(String rootTitle, EcoreInfo info) {
        TreeItem<String> root = new TreeItem<>(rootTitle);

        TreeItem<String> classesNode = new TreeItem<>("EClasses");
        classesNode.setExpanded(true);
        for (Map.Entry<String, EClassInfo> e : info.classes.entrySet()) {
            EClassInfo c = e.getValue();
            TreeItem<String> classNode = new TreeItem<>(
                    "EClass: " + c.name + (c.isAbstract ? " (abstract)" : ""));
            if (!c.superTypes.isEmpty()) {
                TreeItem<String> st = new TreeItem<>("eSuperTypes");
                for (String s : c.superTypes) st.getChildren().add(new TreeItem<>(s));
                classNode.getChildren().add(st);
            }
            classesNode.getChildren().add(classNode);
        }

        TreeItem<String> attrsNode = new TreeItem<>("EAttributes");
        attrsNode.setExpanded(true);
        for (Map.Entry<String, String> a : info.attributes.entrySet())
            attrsNode.getChildren().add(new TreeItem<>(
                    "EAttribute: " + a.getKey() + " (" + safe(a.getValue(), "unknown") + ")"));

        TreeItem<String> refsNode = new TreeItem<>("EReferences");
        refsNode.setExpanded(true);
        for (Map.Entry<String, ERefInfo> r : info.references.entrySet()) {
            ERefInfo ref = r.getValue();
            refsNode.getChildren().add(new TreeItem<>(
                    "EReference: " + ref.name + " -> " + safe(ref.eType, "?") +
                    " [upper=" + safe(ref.upperBound, "?") +
                    ", containment=" + safe(ref.containment, "?") + "]"));
        }

        root.getChildren().addAll(classesNode, attrsNode, refsNode);
        return root;
    }




    private void showInfoAlert(String title, String header, String content) {
        Alert alert = new Alert(Alert.AlertType.INFORMATION);
        alert.setTitle(title); alert.setHeaderText(header); alert.setContentText(content);
        styleAlert(alert, false); alert.showAndWait();
    }

    private void showErrorAlert(String title, String header, String content) {
        Alert alert = new Alert(Alert.AlertType.ERROR);
        alert.setTitle(title); alert.setHeaderText(header); alert.setContentText(content);
        styleAlert(alert, true); alert.showAndWait();
    }

    private void styleAlert(Alert alert, boolean isError) {
        DialogPane dp = alert.getDialogPane();
        dp.getStylesheets().add(getClass().getResource("style.css").toExternalForm());
        dp.getStyleClass().add(isError ? "error-dialog" : "info-dialog");
        dp.setPrefWidth(480);

    }




    void updateApiStatus(boolean online, String error) {
        lblApiStatus.setText(online ? "API · Online" : "API · Offline");
        lblApiStatus.pseudoClassStateChanged(javafx.css.PseudoClass.getPseudoClass("problem"), !online);
        if (error != null) setStatus(error);
    }

    private String httpGet(String path) {
        try {
            HttpURLConnection c = (HttpURLConnection)
                    URI.create(API_URL + path).toURL().openConnection();
            c.setRequestMethod("GET"); c.setConnectTimeout(5000); c.setReadTimeout(5000);
            return read(c);
        } catch (Exception e) { return "{\"error\":\"" + e.getMessage() + "\"}"; }
    }

    private String httpPost(String path, String body) {
        try {
            HttpURLConnection c = (HttpURLConnection)
                    URI.create(API_URL + path).toURL().openConnection();
            c.setRequestMethod("POST");
            c.setRequestProperty("Content-Type", "application/json");
            c.setDoOutput(true); c.setConnectTimeout(30000); c.setReadTimeout(30000);
            try (OutputStream os = c.getOutputStream())
                { os.write(body.getBytes(StandardCharsets.UTF_8)); }
            return read(c);
        } catch (Exception e) { return "{\"error\":\"" + e.getMessage() + "\"}"; }
    }

    private String read(HttpURLConnection c) throws IOException {
        InputStream is = (c.getResponseCode() >= 400) ? c.getErrorStream() : c.getInputStream();
        if (is == null) return "";
        StringBuilder sb = new StringBuilder();
        try (BufferedReader br = new BufferedReader(new InputStreamReader(is, StandardCharsets.UTF_8))) {
            String l; while ((l = br.readLine()) != null) sb.append(l).append("\n");
        }
        return sb.toString();
    }




    private String toJson(Map<String, Integer> m) {
        StringBuilder sb = new StringBuilder("{");
        boolean first = true;
        for (Map.Entry<String, Integer> e : m.entrySet()) {
            if (!first) sb.append(","); first = false;
            sb.append("\"").append(e.getKey()).append("\":").append(e.getValue());
        }
        return sb.append("}").toString();
    }

    private String predictionConfidencePercent(String json) {
        String legacyPercent = extractJson(json, "confidence_pct");
        if (!legacyPercent.isBlank()) return legacyPercent;

        String confidence = extractJson(json, "confidence");
        try {
            java.math.BigDecimal score = new java.math.BigDecimal(confidence);
            if (score.signum() < 0 || score.compareTo(java.math.BigDecimal.ONE) > 0) return "";
            return score.movePointRight(2).stripTrailingZeros().toPlainString();
        } catch (NumberFormatException ex) {
            return "";
        }
    }

    private String extractJson(String json, String key) {
        String k = "\"" + key + "\"";
        int i = json.indexOf(k); if (i < 0) return "";
        i = json.indexOf(":", i) + 1;
        while (i < json.length() && json.charAt(i) == ' ') i++;
        if (i >= json.length()) return "";
        char c = json.charAt(i);
        if (c == '"') { int end = json.indexOf('"', i+1); return end > 0 ? json.substring(i+1, end) : ""; }
        int end = i;
        while (end < json.length() && json.charAt(end) != ',' && json.charAt(end) != '}') end++;
        return json.substring(i, end).trim();
    }

    private String extractJsonBlock(String json, String key) {
        String k = "\"" + key + "\"";
        int i = json.indexOf(k); if (i < 0) return "";
        i = json.indexOf("[", i); if (i < 0) return "";
        int depth = 0, start = i;
        while (i < json.length()) {
            if (json.charAt(i) == '[') depth++;
            else if (json.charAt(i) == ']') { if (--depth == 0) { i++; break; } }
            i++;
        }
        return json.substring(start, i);
    }




    private List<String> deltasToLines(List<DiffDelta> deltas) {
        List<String> lines = new ArrayList<>();
        for (DiffDelta d : deltas)
            lines.add(d.getKind() + " " + d.getElementType()
                    + " " + d.getElement() + " | " + d.getDetails());
        if (lines.isEmpty()) lines.add("INFO No deltas detected.");
        return lines;
    }

    private void applyFeatureCountersToReport(DeltaReport r, Map<String, Integer> f) {
        r.addedClasses       = f.getOrDefault("nb_added_classes", 0);
        r.removedClasses     = f.getOrDefault("nb_removed_classes", 0);
        r.addedAttributes    = f.getOrDefault("nb_added_attributes", 0);
        r.removedAttributes  = f.getOrDefault("nb_removed_attributes", 0);
        r.typeChanges        = f.getOrDefault("nb_type_changes", 0);
        r.addedReferences    = f.getOrDefault("nb_added_references", 0);
        r.removedReferences  = f.getOrDefault("nb_removed_references", 0);
        r.multiplicityChanges = f.getOrDefault("nb_multiplicity_changes", 0);
        r.containmentChanges = f.getOrDefault("nb_containment_changes", 0);
        r.abstractChanges    = f.getOrDefault("nb_abstract_changes", 0);
        r.superTypeChanges   = f.getOrDefault("nb_supertype_changes", 0);
        r.nsUriChanged       = f.getOrDefault("nsuri_changed", 0) == 1;
    }

    private List<String> buildMigrationActions(List<DiffDelta> deltas) {
        List<String> actions = new ArrayList<>();
        Set<String> renamedOldKeys = new HashSet<>();
        Set<String> renamedNewKeys = new HashSet<>();

        for (DiffDelta d : deltas) {
            if (d.getKind() != DiffDelta.Kind.RENAME) continue;
            String details = d.getDetails() != null ? d.getDetails() : "";
            Pattern rp = Pattern.compile(
                    "rename:\\s*([A-Za-z0-9_.]+)::([A-Za-z0-9_]+)\\s*->\\s*([A-Za-z0-9_.]+)::([A-Za-z0-9_]+)",
                    Pattern.CASE_INSENSITIVE);
            Matcher rm = rp.matcher("rename: " + d.getElement());
            if (rm.find()) {
                renamedOldKeys.add(rm.group(1) + "::" + rm.group(2));
                renamedNewKeys.add(rm.group(3) + "::" + rm.group(4));
            } else {
                renamedOldKeys.add(d.getElement());
            }
        }

        for (DiffDelta d : deltas) {
            String elem    = d.getElement() != null ? d.getElement() : "";
            String details = d.getDetails() != null ? d.getDetails() : "";
            DiffDelta.Kind        kind = d.getKind();
            DiffDelta.ElementType type = d.getElementType();

            switch (kind) {
                case ADD:
                    if (type == DiffDelta.ElementType.PACKAGE)
                        actions.add("ADD PACKAGE " + elem + " | EPackage added");
                    else if (type == DiffDelta.ElementType.CLASS)
                        actions.add("ADD CLASS " + elem + " | EClass added");
                    else if (type == DiffDelta.ElementType.ATTRIBUTE && !renamedNewKeys.contains(elem))
                        actions.add("ADD ATTRIBUTE " + elem + " | EAttribute added");
                    else if (type == DiffDelta.ElementType.REFERENCE)
                        actions.add("ADD REFERENCE " + elem + " | EReference added");
                    break;
                case DELETE:
                    if (type == DiffDelta.ElementType.PACKAGE)
                        actions.add("DELETE PACKAGE " + elem + " | EPackage removed");
                    else if (type == DiffDelta.ElementType.CLASS)
                        actions.add("DELETE CLASS " + elem + " | EClass removed");
                    else if (type == DiffDelta.ElementType.ATTRIBUTE && !renamedOldKeys.contains(elem))
                        actions.add("DELETE ATTRIBUTE " + elem + " | EAttribute removed");
                    else if (type == DiffDelta.ElementType.REFERENCE)
                        actions.add("DELETE REFERENCE " + elem + " | EReference removed");
                    break;
                case CHANGE:
                    if (type == DiffDelta.ElementType.PACKAGE)
                        actions.add("CHANGE PACKAGE " + elem + " | " + details);
                    else if (type == DiffDelta.ElementType.CLASS)
                        actions.add("CHANGE CLASS " + elem + " | " + details);
                    else if (type == DiffDelta.ElementType.REFERENCE)
                        actions.add("CHANGE REFERENCE " + elem + " | " + details);
                    else if (type == DiffDelta.ElementType.ATTRIBUTE)
                        actions.add("CHANGE ATTRIBUTE " + elem + " | " + details);
                    break;
                case RENAME:
                    if (type == DiffDelta.ElementType.ATTRIBUTE) {
                        Pattern rp = Pattern.compile(
                                "rename:\\s*([\\w.]+::\\w+)\\s*->\\s*([\\w.]+::\\w+)", Pattern.CASE_INSENSITIVE);
                        Matcher rm = rp.matcher("rename: " + elem);
                        if (rm.find()) {

                            if (!rm.group(1).equals(rm.group(2)))
                                actions.add("RENAME ATTRIBUTE " + rm.group(1) + " -> " + rm.group(2));
                        }

                    } else if (type == DiffDelta.ElementType.CLASS) {
                        Pattern rp = Pattern.compile(
                                "rename:\\s*(\\w+)\\s*->\\s*(\\w+)", Pattern.CASE_INSENSITIVE);
                        Matcher rm = rp.matcher(details);
                        if (rm.find()) actions.add("RENAME CLASS " + rm.group(1) + " -> " + rm.group(2));
                    }
                    break;
                default:
                    actions.add(kind + " " + type + " " + elem + " | " + details);
            }
        }

        System.out.println("[MainController] buildMigrationActions: " + actions.size() + " action(s)");
        for (String a : actions) System.out.println("  >> " + a);
        return actions;
    }




    private String buildAiText(DeltaReport report,
                                Map<String, Integer> features,
                                String predictionJson) {
        String label = extractJson(predictionJson, "prediction");
        String conf  = predictionConfidencePercent(predictionJson);
        String top3  = extractJsonBlock(predictionJson, "top3");
        String error = extractJson(predictionJson, "error");

        StringBuilder sb = new StringBuilder();
        sb.append("=== RESULTAT DE L'ANALYSE IA ===\n\n");
        sb.append("Prediction : ").append(label.isBlank() ? "AI unavailable" : label).append("\n");
        if (!error.isBlank()) sb.append("API : ").append(error).append("\n");
        sb.append("Confiance  : ").append(conf.isBlank() ? "---" : conf + "%").append("\n\n");
        sb.append("=== Features extraites ===\n");
        for (Map.Entry<String, Integer> e : features.entrySet())
            sb.append("- ").append(e.getKey()).append(" = ").append(e.getValue()).append("\n");
        if (!label.isBlank() && !"NO_CHANGE".equals(label)) {
            sb.append("\n=== Top 3 ===\n").append(top3).append("\n");
            sb.append("\nATL recommande : ").append(labelToAtl(label)).append("\n");
        }
        sb.append("\n");
        sb.append("=== Deltas (resume) ===\n");
        int shown = 0;
        for (String l : report.lines) {
            sb.append("- ").append(l).append("\n");
            if (++shown >= 12) {
                if (report.lines.size() > shown)
                    sb.append("... (").append(report.lines.size() - shown).append(" more)\n");
                break;
            }
        }
        return sb.toString();
    }

    private String labelToAtl(String label) {
        switch (label) {
            case "ECLASS_ADDED": case "EATTRIBUTE_ADDED":
            case "EREFERENCE_ADDED": case "ECLASS_SUPERTYPE_ADDED":
                return "add_class_migration.atl";
            case "ECLASS_REMOVED": case "EREFERENCE_REMOVED":
                return "remove_class_migration.atl";
            case "EATTRIBUTE_TYPE_CHANGED": case "EATTRIBUTE_REMOVED":
            case "EREFERENCE_MULTIPLICITY_CHANGED": case "EREFERENCE_CONTAINMENT_CHANGED":
            case "ECLASS_ABSTRACT_CHANGED":
                return "rename_attribute_migration.atl";
            default:
                return "mixed_changes_migration.atl";
        }
    }




    private static final Pattern P_NSURI =
            Pattern.compile("\\bnsURI\\s*=\\s*\"([^\"]*)\"");
    private static final Pattern P_ECLASS =
            Pattern.compile("<eClassifiers\\b[^>]*xsi:type\\s*=\\s*\"ecore:EClass\"[^>]*\\bname\\s*=\\s*\"([^\"]+)\"[^>]*>");
    private static final Pattern P_ESTRUCT =
            Pattern.compile("<eStructuralFeatures\\b[^>]*xsi:type\\s*=\\s*\"ecore:(EAttribute|EReference)\"[^>]*\\bname\\s*=\\s*\"([^\"]+)\"([^>]*)>");
    private static final Pattern P_ETYPE =
            Pattern.compile("\\beType\\s*=\\s*\"([^\"]+)\"");
    private static final Pattern P_UPPER =
            Pattern.compile("\\bupperBound\\s*=\\s*\"([^\"]+)\"");
    private static final Pattern P_CONTAINMENT =
            Pattern.compile("\\bcontainment\\s*=\\s*\"([^\"]+)\"");
    private static final Pattern P_ABSTRACT =
            Pattern.compile("\\babstract\\s*=\\s*\"([^\"]+)\"");
    private static final Pattern P_ESUPER =
            Pattern.compile("\\beSuperTypes\\s*=\\s*\"([^\"]+)\"");

    private EcoreInfo parseEcore(File f) throws IOException {
        String xml = new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8);
        EcoreInfo info = new EcoreInfo();
        info.fileName = f.getName();
        info.nsURI    = group1(P_NSURI, xml);

        Matcher mc = P_ECLASS.matcher(xml);
        while (mc.find()) {
            String className = mc.group(1);
            EClassInfo ci = new EClassInfo();
            ci.name       = className;
            ci.isAbstract = "true".equalsIgnoreCase(findOnSameTagAttribute(xml, mc.start(), P_ABSTRACT));
            String superVal = findOnSameTagAttribute(xml, mc.start(), P_ESUPER);
            if (superVal != null && !superVal.isBlank())
                ci.superTypes.addAll(Arrays.asList(superVal.trim().split("\\s+")));
            info.classes.put(className, ci);
        }

        Matcher ms = P_ESTRUCT.matcher(xml);
        while (ms.find()) {
            String kind  = ms.group(1);
            String name  = ms.group(2);
            String attrs = ms.group(3);
            if ("EAttribute".equals(kind)) {
                info.attributes.put(name, safe(group1(P_ETYPE, attrs), ""));
            } else {
                ERefInfo r = new ERefInfo();
                r.name        = name;
                r.eType       = safe(group1(P_ETYPE, attrs), "");
                r.upperBound  = safe(group1(P_UPPER, attrs), "");
                r.containment = safe(group1(P_CONTAINMENT, attrs), "");
                info.references.put(name, r);
            }
        }
        return info;
    }

    private String group1(Pattern p, String text) {
        Matcher m = p.matcher(text); return m.find() ? m.group(1) : "";
    }

    private String findOnSameTagAttribute(String xml, int fromIndex, Pattern attrPattern) {
        int tagEnd = xml.indexOf(">", fromIndex);
        if (tagEnd < 0) return null;
        String tag = xml.substring(fromIndex, Math.min(tagEnd + 1, xml.length()));
        Matcher m = attrPattern.matcher(tag);
        return m.find() ? m.group(1) : null;
    }




    private File detectProjectRoot() {
        File current = new File(System.getProperty("user.dir")).getAbsoluteFile();
        for (int i = 0; i < 6; i++) {
            if (new File(current, "data").exists()) {
                System.out.println("[ROOT] detected = " + current.getAbsolutePath());
                return current;
            }
            File parent = current.getParentFile();
            if (parent == null) break;
            current = parent;
        }
        System.err.println("[ROOT] fallback = " + current.getAbsolutePath());
        return new File(System.getProperty("user.dir")).getAbsoluteFile();
    }

    private static String safe(String s, String fallback) {
        return (s == null || s.isBlank()) ? fallback : s;
    }

    private void setStatus(String msg) {
        Platform.runLater(() -> { if (lblStatusBar != null) lblStatusBar.setText(msg); });
    }

    private File chooseEcore(String title) {
        FileChooser fc = new FileChooser();
        fc.setTitle(title);
        fc.getExtensionFilters().add(new FileChooser.ExtensionFilter("Ecore (*.ecore)", "*.ecore"));
        return fc.showOpenDialog(null);
    }




    private static final class AnalysisResult {
        final DeltaReport report;
        final Map<String, Integer> features;
        final String predictionJson;
        final List<String> deltaTexts;
        AnalysisResult(DeltaReport r, Map<String, Integer> f, String p, List<String> dt) {
            report = r; features = f; predictionJson = p; deltaTexts = dt;
        }
    }

    private static final class MigrationUiResult {
        String label, confidencePct, atlPath, outputEcorePath, reportJsonPath, reportCsvPath;
        boolean success, validationValid;
        List<String> validationErrors   = new ArrayList<>();
        List<String> validationWarnings = new ArrayList<>();
        List<String> deltasPreview      = new ArrayList<>();
    }

    
    private static final class XmiTaskResult {
        String reportJsonPath;
        String reportCsvPath;
        String xmiV2OutputDir;
        String chosenFolderPath;
        int    xmiCount;
        com.coevolution.migrator.XmiMigrationResult                          migResult;
        com.coevolution.migrator.XmiConformanceValidator.ValidationReport    valReport;
    }

    public static final class DeltaRow {
        private final SimpleStringProperty type, element, details;
        public DeltaRow(String t, String e, String d) {
            type = new SimpleStringProperty(t);
            element = new SimpleStringProperty(e);
            details = new SimpleStringProperty(d);
        }
        public SimpleStringProperty typeProperty()    { return type; }
        public SimpleStringProperty elementProperty() { return element; }
        public SimpleStringProperty detailsProperty() { return details; }
        public static DeltaRow fromLine(String line) {
            if (line == null) return new DeltaRow("INFO", "-", "");
            String l = line.trim();
            if (l.startsWith("ADD "))    return new DeltaRow("ADD",    elementFromRest(l.substring(4)),  l.substring(4));
            if (l.startsWith("DELETE ")) return new DeltaRow("DELETE", elementFromRest(l.substring(7)),  l.substring(7));
            if (l.startsWith("CHANGE ")) return new DeltaRow("CHANGE", elementFromRest(l.substring(7)),  l.substring(7));
            if (l.startsWith("RENAME ")) return new DeltaRow("RENAME", elementFromRest(l.substring(7)),  l.substring(7));
            if (l.startsWith("INFO"))    return new DeltaRow("INFO",   "-", l);
            return new DeltaRow("DELTA", "-", l);
        }
        private static String elementFromRest(String rest) {
            String[] parts = rest.split("\\s+");
            return parts.length >= 2 ? parts[0] + " " + parts[1] : rest;
        }
    }

    private static final class EcoreInfo {
        String fileName, nsURI;
        final Map<String, EClassInfo> classes    = new TreeMap<>();
        final Map<String, String>     attributes = new TreeMap<>();
        final Map<String, ERefInfo>   references = new TreeMap<>();
    }

    private static final class EClassInfo {
        String name; boolean isAbstract = false;
        final Set<String> superTypes = new TreeSet<>();
    }

    private static final class ERefInfo {
        String name, eType, upperBound, containment;
    }

    private static final class DeltaReport {
        String m1File, m2File;
        boolean nsUriChanged;
        int addedClasses, removedClasses, addedAttributes, removedAttributes;
        int typeChanges, addedReferences, removedReferences;
        int multiplicityChanges, containmentChanges, abstractChanges, superTypeChanges;
        final List<String> lines = new ArrayList<>();
    }
}


