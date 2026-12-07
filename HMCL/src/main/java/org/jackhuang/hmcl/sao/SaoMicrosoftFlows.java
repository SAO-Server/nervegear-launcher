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
package org.jackhuang.hmcl.sao;

import javafx.application.Platform;
import javafx.beans.value.ChangeListener;
import org.jackhuang.hmcl.auth.*;
import org.jackhuang.hmcl.auth.microsoft.*;
import org.jackhuang.hmcl.game.OAuthServer;
import org.jackhuang.hmcl.setting.Accounts;
import org.jackhuang.hmcl.ui.Controllers;
import org.jackhuang.hmcl.ui.FXUtils;
import org.jackhuang.hmcl.ui.account.CreateAccountPane;
import org.jackhuang.hmcl.ui.construct.DialogCloseEvent;
import org.jackhuang.hmcl.util.io.ResponseCodeException;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import java.io.IOException;
import java.util.Locale;
import java.util.concurrent.TimeoutException;
import java.util.function.Consumer;

/// Production adapters and presentation routing; no new UI is constructed here.
@NotNullByDefault
final class SaoMicrosoftFlows {
    /// Shown when the launcher deadline or provider wait expires.
    static final String TIMEOUT = "Microsoft 登录超时。请重试并在浏览器中完成授权。";
    /// Page-installed presenter; null preserves upstream UI until the new page is ready.
    static volatile SaoMicrosoftFlow.@Nullable Presenter presenter;
    /// Latest presented flow; superseded continuations must never fire later.
    private static @Nullable SaoMicrosoftPresentation active;
    /// Identifies the latest presentation, including stock-dialog fallbacks.
    private static long presentationGeneration;
    /// Utility class.
    private SaoMicrosoftFlows() { }

    /// Creates an immediately running production flow with a five-minute deadline.
    static SaoMicrosoftFlow start() {
        return new SaoMicrosoftFlowEngine(HmclTransport::new, Platform::runLater, FXUtils::openLink, 300_000);
    }

    /// Routes the page's continuation through the backend or the existing fallback.
    static void present(Runnable onDone) { present(onDone, message -> { }); }

    /// Routes login with a safe terminal-error callback for worker callers.
    static Runnable present(Runnable onDone, Consumer<String> onFailure) {
        long id = ++presentationGeneration;
        if (active != null) { active.cancel(); active = null; }
        SaoMicrosoftFlow.@Nullable Presenter installed = presenter;
        if (installed == null) {
            @Nullable Account previous = Accounts.getSelectedAccount();
            CreateAccountPane pane = new CreateAccountPane(Accounts.FACTORY_MICROSOFT);
            pane.addEventHandler(DialogCloseEvent.CLOSE, event -> {
                if (id != presentationGeneration) return;
                if (Accounts.getSelectedAccount() instanceof MicrosoftAccount && Accounts.getSelectedAccount() != previous) onDone.run();
                else onFailure.accept("已取消 Microsoft 登录");
            });
            Controllers.dialog(pane);
            return () -> { if (presentationGeneration == id) ++presentationGeneration; };
        }
        SaoMicrosoftPresentation session = new SaoMicrosoftPresentation(
                () -> SaoServices.service().microsoftSignIn(), () -> {
            if (id == presentationGeneration) { active = null; onDone.run(); }
        }, message -> {
            if (id == presentationGeneration) active = null;
            onFailure.accept(message);
        });
        active = session;
        try { installed.present(session, session::cancel); }
        catch (RuntimeException failure) { session.cancel(); throw failure; }
        return session::cancel;
    }

    /// Listens until one terminal state, including an already-completed scripted flow.
    static void observe(SaoMicrosoftFlow flow, Runnable onDone, Consumer<String> onFailure) {
        ChangeListener<SaoMicrosoftFlow.State> listener = new ChangeListener<>() {
            /// Removes itself before invoking user code, preventing duplicate continuations.
            @Override public void changed(javafx.beans.value.ObservableValue<? extends SaoMicrosoftFlow.State> observable,
                    SaoMicrosoftFlow.@Nullable State previous, SaoMicrosoftFlow.State state) {
                switch (state.kind()) {
                    case DONE -> { flow.state().removeListener(this); onDone.run(); }
                    case FAILED, CANCELLED -> {
                        flow.state().removeListener(this);
                        onFailure.accept(state.kind() == SaoMicrosoftFlow.Kind.CANCELLED ? "已取消 Microsoft 登录" : state.message());
                    }
                    default -> { }
                }
            }
        };
        flow.state().addListener(listener);
        listener.changed(flow.state(), null, flow.state().get());
    }

    /// Converts known failures without returning arbitrary provider text, credentials or stack traces.
    static String error(Throwable failure) {
        @Nullable Throwable cause = failure;
        for (int depth = 0; cause != null && depth < 12; depth++, cause = cause.getCause()) {
            String text = String.valueOf(cause.getMessage()).toLowerCase(Locale.ROOT);
            if (text.contains("invalid_request") && text.contains("redirect_uri")) return "Microsoft 登录配置有误。请前往官方玩家 QQ 群（1104279677）联系管理员。";
            if (cause instanceof OAuthServer.MicrosoftAuthenticationNotSupportedException) return "此版本的启动器未配置 Microsoft 登录。请前往官方玩家 QQ 群（1104279677）联系管理员。";
            if (cause instanceof MicrosoftService.MinecraftJavaEditionLicenseNotFoundException)
                return "此 Microsoft 账号没有 Minecraft Java 版使用资格。请换用拥有 Java 版的账号。";
            if (cause instanceof MicrosoftService.MinecraftJavaEditionProfileNotFoundException || cause instanceof NoCharacterException)
                return "此账号还没有 Minecraft Java 版游戏档案。请在 Minecraft 官网创建后重试。";
            if (cause instanceof ServerResponseMalformedException) return "无法读取 Microsoft 或 Minecraft 的登录响应。请稍后重试。";
            if (cause instanceof ResponseCodeException response && response.getResponseCode() >= 500)
                return "Microsoft 或 Minecraft 登录服务暂不可用。请稍后重试。";
            if (cause instanceof ResponseCodeException response && response.getResponseCode() == 429)
                return "Microsoft 或 Minecraft 登录请求过于频繁。请稍后重试。";
            if (cause instanceof ResponseCodeException) return "Microsoft 或 Minecraft 登录服务拒绝了请求。请重试，如果仍失败请导出日志。";
            if (cause instanceof MicrosoftService.XboxAuthorizationException xbox) {
                long code = xbox.getErrorCode();
                // Chinese plain-text equivalents of HMCL's linked help messages, without HTML in State.
                if (code == MicrosoftService.XboxAuthorizationException.ADD_FAMILY)
                    return "此 Xbox 账号受家庭设置限制。请让家庭组织者检查账号权限。";
                if (code == MicrosoftService.XboxAuthorizationException.COUNTRY_UNAVAILABLE)
                    return "Xbox Live 在此账号所在地区不可用。请检查 Microsoft 账号的地区设置。";
                if (code == MicrosoftService.XboxAuthorizationException.MISSING_XBOX_ACCOUNT)
                    return "找不到此 Microsoft 账号的 Xbox 游戏档案。请创建游戏档案后重试。";
                if (code == MicrosoftService.XboxAuthorizationException.BANNED) return "此账号受到 Xbox Live 限制。请在 Xbox 账号页面查看详情。";
                return "Xbox 账号验证未通过。请检查 Xbox 账号状态后重试。";
            }
            if (cause instanceof TimeoutException) return TIMEOUT;
            if (cause instanceof NoSelectedCharacterException) return "Microsoft 授权已结束。请重试并完成授权。";
            if (cause instanceof AccountStorageException) return "无法保存 Microsoft 账号。请确认启动器数据文件夹可写后重试。";
        }
        switch (SaoAccountClient.networkFailureKind(failure)) {
            case "dns": return "无法解析 Microsoft 登录服务的地址。请确认网络可用后重试。";
            case "tls": return "无法与 Microsoft 登录服务建立安全连接。请检查系统时间后重试。";
            case "connect-timeout", "request-timeout": return "Microsoft 登录服务响应超时。请稍后重试。";
            default: break;
        }
        cause = failure;
        for (int depth = 0; cause != null && depth < 12; depth++, cause = cause.getCause()) {
            if (cause instanceof IOException || cause instanceof ServerDisconnectException)
                return "暂时无法连接 Microsoft 登录服务。请确认网络可用后重试。";
        }
        return "Microsoft 登录未完成。请重试，如果仍失败请导出日志。";
    }

    /// Marks a local failure while saving an already authenticated Microsoft account.
    @NotNullByDefault
    private static final class AccountStorageException extends IllegalStateException {
        /// Records the writable-storage failure without carrying paths or account information.
        private AccountStorageException() { super("Account storage failed"); }
    }

    /// Per-attempt OAuth callback, independent of the global callbacks used by stock dialogs.
    @NotNullByDefault
    private static final class HmclTransport implements SaoMicrosoftFlowEngine.Transport, OAuth.Callback {
        /// Upstream server factory supplies the configured client id and ports 29111–29115.
        private final OAuthServer.Factory factory = new OAuthServer.Factory();
        /// Active server, closed on cancellation even while waitFor is blocked.
        private OAuth.@Nullable Session session;
        /// Closing before server creation prevents a late server from escaping cancellation.
        private boolean closed;
        /// Progress sink replaced before authentication begins.
        private Consumer<SaoMicrosoftFlow.State> emit = state -> { };
        /// Authenticates using the upstream Microsoft account factory and service.
        @Override public SaoMicrosoftFlowEngine.Result run(boolean device, Consumer<SaoMicrosoftFlow.State> emit) throws Exception {
            this.emit = emit;
            MicrosoftAccount account = new MicrosoftAccountFactory(new MicrosoftService(this))
                    .create(null, null, null, null, device ? OAuth.GrantFlow.DEVICE : OAuth.GrantFlow.AUTHORIZATION_CODE);
            emit.accept(new SaoMicrosoftFlow.State(SaoMicrosoftFlow.Kind.SIGNING_IN, "", "", "", "正在保存 Minecraft 账号", "", ""));
            return new SaoMicrosoftFlowEngine.Result(account.getProfileName(), () -> {
                if (Accounts.isAccountFilesReadOnly(account)) {
                    try { Accounts.forceOverwriteAccountFiles(account); }
                    catch (IOException failure) { throw new AccountStorageException(); }
                }
                int index = Accounts.getAccounts().indexOf(account);
                if (index == -1) Accounts.getAccounts().add(account);
                else { Accounts.getAccounts().remove(index); Accounts.getAccounts().add(index, account); }
                Accounts.setSelectedAccount(account);
            }, install -> {
                if (Accounts.isAccountFilesReadOnly(account))
                    Controllers.confirmBackupAndOverwrite(org.jackhuang.hmcl.util.i18n.I18n.i18n("account.storage.read_only"), install::run);
                else install.run();
            });
        }

        /// Opens HMCL's localhost server and wraps its successful callback with truthful progress.
        @Override public synchronized OAuth.Session startServer() throws IOException, AuthenticationException {
            if (closed) throw new IOException("Cancelled");
            OAuth.Session opened = factory.startServer(); session = opened;
            return new OAuth.Session() {
                /// PKCE verifier remains private to OAuth.
                @Override public String getCodeVerifier() { return opened.getCodeVerifier(); }

                /// CSRF state remains private to OAuth.
                @Override public String getState() { return opened.getState(); }

                /// Uses the upstream localhost redirect URI.
                @Override public String getRedirectURI() { return opened.getRedirectURI(); }

                /// Waits for redirect before announcing downstream authentication.
                @Override public String waitFor() throws InterruptedException, java.util.concurrent.ExecutionException {
                    String code = opened.waitFor(); signingIn(); return code;
                }

                /// Releases the upstream listener.
                @Override public void close() { opened.close(); }
            };
        }

        /// Publishes the verification code; the device secret is never exposed.
        @Override public void grantDeviceCode(String userCode, String verificationURI) {
            emit.accept(new SaoMicrosoftFlow.State(SaoMicrosoftFlow.Kind.DEVICE_CODE, "", userCode, verificationURI, "", "", ""));
        }

        /// Announces Xbox authentication after device authorization completes.
        @Override public void loginCompletedDeviceCode() { signingIn(); }

        /// Publishes authorization URLs; device URLs remain available through DEVICE_CODE.
        @Override public void openBrowser(OAuth.GrantFlow flow, String url) {
            if (flow == OAuth.GrantFlow.AUTHORIZATION_CODE)
                emit.accept(new SaoMicrosoftFlow.State(SaoMicrosoftFlow.Kind.BROWSER, url, "", "", "", "", ""));
        }

        /// Shares the launcher's configured Microsoft application id.
        @Override public String getClientId() { return factory.getClientId(); }

        /// Emits a safe description of downstream account verification.
        private void signingIn() {
            emit.accept(new SaoMicrosoftFlow.State(SaoMicrosoftFlow.Kind.SIGNING_IN, "", "", "", "正在验证 Xbox 账号", "", ""));
        }

        /// Idempotently closes the callback server; the engine interrupts polling separately.
        @Override public synchronized void close() { closed = true; if (session != null) session.close(); }
    }
}
