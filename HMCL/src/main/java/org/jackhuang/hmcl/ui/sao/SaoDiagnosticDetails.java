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

import javafx.beans.binding.Bindings;
import javafx.scene.control.Button;
import javafx.scene.control.TextArea;
import javafx.scene.control.ToggleButton;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ClipboardContent;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.scene.text.Font;
import org.jetbrains.annotations.NotNullByDefault;

/// A bounded, selectable diagnostic preview shared by launcher error surfaces.
@NotNullByDefault
final class SaoDiagnosticDetails extends VBox {
    /// The technical output, collapsed by default.
    private final TextArea preview = new TextArea();
    /// Expands or collapses the preview without obscuring the main action.
    private final ToggleButton toggle = SaoUiKit.chip("查看详情", null);
    /// Copies the displayed diagnostic text.
    private final Button copy = SaoUiKit.button("复制详情");

    /// Builds a disclosure that takes no space until it has content.
    SaoDiagnosticDetails() {
        setSpacing(6);
        setMinWidth(0);
        visibleProperty().bind(preview.textProperty().isNotEmpty());
        managedProperty().bind(visibleProperty());

        preview.setAccessibleText("技术详情");
        preview.setEditable(false);
        preview.setWrapText(true);
        preview.setFont(Font.font("Monospaced", 11.5));
        preview.getStyleClass().addAll("vr-field", "vr-crash-summary", "vr-scroll");
        preview.setMinWidth(0);
        preview.setMinHeight(106);
        preview.setPrefHeight(106);
        preview.setMaxHeight(Region.USE_PREF_SIZE);
        preview.visibleProperty().bind(toggle.selectedProperty());
        preview.managedProperty().bind(preview.visibleProperty());

        toggle.setFocusTraversable(true);
        toggle.textProperty().bind(Bindings.when(toggle.selectedProperty()).then("收起详情").otherwise("查看详情"));
        copy.setFocusTraversable(true);
        copy.visibleProperty().bind(preview.visibleProperty());
        copy.managedProperty().bind(copy.visibleProperty());
        copy.setOnAction(event -> {
            var content = new ClipboardContent();
            content.putString(preview.getText());
            if (Clipboard.getSystemClipboard().setContent(content)) copy.setText("已复制");
        });
        toggle.selectedProperty().addListener((observable, previous, expanded) -> {
            if (!expanded) copy.setText("复制详情");
        });

        getChildren().addAll(new HBox(8, toggle, copy), preview);
    }

    /// Replaces the diagnostics and resets disclosure only when the output changes.
    void setText(String text) {
        if (text.equals(preview.getText())) return;
        toggle.setSelected(false);
        preview.setText(text);
        preview.positionCaret(0);
    }
}
