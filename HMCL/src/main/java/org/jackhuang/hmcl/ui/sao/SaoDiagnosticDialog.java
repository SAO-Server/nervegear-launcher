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
package org.jackhuang.hmcl.ui.sao;

import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.Tooltip;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.scene.text.Text;
import org.jackhuang.hmcl.sao.SaoData;
import org.jackhuang.hmcl.sao.SaoLauncherService;
import org.jackhuang.hmcl.ui.SVG;
import org.jackhuang.hmcl.ui.construct.DialogAware;
import org.jackhuang.hmcl.ui.construct.DialogCloseEvent;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/// The launcher's in-window error and log-export dialog.
@NotNullByDefault
final class SaoDiagnosticDialog extends VBox implements DialogAware {
    /// Matches the sizing of the other launcher dialogs in the visor's design coordinates.
    private static final double WIDTH = 500;
    /// Owns the feedback archive and its privacy filtering.
    private final SaoLauncherService service;
    /// Shared with settings and logs, which start exporting when opened.
    private final boolean autoExport;
    /// Lets the player leave while a report is still being prepared.
    private final Button close = SaoUiKit.button("关闭");
    /// Exports a fresh report, retries on failure, or reveals the completed ZIP.
    private final Button action = SaoUiKit.accent("导出日志");
    /// Visible progress, success or failure text.
    private final Text status = SaoUiKit.ink("", 13);
    /// The actual archive returned by the exporter.
    private final Text filename = SaoUiKit.dim("", 12);
    /// Archive to reveal again without generating another one.
    private @Nullable SaoData.FeedbackZip exported;

    /// Builds a modal card on the existing launcher stage, with details separate from recovery steps.
    SaoDiagnosticDialog(SaoLauncherService service, String title, String guidance, String diagnostic, boolean autoExport) {
        this.service = service;
        this.autoExport = autoExport;
        getStyleClass().addAll("theme-sao", "vr-window", "vr-diagnostic-dialog");
        getStylesheets().add(Objects.requireNonNull(SaoDiagnosticDialog.class.getResource("/assets/css/sao.css")).toExternalForm());
        setPadding(new Insets(19, 21, 17, 21));
        setSpacing(11);
        setPrefWidth(WIDTH);
        setMinWidth(WIDTH);
        setMaxWidth(WIDTH);
        setMaxHeight(Region.USE_PREF_SIZE);
        SaoUiKit.windowGlass(this);

        Text heading = SaoUiKit.ink(title, 19);
        SaoUiKit.font(heading, 19, true);
        heading.setWrappingWidth(WIDTH - 84);
        var icon = SaoUiKit.icon(autoExport ? SVG.DOWNLOAD : SVG.ERROR, 21);
        icon.getStyleClass().add("vr-diagnostic-symbol");
        var header = new HBox(9, icon, heading);
        header.setAlignment(Pos.CENTER_LEFT);
        getChildren().add(header);
        if (!guidance.isBlank()) {
            Text description = SaoUiKit.dim(guidance, 13.5);
            description.setWrappingWidth(WIDTH - 44);
            getChildren().add(description);
        }

        if (!diagnostic.isBlank()) {
            var details = new SaoDiagnosticDetails();
            details.setText(diagnostic);
            getChildren().add(details);
        }

        status.setWrappingWidth(WIDTH - 70);
        filename.setWrappingWidth(WIDTH - 70);
        filename.visibleProperty().bind(filename.textProperty().isNotEmpty());
        filename.managedProperty().bind(filename.visibleProperty());
        HBox state = SaoUiKit.tile(new VBox(3, status, filename));
        state.visibleProperty().bind(status.textProperty().isNotEmpty());
        state.managedProperty().bind(state.visibleProperty());

        close.setFocusTraversable(true);
        close.setOnAction(event -> fireEvent(new DialogCloseEvent()));
        action.setFocusTraversable(true);
        action.setGraphic(SaoUiKit.icon(SVG.DOWNLOAD, 15));
        action.setOnAction(event -> {
            @Nullable SaoData.FeedbackZip zip = exported;
            if (zip == null) export();
            else SaoDialogs.revealFeedback(zip);
        });
        var actions = new HBox(8, close, action);
        actions.setAlignment(Pos.CENTER_RIGHT);
        getChildren().addAll(state, actions);
        addEventFilter(KeyEvent.KEY_PRESSED, event -> {
            if (event.getCode() == KeyCode.ESCAPE) {
                event.consume();
                close.fire();
            }
        });
    }

    /// Focuses the dismiss action and starts a one-click export when opened from a log entry point.
    @Override
    public void onDialogShown() {
        close.requestFocus();
        if (autoExport && status.getText().isEmpty()) export();
    }

    /// Shows progress while the backend writes, then provides an action for the actual output location.
    private void export() {
        action.setDisable(true);
        action.setText("正在导出…");
        status.setText("正在打包启动器和游戏日志。");
        status.getStyleClass().setAll("vr-ink");
        SaoDialogs.feedback(service, (zip, error) -> {
            action.setDisable(false);
            if (zip == null) {
                status.setText(Objects.requireNonNullElse(error, "无法导出日志。请重试。"));
                status.getStyleClass().setAll("vr-warn");
                action.setText("重试导出");
                return;
            }
            exported = zip;
            status.setText("日志已导出");
            status.getStyleClass().setAll("vr-good");
            filename.setText(zip.path().getFileName().toString());
            var location = new Tooltip(zip.path().toAbsolutePath().toString());
            action.setTooltip(location);
            action.setGraphic(SaoUiKit.icon(SVG.FOLDER_OPEN, 15));
            action.setText("打开所在位置");
            SaoDialogs.revealFeedback(zip);
        });
    }
}
