/*
 * Hello Minecraft! Launcher
 * Copyright (C) 2026 huangyuhui <huanghongxun2008@126.com> and contributors
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */
// NerveGear启动器, a fork of Hello Minecraft! Launcher
package org.jackhuang.hmcl.ui.sao;

import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.DialogPane;
import org.jackhuang.hmcl.sao.SaoData.FeedbackZip;
import org.jackhuang.hmcl.sao.SaoLauncherService;
import org.jackhuang.hmcl.ui.Controllers;
import org.jackhuang.hmcl.ui.SVG;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

import java.nio.file.Path;
import java.time.LocalTime;
import java.util.Objects;
import java.util.function.BiConsumer;

import static org.jackhuang.hmcl.util.logging.Logger.LOG;

/// In-window NerveGear diagnostics and styling for HMCL's native startup prompts.
@NotNullByDefault
public final class SaoDialogs {
    /// Not instantiable.
    private SaoDialogs() {
    }

    /// Asks before ending an instance process; dismisses itself if the process exits naturally.
    public static java.util.concurrent.CompletableFuture<Boolean> endGame(boolean held,
            java.util.function.BooleanSupplier alive) {
        var result = new java.util.concurrent.CompletableFuture<Boolean>();
        if (Boolean.getBoolean("java.awt.headless")) { result.complete(false); return result; }
        javafx.application.Platform.runLater(() -> {
            if (!alive.getAsBoolean()) { result.complete(true); return; }
            var end = new javafx.scene.control.ButtonType(held ? "结束游戏" : "结束并继续",
                    javafx.scene.control.ButtonBar.ButtonData.OK_DONE);
            var cancel = new javafx.scene.control.ButtonType("取消", javafx.scene.control.ButtonBar.ButtonData.CANCEL_CLOSE);
            Alert alert = style(new Alert(Alert.AlertType.CONFIRMATION, held
                    ? "游戏还在运行（可能卡在后台），请先关掉游戏"
                    : "上次的游戏还在后台运行（可能卡住了），要结束它吗？", end, cancel));
            var timer = new javafx.animation.Timeline(new javafx.animation.KeyFrame(javafx.util.Duration.millis(250), e -> {
                if (!alive.getAsBoolean()) { result.complete(true); alert.close(); }
            }));
            timer.setCycleCount(javafx.animation.Animation.INDEFINITE);
            alert.setOnHidden(e -> { timer.stop(); result.complete(alert.getResult() == end); });
            alert.show(); timer.play();
        });
        return result;
    }

    /// Leaves an actionable path when the operating-system handler cannot open a local object.
    public static void folderFailure(Path path) {
        if (Boolean.getBoolean("java.awt.headless")) return;
        javafx.application.Platform.runLater(() -> {
            var copy = new javafx.scene.control.ButtonType("复制路径", javafx.scene.control.ButtonBar.ButtonData.OK_DONE);
            Alert alert = style(new Alert(Alert.AlertType.INFORMATION,
                    "无法打开文件夹。请复制路径，在文件管理器中打开。\n" + path, copy, javafx.scene.control.ButtonType.CLOSE));
            alert.setOnHidden(e -> {
                if (alert.getResult() == copy) {
                    var content = new javafx.scene.input.ClipboardContent(); content.putString(path.toString());
                    javafx.scene.input.Clipboard.getSystemClipboard().setContent(content);
                }
            });
            alert.show();
        });
    }

    /// The look the screen is in, kept by the helmet page; before it exists, the system's look (or the time).
    private static @Nullable Boolean dark;

    /// Records the screen's look (the helmet page calls it on every switch).
    ///
    /// @param on true for 深色
    static void setDark(boolean on) {
        dark = on;
    }

    /// Whether pop-ups should be dark now.
    ///
    /// @return true for 深色
    public static boolean dark() {
        Boolean d = dark;
        return d != null ? d : SaoTheme.decide(SaoTheme.Mode.SYSTEM, SaoTheme.systemDark(), LocalTime.now());
    }

    /// Gives an alert window the launcher's look: our panel, no system title bar, no header or icon, orange main
    /// button, 浅色 or 深色.
    ///
    /// @param alert the alert
    /// @param <A>   its type
    /// @return the same alert
    public static <A extends Alert> A style(A alert) {
        if (!SaoUi.enabled()) return alert;
        alert.initStyle(javafx.stage.StageStyle.TRANSPARENT);
        alert.setHeaderText(null);
        alert.setGraphic(null);
        stylePane(alert.getDialogPane());
        if (alert.getAlertType() == Alert.AlertType.ERROR) {
            @Nullable SaoLauncherService service = SaoHelmetPage.diagnosticService();
            if (service != null) {
                alert.getDialogPane().setExpandableContent(nativeExportButton(service));
                alert.getDialogPane().setExpanded(true);
            }
        }
        alert.setOnShowing(e -> alert.getDialogPane().getScene().setFill(javafx.scene.paint.Color.TRANSPARENT));
        return alert;
    }

    /// The panel part of [#style(Alert)] (also used for headless shots).
    ///
    /// @param pane the alert's pane
    public static void stylePane(DialogPane pane) {
        pane.getStylesheets().add(Objects.requireNonNull(SaoDialogs.class.getResource("/assets/css/sao-alert.css")).toExternalForm());
        pane.getStyleClass().add("sao-alert");
        pane.setStyle("-fx-font-family: \"" + SaoAssets.saoFamily() + "\";");
        if (dark()) pane.getStyleClass().add("sao-dark");
    }

    /// The SAO windows' scale (the helmet's 1280 x 720 design fitted to the window).
    private static final javafx.beans.property.DoubleProperty SCALE = new javafx.beans.property.SimpleDoubleProperty(1);

    /// Records the SAO windows' scale (the helmet page, on every resize).
    ///
    /// @param s the scale
    static void setScale(double s) {
        SCALE.set(s);
    }

    /// Draws HMCL's in-window dialogs at the SAO windows' scale (James, 9 Nov: the dialogs were tiny beside them):
    /// every dialog that opens in `container` has its panel scaled about its centre.
    ///
    /// @param container the window's dialog container
    public static void scaleDialogs(javafx.scene.layout.StackPane container) {
        if (container.getProperties().put("sao-dialog-scale", Boolean.TRUE) != null) return;
        javafx.collections.ListChangeListener<javafx.scene.Node> l = c -> {
            while (c.next()) for (javafx.scene.Node n : c.getAddedSubList()) scale(n);
        };
        container.getChildren().addListener(l);
        container.getChildren().forEach(SaoDialogs::scale);
    }

    private static void scale(javafx.scene.Node n) {
        if (n instanceof com.jfoenix.controls.JFXDialog d && d.getContent() != null) {
            d.getContent().scaleXProperty().bind(SCALE);
            d.getContent().scaleYProperty().bind(SCALE);
        }
    }

    /// A stylesheet giving HMCL's in-window dialogs the SAO face (Chinese falls back to the Simplified face).
    ///
    /// @return a data URI
    public static String fontSheet() {
        String css = ".jfx-dialog-layout, .task-executor-dialog-layout, .jfx-dialog-layout .label, "
                + ".task-executor-dialog-layout .label, .jfx-dialog-layout .button { -fx-font-family: \"" + SaoAssets.saoFamily() + "\"; }";
        return "data:text/css;charset=UTF-8;base64," + java.util.Base64.getEncoder().encodeToString(css.getBytes(java.nio.charset.StandardCharsets.UTF_8));
    }

    /// Builds the feedback ZIP and returns the saved artifact or a concise failure on the JavaFX thread.
    static void feedback(SaoLauncherService service,
                         BiConsumer<@Nullable FeedbackZip, @Nullable String> done) {
        service.buildFeedbackZip().whenComplete((zip, error) -> javafx.application.Platform.runLater(() -> {
            if (error == null) {
                done.accept(zip, null);
                return;
            }
            LOG.warning("SAO: feedback zip failed", error);
            done.accept(null, SaoErrorPresentation.describe(SaoErrorPresentation.LOG_EXPORT, error).inline());
        }));
    }

    /// Adds the same log-export action to HMCL's in-window error panes.
    public static void addDiagnosticAction(javafx.scene.layout.HBox actions) {
        @Nullable SaoLauncherService service = SaoHelmetPage.diagnosticService();
        if (service != null) actions.getChildren().add(exportButton(service));
    }

    /// Opens the common export flow from settings, logs or an installation failure.
    static Button exportButton(SaoLauncherService service) {
        var button = SaoUiKit.button("导出日志");
        button.setFocusTraversable(true);
        button.setGraphic(SaoUiKit.icon(SVG.DOWNLOAD, 15));
        button.setOnAction(event -> Controllers.dialog(new SaoDiagnosticDialog(service, "导出日志", "", "", true)));
        return button;
    }

    /// Preserves one-click feedback from a native alert while it owns input focus.
    private static Button nativeExportButton(SaoLauncherService service) {
        var button = SaoUiKit.button("导出日志");
        button.setFocusTraversable(true);
        button.setOnAction(event -> {
            button.setDisable(true);
            button.setText("正在导出…");
            feedback(service, (zip, error) -> {
                button.setDisable(false);
                button.setText("导出日志");
                if (zip != null) revealFeedback(zip);
                SaoHelmetPage.exportToast(zip == null ? Objects.requireNonNullElse(error, "无法导出日志。") : "日志已导出");
            });
        });
        return button;
    }

    /// Shows actionable failures on the launcher stage with an optional technical disclosure.
    static void failure(SaoLauncherService service, String message) {
        var failure = SaoErrorPresentation.describe(message);
        Controllers.dialog(new SaoDiagnosticDialog(service, failure.summary(), failure.action(), failure.details(), false));
    }

    /// Presents abnormal-run feedback in the same dialog without entering any account flow.
    static void previousCrash(SaoLauncherService service) {
        if (service.consumePreviousCrash()) {
            Controllers.dialog(new SaoDiagnosticDialog(service, "启动器上次异常退出",
                    "可导出日志，前往官方玩家 QQ 群（1104279677）联系管理员定位问题。", "", false));
        }
    }

    /// Selects the committed archive in the file manager on the desktop.
    static void revealFeedback(FeedbackZip zip) {
        if (!Boolean.getBoolean("java.awt.headless")) org.jackhuang.hmcl.ui.FXUtils.showFileInExplorer(zip.path());
    }
}
