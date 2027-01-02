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
// 刀剑神域·誓约 启动器, a fork of Hello Minecraft! Launcher
package org.jackhuang.hmcl.ui.sao;

import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
import javafx.application.Platform;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.PasswordField;
import javafx.scene.control.TextField;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.text.Text;
import javafx.util.Duration;
import org.jackhuang.hmcl.auth.Account;
import org.jackhuang.hmcl.auth.microsoft.MicrosoftAccount;
import org.jackhuang.hmcl.sao.SaoData;
import org.jackhuang.hmcl.setting.Accounts;
import org.jackhuang.hmcl.sao.SaoLauncherService;
import org.jackhuang.hmcl.sao.SaoRecoveryProof;
import org.jackhuang.hmcl.ui.SVG;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

import java.util.Arrays;
import java.util.concurrent.CompletableFuture;
import java.util.function.Supplier;
import java.util.regex.Pattern;

import static org.jackhuang.hmcl.ui.sao.SaoUiKit.*;

/// The 誓约账号 window for registration, email verification, recovery, and account settings.
/// Players sign in from the player window.
@NotNullByDefault
final class SaoAccountApp {
    /// Not instantiable.
    private SaoAccountApp() {
    }

    /// Which page opens first.
    enum Page { REGISTER, VERIFY, FORGOT, UNDO_EMAIL, MANAGE }

    /// A character name: the game's own rule.
    static final Pattern NAME = Pattern.compile("[A-Za-z0-9_]{3,16}");
    /// A plausible mailbox; the server checks it for real.
    private static final Pattern EMAIL = Pattern.compile("[^@\\s]+@[^@\\s]+\\.[^@\\s]+");

    /// Builds the window.
    ///
    /// @param s     the engine
    /// @param close closes the window
    /// @param first the page to open on
    static SaoFloatWindow make(SaoLauncherService s, Runnable close, Page first) {
        StackPane pages = new StackPane();
        VBox.setVgrow(pages, Priority.ALWAYS);
        Nav nav = new Nav(s, pages, close);
        SaoFloatWindow w = new SaoFloatWindow("ARGUS ID", SaoApps.W, SaoApps.H, close)
                .onClose(nav::dispose)
                .add(pages);
        nav.go(first);
        return w;
    }

    /// Moves between the pages.
    private static final class Nav {
        private final SaoLauncherService s;
        private final StackPane pages;
        private final Runnable close;
        private @Nullable Timeline activeTimer;

        Nav(SaoLauncherService s, StackPane pages, Runnable close) {
            this.s = s;
            this.pages = pages;
            this.close = close;
        }

        void dispose() {
            if (activeTimer != null) {
                activeTimer.stop();
                activeTimer = null;
            }
        }

        void go(Page p) {
            dispose();
            Node n = switch (p) {
                case REGISTER -> register();
                case VERIFY -> verify();
                case FORGOT -> forgot();
                case UNDO_EMAIL -> undoEmail();
                case MANAGE -> manage();
            };
            SaoMotion.swap(pages, n);
        }

        // -------------------------------------------------------------- register

        private Node register() {
            TextField name = field("3-16 位字母、数字、下划线");
            TextField email = field("用于接收验证码及找回密码");
            PasswordField pw = password("至少 8 位，不能有空格"), again = password("");
            Text problem = warn();
            Button go = accent("注册");
            go.setDefaultButton(true);
            go.setOnAction(e -> {
                String n = name.getText().strip(), m = email.getText().strip();
                if (!NAME.matcher(n).matches()) {
                    problem.setText("昵称须为 3–16 位，可使用字母、数字和下划线。");
                    return;
                }
                if (!EMAIL.matcher(m).matches()) {
                    problem.setText("邮箱地址格式不正确。请检查邮箱地址。");
                    return;
                }
                @Nullable String weak = passwordProblem(pw.getText());
                if (weak != null) {
                    problem.setText(weak);
                    return;
                }
                if (!pw.getText().equals(again.getText())) {
                    problem.setText("两次输入的密码不一致。请重新输入。");
                    return;
                }
                char[] p = pw.getText().toCharArray();
                pw.clear();
                again.clear();
                call(go, problem, () -> s.oathRegister(n, m, p), () -> go(Page.VERIFY), p);
            });
            VBox form = form(
                    key("游戏昵称"), name,
                    key("邮箱"), email,
                    key("密码"), pw,
                    key("再输一次"), again,
                    problem, footer(go));
            // James, 7 Nov: "在这里也来个绑定正版账号，这样直接登录微软也可以等于登录sao".
            Button premium = button("绑定正版账号");
            premium.setOnAction(e -> withMicrosoft(() -> call(premium, problem, s::oathPremiumLogin, close)));
            Text premiumWhy = dim("拥有 Microsoft 正版账号可以直接登录", 11);
            premiumWhy.setWrappingWidth(230);
            VBox below = new VBox(8, link("已有账号？去登录", close), rule(), premium, premiumWhy);
            return page(SVG.PERSON, "创建 ARGUS ID", "", form, below);
        }

        // -------------------------------------------------------------- verify

        private Node verify() {
            SaoData.@Nullable OathAccount a = s.oathAccount().get();
            String mailbox = a == null || a.maskedEmail().isEmpty() ? "你的邮箱" : a.maskedEmail();
            TextField code = field("6 位数字");
            code.textProperty().addListener((o, x, b) -> {
                String d = b.replaceAll("\\D", "");
                if (d.length() > 6) d = d.substring(0, 6);
                if (!d.equals(b)) code.setText(d);
            });
            code.setFont(SaoAssets.sao(22, true));
            Text problem = warn();
            Button go = accent("确认");
            go.setDefaultButton(true);
            go.setOnAction(e -> {
                if (code.getText().length() != 6) {
                    problem.setText("请输入邮件中的 6 位数字验证码。");
                    return;
                }
                call(go, problem, () -> s.oathVerify(code.getText()), () -> go(Page.MANAGE));
            });
            Button resend = button("重发");
            int[] wait = {60};
            Timeline tick = new Timeline(new KeyFrame(Duration.seconds(1), e -> {
                wait[0]--;
                resend.setText(wait[0] > 0 ? "重发 " + wait[0] + "s" : "重发");
                resend.setDisable(wait[0] > 0);
            }));
            tick.setCycleCount(60);
            activeTimer = tick;
            resend.sceneProperty().addListener((o, previous, scene) -> {
                if (previous != null && scene == null) tick.stop();
            });
            Runnable startWait = () -> {
                wait[0] = 60;
                resend.setDisable(true);
                resend.setText("重发 60s");
                tick.playFromStart();
            };
            startWait.run();
            resend.setOnAction(e -> call(resend, problem, s::oathResend, startWait));
            String grace = a == null || a.graceSeconds() <= 0 ? "" : "，还剩 " + hours(a.graceSeconds());
            VBox form = form(
                    dim("验证码已发到 " + mailbox, 13),
                    key("验证码"), code,
                    problem, footer(resend, go));
            return page(SVG.CHAT, "验证邮箱", a != null && a.locked() ? "验证后才能进入游戏" : "两天内验证，过期进不了游戏" + grace, form,
                    link("改邮箱", () -> go(Page.MANAGE)));
        }

        // -------------------------------------------------------------- forgot

        /// Accepts a proof already in the inbox and optionally requests delivery for the named character.
        private Node forgot() {
            TextField name = recoveryName();
            PasswordField code = password("粘贴恢复密钥或输入六位验证码");
            PasswordField pw = password("至少 8 位，不能有空格"), again = password("");
            Text problem = warn();
            Button send = button("发送恢复邮件");
            Button go = accent("重置密码");
            go.setDefaultButton(true);
            send.setOnAction(event -> {
                String target = name.getText().strip();
                if (!recoveryNameValid(target, problem)) return;
                call(send, problem, () -> s.oathForgot(target), () -> {
                    problem.setText("若账号已绑定验证邮箱，请在收件箱查看。");
                    send.setText("重新发邮件");
                });
            });
            go.setOnAction(event -> {
                String target = name.getText().strip(), proof = code.getText().strip();
                if (!recoveryNameValid(target, problem) || !recoveryProofValid(proof, problem)) return;
                @Nullable String weak = passwordProblem(pw.getText());
                if (weak != null) {
                    problem.setText(weak);
                    return;
                }
                if (!pw.getText().equals(again.getText())) {
                    problem.setText("两次输入的密码不一致。请重新输入。");
                    return;
                }
                char[] next = pw.getText().toCharArray();
                pw.clear();
                again.clear();
                call(go, problem, () -> s.oathReset(target, proof, next), () -> {
                    code.clear();
                    problem.getStyleClass().setAll("vr-ink");
                    problem.setText("密码已重置，用新密码登录");
                }, next);
            });
            HBox.setHgrow(name, Priority.ALWAYS);
            VBox form = form(key("游戏昵称"), new HBox(8, name, send), key("恢复密钥"), code,
                    key("新密码"), pw, key("再输一次"), again, problem, footer(go));
            return page(SVG.HELP, "忘记密码", "用绑定邮箱收到的恢复密钥设置新密码", form,
                    new VBox(8, link("撤销邮箱变更", () -> go(Page.UNDO_EMAIL)), link("想起来了，去登录", close)));
        }

        /// Restores the previous mailbox using its own recovery message.
        private Node undoEmail() {
            TextField name = recoveryName();
            PasswordField code = password("粘贴恢复密钥或输入六位验证码");
            TextField email = field("只在重发邮件时填写");
            Text problem = warn();
            Button resend = button("重发邮件");
            Button go = accent("恢复原邮箱");
            go.setDefaultButton(true);
            resend.setOnAction(event -> {
                String target = name.getText().strip(), previous = email.getText().strip();
                if (!recoveryNameValid(target, problem)) return;
                if (!EMAIL.matcher(previous).matches()) {
                    problem.setText("请输入变更前绑定的邮箱。");
                    return;
                }
                call(resend, problem, () -> s.oathResendEmailUndo(target, previous),
                        () -> problem.setText("若邮箱变更仍可撤销，请在原邮箱查看。"));
            });
            go.setOnAction(event -> {
                String target = name.getText().strip(), proof = code.getText().strip();
                if (!recoveryNameValid(target, problem) || !recoveryProofValid(proof, problem)) return;
                call(go, problem, () -> s.oathUndoEmail(target, proof), () -> {
                    code.clear();
                    email.clear();
                    problem.getStyleClass().setAll("vr-ink");
                    problem.setText("已恢复原邮箱，请重新登录");
                });
            });
            HBox.setHgrow(email, Priority.ALWAYS);
            VBox form = form(key("游戏昵称"), name, key("恢复密钥"), code, key("原邮箱"),
                    new HBox(8, email, resend), problem, footer(go));
            return page(SVG.HELP, "撤销邮箱变更", "使用发送到原邮箱的恢复密钥", form, link("返回忘记密码", () -> go(Page.FORGOT)));
        }

        /// Uses the last known nickname when available and allows recovery while signed out.
        private TextField recoveryName() {
            TextField name = field("游戏里的名字，不是邮箱");
            @Nullable String remembered = s.rememberedOathName();
            if (remembered != null) name.setText(remembered);
            return name;
        }

        /// Shows a local input error before any request is made.
        private static boolean recoveryNameValid(String name, Text problem) {
            if (NAME.matcher(name).matches()) return true;
            problem.setText("请输入 3–16 位游戏昵称，可使用字母、数字和下划线。");
            return false;
        }

        /// Accepts either the copyable recovery key or a short code from an older message.
        private static boolean recoveryProofValid(String proof, Text problem) {
            if (SaoRecoveryProof.valid(proof)) return true;
            problem.setText("请粘贴邮件里的恢复密钥，或输入六位验证码。");
            return false;
        }

        // -------------------------------------------------------------- manage

        private Node manage() {
            SaoData.@Nullable OathAccount a = s.oathAccount().get();
            if (a == null) return page(SVG.PERSON, "ARGUS ID", "还没有登录", empty(SVG.PERSON, "在主界面登录后再来"), link("注册新账号", () -> go(Page.REGISTER)));
            Text name = sao(a.name(), 26, true);
            Node mail = mailRow(a, () -> go(Page.VERIFY));

            TextField email = field("新邮箱");
            // A token alone cannot move the mailbox (sao_auth 1.9.3); empty only for a passwordless Microsoft account.
            PasswordField mailPw = password("当前密码");
            Text problem = warn();
            Button changeMail = button("换邮箱");
            changeMail.setOnAction(e -> {
                String m = email.getText().strip();
                if (!EMAIL.matcher(m).matches()) {
                    problem.setText("邮箱地址格式不正确。请检查邮箱地址。");
                    return;
                }
                char[] p = mailPw.getText().toCharArray();
                mailPw.clear();
                call(changeMail, problem, () -> s.oathChangeEmail(m, p), () -> go(Page.VERIFY), p);
            });
            HBox.setHgrow(mailPw, Priority.ALWAYS);

            // 游戏昵称 (James, 7 Nov: "把名字换成游戏昵称"): the pencil beside it on the home screen opens here. At most
            // three changes a day; the server says so when the fourth is tried.
            TextField newName = field("新昵称");
            boolean premiumOnly = s.oathPremiumOnly();
            PasswordField renamePassword = password("当前密码");
            renamePassword.sceneProperty().addListener((o, previous, scene) -> {
                if (scene == null) renamePassword.clear();
            });
            Text renameMicrosoft = dim("确认时验证 Microsoft 账号", 12);
            Button rename = button("修改");
            rename.setOnAction(e -> {
                SaoData.@Nullable OathAccount active = s.oathAccount().get();
                if (active == null || !a.profileId().equals(active.profileId())) {
                    renamePassword.clear();
                    go(Page.MANAGE);
                    return;
                }
                String n = newName.getText().strip();
                if (!NAME.matcher(n).matches()) {
                    problem.setText("昵称须为 3–16 位，可使用字母、数字和下划线。");
                    return;
                }
                char[] supplied = renamePassword.getText().toCharArray();
                renamePassword.clear();
                call(rename, problem, () -> s.oathRename(n, supplied), () -> go(Page.MANAGE), supplied);
            });
            HBox.setHgrow(newName, Priority.ALWAYS);

            PasswordField old = password("当前密码"), neu = password("新密码"), again = password("再输一次");
            Button changePw = button("改密码");
            changePw.setOnAction(e -> {
                if (old.getText().isEmpty() || neu.getText().isEmpty()) {
                    problem.setText("请填写当前密码和新密码。");
                    return;
                }
                @Nullable String weak = passwordProblem(neu.getText());
                if (weak != null) {
                    problem.setText("新" + weak);
                    return;
                }
                if (!neu.getText().equals(again.getText())) {
                    problem.setText("两次输入的新密码不一致。请重新输入。");
                    return;
                }
                char[] o = old.getText().toCharArray(), n = neu.getText().toCharArray();
                old.clear();
                neu.clear();
                again.clear();
                call(changePw, problem, () -> s.oathChangePassword(o, n), () -> {
                    problem.getStyleClass().setAll("vr-ink");
                    problem.setText("密码已更改");
                }, o, n);
            });

            Node premium;
            if (a.premiumName() != null) {
                HBox r = new HBox(8, light(true), ink("正版 " + a.premiumName() + " 已绑定", 13));
                r.setAlignment(Pos.CENTER_LEFT);
                premium = r;
            } else {
                Button link = button("绑定 Microsoft");
                link.setOnAction(e -> call(link, problem, s::oathLinkPremium, () -> go(Page.MANAGE)));
                premium = link;
            }
            Button out = button("退出登录");
            out.setOnAction(e -> {
                s.oathLogout();
                close.run();
            });

            VBox left = new VBox(10, name, mail, rule(), key("Microsoft"), premium, out);
            left.setMinWidth(260);
            left.setMaxWidth(260);
            VBox right = new VBox(5,
                    key("游戏昵称"), new HBox(8, newName, rename), premiumOnly ? renameMicrosoft : renamePassword,
                    rule(),
                    key("邮箱"), email, new HBox(8, mailPw, changeMail),
                    rule(),
                    key("密码"), old, neu, new HBox(8, again, changePw),
                    problem);
            HBox.setHgrow(again, Priority.ALWAYS);
            for (Button b : new Button[]{rename, changeMail, changePw}) b.setMinWidth(76);
            right.setMinWidth(320);
            right.setMaxWidth(320);
            return columns(left, right);
        }

        // -------------------------------------------------------------- helpers

        /// Runs an account call: the button waits, then the next step runs or the message shows. Wipes passwords.
        private static void call(Button b, Text problem, Supplier<CompletableFuture<Void>> f, Runnable then, char[]... wipe) {
            b.setDisable(true);
            problem.getStyleClass().setAll("vr-warn");
            problem.setText("");
            CompletableFuture<Void> c;
            try {
                c = f.get();
            } catch (RuntimeException ex) {
                c = CompletableFuture.failedFuture(ex);
            }
            c.whenComplete((ok, err) -> Platform.runLater(() -> {
                for (char[] p : wipe) Arrays.fill(p, '\0');
                b.setDisable(false);
                if (err == null) then.run();
                else problem.setText(SaoSkinApp.message(err, "账号操作未完成。请重试，如果仍失败，请导出日志。"));
            }));
        }
    }

    /// The mailbox line: the address and whether it is verified, with 验证 when it is not.
    static Node mailRow(SaoData.OathAccount a, Runnable verify) {
        if (a.maskedEmail().isEmpty()) {
            Button add = button("绑定邮箱");
            add.setOnAction(e -> verify.run());
            HBox r = new HBox(8, light(false), dim("未绑定邮箱", 12), grow(), add);
            r.setAlignment(Pos.CENTER_LEFT);
            return r;
        }
        if (a.emailVerified()) {
            HBox r = new HBox(8, light(true), ink(a.maskedEmail(), 13), grow(), dim("已验证", 12));
            r.setAlignment(Pos.CENTER_LEFT);
            return r;
        }
        Button v = accent("验证");
        v.setOnAction(e -> verify.run());
        Text left = a.locked() ? warnText("已过期，验证后才能进游戏") : warnText("待验证 · 还剩 " + hours(a.graceSeconds()));
        VBox words = new VBox(2, ink(a.maskedEmail(), 13), left);
        HBox r = new HBox(8, light(false), words, grow(), v);
        r.setAlignment(Pos.CENTER_LEFT);
        return r;
    }

    /// The Microsoft account signed in to the launcher, or null.
    static @Nullable MicrosoftAccount microsoftAccount() {
        if (Accounts.getSelectedAccount() instanceof MicrosoftAccount m) return m;
        for (Account a : Accounts.getAccounts()) if (a instanceof MicrosoftAccount m) return m;
        return null;
    }

    /// Checks the password length and character rules before submitting the form.
    static @Nullable String passwordProblem(String password) {
        if (password.isEmpty()) return "请设置密码。";
        if (password.length() < 8) return "密码太短，请输入至少 8 位。";
        if (password.length() > 128) return "密码太长，请限制在 128 位以内。";
        for (int i = 0; i < password.length(); i++) {
            char c = password.charAt(i);
            if (Character.isWhitespace(c) || Character.isISOControl(c) || Character.isSurrogate(c)) return "密码中有不支持的字符。请移除空白、表情或不可见字符。";
        }
        return null;
    }

    static void withMicrosoft(Runnable then) {
        if (microsoftAccount() != null) then.run();
        else org.jackhuang.hmcl.sao.SaoMicrosoftFlow.present(then);
    }

    /// "47 小时" or "12 分钟".
    static String hours(long seconds) {
        return seconds >= 3600 ? seconds / 3600 + " 小时" : Math.max(1, seconds / 60) + " 分钟";
    }

    /// A page: on the left its icon, title and one line; on the right the form.
    static Node page(SVG icon, String title, String sub, Node form, Node below) {
        Text t = ink(title, 22);
        SaoUiKit.font(t, 22, true);
        Text line = dim(sub, 13);
        line.setWrappingWidth(230);
        StackPane badge = new StackPane(icon(icon, 30));
        badge.getStyleClass().add("vr-stage");
        badge.setMinSize(64, 64);
        badge.setMaxSize(64, 64);
        VBox left = new VBox(12, badge, t, line, below);
        if (sub.isEmpty()) left.getChildren().remove(line);
        left.setMinWidth(240);
        left.setMaxWidth(240);
        return columns(left, (VBox) form);
    }

    /// The form column.
    static VBox form(Node... nodes) {
        VBox v = new VBox(6, nodes);
        v.setMinWidth(320);
        v.setMaxWidth(320);
        return v;
    }

    /// Two columns with a line between them.
    private static HBox columns(VBox left, VBox right) {
        javafx.scene.layout.Region line = new javafx.scene.layout.Region();
        line.getStyleClass().add("vr-rule");
        line.setMinWidth(1);
        line.setMaxWidth(1);
        line.setPrefHeight(250);
        line.setMaxHeight(Region.USE_PREF_SIZE);
        // The two columns sit together in the middle of the window (James, 7 Nov: "更中间一点").
        for (VBox v : new VBox[]{left, right}) {
            v.setMaxHeight(Region.USE_PREF_SIZE);
            v.setAlignment(Pos.CENTER_LEFT);
        }
        HBox h = new HBox(30, left, line, right);
        h.setAlignment(Pos.CENTER);
        VBox.setVgrow(h, Priority.ALWAYS);
        return h;
    }

    /// Buttons at the bottom right of a form.
    static HBox footer(Node... nodes) {
        HBox h = new HBox(8, nodes);
        h.setAlignment(Pos.CENTER_RIGHT);
        VBox.setMargin(h, new javafx.geometry.Insets(6, 0, 0, 0));
        return h;
    }

    /// A small text button.
    static Button link(String text, Runnable r) {
        Button b = new Button(text);
        b.getStyleClass().add("vr-link");
        SaoUiKit.font(b, 12, false);
        b.setFocusTraversable(false);
        b.setOnAction(e -> r.run());
        return b;
    }

    /// A password field in the glass look.
    static PasswordField password(String prompt) {
        PasswordField f = new PasswordField();
        // James, 8 Nov: "密码的那个点可以小一点": the SAO face's small bullet, not JavaFX's big circle (U+25CF).
        f.setSkin(new SmallDots(f));
        f.getStyleClass().add("vr-field");
        SaoUiKit.font(f, 14, false);
        f.setPromptText(prompt);
        return SaoMotion.focusGlow(f);
    }

    /// A password field's look with smaller dots (James, 8 Nov: "密码的那个点可以小一点"). The SAO UI face has no
    /// U+25CF, so JavaFX draws the dots from the fallback face at the field's full size, and the face's own U+2022 is
    /// only a speck; so the typed text keeps U+25CF and is drawn at [#DOTS] of the field's font. That font is still
    /// the one [SaoUiKit#font] gave the field and follows 字体大小; the field's height and the prompt stay as they are.
    private static final class SmallDots extends javafx.scene.control.skin.TextFieldSkin {
        /// The dots' size against the field's text.
        private static final double DOTS = 0.7;

        SmallDots(PasswordField f) {
            super(f);
            // Built before any prompt is set, the first Text in the skin is the one showing the typed text.
            @Nullable Text shown = firstText(getChildren());
            if (shown != null) {
                shown.fontProperty().unbind();
                shown.fontProperty().bind(javafx.beans.binding.Bindings.createObjectBinding(() -> {
                    javafx.scene.text.Font font = f.getFont();
                    return new javafx.scene.text.Font(font.getName(), font.getSize() * DOTS);
                }, f.fontProperty()));
            }
        }

        private static @Nullable Text firstText(java.util.List<javafx.scene.Node> nodes) {
            for (javafx.scene.Node n : nodes) {
                if (n instanceof Text t) return t;
                if (n instanceof javafx.scene.Parent p) {
                    @Nullable Text t = firstText(p.getChildrenUnmodifiable());
                    if (t != null) return t;
                }
            }
            return null;
        }
    }

    /// The line a form's problem shows in.
    static Text warn() {
        Text t = new Text();
        t.getStyleClass().add("vr-warn");
        SaoUiKit.font(t, 12, false);
        t.setWrappingWidth(310);
        return SaoMotion.report(t);
    }

    /// A warning line with text.
    private static Text warnText(String s) {
        Text t = warn();
        t.setWrappingWidth(0);
        t.setText(s);
        return t;
    }
}
