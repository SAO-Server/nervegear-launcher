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
/* SPDX-License-Identifier: GPL-3.0-or-later */
package org.jackhuang.hmcl.ui.sao;

import javafx.application.Platform;
import javafx.scene.Parent;
import javafx.scene.control.Button;
import javafx.scene.control.TextField;
import javafx.scene.text.Text;
import org.jackhuang.hmcl.sao.SaoLauncherService;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

/// Exercises the actual recovery window with a controlled service and without showing a stage.
@NotNullByDefault
class SaoPasswordRecoveryTest {
    /// The form accepts a key from an existing message and supports retrying a failed reset.
    @Test void resetAcceptsMailKeyAndCanBeRetried() throws Exception {
        System.setProperty("glass.taskbarApplication", "false");
        Platform.startup(() -> { });
        try {
            verifyRecovery();
            verifyMailboxUndo();
        } finally {
            Platform.exit();
        }
    }

    /// Fails both requests once, then verifies success and password clearing across JavaFX event callbacks.
    private static void verifyRecovery() throws Exception {
        String password = "TestPassword!";
        String proof = "ARGUS-" + "a".repeat(43);
        CompletableFuture<@Nullable Void> sendFailed = new CompletableFuture<>(), sendOk = new CompletableFuture<>();
        CompletableFuture<@Nullable Void> resetFailed = new CompletableFuture<>(), resetOk = new CompletableFuture<>();
        ArrayDeque<CompletableFuture<@Nullable Void>> sends = new ArrayDeque<>(List.of(sendFailed, sendOk));
        ArrayDeque<CompletableFuture<@Nullable Void>> resets = new ArrayDeque<>(List.of(resetFailed, resetOk));
        List<char[]> submitted = new ArrayList<>();
        SaoLauncherService service = (SaoLauncherService) Proxy.newProxyInstance(
                SaoLauncherService.class.getClassLoader(), new Class<?>[]{SaoLauncherService.class},
                (Object proxy, Method method, Object @Nullable [] args) -> switch (method.getName()) {
                    case "rememberedOathName" -> "TestPlayer";
                    case "oathForgot" -> {
                        assertNotNull(args);
                        assertEquals("TestPlayer", args[0]);
                        yield sends.remove();
                    }
                    case "oathReset" -> {
                        assertNotNull(args);
                        assertEquals("TestPlayer", args[0]);
                        assertEquals(proof, args[1]);
                        char[] received = (char[]) args[2];
                        assertArrayEquals(password.toCharArray(), received);
                        submitted.add(received);
                        yield resets.remove();
                    }
                    default -> throw new AssertionError(method);
                });
        FutureTask<SaoFloatWindow> window = new FutureTask<>(() ->
                SaoAccountApp.make(service, () -> { }, SaoAccountApp.Page.FORGOT));
        Platform.runLater(window);
        SaoFloatWindow form = window.get(10, TimeUnit.SECONDS);

        onFxThread(() -> {
            Button send = button(form, "发送恢复邮件");
            assertFalse(button(form, "重置密码").isDisabled());
            assertFalse(field(form, "粘贴恢复密钥或输入六位验证码").isDisabled());
            send.fire();
            send.fire();
            assertTrue(send.isDisabled());
            assertEquals(1, sends.size());
        });
        sendFailed.completeExceptionally(new IOException("test send failure"));
        onFxThread(() -> {
            Button send = button(form, "发送恢复邮件");
            assertFalse(send.isDisabled());
            submit(form, password, proof);
            assertTrue(button(form, "重置密码").isDisabled());
            send.fire();
        });
        sendOk.complete(null);

        onFxThread(() -> {
            Button reset = button(form, "重置密码");
            assertFalse(button(form, "重新发邮件").isDisabled());
            reset.fire();
            assertTrue(reset.isDisabled());
            assertEquals(1, submitted.size());
            assertTrue(field(form, "至少 8 位，不能有空格").getText().isEmpty());
            assertTrue(field(form, "").getText().isEmpty());
        });
        resetFailed.completeExceptionally(new IOException("test reset failure"));
        onFxThread(() -> {
            assertFalse(button(form, "重置密码").isDisabled());
            Text message = (Text) form.lookup(".vr-warn");
            assertNotNull(message);
            assertTrue(message.getText().contains("请重试"));
            assertArrayEquals(new char[password.length()], submitted.get(0));
            submit(form, password, proof);
            assertTrue(button(form, "重置密码").isDisabled());
            assertEquals(2, submitted.size());
        });
        resetOk.complete(null);
        onFxThread(() -> {
            assertTrue(form.lookupAll(".vr-ink").stream().map(Text.class::cast)
                    .anyMatch(text -> "密码已重置，用新密码登录".equals(text.getText())));
            assertArrayEquals(new char[password.length()], submitted.get(1));
            assertTrue(resets.isEmpty());
        });
    }

    /// Submits mailbox undo with the pasted key and passes the old address only to resend.
    private static void verifyMailboxUndo() throws Exception {
        String proof = "ARGUS-" + "b".repeat(43);
        List<String> operations = new ArrayList<>();
        SaoLauncherService service = (SaoLauncherService) Proxy.newProxyInstance(
                SaoLauncherService.class.getClassLoader(), new Class<?>[]{SaoLauncherService.class},
                (Object proxy, Method method, Object @Nullable [] args) -> switch (method.getName()) {
                    case "rememberedOathName" -> "TestPlayer";
                    case "oathUndoEmail" -> {
                        assertNotNull(args);
                        assertEquals("TestPlayer", args[0]);
                        assertEquals(proof, args[1]);
                        operations.add("undo");
                        yield CompletableFuture.completedFuture(null);
                    }
                    case "oathResendEmailUndo" -> {
                        assertNotNull(args);
                        assertEquals("TestPlayer", args[0]);
                        assertEquals("older@example.test", args[1]);
                        operations.add("resend");
                        yield CompletableFuture.completedFuture(null);
                    }
                    default -> throw new AssertionError(method);
                });
        FutureTask<SaoFloatWindow> window = new FutureTask<>(() ->
                SaoAccountApp.make(service, () -> { }, SaoAccountApp.Page.UNDO_EMAIL));
        Platform.runLater(window);
        SaoFloatWindow form = window.get(10, TimeUnit.SECONDS);
        onFxThread(() -> {
            field(form, "只在重发邮件时填写").setText("older@example.test");
            button(form, "重发邮件").fire();
            field(form, "粘贴恢复密钥或输入六位验证码").setText(proof);
            button(form, "恢复原邮箱").fire();
            assertEquals(List.of("resend", "undo"), operations);
        });
    }

    /// Enters valid recovery values and fires the same button as a player.
    private static void submit(Parent form, String password, String code) {
        field(form, "粘贴恢复密钥或输入六位验证码").setText(code);
        field(form, "至少 8 位，不能有空格").setText(password);
        field(form, "").setText(password);
        button(form, "重置密码").fire();
    }

    /// Finds the button shown with the requested label.
    private static Button button(Parent form, String name) {
        return form.lookupAll(".vr-button").stream().map(Button.class::cast)
                .filter(button -> name.equals(button.getText())).findFirst().orElseThrow();
    }

    /// Finds a text or password field by the prompt shown to a player.
    private static TextField field(Parent form, String prompt) {
        return form.lookupAll(".text-field").stream().map(TextField.class::cast)
                .filter(field -> prompt.equals(field.getPromptText())).findFirst().orElseThrow();
    }

    /// Queues behind request completion and propagates event-thread exceptions to JUnit.
    private static void onFxThread(Runnable action) throws Exception {
        FutureTask<@Nullable Void> event = new FutureTask<>(action, null);
        Platform.runLater(event);
        event.get(10, TimeUnit.SECONDS);
    }
}
