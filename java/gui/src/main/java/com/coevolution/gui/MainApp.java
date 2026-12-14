package com.coevolution.gui;

import javafx.application.Application;
import javafx.fxml.FXMLLoader;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.stage.Screen;
import javafx.stage.Stage;
import java.io.IOException;

public class MainApp extends Application {

    public static final String APP_TITLE   = "Metamodel Coevolution Tool v1.0.0";
    public static final String APP_VERSION = "1.0.0";
    public static final int    WIN_WIDTH   = 1100;
    public static final int    WIN_HEIGHT  = 750;

    private final LocalApi api = new LocalApi();

    @Override
    public void start(Stage primaryStage) throws IOException {
        FXMLLoader loader = new FXMLLoader(
            getClass().getResource(
                "/com/coevolution/gui/main-view.fxml"));

        Parent root = loader.load();

        Scene scene = new Scene(root, WIN_WIDTH, WIN_HEIGHT);

        primaryStage.setTitle(APP_TITLE);
        primaryStage.setScene(scene);
        primaryStage.setMinWidth(800);
        primaryStage.setMinHeight(600);
        MainController controller = loader.getController();
        api.setOnSucceeded(event -> controller.updateApiStatus(api.getValue(), null));
        api.setOnFailed(event -> controller.updateApiStatus(false, api.getException().getMessage()));
        primaryStage.show();
        var workArea = Screen.getScreensForRectangle(primaryStage.getX(), primaryStage.getY(),
                primaryStage.getWidth(), primaryStage.getHeight()).stream()
                .findFirst().orElse(Screen.getPrimary()).getVisualBounds();
        double width = Math.min(primaryStage.getWidth(), workArea.getWidth());
        double height = Math.min(primaryStage.getHeight(), workArea.getHeight());
        primaryStage.setMinWidth(Math.min(primaryStage.getMinWidth(), workArea.getWidth()));
        primaryStage.setMinHeight(Math.min(primaryStage.getMinHeight(), workArea.getHeight()));
        primaryStage.setWidth(width);
        primaryStage.setHeight(height);
        primaryStage.setX(workArea.getMinX() + (workArea.getWidth() - width) / 2);
        primaryStage.setY(workArea.getMinY() + (workArea.getHeight() - height) / 2);
        Thread startup = new Thread(api, "python-api-startup");
        startup.setDaemon(true);
        startup.start();
        System.out.println("[GUI] " + APP_TITLE + " started.");
    }

    @Override
    public void stop() throws Exception {
        api.close();
        super.stop();
        System.out.println("[GUI] Application closed.");
    }

    public static void main(String[] args) {
        Application.launch(MainApp.class, args);
    }
}

