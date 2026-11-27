/*
 * Hello Minecraft! Launcher
 * Copyright (C) 2021  huangyuhui <huanghongxun2008@126.com> and contributors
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
package org.jackhuang.hmcl.ui.construct;

import com.jfoenix.controls.JFXButton;
import com.jfoenix.controls.JFXDialogLayout;
import javafx.scene.control.Label;
import javafx.scene.control.TextArea;
import org.jackhuang.hmcl.ui.Controllers;
import org.jackhuang.hmcl.util.io.IOUtils;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.io.InputStream;

import static org.jackhuang.hmcl.util.i18n.I18n.i18n;
import static org.jackhuang.hmcl.util.logging.Logger.LOG;

/// Displays the license and disclaimer shipped with this particular copy of the launcher.
@NotNullByDefault
public final class LauncherLicense {
    /// Instantiated through its views only.
    private LauncherLicense() {
    }

    /// Builds selectable, scrollable text from the bundled GPL without a browser or network access.
    public static TextArea textView() {
        String text;
        try (@Nullable InputStream stream = LauncherLicense.class.getResourceAsStream("/assets/legal/LICENSE")) {
            if (stream == null) throw new IOException("Bundled launcher license is missing");
            text = IOUtils.readFullyAsString(stream);
        } catch (IOException failure) {
            LOG.warning("Unable to read the bundled launcher license", failure);
            text = i18n("launcher.license.unavailable");
        }
        var view = new TextArea(text);
        view.setEditable(false);
        view.setWrapText(true);
        view.setPrefSize(430, 210);
        return view;
    }

    /// Opens the offline license from About.
    public static void show() {
        var dialog = new JFXDialogLayout();
        dialog.setHeading(new Label(i18n("launcher.license")));
        dialog.setBody(textView());
        var close = new JFXButton(i18n("button.ok"));
        close.getStyleClass().add("dialog-accept");
        close.setOnAction(event -> dialog.fireEvent(new DialogCloseEvent()));
        dialog.setActions(close);
        Controllers.dialog(dialog);
    }
}
