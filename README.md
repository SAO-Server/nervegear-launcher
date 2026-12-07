# NerveGear 启动器 (NerveGear Launcher)

NerveGear 启动器是《刀剑神域：誓约（SAO OATH）》专用的整合包启动器，基于 **HMCL（Hello Minecraft! Launcher v3.17.0.361）** 定制开发，面向 Minecraft `1.20.1` + NeoForge `47.1.106`（Java 17+），提供 SAO 主题交互界面、整合包导入与增量更新、Java/内存自动配置、ARGUS ID / 正版 / 离线登录及启动器自更新能力。

## 开源许可与 HMCL 合规声明

本项目基于 [HMCL](https://github.com/HMCL-dev/HMCL) 在 **GNU General Public License v3.0（GPLv3）** 及 HMCL 附加条款下进行二次开发与分发：

- 保留原始版权声明与完整许可证文本：[LICENSE](LICENSE)。
- 使用独立项目名称 `NerveGear-Launcher`、独立版本号与独立数据目录（`.sao-oath-launcher`），在关于页面保留 HMCL 版权信息。
- 依据 GPLv3 保持全部修改后源码公开。

## 职责与跨仓交接边界

| 仓库 | 职责范围 | 交接边界 |
| --- | --- | --- |
| `SAO-Server/nervegear-launcher`（本仓） | SAO 启动器界面、整合包安装/增量更新/修复引擎、发布策略 Ed25519 验签、ARGUS ID 客户端接入与单次 launch ticket 交接、自更新引导器及多平台打包（`packaging/`） | 输出经过测试的启动器 JAR / 原生封装与哈希清单；不存放服务端密钥或生产发布私钥 |
| `Wanzho/sao-auth`（ARGUS ID） | 账号服务与专用服准入模组，定义账号 API、邮箱找回、加密 LOGIN 查询与社交协议 | 登录/票据/社交协议变更以 `sao-auth` 的契约文档为准，对齐 [SAO-FRIENDS.md](SAO-FRIENDS.md) 与 [SOCIAL-SERVICE.md](SOCIAL-SERVICE.md) |
| `SAO-Server/sao-pack-oath` | OATH 整合包内容、KubeJS/任务/配置、完整包与快速更新包制作 | 使用本仓 `--pack-hash`、`--make-update`、`--sign-release` 生成校验身份与签名清单后发布到分发渠道 |
| `SAO-Server/release-pipelines` | 跨仓库统一发布编排与发布流水线 | 消费本仓构建产物与版本校验规范，执行受控发布编排，不直接绕过本仓校验门禁 |

## 构建与测试

使用 Java 17（`mise.toml` 已配置）与仓库自带 Gradle Wrapper：

```sh
mise install
mise run check   # 运行 Checkstyle、翻译完整性检查与测试源码编译校验
mise run test    # 运行 JUnit 测试（需要 JavaFX 环境 / xvfb-run 与符号链接权限，CI 全量执行）
mise run build   # 构建 NerveGear-Launcher-*.jar / .exe / .sh / .deb 与校验文件
```

等效 Gradle 命令：

```sh
./gradlew checkstyle checkTranslations compileTestJava --no-daemon --console=plain
./gradlew test --no-daemon --console=plain
./gradlew build --no-daemon --console=plain
```

团队离线发布工具（`--pack-hash`、`--make-update`、`--sign-release`、`--verify-release`、`--self-update-status`）的参数与签名发布流程见 [SAO-UPDATES.md](SAO-UPDATES.md#team-build-commands)。

## 文档导航

- [SAO-PLAN.md](SAO-PLAN.md) — NerveGear 启动器定位与阶段规划
- [SAO-UPDATES.md](SAO-UPDATES.md) — 在线发布策略（schema 2）、Ed25519 验签、增量更新事务、`SaoLauncherService` API 与发布工具命令
- [SAO-FRIENDS.md](SAO-FRIENDS.md) — ARGUS 好友与聊天引擎边界说明
- [SOCIAL-PROTOCOL.md](SOCIAL-PROTOCOL.md) — ARGUS 社交协议 2 契约
- [SOCIAL-SERVICE.md](SOCIAL-SERVICE.md) — 社交服务 UI 交接说明与 `SaoSocialSamples` 离线调试夹具
- [INHERITED-TEXTURES.md](INHERITED-TEXTURES.md) — 正版外观继承与源策略说明
- [AGENTS.md](AGENTS.md) — 分支规范、验证入口、跨仓红线与 Java 代码规范
- [LICENSE](LICENSE) — GNU GPLv3 许可证全文
