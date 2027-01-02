# 启动器构建及更新

提交到 dev、main 或向这两个分支提 PR 时，Java CI 继续编译和测试，Launcher candidate 另测发布逻辑。普通 CI 产物供开发验证，不是带完整资源和运行时的安装包。

## 准备

- 配置 Actions 的 MICROSOFT_AUTH_ID 和 NG_BASELINE_URL。后者须为已授权、可直接下载官方 0.1.5 JAR 的 HTTPS 地址，不接受网盘分享页。不要使用个人登录凭证。脚本锁定原文件 SHA-256，只取 26 项指定资源。更新资源时须审查授权和哈希。
- 确保 main 上的源码、版本号和 Java CI 已通过审核。公开仓库的 Actions 产物可能被其他用户下载，未经允许不要构建保密候选版本。
- 仅在 nervegear-release 环境设置 GITEE_USERNAME 与有目标仓库写权限的 GITEE_TOKEN。环境应仅允许 main，要求发布负责人批准，禁止管理员绕过。发布私钥保留在本机。

## 操作

1. 在 Actions → Launcher candidate 选择 main 手动运行。仅打包时不勾 draft。准备升级时勾选 draft，脚本会校验 Gitee 当前签名，并拒绝同版本或降级。版本取自源码。
2. 下载 launcher-candidate，核对 SOURCE-COMMIT.txt、SHA256SUMS 和安装测试结果。Windows 安装包、便携 ZIP、两种 Mac DMG、Linux 包、JAR 及对应源码均由同次构建生成。Mac 使用现有临时签名，未做 Apple 公证。
3. 上传并回读夸克文件。确认 version.json 中的 JAR 文件名、大小、摘要与实物一致，整合包及账号接口不变。使用受信任的本机发布工具签名，避免执行下载的候选程序。也可用 OpenSSL 3 在已核验目录执行以下命令。请将 KEY 指向本机私钥。

   ```sh
   openssl pkeyutl -sign -rawin -inkey "$KEY" -in version.json | openssl base64 -A
   ```
4. 在 Actions → Sync signed launcher policy 选 main，填写候选运行编号和上一步输出的公开签名，确认网盘已就绪。审批通过后工作流复核提交、签名及更新范围，仅将 version.json 和 version.json.sig 一起推送到 Gitee master。不会修改公告、夸克或游戏服务器。若旧清单或 main 已变更，重新生成并审核草稿。推送后须核实玩家侧读取的原始文件，避免缓存延迟。
